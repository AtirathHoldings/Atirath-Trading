package com.atirath.trading.modules.market.service;

import com.atirath.trading.modules.auth.model.UserAccount;
import com.atirath.trading.modules.auth.repository.UserAccountRepository;
import com.atirath.trading.modules.market.dto.mobile.MobileTransactionItemDto;
import com.atirath.trading.modules.market.dto.mobile.MobileTransactionsPageDto;
import com.atirath.trading.modules.market.model.Escrow;
import com.atirath.trading.modules.market.model.MarketOrder;
import com.atirath.trading.modules.market.model.MarketTrade;
import com.atirath.trading.modules.market.repository.EscrowRepository;
import com.atirath.trading.modules.market.repository.MarketOrderRepository;
import com.atirath.trading.modules.market.repository.MarketTradeRepository;
import com.atirath.trading.modules.negotiation.model.Negotiation;
import com.atirath.trading.modules.negotiation.model.TradeAgreement;
import com.atirath.trading.modules.negotiation.repository.NegotiationRepository;
import com.atirath.trading.modules.negotiation.repository.TradeAgreementRepository;
import com.atirath.trading.modules.negotiation.service.NegotiationService;
import com.atirath.trading.modules.portfolio.service.PortfolioDataHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class MobileTransactionService {

    private static final DateTimeFormatter TXN_DISPLAY_FMT =
            DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.ENGLISH);

    private final PortfolioDataHelper dataHelper;
    private final UserAccountRepository userAccountRepository;
    private final MarketOrderRepository orderRepository;
    private final MarketTradeRepository tradeRepository;
    private final NegotiationRepository negotiationRepository;
    private final TradeAgreementRepository tradeAgreementRepository;
    private final EscrowRepository escrowRepository;

    @Transactional(readOnly = true)
    public MobileTransactionsPageDto getMobileTransactions(Long userId, String filter) {
        UserAccount user = null;
        if (userId != null) {
            user = userAccountRepository.findById(userId).orElse(null);
        }

        if (user == null) {
            return MobileTransactionsPageDto.builder()
                    .totalCount(0)
                    .transactions(List.of())
                    .build();
        }

        Long uid = user.getUserId();
        OffsetDateTime now = OffsetDateTime.now();
        List<TimedMobileTxn> timedList = new ArrayList<>();
        Set<Long> coveredOrderIds = new HashSet<>();

        // 1. Orders
        List<MarketOrder> orders = orderRepository.findByUserAccount_UserIdOrderByPlacedAtDesc(uid);
        for (MarketOrder o : orders) {
            if (o.getCompany() == null) continue;
            // Exclude simulated bot orders
            if (o.getOrderNo() != null && (o.getOrderNo().startsWith("ORD-B-") || o.getOrderNo().startsWith("ORD-S-"))) {
                continue;
            }
            if (o.getOrderId() != null) {
                coveredOrderIds.add(o.getOrderId());
            }
            boolean isBuy = "BUY".equalsIgnoreCase(o.getOrderSide());
            String type = isBuy ? "buy" : "sell";
            String sym = o.getCompany().getSymbol();
            String cname = o.getCompany().getCompanyName();
            int qty = o.getQuantity() != null ? o.getQuantity().intValue() : 0;
            double price = o.getPricePerShare() != null ? o.getPricePerShare().doubleValue() : 0.0;
            BigDecimal val = o.getOrderValue() != null && o.getOrderValue().compareTo(BigDecimal.ZERO) > 0
                    ? o.getOrderValue()
                    : BigDecimal.valueOf(qty * price);
            OffsetDateTime ts = o.getPlacedAt() != null ? o.getPlacedAt() : now;
            String dt = o.getPlacedAt() != null ? o.getPlacedAt().format(TXN_DISPLAY_FMT) : "-";
            String status = "FILLED".equalsIgnoreCase(o.getStatus()) ? "settled"
                    : ("OPEN".equalsIgnoreCase(o.getStatus()) ? "Open"
                    : ("IN_ESCROW".equalsIgnoreCase(o.getStatus()) ? "In Escrow"
                    : ("PENDING".equalsIgnoreCase(o.getStatus()) ? "Pending"
                    : o.getStatus().toLowerCase(Locale.ROOT))));

            String ref = (o.getOrderNo() != null && !o.getOrderNo().isBlank())
                    ? o.getOrderNo()
                    : "ORD-" + o.getOrderId();

            timedList.add(new TimedMobileTxn(ts, MobileTransactionItemDto.builder()
                    .id(ref)
                    .orderId(o.getOrderId())
                    .type(type)
                    .company(sym)
                    .companyName(cname)
                    .shares(qty)
                    .price(price)
                    .total(val.doubleValue())
                    .formattedTotal(dataHelper.formatInr(val))
                    .date(dt)
                    .status(status)
                    .isBuy(isBuy)
                    .build()));
        }

        // 2. Trades (settlements)
        List<MarketTrade> trades = tradeRepository.findUserTrades(uid);
        for (MarketTrade t : trades) {
            if (t.getCompany() == null) continue;
            boolean isBuyer = t.getBuyerUser() != null && uid.equals(t.getBuyerUser().getUserId());
            String sym = t.getCompany().getSymbol();
            String cname = t.getCompany().getCompanyName();
            int qty = t.getQuantity() != null ? t.getQuantity().intValue() : 0;
            double price = t.getTradePrice() != null ? t.getTradePrice().doubleValue() : 0.0;
            BigDecimal val = t.getTradeValue() != null ? t.getTradeValue() : BigDecimal.valueOf(qty * price);
            OffsetDateTime ts = t.getExecutedAt() != null ? t.getExecutedAt() : now;
            String dt = t.getExecutedAt() != null ? t.getExecutedAt().format(TXN_DISPLAY_FMT) : "-";
            String status = "settled";

            String ref = (t.getTradeNo() != null && !t.getTradeNo().isBlank())
                    ? t.getTradeNo()
                    : "TRD-" + t.getTradeId();

            timedList.add(new TimedMobileTxn(ts, MobileTransactionItemDto.builder()
                    .id(ref)
                    .orderId(isBuyer ? t.getBuyOrderId() : t.getSellOrderId())
                    .tradeId(ref)
                    .type(isBuyer ? "buy" : "sell")
                    .company(sym)
                    .companyName(cname)
                    .shares(qty)
                    .price(price)
                    .total(val.doubleValue())
                    .formattedTotal(dataHelper.formatInr(val))
                    .date(dt)
                    .status(status)
                    .isBuy(isBuyer)
                    .build()));
        }

        // 3. Negotiations -> Trade Agreements -> Escrow
        List<Negotiation> negotiations = negotiationRepository.findAllForUser(uid);
        for (Negotiation n : negotiations) {
            if (n.getOrder() != null && n.getOrder().getOrderId() != null && coveredOrderIds.contains(n.getOrder().getOrderId())) {
                continue;
            }
            if (n.getCompany() == null) continue;

            TradeAgreement ag = tradeAgreementRepository.findByNegotiation_NegotiationId(n.getNegotiationId()).orElse(null);
            Escrow esc = ag != null ? escrowRepository.findByAgreementId(ag.getAgreementId()).orElse(null) : null;

            boolean isBuyer;
            if (ag != null && ag.getBuyerUser() != null) {
                isBuyer = uid.equals(ag.getBuyerUser().getUserId());
            } else if (n.getOrder() != null && "SELL".equalsIgnoreCase(n.getOrder().getOrderSide())) {
                isBuyer = n.getInitiatorUser() == null || !uid.equals(n.getInitiatorUser().getUserId());
            } else {
                isBuyer = n.getInitiatorUser() != null && uid.equals(n.getInitiatorUser().getUserId());
            }

            String uniqueTradeId = ag != null ? NegotiationService.resolveUniqueTradeId(ag) : null;
            String ref = uniqueTradeId != null ? uniqueTradeId : n.getNegotiationNo();
            String escrowRef = esc != null ? esc.getEscrowReference() : null;
            String status = resolveNegotiationStatus(n, esc, now);

            int qty = ag != null && ag.getAgreedQuantity() != null
                    ? ag.getAgreedQuantity().intValue()
                    : (n.getQuantity() != null ? n.getQuantity().intValue() : 0);
            BigDecimal rawPrice = ag != null && ag.getAgreedPrice() != null
                    ? ag.getAgreedPrice()
                    : n.getProposedPrice();
            double price = rawPrice != null ? rawPrice.doubleValue() : 0.0;
            BigDecimal val = rawPrice != null
                    ? rawPrice.multiply(BigDecimal.valueOf(qty)).setScale(4, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            OffsetDateTime ts = maxTimestamp(
                    n.getUpdatedAt() != null ? n.getUpdatedAt() : n.getCreatedAt(),
                    ag != null ? ag.getCreatedAt() : null,
                    esc != null ? esc.getCreatedAt() : null,
                    esc != null ? esc.getReleasedAt() : null,
                    now
            );
            String dt = ts.format(TXN_DISPLAY_FMT);

            timedList.add(new TimedMobileTxn(ts, MobileTransactionItemDto.builder()
                    .id(ref)
                    .tradeId(uniqueTradeId)
                    .negotiationNo(n.getNegotiationNo())
                    .escrowId(escrowRef)
                    .type(isBuyer ? "buy" : "sell")
                    .company(n.getCompany().getSymbol())
                    .companyName(n.getCompany().getCompanyName())
                    .shares(qty)
                    .price(price)
                    .total(val.doubleValue())
                    .formattedTotal(dataHelper.formatInr(val))
                    .date(dt)
                    .status(status)
                    .isBuy(isBuyer)
                    .build()));
        }

        timedList.sort(Comparator.comparing(TimedMobileTxn::timestamp).reversed());
        List<MobileTransactionItemDto> list = timedList.stream().map(TimedMobileTxn::item).toList();

        // Filter if requested
        if (filter != null && !filter.isBlank() && !"all".equalsIgnoreCase(filter.trim())) {
            String f = filter.trim().toLowerCase(Locale.ROOT).replace('_', ' ');
            list = list.stream()
                    .filter(t -> t.getType().equalsIgnoreCase(f)
                            || (t.getStatus() != null && t.getStatus().toLowerCase(Locale.ROOT).replace('_', ' ').equals(f)))
                    .toList();
        }

        return MobileTransactionsPageDto.builder()
                .totalCount(list.size())
                .transactions(list)
                .build();
    }

    private String resolveNegotiationStatus(Negotiation n, Escrow esc, OffsetDateTime now) {
        if (esc != null && esc.getEscrowStatus() != null) {
            return switch (esc.getEscrowStatus().toUpperCase(Locale.ROOT).trim()) {
                case "RELEASED", "COMPLETED" -> "Completed";
                case "REJECTED", "FAILED" -> "Rejected";
                case "CANCELLED", "REFUNDED" -> "Cancelled";
                default -> "In Escrow";
            };
        }
        String st = n.getStatus() != null ? n.getStatus().toUpperCase(Locale.ROOT).trim() : "OPEN";
        if ("EXPIRED".equals(st)) {
            return "Expired";
        }
        if (("OPEN".equals(st) || "ACTIVE".equals(st) || "UNDER_NEGOTIATION".equals(st)
                || "AWAITING_RESPONSE".equals(st) || "PENDING".equals(st))
                && n.getExpiresAt() != null && !n.getExpiresAt().isAfter(now)) {
            return "Expired";
        }
        return switch (st) {
            case "OPEN" -> "Open";
            case "REJECTED" -> "Rejected";
            case "CANCELLED" -> "Cancelled";
            case "IN_ESCROW" -> "In Escrow";
            case "COMPLETED" -> "Completed";
            default -> "Pending";
        };
    }

    private OffsetDateTime maxTimestamp(OffsetDateTime a, OffsetDateTime b, OffsetDateTime c, OffsetDateTime d, OffsetDateTime fallback) {
        OffsetDateTime best = null;
        for (OffsetDateTime candidate : new OffsetDateTime[]{a, b, c, d}) {
            if (candidate != null && (best == null || candidate.isAfter(best))) {
                best = candidate;
            }
        }
        return best != null ? best : fallback;
    }

    private record TimedMobileTxn(OffsetDateTime timestamp, MobileTransactionItemDto item) {}
}
