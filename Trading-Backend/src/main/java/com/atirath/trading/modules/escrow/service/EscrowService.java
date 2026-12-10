package com.atirath.trading.modules.escrow.service;

import com.atirath.trading.common.ApiException;
import com.atirath.trading.common.ResourceNotFoundException;
import com.atirath.trading.modules.auth.model.UserAccount;
import com.atirath.trading.modules.auth.repository.UserAccountRepository;
import com.atirath.trading.modules.escrow.dto.*;
import com.atirath.trading.modules.market.model.Escrow;
import com.atirath.trading.modules.market.model.EscrowAccount;
import com.atirath.trading.modules.market.model.MarketCompany;
import com.atirath.trading.modules.market.model.UserShareHolding;
import com.atirath.trading.modules.market.repository.EscrowAccountRepository;
import com.atirath.trading.modules.market.repository.EscrowRepository;
import com.atirath.trading.modules.market.repository.MarketCompanyRepository;
import com.atirath.trading.modules.market.repository.UserShareHoldingRepository;
import com.atirath.trading.modules.negotiation.model.Negotiation;
import com.atirath.trading.modules.negotiation.model.TradeAgreement;
import com.atirath.trading.modules.negotiation.repository.NegotiationRepository;
import com.atirath.trading.modules.negotiation.repository.TradeAgreementRepository;
import com.atirath.trading.modules.negotiation.service.NegotiationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class EscrowService {

    private static final DecimalFormat CURRENCY_FMT = new DecimalFormat("#,##,##0.0000");
    private static final DecimalFormat SHARES_FMT = new DecimalFormat("#,##,###");

    private static String formatInr(BigDecimal amount) {
        if (amount == null) return "0.0000";
        BigDecimal rounded = amount.setScale(4, java.math.RoundingMode.HALF_UP);
        String s = rounded.toPlainString();
        String[] parts = s.split("\\.");
        String intPart = parts[0];
        String decPart = parts.length > 1 ? parts[1] : "0000";
        if (intPart.length() <= 3) {
            return intPart + "." + decPart;
        }
        String lastThree = intPart.substring(intPart.length() - 3);
        String remaining = intPart.substring(0, intPart.length() - 3);
        StringBuilder sb = new StringBuilder();
        while (remaining.length() > 2) {
            sb.insert(0, "," + remaining.substring(remaining.length() - 2));
            remaining = remaining.substring(0, remaining.length() - 2);
        }
        sb.insert(0, remaining);
        return sb.toString() + "," + lastThree + "." + decPart;
    }

    private final EscrowRepository escrowRepository;
    private final EscrowAccountRepository escrowAccountRepository;
    private final UserAccountRepository userAccountRepository;
    private final UserShareHoldingRepository userShareHoldingRepository;
    private final MarketCompanyRepository marketCompanyRepository;
    private final TradeAgreementRepository tradeAgreementRepository;
    private final NegotiationRepository negotiationRepository;

    private final List<EscrowListItemDto> liveEscrowsList = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, EscrowDetailDto> liveEscrowDetails = new ConcurrentHashMap<>();
    private final Map<String, String> liveEscrowCurrentStages = new ConcurrentHashMap<>();
    private final List<EscrowStatusItemDto> liveEscrowStatusList = Collections.synchronizedList(new ArrayList<>());
    private final List<ShareLockItemDto> liveShareLocksList = Collections.synchronizedList(new ArrayList<>());
    private final List<ShareTransferItemDto> liveShareTransfersList = Collections.synchronizedList(new ArrayList<>());

    public UserAccount resolveCurrentUser(Long explicitUserId) {
        if (explicitUserId != null) {
            return userAccountRepository.findById(explicitUserId).orElse(null);
        }
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
                String name = auth.getName();
                if (name != null && !name.isBlank()) {
                    try {
                        Long uid = Long.parseLong(name);
                        Optional<UserAccount> uOpt = userAccountRepository.findById(uid);
                        if (uOpt.isPresent()) return uOpt.get();
                    } catch (NumberFormatException ignored) {}
                    Optional<UserAccount> uOpt = userAccountRepository.findByEmailIgnoreCase(name);
                    if (uOpt.isPresent()) return uOpt.get();
                    uOpt = userAccountRepository.findByMobileNumber(name);
                    if (uOpt.isPresent()) return uOpt.get();
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Image 7: Escrow Dashboard
     */
    public EscrowDashboardDto getEscrowDashboard(String tab, String search, int page, int size) {
        return getEscrowDashboard(tab, search, page, size, null);
    }

    @org.springframework.transaction.annotation.Transactional
    public EscrowDashboardDto getEscrowDashboard(String tab, String search, int page, int size, Long userId) {
        UserAccount currentUser = resolveCurrentUser(userId);
        List<EscrowListItemDto> allDtos;
        List<Escrow> dbList = Collections.emptyList();

        // Auto-sync any confirmed trade agreements into escrows table if missing
        try {
            if (currentUser != null) {
                List<TradeAgreement> confirmedAgreements = tradeAgreementRepository.findUserConfirmedAgreements(currentUser.getUserId());
                for (TradeAgreement ag : confirmedAgreements) {
                    if (escrowRepository.findByAgreementId(ag.getAgreementId()).isEmpty()) {
                        String cleanNum = ag.getAgreementNo() != null ? ag.getAgreementNo().replace("NEG", "").replace("AGR", "") : String.valueOf(System.currentTimeMillis() % 1000000000L);
                        String ref = "ESC" + cleanNum;
                        BigDecimal totalVal = ag.getAgreedPrice().multiply(BigDecimal.valueOf(ag.getAgreedQuantity()));
                        Escrow e = Escrow.builder()
                                .escrowReference(ref)
                                .agreementId(ag.getAgreementId())
                                .buyerUser(ag.getBuyerUser() != null ? ag.getBuyerUser() : currentUser)
                                .sellerUser(ag.getSellerUser() != null ? ag.getSellerUser() : currentUser)
                                .amount(totalVal)
                                .escrowStatus("CREATED")
                                .createdAt(ag.getBuyerAcceptedAt() != null ? ag.getBuyerAcceptedAt() : OffsetDateTime.now())
                                .build();
                        escrowRepository.save(e);
                        log.info("Auto-synced Escrow {} for confirmed agreement {}", ref, ag.getAgreementNo());
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Could not sync confirmed trade agreements to escrows: {}", ex.getMessage());
        }

        try {
            if (currentUser != null) {
                dbList = escrowRepository.findUserEscrows(currentUser.getUserId());
            } else {
                dbList = Collections.emptyList();
            }
        } catch (Exception e) {
            log.warn("Could not query escrows from DB: {}", e.getMessage());
        }

        if (!dbList.isEmpty()) {
            allDtos = dbList.stream().map(e -> mapDbToListItemDto(e, currentUser)).toList();
        } else {
            allDtos = Collections.emptyList();
        }

        // Ensure continuous 1-based row numbers
        allDtos = new ArrayList<>(allDtos);
        for (int i = 0; i < allDtos.size(); i++) {
            allDtos.get(i).setRowNo(i + 1);
        }

        // Query real EscrowAccount for available/blocked balance
        BigDecimal fundsInEscrow = BigDecimal.ZERO;
        long sharesLocked = 0L;
        if (currentUser != null) {
            try {
                fundsInEscrow = escrowAccountRepository.findByUserAccount_UserId(currentUser.getUserId())
                        .map(acc -> acc.getBlockedBalance() != null ? acc.getBlockedBalance() : BigDecimal.ZERO)
                        .orElse(BigDecimal.ZERO);
            } catch (Exception ignored) {}

            try {
                sharesLocked = userShareHoldingRepository.findByUserAccount_UserId(currentUser.getUserId()).stream()
                        .mapToLong(h -> h.getLockedShares() != null ? h.getLockedShares() : 0L)
                        .sum();
            } catch (Exception ignored) {}
        }

        List<EscrowListItemDto> filtered = allDtos;

        // Tab filter
        if (tab != null && !tab.equalsIgnoreCase("ALL") && !tab.isBlank()) {
            String targetStatus = mapTabToStatus(tab);
            filtered = filtered.stream()
                    .filter(item -> item.getCurrentStatus().equalsIgnoreCase(targetStatus) ||
                            (targetStatus.equalsIgnoreCase("Cancelled") && item.getCurrentStatus().equalsIgnoreCase("Cancelled / Failed")))
                    .toList();
        }

        // Search filter
        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            filtered = filtered.stream()
                    .filter(item -> item.getEscrowId().toLowerCase().contains(q)
                            || item.getTradeId().toLowerCase().contains(q)
                            || item.getCompanyName().toLowerCase().contains(q)
                            || item.getBuyerName().toLowerCase().contains(q)
                            || item.getSellerName().toLowerCase().contains(q))
                    .toList();
        }

        // Pagination
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, size);
        int totalElements = filtered.size();
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        int startIndex = (safePage - 1) * safeSize;
        List<EscrowListItemDto> pagedContent;
        if (startIndex >= totalElements) {
            pagedContent = Collections.emptyList();
        } else {
            int endIndex = Math.min(startIndex + safeSize, totalElements);
            pagedContent = filtered.subList(startIndex, endIndex);
        }

        // Dynamic counts computed dynamically from user records
        int totalTx = allDtos.size();
        int pendingCount = (int) allDtos.stream().filter(i -> "Pending Funding".equalsIgnoreCase(i.getCurrentStatus())).count();
        int fundsInEscrowCount = (int) allDtos.stream().filter(i -> "Funds in Escrow".equalsIgnoreCase(i.getCurrentStatus())).count();
        int sharesLockedCount = (int) allDtos.stream().filter(i -> "Shares Locked".equalsIgnoreCase(i.getCurrentStatus())).count();
        int transferCount = (int) allDtos.stream().filter(i -> "Transfer in Progress".equalsIgnoreCase(i.getCurrentStatus())).count();
        int completedCount = (int) allDtos.stream().filter(i -> "Completed".equalsIgnoreCase(i.getCurrentStatus())).count();
        int cancelledCount = (int) allDtos.stream().filter(i -> "Cancelled".equalsIgnoreCase(i.getCurrentStatus()) || "Cancelled / Failed".equalsIgnoreCase(i.getCurrentStatus())).count();
        int denom = Math.max(1, totalTx);

        if (fundsInEscrow.compareTo(BigDecimal.ZERO) == 0 && totalTx > 0) {
            fundsInEscrow = allDtos.stream()
                    .filter(i -> !"Completed".equalsIgnoreCase(i.getCurrentStatus()) && !"Cancelled".equalsIgnoreCase(i.getCurrentStatus()))
                    .map(EscrowListItemDto::getTradeValue)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        int completedSettlements = completedCount;
        int failedCancelled = cancelledCount;

        // KPI Summary Metrics (0 when empty, computed when present)
        EscrowSummaryMetricsDto summary = EscrowSummaryMetricsDto.builder()
                .totalTransactions(totalTx)
                .totalTransactionsChange(totalTx > 0 ? "↑ 20% vs last month" : "0% vs last month")
                .pendingFunding(pendingCount)
                .pendingFundingChange(pendingCount > 0 ? "↑ 50% vs last month" : "0% vs last month")
                .fundsInEscrow(fundsInEscrow)
                .fundsInEscrowFormatted("₹ " + CURRENCY_FMT.format(fundsInEscrow))
                .fundsInEscrowChange(fundsInEscrow.compareTo(BigDecimal.ZERO) > 0 ? "↑ 12% vs last month" : "0% vs last month")
                .sharesLocked(sharesLocked > 0 ? sharesLocked : (long) sharesLockedCount * 1000L)
                .sharesLockedFormatted(SHARES_FMT.format(sharesLocked > 0 ? sharesLocked : (long) sharesLockedCount * 1000L))
                .sharesLockedChange(sharesLocked > 0 ? "↑ 18% vs last month" : "0% vs last month")
                .completedSettlements(completedSettlements)
                .completedSettlementsChange(completedSettlements > 0 ? "↑ 33% vs last month" : "0% vs last month")
                .failedCancelled(failedCancelled)
                .failedCancelledChange(failedCancelled > 0 ? "↓ 50% vs last month" : "0% vs last month")
                .build();

        // Escrow Transaction Status (Donut Chart)
        EscrowStatusBreakdownDto statusBreakdown = EscrowStatusBreakdownDto.builder()
                .total(totalTx)
                .items(totalTx == 0 ? Collections.emptyList() : List.of(
                        EscrowStatusBreakdownDto.StatusItemDto.builder()
                                .status("Pending Funding")
                                .count(pendingCount)
                                .percentage(Math.round((pendingCount * 1000000.0) / denom) / 10000.0)
                                .color("#3B82F6")
                                .build(),
                        EscrowStatusBreakdownDto.StatusItemDto.builder()
                                .status("Funds in Escrow")
                                .count(fundsInEscrowCount)
                                .percentage(Math.round((fundsInEscrowCount * 1000000.0) / denom) / 10000.0)
                                .color("#1D4ED8")
                                .build(),
                        EscrowStatusBreakdownDto.StatusItemDto.builder()
                                .status("Shares Locked")
                                .count(sharesLockedCount)
                                .percentage(Math.round((sharesLockedCount * 1000000.0) / denom) / 10000.0)
                                .color("#8B5CF6")
                                .build(),
                        EscrowStatusBreakdownDto.StatusItemDto.builder()
                                .status("Transfer In Progress")
                                .count(transferCount)
                                .percentage(Math.round((transferCount * 1000000.0) / denom) / 10000.0)
                                .color("#F59E0B")
                                .build(),
                        EscrowStatusBreakdownDto.StatusItemDto.builder()
                                .status("Completed")
                                .count(completedCount)
                                .percentage(Math.round((completedCount * 1000000.0) / denom) / 10000.0)
                                .color("#10B981")
                                .build(),
                        EscrowStatusBreakdownDto.StatusItemDto.builder()
                                .status("Cancelled / Failed")
                                .count(cancelledCount)
                                .percentage(Math.round((cancelledCount * 1000000.0) / denom) / 10000.0)
                                .color("#EF4444")
                                .build()
                ))
                .build();

        // Settlement Trend (Stacked Bar Chart)
        SettlementTrendDto settlementTrend = SettlementTrendDto.builder()
                .months(List.of("Apr", "May", "Jun", "Jul", "Aug", "Sep"))
                .completed(List.of(0, 0, 0, 0, 0, completedCount))
                .pending(List.of(0, 0, 0, 0, 0, pendingCount + fundsInEscrowCount))
                .build();

        // Escrow Value Trend (Line Chart)
        EscrowValueTrendDto escrowValueTrend = EscrowValueTrendDto.builder()
                .timeframe("This Month")
                .currentValue(fundsInEscrow)
                .currentValueFormatted("₹ " + CURRENCY_FMT.format(fundsInEscrow))
                .growth(fundsInEscrow.compareTo(BigDecimal.ZERO) > 0 ? "↑ 12% vs last month" : "0% vs last month")
                .dataPoints(totalTx == 0 ? Collections.emptyList() : List.of(
                        EscrowValueTrendDto.DataPointDto.builder().date("1 Sep").value(fundsInEscrow.multiply(new BigDecimal("0.70"))).formattedValue("₹ " + CURRENCY_FMT.format(fundsInEscrow.multiply(new BigDecimal("0.70")))).build(),
                        EscrowValueTrendDto.DataPointDto.builder().date("7 Sep").value(fundsInEscrow.multiply(new BigDecimal("0.78"))).formattedValue("₹ " + CURRENCY_FMT.format(fundsInEscrow.multiply(new BigDecimal("0.78")))).build(),
                        EscrowValueTrendDto.DataPointDto.builder().date("14 Sep").value(fundsInEscrow.multiply(new BigDecimal("0.85"))).formattedValue("₹ " + CURRENCY_FMT.format(fundsInEscrow.multiply(new BigDecimal("0.85")))).build(),
                        EscrowValueTrendDto.DataPointDto.builder().date("21 Sep").value(fundsInEscrow.multiply(new BigDecimal("0.95"))).formattedValue("₹ " + CURRENCY_FMT.format(fundsInEscrow.multiply(new BigDecimal("0.95")))).build(),
                        EscrowValueTrendDto.DataPointDto.builder().date("30 Sep").value(fundsInEscrow).formattedValue("₹ " + CURRENCY_FMT.format(fundsInEscrow)).build()
                ))
                .build();

        // Tab counts matching UI
        Map<String, Integer> tabCounts = new LinkedHashMap<>();
        tabCounts.put("All", totalTx);
        tabCounts.put("Pending Funding", pendingCount);
        tabCounts.put("Funds in Escrow", fundsInEscrowCount);
        tabCounts.put("Shares Locked", sharesLockedCount);
        tabCounts.put("Transfer in Progress", transferCount);
        tabCounts.put("Completed", completedCount);
        tabCounts.put("Cancelled", cancelledCount);

        return EscrowDashboardDto.builder()
                .summary(summary)
                .statusBreakdown(statusBreakdown)
                .settlementTrend(settlementTrend)
                .escrowValueTrend(escrowValueTrend)
                .tabCounts(tabCounts)
                .transactions(EscrowDashboardDto.PaginatedEscrowsDto.builder()
                        .totalElements(totalElements)
                        .totalPages(totalPages)
                        .currentPage(safePage)
                        .pageSize(safeSize)
                        .content(pagedContent)
                        .build())
                .build();
    }

    private EscrowListItemDto mapDbToListItemDto(Escrow e, UserAccount currentUser) {
        String bName = e.getBuyerUser() != null
                ? (currentUser != null && e.getBuyerUser().getUserId().equals(currentUser.getUserId()) ? getUserDisplayName(e.getBuyerUser()) + " (You)" : getUserDisplayName(e.getBuyerUser()))
                : "You";
        String sName = e.getSellerUser() != null
                ? (currentUser != null && e.getSellerUser().getUserId().equals(currentUser.getUserId()) ? getUserDisplayName(e.getSellerUser()) + " (You)" : getUserDisplayName(e.getSellerUser()))
                : "Counterparty";

        String compName = "Atirath Holdings";
        Long qty = 1000L;
        BigDecimal price = BigDecimal.ZERO;
        String tradeId = "TRD" + e.getEscrowId();

        if (e.getTrade() != null) {
            if (e.getTrade().getCompany() != null) {
                compName = e.getTrade().getCompany().getCompanyName();
            }
            if (e.getTrade().getQuantity() != null) {
                qty = e.getTrade().getQuantity();
            }
            if (e.getTrade().getTradeNo() != null) {
                tradeId = e.getTrade().getTradeNo();
            }
        } else if (e.getAgreementId() != null) {
            try {
                Optional<TradeAgreement> agOpt = tradeAgreementRepository.findWithDetailsById(e.getAgreementId());
                if (agOpt.isPresent()) {
                    TradeAgreement ag = agOpt.get();
                    if (ag.getCompany() != null) {
                        compName = ag.getCompany().getCompanyName();
                    }
                    if (ag.getAgreedQuantity() != null) {
                        qty = ag.getAgreedQuantity();
                    }
                    if (ag.getAgreedPrice() != null) {
                        price = ag.getAgreedPrice();
                    }
                    if (ag.getAgreementNo() != null) {
                        tradeId = NegotiationService.resolveUniqueTradeId(ag);
                    }
                }
            } catch (Exception ex) {
                log.warn("Could not load trade agreement {}: {}", e.getAgreementId(), ex.getMessage());
            }
        }

        BigDecimal amt = e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO;
        if (price.compareTo(BigDecimal.ZERO) == 0 && qty > 0) {
            price = amt.divide(BigDecimal.valueOf(qty), 4, java.math.RoundingMode.HALF_UP);
        }

        String createdStr = e.getCreatedAt() != null ? e.getCreatedAt().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy")) : "18 Sep 2025";
        String expStr = e.getCreatedAt() != null ? e.getCreatedAt().plusDays(4).format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy")) : "22 Sep 2025";

        return EscrowListItemDto.builder()
                .rowNo(1)
                .escrowId(e.getEscrowReference())
                .tradeId(tradeId)
                .companyName(compName)
                .buyerName(bName)
                .sellerName(sName)
                .quantity(qty)
                .pricePerShare(price)
                .tradeValue(amt)
                .currentStatus(normalizeStatus(e.getEscrowStatus()))
                .createdOn(createdStr)
                .expectedSettlement(expStr)
                .build();
    }

    private String normalizeStatus(String raw) {
        if (raw == null) return "Pending Funding";
        return switch (raw.toUpperCase().replace('_', ' ').trim()) {
            case "PENDING FUNDING", "CREATED" -> "Pending Funding";
            case "FUNDS IN ESCROW", "FUNDS BLOCKED" -> "Funds in Escrow";
            case "SHARES LOCKED" -> "Shares Locked";
            case "TRANSFER IN PROGRESS" -> "Transfer in Progress";
            case "COMPLETED", "RELEASED" -> "Completed";
            case "REJECTED" -> "Rejected";
            case "CANCELLED", "REFUNDED", "FAILED" -> "Cancelled";
            default -> raw;
        };
    }

    /**
     * Image 8: Escrow Details
     */
    @Transactional(readOnly = true)
    public EscrowDetailDto getEscrowDetail(String escrowId) {
        return getEscrowDetail(escrowId, null);
    }

    @Transactional(readOnly = true)
    public EscrowDetailDto getEscrowDetail(String escrowId, Long userId) {
        UserAccount currentUser = resolveCurrentUser(userId);

        // First check database for this escrow
        try {
            Optional<Escrow> dbOpt = escrowRepository.findByEscrowReference(escrowId);
            if (dbOpt.isPresent()) {
                return buildEscrowDetailFromEntity(dbOpt.get(), currentUser);
            }
        } catch (Exception e) {
            log.warn("Could not query escrow from DB by ref {}: {}", escrowId, e.getMessage());
        }

        EscrowDetailDto detail = liveEscrowDetails.get(escrowId);
        if (detail == null) {
            // Find in list to construct dynamic detail
            Optional<EscrowListItemDto> opt = liveEscrowsList.stream()
                    .filter(e -> e.getEscrowId().equalsIgnoreCase(escrowId))
                    .findFirst();

            if (opt.isPresent()) {
                EscrowListItemDto item = opt.get();
                detail = buildGenericEscrowDetail(item);
                liveEscrowDetails.put(escrowId, detail);
            } else {
                throw new ResourceNotFoundException("Escrow transaction not found with ID: " + escrowId);
            }
        }
        return detail;
    }

    private EscrowDetailDto buildEscrowDetailFromEntity(Escrow e, UserAccount currentUser) {
        EscrowListItemDto item = mapDbToListItemDto(e, currentUser);
        return buildGenericEscrowDetail(item);
    }

    /**
     * Image 8 Action: Transfer Funds to Escrow
     */
    @Transactional
    public EscrowDetailDto transferFunds(String escrowId, TransferFundsRequestDto request) {
        return transferFunds(escrowId, request, null);
    }

    @Transactional
    public EscrowDetailDto transferFunds(String escrowId, TransferFundsRequestDto request, Long userId) {
        // Update DB if entity exists
        try {
            escrowRepository.findByEscrowReference(escrowId).ifPresent(e -> {
                e.setEscrowStatus("FUNDS_BLOCKED");
                escrowRepository.save(e);
            });
        } catch (Exception e) {
            log.warn("Could not update escrow status in DB: {}", e.getMessage());
        }

        EscrowDetailDto detail = getEscrowDetail(escrowId, userId);

        // Update progress stepper
        detail.setStatus("Funds in Escrow");
        detail.setStatusDescription("Funds received in escrow. Verification in progress.");

        if (detail.getEscrowProgress() != null && detail.getEscrowProgress().size() >= 2) {
            List<EscrowDetailDto.ProgressStepDto> progress = new ArrayList<>(detail.getEscrowProgress());
            progress.set(0, EscrowDetailDto.ProgressStepDto.builder()
                    .stepNumber(1).title("Fund Escrow").subtext("Fund escrow account")
                    .status("Completed").completed(true).active(false).build());
            progress.set(1, EscrowDetailDto.ProgressStepDto.builder()
                    .stepNumber(2).title("Funds Verification").subtext("Verify funds")
                    .status("In Progress").completed(false).active(true).build());
            for (int i = 2; i < progress.size(); i++) {
                EscrowDetailDto.ProgressStepDto p = progress.get(i);
                progress.set(i, EscrowDetailDto.ProgressStepDto.builder()
                        .stepNumber(p.getStepNumber()).title(p.getTitle()).subtext(p.getSubtext())
                        .status(p.getStatus()).completed(p.isCompleted()).active(false).build());
            }
            detail.setEscrowProgress(progress);
        }

        // Add activity event
        List<EscrowDetailDto.ActivityEventDto> activity = detail.getRecentActivity() != null
                ? new ArrayList<>(detail.getRecentActivity())
                : new ArrayList<>();
        activity.add(0, EscrowDetailDto.ActivityEventDto.builder()
                .title("Funds Deposited")
                .timestamp("Just now")
                .description("Buyer deposited ₹ " + CURRENCY_FMT.format(request.getAmount()) + " via " + request.getPaymentMode() + (request.getTransactionReference() != null ? " (Ref: " + request.getTransactionReference() + ")" : ""))
                .dotColor("green")
                .build());
        detail.setRecentActivity(activity);

        // Update table item status
        liveEscrowsList.stream()
                .filter(e -> e.getEscrowId().equalsIgnoreCase(escrowId))
                .findFirst()
                .ifPresent(item -> item.setCurrentStatus("Funds in Escrow"));

        return detail;
    }

    /**
     * Image 7 Action: Create Escrow
     */
    public EscrowListItemDto createEscrow(CreateEscrowRequestDto request) {
        return createEscrow(request, null);
    }

    private String getUserDisplayName(UserAccount user) {
        if (user == null) return "User";
        if (user.getIndividualProfile() != null && user.getIndividualProfile().getFullName() != null) {
            return user.getIndividualProfile().getFullName();
        }
        if (user.getCorporateProfile() != null && user.getCorporateProfile().getCompanyName() != null) {
            return user.getCorporateProfile().getCompanyName();
        }
        if (user.getEmail() != null) {
            return user.getEmail();
        }
        return "Member " + user.getUserId();
    }

    private String getUserMemberId(UserAccount user) {
        if (user == null) return "ATG10000";
        if (user.getReferralCode() != null && !user.getReferralCode().isBlank() && user.getReferralCode().startsWith("ATG")) {
            return user.getReferralCode();
        }
        return "ATG" + user.getUserId();
    }

    @Transactional
    public EscrowListItemDto createEscrow(CreateEscrowRequestDto request, Long userId) {
        UserAccount currentUser = resolveCurrentUser(userId);
        if (currentUser == null) {
            throw new ApiException("Authentication required to create escrow");
        }

        String newEscrowId = "ESC" + System.currentTimeMillis() % 1000000000L;
        BigDecimal tradeVal = request.getPricePerShare().multiply(BigDecimal.valueOf(request.getQuantity()));

        // Resolve seller account
        UserAccount seller = null;
        if (request.getSellerMemberId() != null && !request.getSellerMemberId().isBlank()) {
            String mid = request.getSellerMemberId().toUpperCase().trim();
            if (mid.startsWith("ATG")) {
                try {
                    Long uid = Long.parseLong(mid.substring(3));
                    seller = userAccountRepository.findById(uid).orElse(null);
                } catch (Exception ignored) {}
            } else {
                seller = userAccountRepository.findByEmailIgnoreCase(request.getSellerMemberId().trim()).orElse(null);
            }
        }
        if (seller == null) {
            throw new ResourceNotFoundException("Seller account not found for member ID: " + request.getSellerMemberId());
        }

        // Persist to Database!
        try {
            Escrow dbEntity = Escrow.builder()
                    .escrowReference(newEscrowId)
                    .buyerUser(currentUser)
                    .sellerUser(seller)
                    .amount(tradeVal)
                    .escrowStatus("CREATED")
                    .createdAt(OffsetDateTime.now())
                    .build();
            escrowRepository.save(dbEntity);
            log.info("Saved new Escrow entity to DB: ref={}, buyer={}, amount={}", newEscrowId, currentUser != null ? currentUser.getUserId() : null, tradeVal);
        } catch (Exception e) {
            log.warn("Could not save Escrow to DB, keeping in-memory: {}", e.getMessage());
        }

        String buyerLabel = getUserDisplayName(currentUser) + " (You)";
        String sellerLabel = seller != null ? getUserDisplayName(seller) : request.getSellerMemberId();

        EscrowListItemDto item = EscrowListItemDto.builder()
                .rowNo(1)
                .escrowId(newEscrowId)
                .tradeId(request.getTradeId())
                .companyName(request.getCompanyName())
                .buyerName(buyerLabel)
                .sellerName(sellerLabel)
                .quantity(request.getQuantity())
                .pricePerShare(request.getPricePerShare())
                .tradeValue(tradeVal)
                .currentStatus("Pending Funding")
                .createdOn("Today")
                .expectedSettlement(request.getExpectedSettlement() != null ? request.getExpectedSettlement() : "In 3 Days")
                .build();

        liveEscrowsList.add(0, item);
        for (int i = 0; i < liveEscrowsList.size(); i++) {
            liveEscrowsList.get(i).setRowNo(i + 1);
        }

        return item;
    }

    /**
     * Image 8 Action: Download Escrow Document (Trade Agreement / Terms / Shareholding Proof)
     */
    public byte[] downloadDocument(String escrowId, String docType) {
        EscrowDetailDto detail = getEscrowDetail(escrowId);
        List<String> lines = new ArrayList<>();
        lines.add("ATIRATH GROUP - ESCROW & SETTLEMENT OFFICIAL DOCUMENT");
        lines.add("================================================================");
        lines.add("Document Type:    " + docType.toUpperCase().replace("-", " "));
        lines.add("Escrow Reference: " + detail.getEscrowId());
        lines.add("Trade Reference:  " + detail.getTradeId());
        lines.add("Agreement Ref:    " + detail.getAgreementId());
        lines.add("Created On:       " + detail.getCreatedOn());
        lines.add("Current Status:   " + detail.getStatus());
        lines.add("");
        lines.add("PARTIES INVOLVED");
        lines.add("----------------------------------------------------------------");
        lines.add("Buyer:  " + detail.getBuyer().getMemberName() + " (ID: " + detail.getBuyer().getMemberId() + ")");
        lines.add("Seller: " + detail.getSeller().getMemberName() + " (ID: " + detail.getSeller().getMemberId() + ")");
        lines.add("");
        lines.add("TRADE SPECIFICATIONS");
        lines.add("----------------------------------------------------------------");
        lines.add("Company:             " + detail.getTradeAndEscrowInfo().getCompany());
        lines.add("Security Type:       " + detail.getTradeAndEscrowInfo().getSecurityType());
        lines.add("Quantity:            " + SHARES_FMT.format(detail.getTradeAndEscrowInfo().getQuantity()) + " shares");
        lines.add("Agreed Price/Share:  INR " + CURRENCY_FMT.format(detail.getTradeAndEscrowInfo().getAgreedPricePerShare()));
        lines.add("Total Trade Value:   INR " + CURRENCY_FMT.format(detail.getTradeAndEscrowInfo().getTotalTradeValue()));
        lines.add("Payment Mode:        " + detail.getTradeAndEscrowInfo().getPaymentMode());
        lines.add("Expected Settlement: " + detail.getTradeAndEscrowInfo().getExpectedSettlement());
        lines.add("");
        lines.add("ESCROW ACCOUNT DETAILS");
        lines.add("----------------------------------------------------------------");
        lines.add("Bank:           " + detail.getEscrowAccountDetails().getBankName());
        lines.add("Account Name:   " + detail.getEscrowAccountDetails().getAccountName());
        lines.add("Account Number: " + detail.getEscrowAccountDetails().getAccountNumber());
        lines.add("IFSC Code:      " + detail.getEscrowAccountDetails().getIfscCode());
        lines.add("Branch:         " + detail.getEscrowAccountDetails().getBranch());
        lines.add("");
        lines.add("Digital Certificate Hash: ATG-ESC-VERIFIED-" + UUID.randomUUID().toString().toUpperCase());
        return buildSimplePdf(lines);
    }

    private String mapTabToStatus(String tab) {
        return switch (tab.toUpperCase().replace(" ", "_").replace("-", "_")) {
            case "PENDING_FUNDING" -> "Pending Funding";
            case "FUNDS_IN_ESCROW" -> "Funds in Escrow";
            case "SHARES_LOCKED" -> "Shares Locked";
            case "TRANSFER_IN_PROGRESS" -> "Transfer in Progress";
            case "COMPLETED" -> "Completed";
            case "CANCELLED", "CANCELLED_FAILED", "FAILED" -> "Cancelled";
            default -> tab;
        };
    }

    private EscrowDetailDto buildGenericEscrowDetail(EscrowListItemDto item) {
        return EscrowDetailDto.builder()
                .escrowId(item.getEscrowId())
                .status(item.getCurrentStatus())
                .statusDescription("Status: " + item.getCurrentStatus())
                .createdOn(item.getCreatedOn() + ", 10:00 AM")
                .tradeId(item.getTradeId())
                .negotiationId("NEG" + item.getEscrowId().substring(3))
                .agreementId("AGR" + item.getEscrowId().substring(3))
                .company(EscrowDetailDto.CompanyInfoDto.builder()
                        .companyName(item.getCompanyName())
                        .symbol("ATG-H")
                        .logoUrl("/assets/companies/atg.png")
                        .build())
                .buyer(EscrowDetailDto.PartyDto.builder()
                        .memberName(item.getBuyerName())
                        .initials("SV")
                        .isCurrentUser(item.getBuyerName().contains("You"))
                        .verified(true)
                        .memberId("ATG10027")
                        .email("member@atirath.com")
                        .phone("+91 98765 43210")
                        .build())
                .seller(EscrowDetailDto.PartyDto.builder()
                        .memberName(item.getSellerName())
                        .initials("RM")
                        .isCurrentUser(item.getSellerName().contains("You"))
                        .verified(true)
                        .memberId("ATG10056")
                        .email("counterparty@atirath.com")
                        .phone("+91 91234 56789")
                        .build())
                .tradeAndEscrowInfo(EscrowDetailDto.TradeAndEscrowInfoDto.builder()
                        .company(item.getCompanyName())
                        .securityType("Equity Shares")
                        .quantity(item.getQuantity())
                        .agreedPricePerShare(item.getPricePerShare())
                        .totalTradeValue(item.getTradeValue())
                        .escrowAmount("₹ " + CURRENCY_FMT.format(item.getTradeValue()) + " (100%)")
                        .paymentMode("Bank Transfer / UPI (Escrow Account)")
                        .expectedSettlement(item.getExpectedSettlement())
                        .escrowCreatedOn(item.getCreatedOn() + ", 10:00 AM")
                        .validTill("In 7 Days")
                        .remarks("-")
                        .build())
                .escrowAccountDetails(EscrowDetailDto.EscrowAccountDetailsDto.builder()
                        .bankName("HDFC Bank")
                        .accountName("Atirath Escrow Services Pvt Ltd")
                        .accountNumber("5020 9876 5432")
                        .ifscCode("HDFC0001234")
                        .accountType("Current Account")
                        .branch("Gachibowli, Hyderabad")
                        .referenceNo(item.getEscrowId())
                        .amountToTransfer(item.getTradeValue())
                        .instructions("Please transfer the exact amount using reference number " + item.getEscrowId())
                        .build())
                .escrowProgress(new ArrayList<>(List.of(
                        EscrowDetailDto.ProgressStepDto.builder().stepNumber(1).title("Fund Escrow").subtext("Fund escrow account").status(item.getCurrentStatus().equals("Pending Funding") ? "Pending" : "Completed").completed(!item.getCurrentStatus().equals("Pending Funding")).active(item.getCurrentStatus().equals("Pending Funding")).build(),
                        EscrowDetailDto.ProgressStepDto.builder().stepNumber(2).title("Funds Verification").subtext("Verify funds").status("Pending").completed(false).active(false).build(),
                        EscrowDetailDto.ProgressStepDto.builder().stepNumber(3).title("Share Lock").subtext("Lock shares").status("Pending").completed(false).active(false).build(),
                        EscrowDetailDto.ProgressStepDto.builder().stepNumber(4).title("Share Transfer").subtext("Transfer shares").status("Pending").completed(false).active(false).build(),
                        EscrowDetailDto.ProgressStepDto.builder().stepNumber(5).title("Settlement").subtext("Release funds").status("Pending").completed(false).active(false).build()
                )))
                .documents(new ArrayList<>(List.of(
                        EscrowDetailDto.EscrowDocumentDto.builder().title("Trade Agreement").fileSize("256 KB").date(item.getCreatedOn()).format("PDF").downloadUrl("/api/v1/escrow/" + item.getEscrowId() + "/documents/trade-agreement").build()
                )))
                .recentActivity(new ArrayList<>(List.of(
                        EscrowDetailDto.ActivityEventDto.builder().title("Escrow Created").timestamp(item.getCreatedOn()).description("Created").dotColor("green").build()
                )))
                .actions(EscrowDetailDto.EscrowActionsDto.builder()
                        .canTransferFunds(item.getCurrentStatus().equalsIgnoreCase("Pending Funding"))
                        .canViewAgreement(true)
                        .canContactSupport(true)
                        .build())
                .build();
    }

    /**
     * Escrow Pipeline / Wizard for Images 9 to 13
     * Stages: FUND_ESCROW, PAYMENT_VERIFICATION, SHARE_LOCK, SHARE_TRANSFER, COMPLETED
     */
    public EscrowPipelineDto getEscrowPipeline(String escrowId, String stageOverride) {
        EscrowDetailDto detail = getEscrowDetail(escrowId);
        String stage = (stageOverride != null && !stageOverride.isBlank())
                ? stageOverride.toUpperCase()
                : liveEscrowCurrentStages.getOrDefault(escrowId, "FUND_ESCROW");

        // Top 5-step stepper with dynamic status based on current stage
        List<EscrowPipelineDto.TopStepDto> stepper = buildStepperForStage(stage);

        // Stage summary badge
        String statusBadge = switch (stage) {
            case "PAYMENT_VERIFICATION" -> "Verifying Payment";
            case "SHARE_LOCK" -> "Funds Secured";
            case "SHARE_TRANSFER" -> "Transfer in Progress";
            case "SETTLEMENT_IN_PROGRESS", "SETTLEMENT" -> "Settlement in Progress";
            case "COMPLETED" -> "Completed";
            default -> "Pending Funding";
        };

        String statusBadgeColor = switch (stage) {
            case "PAYMENT_VERIFICATION" -> "#F59E0B";
            case "SHARE_LOCK", "SHARE_TRANSFER", "SETTLEMENT_IN_PROGRESS", "SETTLEMENT", "COMPLETED" -> "#10B981";
            default -> "#F59E0B";
        };

        EscrowPipelineDto.EscrowPipelineSummaryDto summary = EscrowPipelineDto.EscrowPipelineSummaryDto.builder()
                .escrowId(detail.getEscrowId())
                .statusBadge(statusBadge)
                .statusBadgeColor(statusBadgeColor)
                .tradeId(detail.getTradeId())
                .negotiationId(detail.getNegotiationId())
                .companyName(detail.getCompany().getCompanyName())
                .companySymbol(detail.getCompany().getSymbol())
                .buyerName(detail.getBuyer().getMemberName() + " (" + detail.getBuyer().getMemberId() + ")")
                .buyerMemberId(detail.getBuyer().getMemberId())
                .sellerName(detail.getSeller().getMemberName() + " (" + detail.getSeller().getMemberId() + ")")
                .sellerMemberId(detail.getSeller().getMemberId())
                .quantity(detail.getTradeAndEscrowInfo().getQuantity())
                .pricePerShare(detail.getTradeAndEscrowInfo().getAgreedPricePerShare())
                .totalEscrowAmount(detail.getTradeAndEscrowInfo().getTotalTradeValue())
                .totalEscrowAmountFormatted("₹ " + CURRENCY_FMT.format(detail.getTradeAndEscrowInfo().getTotalTradeValue()))
                .build();

        // 1. Stage 1: Fund Escrow (Image 9)
        EscrowPipelineDto.FundEscrowStageDto fundEscrow = EscrowPipelineDto.FundEscrowStageDto.builder()
                .selectedMethod("UPI")
                .amount(detail.getTradeAndEscrowInfo().getTotalTradeValue())
                .paymentMethods(List.of(
                        EscrowPipelineDto.PaymentMethodOptionDto.builder()
                                .id("UPI")
                                .title("UPI")
                                .description("Pay using any UPI app (Google Pay, PhonePe, Paytm, etc.)")
                                .extraNote("You will be redirected to a secure UPI payment page.")
                                .recommended(true)
                                .build(),
                        EscrowPipelineDto.PaymentMethodOptionDto.builder()
                                .id("NET_BANKING")
                                .title("Net Banking")
                                .description("Pay using your bank account")
                                .extraNote("Supports all major banks (HDFC, ICICI, SBI, Axis, etc.).")
                                .recommended(false)
                                .build(),
                        EscrowPipelineDto.PaymentMethodOptionDto.builder()
                                .id("DEBIT_CARD")
                                .title("Debit Card")
                                .description("Pay using your debit card")
                                .extraNote("Supported cards: Visa, Mastercard, RuPay (Debit Cards only).")
                                .recommended(false)
                                .build()
                ))
                .whyEscrowPoints(List.of(
                        "Your payment will be held securely in escrow until the shares are transferred to your account. This ensures a safe and transparent transaction for both buyer and seller."
                ))
                .importantInformation(List.of(
                        "Use only your own bank account / payment method.",
                        "Payments are processed through our approved payment gateway.",
                        "You will receive a confirmation once the payment is successful.",
                        "In case of payment failure, no amount will be deducted from your account.",
                        "For any issues, contact our support team."
                ))
                .build();

        // 2. Stage 2: Payment Verification (Image 10)
        EscrowPipelineDto.PaymentVerificationStageDto paymentVerification = EscrowPipelineDto.PaymentVerificationStageDto.builder()
                .paymentId("PAY250918001")
                .paymentMethod("UPI (Google Pay)")
                .amount(detail.getTradeAndEscrowInfo().getTotalTradeValue())
                .initiatedOn("18 Sep 2025, 10:42 AM")
                .gatewayReference("GPay/UPI/1837629192")
                .status("Verification in Progress")
                .microProgress(List.of(
                        EscrowPipelineDto.MicroStepDto.builder().title("Payment Initiated").timestamp("18 Sep 2025, 10:42 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Verifying with Payment Gateway").timestamp("In Progress...").status("IN_PROGRESS").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Updating Escrow").timestamp("Pending").status("PENDING").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Confirmation").timestamp("Pending").status("PENDING").build()
                ))
                .notes(List.of(
                        "We are securely verifying your payment with the payment gateway.",
                        "Do not close or refresh this page while verification is in progress.",
                        "You will be notified automatically once the payment is confirmed.",
                        "If the status does not update within a few minutes, you can check the status or contact support."
                ))
                .build();

        // 3. Stage 3: Share Lock (Image 11)
        EscrowPipelineDto.ShareLockStageDto shareLock = EscrowPipelineDto.ShareLockStageDto.builder()
                .paymentId("PAY250918001")
                .paymentConfirmedAmount(detail.getTradeAndEscrowInfo().getTotalTradeValue())
                .sellerShareholding(EscrowPipelineDto.SellerShareholdingDto.builder()
                        .dematAccount("120856300482 (NSDL)")
                        .availableShares(5250L)
                        .sharesToLock(1000L)
                        .postLockBalance(4250L)
                        .lockType("Pledge / Transfer Lock")
                        .expectedLockTime("1-2 minutes")
                        .build())
                .microProgress(List.of(
                        EscrowPipelineDto.MicroStepDto.builder().title("Escrow Funded").timestamp("18 Sep 2025, 10:45 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Initiating Share Lock").timestamp("In Progress...").status("IN_PROGRESS").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Verifying Holdings").timestamp("Pending").status("PENDING").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Shares Locked").timestamp("Pending").status("PENDING").build()
                ))
                .whatHappensNext(List.of(
                        "We will verify the seller's shareholding with the depository.",
                        "The required quantity of shares will be locked and marked for transfer.",
                        "You will be notified once the shares are successfully locked.",
                        "If there is any issue (insufficient holdings, frozen shares, etc.), we will notify both parties immediately."
                ))
                .build();

        // 4. Stage 4: Share Transfer (Image 12)
        EscrowPipelineDto.ShareTransferStageDto shareTransfer = EscrowPipelineDto.ShareTransferStageDto.builder()
                .lockReference("LOCK250918001")
                .lockedShares(1000L)
                .companyName(detail.getCompany().getCompanyName())
                .fromSeller(EscrowPipelineDto.DematPartyDto.builder()
                        .memberName(detail.getSeller().getMemberName())
                        .memberId(detail.getSeller().getMemberId())
                        .dematNumber("120856300482")
                        .depository("NSDL")
                        .build())
                .toBuyer(EscrowPipelineDto.DematPartyDto.builder()
                        .memberName(detail.getBuyer().getMemberName())
                        .memberId(detail.getBuyer().getMemberId())
                        .dematNumber("120987654321")
                        .depository("NSDL")
                        .build())
                .transferDetails(EscrowPipelineDto.DepositoryTransferDetailsDto.builder()
                        .transferId("TRANS250918001")
                        .initiatedOn("18 Sep 2025, 10:52 AM")
                        .fromDemat("120856300482 (NSDL)")
                        .toDemat("120987654321 (NSDL)")
                        .quantity(1000L)
                        .transferType("Off-Market (Internal Trade)")
                        .status("In Progress")
                        .build())
                .microProgress(List.of(
                        EscrowPipelineDto.MicroStepDto.builder().title("Escrow Funded").timestamp("18 Sep 2025, 10:42 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Shares Locked").timestamp("18 Sep 2025, 10:51 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Share Transfer").timestamp("In Progress...").status("IN_PROGRESS").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Transfer Completed").timestamp("Pending").status("PENDING").build()
                ))
                .whatHappensNext(List.of(
                        "The transfer request is being processed with NSDL/CDSL.",
                        "You will be notified once the shares are successfully transferred to the buyer's account.",
                        "After successful transfer, we will proceed to settlement and release funds to the seller.",
                        "You can track the live status in the Transfer Status section."
                ))
                .build();

        // 5a. Stage 5a: Settlement In Progress (Image 14)
        EscrowPipelineDto.SettlementInProgressStageDto settlementInProgress = EscrowPipelineDto.SettlementInProgressStageDto.builder()
                .estimatedSettlementTime("10-30 minutes")
                .overallProgress(List.of(
                        EscrowPipelineDto.MicroStepDto.builder().title("Payment Completed").timestamp("18 Sep 2025, 10:42 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Payment Verified").timestamp("18 Sep 2025, 10:43 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Shares Locked").timestamp("18 Sep 2025, 10:51 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Share Transfer Completed").timestamp("18 Sep 2025, 11:05 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Settlement").timestamp("In Progress").status("IN_PROGRESS").build()
                ))
                .processingChecklist(List.of(
                        EscrowPipelineDto.MicroStepDto.builder().title("Verifying share transfer completion").timestamp("11:05 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Calculating settlement amount and charges").timestamp("11:06 AM").status("COMPLETED").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Initiating fund transfer to seller").timestamp("In Progress").status("IN_PROGRESS").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Confirming payout with payment partner").timestamp("Pending").status("PENDING").build(),
                        EscrowPipelineDto.MicroStepDto.builder().title("Updating settlement records").timestamp("Pending").status("PENDING").build()
                ))
                .pleaseNote(List.of(
                        "Funds will be transferred to the seller's registered bank account.",
                        "Settlement time may vary based on bank processing times.",
                        "You will be notified once the settlement is completed.",
                        "In case of any delay, our team will inform you immediately."
                ))
                .settlementDetails(EscrowPipelineDto.SettlementDetailsDto.builder()
                        .settlementId("SET-" + detail.getEscrowId())
                        .expectedPayoutAmount(detail.getTradeAndEscrowInfo().getTotalTradeValue())
                        .payoutBankAccount(detail.getSeller() != null && detail.getSeller().getMemberName() != null
                                ? "Verified Bank Account (" + detail.getSeller().getMemberName() + ")"
                                : "Seller Registered Bank Account")
                        .initiatedOn(detail.getCreatedOn() != null ? detail.getCreatedOn() : "Pending")
                        .status("Processing")
                        .estimatedCompletion("Within 10-30 minutes")
                        .build())
                .build();

        // 5b. Stage 5b: Settlement Completed
        EscrowPipelineDto.SettlementCompletedStageDto settlementCompleted = EscrowPipelineDto.SettlementCompletedStageDto.builder()
                .settlementId("SET-" + detail.getEscrowId())
                .settlementDateTime(detail.getCreatedOn() != null ? detail.getCreatedOn() : "Completed")
                .payoutAmount(detail.getTradeAndEscrowInfo().getTotalTradeValue())
                .payoutBankAccount(detail.getSeller() != null && detail.getSeller().getMemberName() != null
                        ? "Verified Bank Account (" + detail.getSeller().getMemberName() + ")"
                        : "Seller Registered Bank Account")
                .status("Completed")
                .referenceNo("PAYOUT-" + detail.getEscrowId())
                .sharesTraded(detail.getTradeAndEscrowInfo().getQuantity())
                .totalTradeValue(detail.getTradeAndEscrowInfo().getTotalTradeValue())
                .completedOn(detail.getCreatedOn() != null ? detail.getCreatedOn() : "Completed")
                .whatsNext(List.of(
                        "You can view the complete transaction details in your Portfolio and Trade History.",
                        "A settlement confirmation has been sent to your registered email.",
                        "You can download trade documents for your records.",
                        "Thank you for using Atirath Internal Market."
                ))
                .build();

        return EscrowPipelineDto.builder()
                .escrowId(escrowId)
                .currentStage(stage)
                .topStepper(stepper)
                .summary(summary)
                .fundEscrow(fundEscrow)
                .paymentVerification(paymentVerification)
                .shareLock(shareLock)
                .shareTransfer(shareTransfer)
                .settlementInProgress(settlementInProgress)
                .settlementCompleted(settlementCompleted)
                .build();
    }

    @Transactional
    public EscrowPipelineDto proceedPayment(String escrowId, ProceedPaymentRequestDto request) {
        escrowRepository.findByEscrowReference(escrowId).ifPresent(e -> {
            if ("REJECTED".equalsIgnoreCase(e.getEscrowStatus()) || "RELEASED".equalsIgnoreCase(e.getEscrowStatus())) {
                throw new ApiException("Escrow " + escrowId + " is already in terminal state: " + e.getEscrowStatus());
            }
        });
        liveEscrowCurrentStages.put(escrowId, "PAYMENT_VERIFICATION");
        updateEscrowStatus(escrowId, "Pending Funding");
        return getEscrowPipeline(escrowId, "PAYMENT_VERIFICATION");
    }

    @Transactional
    public EscrowPipelineDto verifyPayment(String escrowId) {
        liveEscrowCurrentStages.put(escrowId, "SHARE_LOCK");
        updateEscrowStatus(escrowId, "Funds in Escrow");
        escrowRepository.findByEscrowReference(escrowId).ifPresent(e -> {
            if (e.getAgreementId() != null) {
                if ("REJECTED".equalsIgnoreCase(e.getEscrowStatus())) {
                    throw new ApiException("Escrow " + escrowId + " was rejected.");
                }
                e.setEscrowStatus("FUNDS_BLOCKED");
                escrowRepository.save(e);
                if (e.getBuyerUser() != null && e.getAmount() != null) {
                    escrowAccountRepository.findByUserAccount_UserId(e.getBuyerUser().getUserId()).ifPresent(acc -> {
                        if (acc.getAvailableBalance().compareTo(e.getAmount()) >= 0) {
                            acc.setAvailableBalance(acc.getAvailableBalance().subtract(e.getAmount()));
                            acc.setBlockedBalance(acc.getBlockedBalance().add(e.getAmount()));
                            escrowAccountRepository.save(acc);
                        }
                    });
                }
            }
        });
        return getEscrowPipeline(escrowId, "SHARE_LOCK");
    }

    @Transactional
    public EscrowPipelineDto lockShares(String escrowId) {
        liveEscrowCurrentStages.put(escrowId, "SHARE_TRANSFER");
        updateEscrowStatus(escrowId, "Shares Locked");
        escrowRepository.findByEscrowReference(escrowId).ifPresent(e -> {
            if (e.getAgreementId() != null) {
                if ("REJECTED".equalsIgnoreCase(e.getEscrowStatus())) {
                    throw new ApiException("Escrow " + escrowId + " was rejected.");
                }
                e.setEscrowStatus("SHARES_LOCKED");
                escrowRepository.save(e);
                tradeAgreementRepository.findWithDetailsById(e.getAgreementId()).ifPresent(ag -> {
                    if (ag.getSellerUser() != null && ag.getCompany() != null && ag.getAgreedQuantity() != null) {
                        userShareHoldingRepository.findByUserAccount_UserIdAndCompany_CompanyId(
                                ag.getSellerUser().getUserId(), ag.getCompany().getCompanyId()).ifPresent(sh -> {
                            long maxLockable = Math.max(0L, sh.getAvailableShares());
                            long toLock = Math.min(ag.getAgreedQuantity(), maxLockable);
                            if (toLock > 0) {
                                sh.setLockedShares((sh.getLockedShares() != null ? sh.getLockedShares() : 0L) + toLock);
                                userShareHoldingRepository.save(sh);
                            }
                        });
                    }
                });
            }
        });
        return getEscrowPipeline(escrowId, "SHARE_TRANSFER");
    }

    @Transactional
    public EscrowPipelineDto transferShares(String escrowId) {
        completeEscrowInDb(escrowId);
        liveEscrowCurrentStages.put(escrowId, "COMPLETED");
        updateEscrowStatus(escrowId, "Completed");
        return getEscrowPipeline(escrowId, "COMPLETED");
    }

    /**
     * Completes a real DB-backed escrow trade: transfers shares to the buyer, deducts/unlocks seller shares,
     * releases the agreed amount to the seller's escrow account, and marks Agreement + Negotiation COMPLETED.
     */
    @Transactional
    public void completeEscrowInDb(String escrowId) {
        Optional<Escrow> dbOpt = escrowRepository.findByEscrowReference(escrowId);
        if (dbOpt.isEmpty()) {
            return;
        }
        Escrow e = dbOpt.get();
        if (e.getAgreementId() == null) {
            return;
        }
        if ("REJECTED".equalsIgnoreCase(e.getEscrowStatus())) {
            throw new ApiException("Cannot complete rejected escrow: " + escrowId);
        }
        if ("RELEASED".equalsIgnoreCase(e.getEscrowStatus()) || "COMPLETED".equalsIgnoreCase(e.getEscrowStatus())) {
            return;
        }

        OffsetDateTime now = OffsetDateTime.now();
        TradeAgreement ag = tradeAgreementRepository.findWithDetailsById(e.getAgreementId()).orElse(null);

        if (ag != null && ag.getCompany() != null && ag.getAgreedQuantity() != null && ag.getAgreedQuantity() > 0) {
            MarketCompany comp = ag.getCompany();
            long qty = ag.getAgreedQuantity();
            BigDecimal price = ag.getAgreedPrice() != null ? ag.getAgreedPrice() : BigDecimal.ZERO;

            // 1. Credit shares to Buyer
            if (e.getBuyerUser() != null) {
                UserShareHolding buyerHolding = userShareHoldingRepository
                        .findByUserAccount_UserIdAndCompany_CompanyId(e.getBuyerUser().getUserId(), comp.getCompanyId())
                        .orElseGet(() -> UserShareHolding.builder()
                                .userAccount(e.getBuyerUser())
                                .company(comp)
                                .totalShares(0L)
                                .lockedShares(0L)
                                .averageBuyPrice(price)
                                .build());

                long prevQty = buyerHolding.getTotalShares() != null ? buyerHolding.getTotalShares() : 0L;
                BigDecimal prevAvg = buyerHolding.getAverageBuyPrice() != null ? buyerHolding.getAverageBuyPrice() : BigDecimal.ZERO;
                long newQty = prevQty + qty;
                if (newQty > 0) {
                    BigDecimal totalCost = prevAvg.multiply(BigDecimal.valueOf(prevQty))
                            .add(price.multiply(BigDecimal.valueOf(qty)));
                    buyerHolding.setAverageBuyPrice(totalCost.divide(BigDecimal.valueOf(newQty), 4, RoundingMode.HALF_UP));
                }
                buyerHolding.setTotalShares(newQty);
                userShareHoldingRepository.save(buyerHolding);
            }

            // 2. Deduct & unlock shares from Seller
            if (e.getSellerUser() != null) {
                userShareHoldingRepository
                        .findByUserAccount_UserIdAndCompany_CompanyId(e.getSellerUser().getUserId(), comp.getCompanyId())
                        .ifPresent(sellerHolding -> {
                            long prevTotal = sellerHolding.getTotalShares() != null ? sellerHolding.getTotalShares() : 0L;
                            long prevLocked = sellerHolding.getLockedShares() != null ? sellerHolding.getLockedShares() : 0L;
                            sellerHolding.setLockedShares(Math.max(0L, prevLocked - qty));
                            sellerHolding.setTotalShares(Math.max(0L, prevTotal - qty));
                            userShareHoldingRepository.save(sellerHolding);
                        });
            }

            ag.setAgreementStatus("COMPLETED");
            tradeAgreementRepository.save(ag);

            if (ag.getNegotiation() != null) {
                Negotiation n = ag.getNegotiation();
                n.setStatus("COMPLETED");
                n.setUpdatedAt(now);
                negotiationRepository.save(n);
            }
        }

        // 3. Release agreed amount to Seller and settle Buyer blocked balance
        BigDecimal tradeAmt = e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO;
        if (tradeAmt.compareTo(BigDecimal.ZERO) > 0) {
            if (e.getBuyerUser() != null) {
                escrowAccountRepository.findByUserAccount_UserId(e.getBuyerUser().getUserId()).ifPresent(buyerAcc -> {
                    BigDecimal blocked = buyerAcc.getBlockedBalance() != null ? buyerAcc.getBlockedBalance() : BigDecimal.ZERO;
                    BigDecimal avail = buyerAcc.getAvailableBalance() != null ? buyerAcc.getAvailableBalance() : BigDecimal.ZERO;
                    if (blocked.compareTo(tradeAmt) >= 0) {
                        buyerAcc.setBlockedBalance(blocked.subtract(tradeAmt));
                        escrowAccountRepository.save(buyerAcc);
                    } else if (avail.compareTo(tradeAmt) >= 0) {
                        buyerAcc.setAvailableBalance(avail.subtract(tradeAmt));
                        escrowAccountRepository.save(buyerAcc);
                    }
                });
            }

            if (e.getSellerUser() != null) {
                UserAccount seller = e.getSellerUser();
                EscrowAccount sellerAcc = escrowAccountRepository.findByUserAccount_UserId(seller.getUserId())
                        .orElseGet(() -> EscrowAccount.builder()
                                .userAccount(seller)
                                .accountReference("ESC-ACC-" + seller.getUserId())
                                .availableBalance(BigDecimal.ZERO)
                                .blockedBalance(BigDecimal.ZERO)
                                .currencyCode("INR")
                                .accountStatus("ACTIVE")
                                .build());
                BigDecimal avail = sellerAcc.getAvailableBalance() != null ? sellerAcc.getAvailableBalance() : BigDecimal.ZERO;
                sellerAcc.setAvailableBalance(avail.add(tradeAmt));
                escrowAccountRepository.save(sellerAcc);
            }
        }

        e.setEscrowStatus("RELEASED");
        e.setReleasedAt(now);
        escrowRepository.save(e);
        log.info("Escrow {} completed in DB: shares transferred to buyer and ₹{} released to seller.", escrowId, tradeAmt);
    }

    /**
     * Escrow Rejection: rejects the trade when payment from buyer is not received (even if shares were already
     * delivered to buyer), reverses any transferred shares back to seller, refunds any blocked balance, and updates
     * Agreement + Negotiation to REJECTED.
     */
    @Transactional
    public EscrowDetailDto rejectEscrow(String escrowId, String reason, Long userId) {
        String effectiveReason = (reason != null && !reason.isBlank())
                ? reason.trim()
                : "Buyer payment not received; trade rejected by escrow";

        OffsetDateTime now = OffsetDateTime.now();
        Optional<Escrow> dbOpt = escrowRepository.findByEscrowReference(escrowId);
        if (dbOpt.isPresent()) {
            Escrow e = dbOpt.get();
            String prevStatus = e.getEscrowStatus() != null ? e.getEscrowStatus().toUpperCase(Locale.ROOT) : "CREATED";
            boolean sharesWereTransferred = "RELEASED".equals(prevStatus)
                    || "COMPLETED".equals(prevStatus)
                    || "SHARES_TRANSFERRED".equals(prevStatus)
                    || "TRANSFER_IN_PROGRESS".equals(prevStatus);

            if (e.getAgreementId() != null) {
                TradeAgreement ag = tradeAgreementRepository.findWithDetailsById(e.getAgreementId()).orElse(null);
                if (ag != null) {
                    if (ag.getCompany() != null && ag.getAgreedQuantity() != null && ag.getAgreedQuantity() > 0) {
                        MarketCompany comp = ag.getCompany();
                        long qty = ag.getAgreedQuantity();

                        if (sharesWereTransferred && e.getBuyerUser() != null) {
                            userShareHoldingRepository
                                    .findByUserAccount_UserIdAndCompany_CompanyId(e.getBuyerUser().getUserId(), comp.getCompanyId())
                                    .ifPresent(buyerHolding -> {
                                        long prevTotal = buyerHolding.getTotalShares() != null ? buyerHolding.getTotalShares() : 0L;
                                        buyerHolding.setTotalShares(Math.max(0L, prevTotal - qty));
                                        userShareHoldingRepository.save(buyerHolding);
                                    });

                            if (e.getSellerUser() != null) {
                                UserAccount seller = e.getSellerUser();
                                UserShareHolding sellerHolding = userShareHoldingRepository
                                        .findByUserAccount_UserIdAndCompany_CompanyId(seller.getUserId(), comp.getCompanyId())
                                        .orElseGet(() -> UserShareHolding.builder()
                                                .userAccount(seller)
                                                .company(comp)
                                                .totalShares(0L)
                                                .lockedShares(0L)
                                                .averageBuyPrice(ag.getAgreedPrice() != null ? ag.getAgreedPrice() : BigDecimal.ZERO)
                                                .build());
                                long prevTotal = sellerHolding.getTotalShares() != null ? sellerHolding.getTotalShares() : 0L;
                                long prevLocked = sellerHolding.getLockedShares() != null ? sellerHolding.getLockedShares() : 0L;
                                sellerHolding.setTotalShares(prevTotal + qty);
                                sellerHolding.setLockedShares(Math.max(0L, prevLocked - qty));
                                userShareHoldingRepository.save(sellerHolding);
                            }
                        } else if (e.getSellerUser() != null) {
                            userShareHoldingRepository
                                    .findByUserAccount_UserIdAndCompany_CompanyId(e.getSellerUser().getUserId(), comp.getCompanyId())
                                    .ifPresent(sellerHolding -> {
                                        long prevLocked = sellerHolding.getLockedShares() != null ? sellerHolding.getLockedShares() : 0L;
                                        sellerHolding.setLockedShares(Math.max(0L, prevLocked - qty));
                                        userShareHoldingRepository.save(sellerHolding);
                                    });
                        }
                    }

                    ag.setAgreementStatus("REJECTED");
                    tradeAgreementRepository.save(ag);

                    if (ag.getNegotiation() != null) {
                        Negotiation n = ag.getNegotiation();
                        n.setStatus("REJECTED");
                        n.setUpdatedAt(now);
                        negotiationRepository.save(n);
                    }
                }
            }

            BigDecimal tradeAmt = e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO;
            if (tradeAmt.compareTo(BigDecimal.ZERO) > 0 && e.getBuyerUser() != null && "FUNDS_BLOCKED".equals(prevStatus)) {
                escrowAccountRepository.findByUserAccount_UserId(e.getBuyerUser().getUserId()).ifPresent(acc -> {
                    BigDecimal blocked = acc.getBlockedBalance() != null ? acc.getBlockedBalance() : BigDecimal.ZERO;
                    BigDecimal avail = acc.getAvailableBalance() != null ? acc.getAvailableBalance() : BigDecimal.ZERO;
                    BigDecimal refund = tradeAmt.min(blocked);
                    if (refund.compareTo(BigDecimal.ZERO) > 0) {
                        acc.setBlockedBalance(blocked.subtract(refund));
                        acc.setAvailableBalance(avail.add(refund));
                        escrowAccountRepository.save(acc);
                    }
                });
            }

            e.setEscrowStatus("REJECTED");
            e.setReleasedAt(now);
            escrowRepository.save(e);
            log.info("Escrow {} rejected in DB: reason={}", escrowId, effectiveReason);
        }

        liveEscrowCurrentStages.put(escrowId, "REJECTED");
        updateEscrowStatus(escrowId, "Rejected");

        EscrowDetailDto detail = getEscrowDetail(escrowId, userId);
        detail.setStatus("Rejected");
        detail.setStatusDescription(effectiveReason);
        List<EscrowDetailDto.ActivityEventDto> activity = detail.getRecentActivity() != null
                ? new ArrayList<>(detail.getRecentActivity())
                : new ArrayList<>();
        activity.add(0, EscrowDetailDto.ActivityEventDto.builder()
                .title("Escrow Rejected")
                .timestamp("Just now")
                .description(effectiveReason)
                .dotColor("red")
                .build());
        detail.setRecentActivity(activity);
        return detail;
    }

    public EscrowPipelineDto setPipelineStage(String escrowId, String stage) {
        liveEscrowCurrentStages.put(escrowId, stage.toUpperCase());
        return getEscrowPipeline(escrowId, stage.toUpperCase());
    }

    private void updateEscrowStatus(String escrowId, String status) {
        liveEscrowsList.stream()
                .filter(e -> e.getEscrowId().equalsIgnoreCase(escrowId))
                .findFirst()
                .ifPresent(e -> e.setCurrentStatus(status));

        EscrowDetailDto detail = liveEscrowDetails.get(escrowId);
        if (detail != null) {
            detail.setStatus(status);
        }
    }

    private List<EscrowPipelineDto.TopStepDto> buildStepperForStage(String stage) {
        boolean isSettlementProgress = stage.equals("SETTLEMENT_IN_PROGRESS") || stage.equals("SETTLEMENT");
        boolean isCompleted = stage.equals("COMPLETED");

        return List.of(
                EscrowPipelineDto.TopStepDto.builder()
                        .stepNumber(1)
                        .title("Fund Escrow")
                        .subtext(stage.equals("FUND_ESCROW") ? "Make payment" : "Payment Completed")
                        .status(stage.equals("FUND_ESCROW") ? "ACTIVE" : "COMPLETED")
                        .build(),
                EscrowPipelineDto.TopStepDto.builder()
                        .stepNumber(2)
                        .title("Payment Verification")
                        .subtext(stage.equals("FUND_ESCROW") ? "Gateway confirmation" : (stage.equals("PAYMENT_VERIFICATION") ? "Gateway confirmation" : "Payment Confirmed"))
                        .status(stage.equals("FUND_ESCROW") ? "PENDING" : (stage.equals("PAYMENT_VERIFICATION") ? "ACTIVE" : "COMPLETED"))
                        .build(),
                EscrowPipelineDto.TopStepDto.builder()
                        .stepNumber(3)
                        .title("Share Lock")
                        .subtext(stage.equals("FUND_ESCROW") || stage.equals("PAYMENT_VERIFICATION") ? "Shares will be locked" : (stage.equals("SHARE_LOCK") ? "Shares will be locked" : "Shares Locked"))
                        .status(stage.equals("FUND_ESCROW") || stage.equals("PAYMENT_VERIFICATION") ? "PENDING" : (stage.equals("SHARE_LOCK") ? "ACTIVE" : "COMPLETED"))
                        .build(),
                EscrowPipelineDto.TopStepDto.builder()
                        .stepNumber(4)
                        .title("Share Transfer")
                        .subtext(isCompleted || isSettlementProgress ? "Transfer Completed" : "Transfer to buyer")
                        .status(isCompleted || isSettlementProgress ? "COMPLETED" : (stage.equals("SHARE_TRANSFER") ? "ACTIVE" : "PENDING"))
                        .build(),
                EscrowPipelineDto.TopStepDto.builder()
                        .stepNumber(5)
                        .title("Settlement")
                        .subtext(isCompleted ? "Funds Released" : "Funds release to seller")
                        .status(isCompleted ? "COMPLETED" : (isSettlementProgress ? "ACTIVE" : "PENDING"))
                        .build()
        );
    }

    /**
     * Image 15: Escrow Status Page
     */
    public EscrowStatusPageDto getEscrowStatusPage(String tab, String status, String search, int page, int size, String selectedId) {
        return getEscrowStatusPage(tab, status, search, page, size, selectedId, null);
    }

    public EscrowStatusPageDto getEscrowStatusPage(String tab, String status, String search, int page, int size, String selectedId, Long userId) {
        UserAccount currentUser = resolveCurrentUser(userId);

        List<Escrow> dbEscrows = Collections.emptyList();
        if (currentUser != null) {
            try {
                dbEscrows = escrowRepository.findUserEscrows(currentUser.getUserId());
            } catch (Exception ignored) {}
        }

        List<EscrowStatusItemDto> allItems;
        if (!dbEscrows.isEmpty()) {
            final UserAccount finalUser = currentUser;
            allItems = dbEscrows.stream().map(e -> mapDbToEscrowStatusItem(e, finalUser)).toList();
        } else {
            allItems = Collections.emptyList();
        }

        List<EscrowStatusItemDto> filtered = allItems;
        if (tab != null && !tab.equalsIgnoreCase("ALL") && !tab.equalsIgnoreCase("All Escrows") && !tab.isBlank()) {
            if (tab.equalsIgnoreCase("As a Buyer") || tab.equalsIgnoreCase("BUYER")) {
                filtered = filtered.stream().filter(e -> "Buy".equalsIgnoreCase(e.getType())).toList();
            } else if (tab.equalsIgnoreCase("As a Seller") || tab.equalsIgnoreCase("SELLER")) {
                filtered = filtered.stream().filter(e -> "Sell".equalsIgnoreCase(e.getType())).toList();
            }
        }

        if (status != null && !status.isBlank() && !status.equalsIgnoreCase("ALL")) {
            filtered = filtered.stream().filter(e -> e.getStatus().equalsIgnoreCase(status)).toList();
        }

        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            filtered = filtered.stream()
                    .filter(e -> e.getEscrowId().toLowerCase().contains(q)
                            || e.getTradeId().toLowerCase().contains(q)
                            || e.getCompanyName().toLowerCase().contains(q))
                    .toList();
        }

        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, size);
        int totalElements = filtered.size();
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        int startIndex = (safePage - 1) * safeSize;
        List<EscrowStatusItemDto> pagedContent;
        if (startIndex >= totalElements) {
            pagedContent = Collections.emptyList();
        } else {
            int endIndex = Math.min(startIndex + safeSize, totalElements);
            pagedContent = filtered.subList(startIndex, endIndex);
        }

        int totalCount = allItems.size();
        int completedCount = (int) allItems.stream().filter(e -> "Completed".equalsIgnoreCase(e.getStatus())).count();
        int inProgressCount = (int) allItems.stream().filter(e -> "In Progress".equalsIgnoreCase(e.getStatus())).count();
        int pendingCount = (int) allItems.stream().filter(e -> "Pending".equalsIgnoreCase(e.getStatus()) || "Pending Funding".equalsIgnoreCase(e.getStatus())).count();
        int failedCount = (int) allItems.stream().filter(e -> "Failed".equalsIgnoreCase(e.getStatus())).count();
        int cancelledCount = (int) allItems.stream().filter(e -> "Cancelled".equalsIgnoreCase(e.getStatus())).count();

        double denom = Math.max(1.0, (double) totalCount);
        double completedPct = totalCount > 0 ? Math.round((completedCount * 1000000.0) / denom) / 10000.0 : 0.0;
        double inProgressPct = totalCount > 0 ? Math.round((inProgressCount * 1000000.0) / denom) / 10000.0 : 0.0;
        double pendingPct = totalCount > 0 ? Math.round((pendingCount * 1000000.0) / denom) / 10000.0 : 0.0;
        double failedPct = totalCount > 0 ? Math.round((failedCount * 1000000.0) / denom) / 10000.0 : 0.0;
        double cancelledPct = totalCount > 0 ? Math.round((cancelledCount * 1000000.0) / denom) / 10000.0 : 0.0;

        int buyerCount = (int) allItems.stream().filter(e -> "Buy".equalsIgnoreCase(e.getType())).count();
        int sellerCount = (int) allItems.stream().filter(e -> "Sell".equalsIgnoreCase(e.getType())).count();

        Map<String, Integer> tabCounts = new LinkedHashMap<>();
        EscrowStatusPageDto.EscrowStatusMetricsDto metricsDto;
        {
            tabCounts.put("All Escrows", totalCount);
            tabCounts.put("My Escrows", totalCount);
            tabCounts.put("As a Buyer", buyerCount);
            tabCounts.put("As a Seller", sellerCount);
            metricsDto = EscrowStatusPageDto.EscrowStatusMetricsDto.builder()
                    .totalEscrows(totalCount)
                    .completed(completedCount).completedPct(completedPct)
                    .inProgress(inProgressCount).inProgressPct(inProgressPct)
                    .pending(pendingCount).pendingPct(pendingPct)
                    .failed(failedCount).failedPct(failedPct)
                    .cancelled(cancelledCount).cancelledPct(cancelledPct)
                    .build();
        }

        EscrowStatusItemDto.EscrowStatusItemDetailDto selectedDetail = null;
        if (!pagedContent.isEmpty()) {
            String targetSelectedId = (selectedId != null && !selectedId.isBlank()) ? selectedId : pagedContent.get(0).getEscrowId();
            selectedDetail = pagedContent.stream()
                    .filter(e -> e.getEscrowId().equalsIgnoreCase(targetSelectedId))
                    .findFirst()
                    .map(EscrowStatusItemDto::getDetail)
                    .orElse(pagedContent.get(0).getDetail());
        }

        return EscrowStatusPageDto.builder()
                .summary(metricsDto)
                .tabCounts(tabCounts)
                .escrows(EscrowStatusPageDto.PaginatedEscrowStatusDto.builder()
                        .totalElements(totalElements)
                        .totalPages(totalPages)
                        .currentPage(safePage)
                        .pageSize(safeSize)
                        .content(pagedContent)
                        .build())
                .selectedEscrow(selectedDetail)
                .build();
    }

    private EscrowStatusItemDto mapDbToEscrowStatusItem(Escrow e, UserAccount currentUser) {
        boolean isBuyer = currentUser != null && e.getBuyerUser() != null && e.getBuyerUser().getUserId().equals(currentUser.getUserId());
        String type = isBuyer ? "Buy" : "Sell";
        String status = switch (e.getEscrowStatus().toUpperCase().replace('_', ' ').trim()) {
            case "COMPLETED", "RELEASED" -> "Completed";
            case "FUNDS IN ESCROW", "FUNDS BLOCKED", "SHARES LOCKED", "TRANSFER IN PROGRESS" -> "In Progress";
            case "CANCELLED", "REFUNDED" -> "Cancelled";
            case "FAILED" -> "Failed";
            default -> "Pending";
        };

        String compName = "Atirath Holdings India Limited";
        Long qty = 1000L;
        if (e.getTrade() != null) {
            if (e.getTrade().getCompany() != null) compName = e.getTrade().getCompany().getCompanyName();
            if (e.getTrade().getQuantity() != null) qty = e.getTrade().getQuantity();
        }

        BigDecimal amt = e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO;
        BigDecimal price = qty > 0 ? amt.divide(BigDecimal.valueOf(qty), 4, java.math.RoundingMode.HALF_UP) : amt;
        String updatedOn = e.getCreatedAt() != null ? e.getCreatedAt().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a")) : "Today";

        EscrowStatusItemDto.EscrowStatusItemDetailDto detail = EscrowStatusItemDto.EscrowStatusItemDetailDto.builder()
                .escrowId(e.getEscrowReference())
                .tradeId(e.getTrade() != null ? e.getTrade().getTradeNo() : "TRD" + e.getEscrowId())
                .companyName(compName)
                .type(type)
                .quantity(qty)
                .pricePerShare(price)
                .totalAmount(amt)
                .createdOn(updatedOn)
                .lastUpdated(updatedOn)
                .status(status)
                .progress(List.of(
                        EscrowStatusItemDto.ProgressEventDto.builder().title("Escrow Created").timestamp(updatedOn).completed(true).build(),
                        EscrowStatusItemDto.ProgressEventDto.builder().title("Payment Completed").timestamp(updatedOn).completed(!"Pending".equalsIgnoreCase(status)).build(),
                        EscrowStatusItemDto.ProgressEventDto.builder().title("Payment Verified").timestamp(updatedOn).completed(!"Pending".equalsIgnoreCase(status)).build(),
                        EscrowStatusItemDto.ProgressEventDto.builder().title("Shares Locked").timestamp(updatedOn).completed("Completed".equalsIgnoreCase(status) || "In Progress".equalsIgnoreCase(status)).build(),
                        EscrowStatusItemDto.ProgressEventDto.builder().title("Share Transfer Completed").timestamp(updatedOn).completed("Completed".equalsIgnoreCase(status)).build(),
                        EscrowStatusItemDto.ProgressEventDto.builder().title("Settlement Completed").timestamp(updatedOn).completed("Completed".equalsIgnoreCase(status)).build()
                ))
                .build();

        return EscrowStatusItemDto.builder()
                .escrowId(e.getEscrowReference())
                .tradeId(e.getTrade() != null ? e.getTrade().getTradeNo() : "TRD" + e.getEscrowId())
                .companyName(compName)
                .type(type)
                .quantity(qty)
                .amount(amt)
                .status(status)
                .updatedOn(updatedOn)
                .detail(detail)
                .build();
    }

    /**
     * Image 16: View Escrow Details
     */
    public EscrowStatusDetailDto getEscrowStatusDetail(String escrowId, String tab) {
        return getEscrowStatusDetail(escrowId, tab, null);
    }

    public EscrowStatusDetailDto getEscrowStatusDetail(String escrowId, String tab, Long userId) {
        String targetId = (escrowId != null && !escrowId.isBlank()) ? escrowId : "ESC250918001";
        if (!"ESC250918001".equalsIgnoreCase(targetId)) {
            Optional<EscrowStatusItemDto> statusOpt = liveEscrowStatusList.stream()
                    .filter(e -> e.getEscrowId().equalsIgnoreCase(targetId))
                    .findFirst();
            EscrowDetailDto base = liveEscrowDetails.get(targetId);
            if (base == null && liveEscrowsList.stream().anyMatch(e -> e.getEscrowId().equalsIgnoreCase(targetId))) {
                base = getEscrowDetail(targetId, userId);
            }
            if (statusOpt.isPresent()) {
                EscrowStatusItemDto sItem = statusOpt.get();
                EscrowStatusItemDto.EscrowStatusItemDetailDto d = sItem.getDetail();
                Long qty = d != null && d.getQuantity() != null ? d.getQuantity() : sItem.getQuantity();
                BigDecimal pps = d != null && d.getPricePerShare() != null ? d.getPricePerShare() : new BigDecimal("242.00");
                BigDecimal totalAmt = d != null && d.getTotalAmount() != null ? d.getTotalAmount() : sItem.getAmount();
                String statusStr = d != null && d.getStatus() != null ? d.getStatus() : sItem.getStatus();
                boolean isDone = "Completed".equalsIgnoreCase(statusStr);
                List<EscrowStatusItemDto.ProgressEventDto> prog = d != null && d.getProgress() != null
                        ? d.getProgress()
                        : Collections.emptyList();
                List<EscrowStatusDetailDto.ProgressStepDetailDto> stepDetails = new ArrayList<>();
                for (int i = 0; i < prog.size(); i++) {
                    EscrowStatusItemDto.ProgressEventDto ev = prog.get(i);
                    stepDetails.add(EscrowStatusDetailDto.ProgressStepDetailDto.builder()
                            .stepNumber(i + 1)
                            .title(ev.getTitle())
                            .description(ev.isCompleted() ? "Completed" : "Pending")
                            .timestamp(ev.getTimestamp())
                            .completed(ev.isCompleted())
                            .viewActionUrl("/api/v1/escrow/" + targetId + "/pipeline")
                            .build());
                }
                List<EscrowStatusDetailDto.HorizontalStepDto> horiz = List.of(
                        EscrowStatusDetailDto.HorizontalStepDto.builder().stepNumber(1).title("1. Fund Escrow").status(isDone ? "Completed" : "Pending").timestamp(sItem.getUpdatedOn()).build(),
                        EscrowStatusDetailDto.HorizontalStepDto.builder().stepNumber(2).title("2. Payment Verification").status(isDone ? "Completed" : "Pending").timestamp(sItem.getUpdatedOn()).build(),
                        EscrowStatusDetailDto.HorizontalStepDto.builder().stepNumber(3).title("3. Share Lock").status(isDone ? "Completed" : "Pending").timestamp(sItem.getUpdatedOn()).build(),
                        EscrowStatusDetailDto.HorizontalStepDto.builder().stepNumber(4).title("4. Share Transfer").status(isDone ? "Completed" : "Pending").timestamp(sItem.getUpdatedOn()).build(),
                        EscrowStatusDetailDto.HorizontalStepDto.builder().stepNumber(5).title("5. Settlement").status(statusStr).timestamp(sItem.getUpdatedOn()).build()
                );
                String buyerDisplay = base != null && base.getBuyer() != null && base.getBuyer().getMemberName() != null
                        ? base.getBuyer().getMemberName()
                        : ("Buy".equalsIgnoreCase(sItem.getType()) ? "Buyer" : "Counterparty");
                String buyerMbrId = base != null && base.getBuyer() != null && base.getBuyer().getMemberId() != null
                        ? base.getBuyer().getMemberId()
                        : "-";
                String sellerDisplay = base != null && base.getSeller() != null && base.getSeller().getMemberName() != null
                        ? base.getSeller().getMemberName()
                        : ("Buy".equalsIgnoreCase(sItem.getType()) ? "Counterparty" : "Seller");
                String sellerMbrId = base != null && base.getSeller() != null && base.getSeller().getMemberId() != null
                        ? base.getSeller().getMemberId()
                        : "-";
                String compSym = base != null && base.getCompany() != null && base.getCompany().getSymbol() != null
                        ? base.getCompany().getSymbol()
                        : "-";
                return EscrowStatusDetailDto.builder()
                        .escrowId(sItem.getEscrowId())
                        .tradeId(sItem.getTradeId())
                        .companyName(sItem.getCompanyName())
                        .companySymbol(compSym)
                        .type(sItem.getType())
                        .quantity(qty)
                        .pricePerShare(pps)
                        .totalAmount(totalAmt)
                        .buyerName(buyerDisplay)
                        .buyerMemberId(buyerMbrId)
                        .sellerName(sellerDisplay)
                        .sellerMemberId(sellerMbrId)
                        .status(statusStr)
                        .statusMessage("Escrow status: " + statusStr)
                        .createdOn(d != null ? d.getCreatedOn() : sItem.getUpdatedOn())
                        .completedOn(isDone ? sItem.getUpdatedOn() : "-")
                        .lastUpdated(d != null ? d.getLastUpdated() : sItem.getUpdatedOn())
                        .horizontalSteps(horiz)
                        .escrowSummary(EscrowStatusDetailDto.EscrowSummaryCardDto.builder()
                                .escrowId(sItem.getEscrowId())
                                .tradeId(sItem.getTradeId())
                                .companyName(sItem.getCompanyName())
                                .type(sItem.getType())
                                .quantity(qty)
                                .pricePerShare(pps)
                                .totalEscrowAmount(totalAmt)
                                .buyer(buyerDisplay)
                                .seller(sellerDisplay)
                                .status(statusStr)
                                .createdOn(d != null ? d.getCreatedOn() : sItem.getUpdatedOn())
                                .completedOn(isDone ? sItem.getUpdatedOn() : "-")
                                .build())
                        .progressSteps(stepDetails)
                        .quickActions(List.of(
                                EscrowStatusDetailDto.QuickActionDto.builder().id("download_report").title("Download Escrow Report").actionType("DOWNLOAD").build(),
                                EscrowStatusDetailDto.QuickActionDto.builder().id("view_trade").title("View Trade Details").actionType("LINK").build(),
                                EscrowStatusDetailDto.QuickActionDto.builder().id("view_portfolio").title("View Shares in Portfolio").actionType("LINK").build(),
                                EscrowStatusDetailDto.QuickActionDto.builder().id("raise_ticket").title("Raise a Support Ticket").actionType("SUPPORT").build()
                        ))
                        .transactionHistory(EscrowStatusDetailDto.TransactionHistoryTabDto.builder()
                                .events(stepDetails.stream().map(st -> EscrowStatusDetailDto.HistoryItemDto.builder()
                                        .event(st.getTitle()).timestamp(st.getTimestamp()).actor("System")
                                        .status(st.isCompleted() ? "Completed" : "Pending").build()).toList())
                                .build())
                        .paymentDetails(EscrowStatusDetailDto.PaymentDetailsTabDto.builder()
                                .paymentId("PAY-" + sItem.getEscrowId())
                                .paymentMethod("UPI / Bank Escrow")
                                .amount(totalAmt)
                                .gatewayRef("ATG/PAY/" + sItem.getEscrowId())
                                .status(statusStr)
                                .paidAt(sItem.getUpdatedOn())
                                .build())
                        .shareDetails(EscrowStatusDetailDto.ShareDetailsTabDto.builder()
                                .lockId("LOCK-" + sItem.getEscrowId())
                                .transferId("TRF-" + sItem.getEscrowId())
                                .isin("INE012A01025")
                                .shares(qty)
                                .fromDemat("120856300482 (NSDL)")
                                .toDemat("120987654321 (NSDL)")
                                .build())
                        .settlementDetails(EscrowStatusDetailDto.SettlementDetailsTabDto.builder()
                                .settlementId("SET-" + sItem.getEscrowId())
                                .payoutAmount(totalAmt)
                                .payoutBank("HDFC Bank •••• 3045")
                                .referenceNo("PAYOUT-" + sItem.getEscrowId())
                                .completedAt(isDone ? sItem.getUpdatedOn() : "Pending")
                                .build())
                        .documents(List.of(
                                EscrowStatusDetailDto.EscrowDocumentTabDto.builder().name("Escrow Agreement").size("2.4 MB").date(sItem.getUpdatedOn()).downloadUrl("/api/v1/escrow/" + sItem.getEscrowId() + "/documents/agreement").build(),
                                EscrowStatusDetailDto.EscrowDocumentTabDto.builder().name("Payment Confirmation Receipt").size("1.1 MB").date(sItem.getUpdatedOn()).downloadUrl("/api/v1/escrow/" + sItem.getEscrowId() + "/documents/payment").build(),
                                EscrowStatusDetailDto.EscrowDocumentTabDto.builder().name("Demat Transfer Slip").size("1.8 MB").date(sItem.getUpdatedOn()).downloadUrl("/api/v1/escrow/" + sItem.getEscrowId() + "/documents/demat").build(),
                                EscrowStatusDetailDto.EscrowDocumentTabDto.builder().name("Settlement Statement").size("950 KB").date(sItem.getUpdatedOn()).downloadUrl("/api/v1/escrow/" + sItem.getEscrowId() + "/documents/settlement").build()
                        ))
                        .build();
            } else if (base != null) {
                final EscrowDetailDto resolvedBase = base;
                return EscrowStatusDetailDto.builder()
                        .escrowId(resolvedBase.getEscrowId())
                        .tradeId(resolvedBase.getTradeId())
                        .companyName(resolvedBase.getCompany().getCompanyName())
                        .companySymbol(resolvedBase.getCompany().getSymbol())
                        .type(resolvedBase.getBuyer().isCurrentUser() ? "Buy" : "Sell")
                        .quantity(resolvedBase.getTradeAndEscrowInfo().getQuantity())
                        .pricePerShare(resolvedBase.getTradeAndEscrowInfo().getAgreedPricePerShare())
                        .totalAmount(resolvedBase.getTradeAndEscrowInfo().getTotalTradeValue())
                        .buyerName(resolvedBase.getBuyer().getMemberName())
                        .buyerMemberId(resolvedBase.getBuyer().getMemberId())
                        .sellerName(resolvedBase.getSeller().getMemberName())
                        .sellerMemberId(resolvedBase.getSeller().getMemberId())
                        .status(resolvedBase.getStatus())
                        .statusMessage(resolvedBase.getStatusDescription())
                        .createdOn(resolvedBase.getCreatedOn())
                        .completedOn("Completed".equalsIgnoreCase(resolvedBase.getStatus()) ? "Completed" : "-")
                        .lastUpdated(resolvedBase.getCreatedOn())
                        .horizontalSteps(resolvedBase.getEscrowProgress().stream().map(p -> EscrowStatusDetailDto.HorizontalStepDto.builder()
                                .stepNumber(p.getStepNumber()).title(p.getStepNumber() + ". " + p.getTitle())
                                .status(p.getStatus()).timestamp(resolvedBase.getCreatedOn()).build()).toList())
                        .escrowSummary(EscrowStatusDetailDto.EscrowSummaryCardDto.builder()
                                .escrowId(resolvedBase.getEscrowId()).tradeId(resolvedBase.getTradeId())
                                .companyName(resolvedBase.getCompany().getCompanyName())
                                .type(resolvedBase.getBuyer().isCurrentUser() ? "Buy" : "Sell")
                                .quantity(resolvedBase.getTradeAndEscrowInfo().getQuantity())
                                .pricePerShare(resolvedBase.getTradeAndEscrowInfo().getAgreedPricePerShare())
                                .totalEscrowAmount(resolvedBase.getTradeAndEscrowInfo().getTotalTradeValue())
                                .buyer(resolvedBase.getBuyer().getMemberName() + " (" + resolvedBase.getBuyer().getMemberId() + ")")
                                .seller(resolvedBase.getSeller().getMemberName() + " (" + resolvedBase.getSeller().getMemberId() + ")")
                                .status(resolvedBase.getStatus()).createdOn(resolvedBase.getCreatedOn()).completedOn("-").build())
                        .progressSteps(resolvedBase.getEscrowProgress().stream().map(p -> EscrowStatusDetailDto.ProgressStepDetailDto.builder()
                                .stepNumber(p.getStepNumber()).title(p.getTitle()).description(p.getSubtext())
                                .timestamp(resolvedBase.getCreatedOn()).completed(p.isCompleted())
                                .viewActionUrl("/api/v1/escrow/" + resolvedBase.getEscrowId() + "/pipeline").build()).toList())
                        .quickActions(List.of(
                                EscrowStatusDetailDto.QuickActionDto.builder().id("download_report").title("Download Escrow Report").actionType("DOWNLOAD").build(),
                                EscrowStatusDetailDto.QuickActionDto.builder().id("view_trade").title("View Trade Details").actionType("LINK").build(),
                                EscrowStatusDetailDto.QuickActionDto.builder().id("view_portfolio").title("View Shares in Portfolio").actionType("LINK").build(),
                                EscrowStatusDetailDto.QuickActionDto.builder().id("raise_ticket").title("Raise a Support Ticket").actionType("SUPPORT").build()
                        ))
                        .transactionHistory(EscrowStatusDetailDto.TransactionHistoryTabDto.builder()
                                .events(resolvedBase.getRecentActivity().stream().map(a -> EscrowStatusDetailDto.HistoryItemDto.builder()
                                        .event(a.getTitle()).timestamp(a.getTimestamp()).actor("System").status(resolvedBase.getStatus()).build()).toList())
                                .build())
                        .paymentDetails(EscrowStatusDetailDto.PaymentDetailsTabDto.builder()
                                .paymentId("PAY-" + base.getEscrowId()).paymentMethod(base.getTradeAndEscrowInfo().getPaymentMode())
                                .amount(base.getTradeAndEscrowInfo().getTotalTradeValue()).gatewayRef(base.getEscrowAccountDetails().getReferenceNo())
                                .status(base.getStatus()).paidAt(base.getCreatedOn()).build())
                        .shareDetails(EscrowStatusDetailDto.ShareDetailsTabDto.builder()
                                .lockId("LOCK-" + base.getEscrowId()).transferId("TRF-" + base.getEscrowId())
                                .isin("INE012A01025").shares(base.getTradeAndEscrowInfo().getQuantity())
                                .fromDemat("120856300482 (NSDL)").toDemat("120987654321 (NSDL)").build())
                        .settlementDetails(EscrowStatusDetailDto.SettlementDetailsTabDto.builder()
                                .settlementId("SET-" + base.getEscrowId()).payoutAmount(base.getTradeAndEscrowInfo().getTotalTradeValue())
                                .payoutBank(base.getEscrowAccountDetails().getBankName()).referenceNo(base.getEscrowAccountDetails().getReferenceNo())
                                .completedAt(base.getTradeAndEscrowInfo().getExpectedSettlement()).build())
                        .documents(base.getDocuments().stream().map(doc -> EscrowStatusDetailDto.EscrowDocumentTabDto.builder()
                                .name(doc.getTitle()).size(doc.getFileSize()).date(doc.getDate()).downloadUrl(doc.getDownloadUrl()).build()).toList())
                        .build();
            }
        }
        throw new ResourceNotFoundException("Escrow transaction not found with ID: " + targetId);
    }

    /**
     * Image 17: Share Lock Status Page
     */
    public ShareLockStatusPageDto getShareLockStatusPage(String tab, String status, String search, int page, int size, String selectedId) {
        return getShareLockStatusPage(tab, status, search, page, size, selectedId, null);
    }

    public ShareLockStatusPageDto getShareLockStatusPage(String tab, String status, String search, int page, int size, String selectedId, Long userId) {
        UserAccount currentUser = resolveCurrentUser(userId);

        List<Escrow> dbEscrows = Collections.emptyList();
        if (currentUser != null) {
            try {
                dbEscrows = escrowRepository.findUserEscrows(currentUser.getUserId());
            } catch (Exception ignored) {}
        }

        List<ShareLockItemDto> allLocks;
        if (!dbEscrows.isEmpty()) {
            final UserAccount finalUser = currentUser;
            allLocks = dbEscrows.stream()
                    .filter(e -> "SHARES LOCKED".equalsIgnoreCase(e.getEscrowStatus()) || "TRANSFER IN PROGRESS".equalsIgnoreCase(e.getEscrowStatus()) || "COMPLETED".equalsIgnoreCase(e.getEscrowStatus()) || "RELEASED".equalsIgnoreCase(e.getEscrowStatus()))
                    .map(e -> mapDbToShareLockItem(e, finalUser))
                    .toList();
        } else {
            allLocks = Collections.emptyList();
        }

        List<ShareLockItemDto> filtered = allLocks;
        if (tab != null && !tab.equalsIgnoreCase("ALL") && !tab.equalsIgnoreCase("All Locks") && !tab.isBlank()) {
            if (tab.equalsIgnoreCase("As a Buyer") || tab.equalsIgnoreCase("BUYER")) {
                filtered = filtered.stream().filter(l -> l.getLockId().endsWith("001") || l.getLockId().endsWith("003")).toList();
            } else if (tab.equalsIgnoreCase("As a Seller") || tab.equalsIgnoreCase("SELLER")) {
                filtered = filtered.stream().filter(l -> l.getLockId().endsWith("002") || l.getLockId().endsWith("004")).toList();
            }
        }

        if (status != null && !status.isBlank() && !status.equalsIgnoreCase("ALL")) {
            filtered = filtered.stream().filter(l -> l.getStatus().equalsIgnoreCase(status)).toList();
        }

        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            filtered = filtered.stream()
                    .filter(l -> l.getLockId().toLowerCase().contains(q)
                            || l.getTradeId().toLowerCase().contains(q)
                            || l.getCompanyName().toLowerCase().contains(q)
                            || l.getIsin().toLowerCase().contains(q))
                    .toList();
        }

        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, size);
        int totalElements = filtered.size();
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        int startIndex = (safePage - 1) * safeSize;
        List<ShareLockItemDto> pagedContent;
        if (startIndex >= totalElements) {
            pagedContent = Collections.emptyList();
        } else {
            int endIndex = Math.min(startIndex + safeSize, totalElements);
            pagedContent = filtered.subList(startIndex, endIndex);
        }

        int totalCount = allLocks.size();
        int activeLocks = (int) allLocks.stream().filter(l -> "Locked".equalsIgnoreCase(l.getStatus())).count();
        int released = (int) allLocks.stream().filter(l -> "Released".equalsIgnoreCase(l.getStatus())).count();
        int expiring = (int) allLocks.stream().filter(l -> "Expiring Soon".equalsIgnoreCase(l.getStatus())).count();
        int failed = (int) allLocks.stream().filter(l -> "Failed".equalsIgnoreCase(l.getStatus())).count();

        double denom = Math.max(1.0, (double) totalCount);
        double activePct = totalCount > 0 ? Math.round((activeLocks * 1000000.0) / denom) / 10000.0 : 0.0;
        double releasedPct = totalCount > 0 ? Math.round((released * 1000000.0) / denom) / 10000.0 : 0.0;
        double expiringPct = totalCount > 0 ? Math.round((expiring * 1000000.0) / denom) / 10000.0 : 0.0;
        double failedPct = totalCount > 0 ? Math.round((failed * 1000000.0) / denom) / 10000.0 : 0.0;

        ShareLockStatusPageDto.ShareLockMetricsDto lockMetrics;
        Map<String, Integer> lockTabCounts = new LinkedHashMap<>();
        {
            lockTabCounts.put("All Locks", totalCount);
            lockTabCounts.put("My Locks", totalCount);
            lockTabCounts.put("As a Buyer", totalCount / 2);
            lockTabCounts.put("As a Seller", totalCount - (totalCount / 2));
            lockMetrics = ShareLockStatusPageDto.ShareLockMetricsDto.builder()
                    .totalRequests(totalCount)
                    .activeLocks(activeLocks).activeLocksPct(activePct)
                    .released(released).releasedPct(releasedPct)
                    .expiringSoon(expiring).expiringSoonPct(expiringPct)
                    .failed(failed).failedPct(failedPct)
                    .build();
        }

        ShareLockItemDto.ShareLockDetailDto selectedDetail = null;
        if (!pagedContent.isEmpty()) {
            String targetSelectedId = (selectedId != null && !selectedId.isBlank()) ? selectedId : pagedContent.get(0).getLockId();
            selectedDetail = pagedContent.stream()
                    .filter(l -> l.getLockId().equalsIgnoreCase(targetSelectedId))
                    .findFirst()
                    .map(ShareLockItemDto::getDetail)
                    .orElse(pagedContent.get(0).getDetail());
        }

        return ShareLockStatusPageDto.builder()
                .summary(lockMetrics)
                .tabCounts(lockTabCounts)
                .locks(ShareLockStatusPageDto.PaginatedShareLockDto.builder()
                        .totalElements(totalElements)
                        .totalPages(totalPages)
                        .currentPage(safePage)
                        .pageSize(safeSize)
                        .content(pagedContent)
                        .build())
                .selectedLock(selectedDetail)
                .build();
    }

    private ShareLockItemDto mapDbToShareLockItem(Escrow e, UserAccount currentUser) {
        String compName = "Atirath Holdings India Limited";
        Long qty = 1000L;
        if (e.getTrade() != null) {
            if (e.getTrade().getCompany() != null) compName = e.getTrade().getCompany().getCompanyName();
            if (e.getTrade().getQuantity() != null) qty = e.getTrade().getQuantity();
        }
        String lockId = "LOCK-" + e.getEscrowReference();
        String dateStr = e.getCreatedAt() != null ? e.getCreatedAt().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a")) : "Today";
        String status = "Completed".equalsIgnoreCase(normalizeStatus(e.getEscrowStatus())) ? "Released" : "Locked";

        ShareLockItemDto.ShareLockDetailDto detail = ShareLockItemDto.ShareLockDetailDto.builder()
                .lockId(lockId)
                .tradeId(e.getTrade() != null ? e.getTrade().getTradeNo() : "TRD" + e.getEscrowId())
                .companyName(compName)
                .isin("INE012A01025")
                .quantity(qty)
                .lockDateTime(dateStr)
                .unlockCondition("On Share Transfer")
                .status(status)
                .lockProgress(List.of(
                        ShareLockItemDto.LockProgressStepDto.builder().title("Lock Initiated").timestamp(dateStr).status("COMPLETED").build(),
                        ShareLockItemDto.LockProgressStepDto.builder().title("Locked").timestamp(dateStr).status("COMPLETED").build(),
                        ShareLockItemDto.LockProgressStepDto.builder().title("Transfer Initiated").timestamp("In Progress").status("Released".equals(status) ? "COMPLETED" : "IN_PROGRESS").build(),
                        ShareLockItemDto.LockProgressStepDto.builder().title("Unlocked").timestamp("Released".equals(status) ? dateStr : "Pending").status("Released".equals(status) ? "COMPLETED" : "PENDING").build()
                ))
                .recentActivity(List.of(
                        ShareLockItemDto.LockActivityDto.builder().timestamp(dateStr).description("Shares locked in depository").dotColor("green").build()
                ))
                .documents(List.of("Lock Confirmation", "Depository Certificate"))
                .build();

        return ShareLockItemDto.builder()
                .lockId(lockId)
                .tradeId(e.getTrade() != null ? e.getTrade().getTradeNo() : "TRD" + e.getEscrowId())
                .companyName(compName)
                .isin("INE012A01025")
                .quantity(qty)
                .lockDate(dateStr)
                .unlockDate("Released".equals(status) ? dateStr : "Until Transfer")
                .status(status)
                .detail(detail)
                .build();
    }

    /**
     * Image 18: Share Transfer Status Page
     */
    public ShareTransferStatusPageDto getShareTransferStatusPage(String tab, String status, String search, int page, int size, String selectedId) {
        return getShareTransferStatusPage(tab, status, search, page, size, selectedId, null);
    }

    public ShareTransferStatusPageDto getShareTransferStatusPage(String tab, String status, String search, int page, int size, String selectedId, Long userId) {
        UserAccount currentUser = resolveCurrentUser(userId);

        List<Escrow> dbEscrows = Collections.emptyList();
        if (currentUser != null) {
            try {
                dbEscrows = escrowRepository.findUserEscrows(currentUser.getUserId());
            } catch (Exception ignored) {}
        }

        List<ShareTransferItemDto> allTransfers;
        if (!dbEscrows.isEmpty()) {
            final UserAccount finalUser = currentUser;
            allTransfers = dbEscrows.stream()
                    .filter(e -> "TRANSFER IN PROGRESS".equalsIgnoreCase(e.getEscrowStatus()) || "COMPLETED".equalsIgnoreCase(e.getEscrowStatus()) || "RELEASED".equalsIgnoreCase(e.getEscrowStatus()))
                    .map(e -> mapDbToShareTransferItem(e, finalUser))
                    .toList();
        } else {
            allTransfers = Collections.emptyList();
        }

        List<ShareTransferItemDto> filtered = allTransfers;
        if (tab != null && !tab.equalsIgnoreCase("ALL") && !tab.equalsIgnoreCase("All Transfers") && !tab.isBlank()) {
            if (tab.equalsIgnoreCase("As a Buyer") || tab.equalsIgnoreCase("BUYER")) {
                filtered = filtered.stream().filter(t -> t.getTransferId().endsWith("001") || t.getTransferId().endsWith("002") || t.getTransferId().endsWith("003")).toList();
            } else if (tab.equalsIgnoreCase("As a Seller") || tab.equalsIgnoreCase("SELLER")) {
                filtered = filtered.stream().filter(t -> t.getTransferId().endsWith("004") || t.getTransferId().endsWith("005")).toList();
            }
        }

        if (status != null && !status.isBlank() && !status.equalsIgnoreCase("ALL")) {
            filtered = filtered.stream().filter(t -> t.getStatus().equalsIgnoreCase(status)).toList();
        }

        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            filtered = filtered.stream()
                    .filter(t -> t.getTransferId().toLowerCase().contains(q)
                            || t.getTradeId().toLowerCase().contains(q)
                            || t.getCompanyName().toLowerCase().contains(q)
                            || t.getFromSeller().toLowerCase().contains(q)
                            || t.getToBuyer().toLowerCase().contains(q))
                    .toList();
        }

        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, size);
        int totalElements = filtered.size();
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        int startIndex = (safePage - 1) * safeSize;
        List<ShareTransferItemDto> pagedContent;
        if (startIndex >= totalElements) {
            pagedContent = Collections.emptyList();
        } else {
            int endIndex = Math.min(startIndex + safeSize, totalElements);
            pagedContent = filtered.subList(startIndex, endIndex);
        }

        int totalCount = allTransfers.size();
        int completedCount = (int) allTransfers.stream().filter(t -> "Completed".equalsIgnoreCase(t.getStatus())).count();
        int inProgressCount = (int) allTransfers.stream().filter(t -> "In Progress".equalsIgnoreCase(t.getStatus())).count();
        int pendingCount = (int) allTransfers.stream().filter(t -> "Pending".equalsIgnoreCase(t.getStatus())).count();
        int failedCount = (int) allTransfers.stream().filter(t -> "Failed".equalsIgnoreCase(t.getStatus())).count();

        double denom = Math.max(1.0, (double) totalCount);
        double completedPct = totalCount > 0 ? Math.round((completedCount * 1000000.0) / denom) / 10000.0 : 0.0;
        double inProgressPct = totalCount > 0 ? Math.round((inProgressCount * 1000000.0) / denom) / 10000.0 : 0.0;
        double pendingPct = totalCount > 0 ? Math.round((pendingCount * 1000000.0) / denom) / 10000.0 : 0.0;
        double failedPct = totalCount > 0 ? Math.round((failedCount * 1000000.0) / denom) / 10000.0 : 0.0;

        ShareTransferStatusPageDto.ShareTransferMetricsDto transferMetrics;
        Map<String, Integer> transferTabCounts = new LinkedHashMap<>();
        {
            transferTabCounts.put("All Transfers", totalCount);
            transferTabCounts.put("My Transfers", totalCount);
            transferTabCounts.put("As a Buyer", totalCount / 2);
            transferTabCounts.put("As a Seller", totalCount - (totalCount / 2));
            transferMetrics = ShareTransferStatusPageDto.ShareTransferMetricsDto.builder()
                    .totalTransfers(totalCount)
                    .completed(completedCount).completedPct(completedPct)
                    .inProgress(inProgressCount).inProgressPct(inProgressPct)
                    .pending(pendingCount).pendingPct(pendingPct)
                    .failed(failedCount).failedPct(failedPct)
                    .build();
        }

        ShareTransferItemDto.ShareTransferDetailDto selectedDetail = null;
        if (!pagedContent.isEmpty()) {
            String targetSelectedId = (selectedId != null && !selectedId.isBlank()) ? selectedId : pagedContent.get(0).getTransferId();
            selectedDetail = pagedContent.stream()
                    .filter(t -> t.getTransferId().equalsIgnoreCase(targetSelectedId))
                    .findFirst()
                    .map(ShareTransferItemDto::getDetail)
                    .orElse(pagedContent.get(0).getDetail());
        }

        return ShareTransferStatusPageDto.builder()
                .summary(transferMetrics)
                .tabCounts(transferTabCounts)
                .transfers(ShareTransferStatusPageDto.PaginatedShareTransferDto.builder()
                        .totalElements(totalElements)
                        .totalPages(totalPages)
                        .currentPage(safePage)
                        .pageSize(safeSize)
                        .content(pagedContent)
                        .build())
                .selectedTransfer(selectedDetail)
                .build();
    }

    private ShareTransferItemDto mapDbToShareTransferItem(Escrow e, UserAccount currentUser) {
        String compName = "Atirath Holdings India Limited";
        Long qty = 1000L;
        if (e.getTrade() != null) {
            if (e.getTrade().getCompany() != null) compName = e.getTrade().getCompany().getCompanyName();
            if (e.getTrade().getQuantity() != null) qty = e.getTrade().getQuantity();
        }
        String trfId = "TRF-" + e.getEscrowReference();
        String dateStr = e.getCreatedAt() != null ? e.getCreatedAt().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a")) : "Today";
        String status = "Completed".equalsIgnoreCase(normalizeStatus(e.getEscrowStatus())) ? "Completed" : "In Progress";

        String sellerName = e.getSellerUser() != null ? getUserDisplayName(e.getSellerUser()) : "Seller";
        String buyerName = e.getBuyerUser() != null ? getUserDisplayName(e.getBuyerUser()) : "Buyer";

        ShareTransferItemDto.ShareTransferDetailDto detail = ShareTransferItemDto.ShareTransferDetailDto.builder()
                .transferId(trfId)
                .tradeId(e.getTrade() != null ? e.getTrade().getTradeNo() : "TRD" + e.getEscrowId())
                .companyName(compName)
                .fromSeller(sellerName)
                .toBuyer(buyerName)
                .isin("INE012A01025")
                .quantity(qty)
                .transferDateTime(dateStr)
                .settlementRef("NSDL-" + e.getEscrowReference())
                .status(status)
                .transferProgress(List.of(
                        ShareTransferItemDto.TransferProgressStepDto.builder().title("Transfer Initiated").description("Initiated with depository").timestamp(dateStr).build(),
                        ShareTransferItemDto.TransferProgressStepDto.builder().title("Transfer Completed").description("Credited to buyer demat").timestamp("Completed".equals(status) ? dateStr : "In Progress").build()
                ))
                .documents(List.of("Demat Transfer Receipt", "NSDL Transfer Slip"))
                .build();

        return ShareTransferItemDto.builder()
                .transferId(trfId)
                .tradeId(e.getTrade() != null ? e.getTrade().getTradeNo() : "TRD" + e.getEscrowId())
                .companyName(compName)
                .fromSeller(sellerName)
                .toBuyer(buyerName)
                .quantity(qty)
                .transferDate(dateStr)
                .status(status)
                .detail(detail)
                .build();
    }

    /**
     * Settlement Confirmation (Settlement > Settlement Confirmation Screen)
     */
    @Transactional(readOnly = true)
    public SettlementConfirmationDto getSettlementConfirmation(String settlementId, String escrowId) {
        return getSettlementConfirmation(settlementId, escrowId, null);
    }

    @Transactional(readOnly = true)
    public SettlementConfirmationDto getSettlementConfirmation(String settlementId, String escrowId, Long userId) {
        String effSettlementId = (settlementId != null && !settlementId.isBlank()) ? settlementId : "SET250918001";
        String effEscrowId = (escrowId != null && !escrowId.isBlank()) ? escrowId : "ESC250918001";

        UserAccount currentUser = resolveCurrentUser(userId);
        Optional<Escrow> dbOpt = Optional.empty();
        try {
            dbOpt = escrowRepository.findByEscrowReference(effEscrowId);
        } catch (Exception ignored) {}

        if (dbOpt.isPresent()) {
            Escrow e = dbOpt.get();
            String compName = (e.getTrade() != null && e.getTrade().getCompany() != null)
                    ? e.getTrade().getCompany().getCompanyName()
                    : "Atirath Holdings India Limited";
            Long qty = (e.getTrade() != null && e.getTrade().getQuantity() != null) ? e.getTrade().getQuantity() : 1000L;
            BigDecimal amt = e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO;
            BigDecimal price = qty > 0 ? amt.divide(BigDecimal.valueOf(qty), 4, java.math.RoundingMode.HALF_UP) : amt;
            String dateStr = e.getCreatedAt() != null ? e.getCreatedAt().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a")) : "18 Sep 2025, 11:28 AM";
            String bName = e.getBuyerUser() != null ? getUserDisplayName(e.getBuyerUser()) : "Buyer";
            String sName = e.getSellerUser() != null ? getUserDisplayName(e.getSellerUser()) : "Seller";
            String bId = e.getBuyerUser() != null ? getUserMemberId(e.getBuyerUser()) : "ATG10027";
            String sId = e.getSellerUser() != null ? getUserMemberId(e.getSellerUser()) : "ATG10056";

            String trdId = (e.getTrade() != null && e.getTrade().getTradeNo() != null) ? e.getTrade().getTradeNo() : "TRD250918004";

            return SettlementConfirmationDto.builder()
                    .settlementId(effSettlementId)
                    .escrowId(effEscrowId)
                    .tradeId(trdId)
                    .progressSteps(List.of(
                            SettlementConfirmationDto.SettlementProgressStepDto.builder().stepNumber(1).title("1. Fund Escrow").status("Completed").timestamp(dateStr).build(),
                            SettlementConfirmationDto.SettlementProgressStepDto.builder().stepNumber(2).title("2. Payment Verified").status("Completed").timestamp(dateStr).build(),
                            SettlementConfirmationDto.SettlementProgressStepDto.builder().stepNumber(3).title("3. Share Lock").status("Completed").timestamp(dateStr).build(),
                            SettlementConfirmationDto.SettlementProgressStepDto.builder().stepNumber(4).title("4. Share Transfer").status("Completed").timestamp(dateStr).build(),
                            SettlementConfirmationDto.SettlementProgressStepDto.builder().stepNumber(5).title("5. Settlement").status("Completed").timestamp(dateStr).build()
                    ))
                    .settlementDetails(SettlementConfirmationDto.SettlementDetailsCardDto.builder()
                            .settlementId(effSettlementId)
                            .escrowId(effEscrowId)
                            .tradeId(trdId)
                            .companyName(compName)
                            .companySymbol("ATG-H")
                            .fromSeller(sName + " (" + sId + ")")
                            .toBuyer(bName + " (" + bId + ")")
                            .isin("INE012A01025")
                            .quantity(qty)
                            .pricePerShare(price)
                            .totalAmount(amt)
                            .transferDate(dateStr)
                            .settlementDate(dateStr)
                            .settlementStatus("Completed")
                            .settlementReferenceNo("NSDL" + effEscrowId)
                            .clearingCorporation("NSDL")
                            .paymentReferenceNo("PAY" + effEscrowId)
                            .createdOn(dateStr)
                            .lastUpdated(dateStr)
                            .build())
                    .successDetails(SettlementConfirmationDto.SettlementSuccessCardDto.builder()
                            .headline("Settlement Successful!")
                            .subheadline("The shares have been transferred to the buyer and funds have been released to the seller as per the agreed terms.")
                            .tagline("\"Trade Completed. Trust Delivered.\"")
                            .buyerDelivery(SettlementConfirmationDto.PartyDeliverySummaryDto.builder()
                                    .label("Buyer (Shares Received)")
                                    .memberName(bName)
                                    .memberId(bId)
                                    .sharesCount(qty)
                                    .sharesFormatted(SHARES_FMT.format(qty) + " Shares")
                                    .statusMessage("Shares credited to demat account")
                                    .timestamp(dateStr)
                                    .build())
                            .sellerPayment(SettlementConfirmationDto.PartyPaymentSummaryDto.builder()
                                    .label("Seller (Payment Received)")
                                    .memberName(sName)
                                    .memberId(sId)
                                    .amount(amt)
                                    .amountFormatted("₹ " + formatInr(amt))
                                    .statusMessage("Funds credited to bank account")
                                    .timestamp(dateStr)
                                    .build())
                            .build())
                    .documents(List.of(
                            SettlementConfirmationDto.SettlementDocumentDto.builder().id("settlement-letter").title("Settlement Confirmation Letter").fileFormat("PDF").fileSize("150 KB").downloadUrl("/api/v1/escrow/settlement/" + effSettlementId + "/documents/settlement-letter").build(),
                            SettlementConfirmationDto.SettlementDocumentDto.builder().id("share-transfer-proof").title("Share Transfer Proof (CDSL/NSDL)").fileFormat("PDF").fileSize("220 KB").downloadUrl("/api/v1/escrow/settlement/" + effSettlementId + "/documents/share-transfer-proof").build(),
                            SettlementConfirmationDto.SettlementDocumentDto.builder().id("payment-release").title("Payment Release Confirmation").fileFormat("PDF").fileSize("180 KB").downloadUrl("/api/v1/escrow/settlement/" + effSettlementId + "/documents/payment-release").build(),
                            SettlementConfirmationDto.SettlementDocumentDto.builder().id("escrow-closure").title("Escrow Closure Report").fileFormat("PDF").fileSize("210 KB").downloadUrl("/api/v1/escrow/settlement/" + effSettlementId + "/documents/escrow-closure").build()
                    ))
                    .build();
        }

        throw new ResourceNotFoundException("Escrow / Settlement not found with ID: " + effEscrowId);
    }

    public byte[] downloadSettlementDocument(String settlementId, String docType) {
        SettlementConfirmationDto conf = getSettlementConfirmation(settlementId, settlementId);
        List<String> lines = new ArrayList<>();
        lines.add("ATIRATH GROUP - OFFICIAL SETTLEMENT DOCUMENT");
        lines.add("================================================================");
        lines.add("Document:                " + docType.toUpperCase().replace("-", " "));
        lines.add("Settlement ID:           " + conf.getSettlementId());
        lines.add("Trade Reference:         " + conf.getTradeId());
        lines.add("Escrow Reference:        " + conf.getEscrowId());
        lines.add("Company:                 " + conf.getSettlementDetails().getCompanyName());
        lines.add("Buyer:                   " + conf.getSettlementDetails().getToBuyer());
        lines.add("Seller:                  " + conf.getSettlementDetails().getFromSeller());
        lines.add("Shares Settled:          " + conf.getSettlementDetails().getQuantity() + " @ INR " + conf.getSettlementDetails().getPricePerShare());
        lines.add("Total Trade Value:       INR " + conf.getSettlementDetails().getTotalAmount());
        lines.add("Settlement Reference No: " + conf.getSettlementDetails().getSettlementReferenceNo());
        lines.add("Payment Reference No:    " + conf.getSettlementDetails().getPaymentReferenceNo());
        lines.add("Settlement Date:         " + conf.getSettlementDetails().getSettlementDate());
        lines.add("Status:                  " + conf.getSettlementDetails().getSettlementStatus());
        lines.add("");
        lines.add("Trade Completed. Trust Delivered.");
        return buildSimplePdf(lines);
    }

    private byte[] buildSimplePdf(List<String> lines) {
        StringBuilder stream = new StringBuilder();
        stream.append("BT\n/F1 10 Tf\n14 TL\n40 770 Td\n");
        int count = 0;
        for (String line : lines) {
            if (count >= 48) {
                break;
            }
            String safe = line.replace("₹", "INR ")
                    .replaceAll("[^\\x20-\\x7E]", " ")
                    .replace("\\", "\\\\")
                    .replace("(", "\\(")
                    .replace(")", "\\)");
            stream.append("(").append(safe).append(") Tj T*\n");
            count++;
        }
        stream.append("ET\n");
        byte[] contentBytes = stream.toString().getBytes(StandardCharsets.US_ASCII);

        StringBuilder pdf = new StringBuilder();
        List<Integer> offsets = new ArrayList<>();
        pdf.append("%PDF-1.4\n");

        offsets.add(pdf.length());
        pdf.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");

        offsets.add(pdf.length());
        pdf.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");

        offsets.add(pdf.length());
        pdf.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n");

        offsets.add(pdf.length());
        pdf.append("4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>\nendobj\n");

        offsets.add(pdf.length());
        pdf.append("5 0 obj\n<< /Length ").append(contentBytes.length).append(" >>\nstream\n")
                .append(new String(contentBytes, StandardCharsets.US_ASCII))
                .append("endstream\nendobj\n");

        int xrefOffset = pdf.length();
        pdf.append("xref\n0 6\n0000000000 65535 f \n");
        for (int off : offsets) {
            pdf.append(String.format("%010d 00000 n \n", off));
        }
        pdf.append("trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n").append(xrefOffset).append("\n%%EOF");
        return pdf.toString().getBytes(StandardCharsets.US_ASCII);
    }
}

