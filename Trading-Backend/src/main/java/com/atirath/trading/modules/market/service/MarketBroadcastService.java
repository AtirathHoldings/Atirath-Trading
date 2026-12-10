package com.atirath.trading.modules.market.service;

import com.atirath.trading.config.MarketRawWebSocketHandler;
import com.atirath.trading.modules.auth.repository.UserAccountRepository;
import com.atirath.trading.modules.market.dto.LiveTradeDto;
import com.atirath.trading.modules.market.dto.MarketTickDto;
import com.atirath.trading.modules.market.dto.MarketWebSocketMessage;
import com.atirath.trading.modules.market.dto.OrderBookUpdateDto;
import com.atirath.trading.modules.market.model.MarketCompany;
import com.atirath.trading.modules.market.model.MarketOrder;
import com.atirath.trading.modules.market.repository.MarketCompanyRepository;
import com.atirath.trading.modules.market.repository.MarketOrderRepository;
import com.atirath.trading.modules.market.repository.MarketTradeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class MarketBroadcastService {

    private final SimpMessagingTemplate messagingTemplate;
    private final MarketRawWebSocketHandler rawWebSocketHandler;
    private final MarketCompanyRepository companyRepository;
    private final MarketTradeRepository tradeRepository;
    private final MarketOrderRepository orderRepository;
    private final UserAccountRepository userAccountRepository;

    // Cache of active live prices and real order books
    private final Map<String, MarketTickDto> currentTicks = new ConcurrentHashMap<>();
    private final Map<String, OrderBookUpdateDto> currentOrderBooks = new ConcurrentHashMap<>();

    private static final Map<String, String> ALIAS_MAP = Map.of(
            "AHIL", "ATG-H",
            "ATTL", "ATG-T",
            "FVTPL", "ATG-E",
            "SIEA", "ATG-F",
            "GEML", "ATG-L",
            "TEBPL", "ATG-R"
    );

    @PostConstruct
    public void init() {
        log.info("[MarketBroadcastService] Initializing real-time market service (MANUAL ONLY mode)...");
        try {
            refreshCompanies();
        } catch (Exception e) {
            log.warn("[MarketBroadcastService] Initial companies refresh deferred (will initialize on demand): {}", e.getMessage());
        }
    }

    /**
     * Purges background simulated orders and simulated trades so only actual user manual orders remain.
     */
    public void cleanupSimulatedData() {
        try {
            int cleared = orderRepository.disassociateSimulatedOrders();
            if (cleared > 0) {
                log.info("[MarketBroadcastService] Successfully cleared user linkage from {} simulated orders", cleared);
            }
        } catch (Exception e) {
            log.warn("[MarketBroadcastService] Simulated orders cleanup skipped: {}", e.getMessage());
        }
    }

    public synchronized void refreshCompanies() {
        try {
            List<MarketCompany> companies = companyRepository.findByStatusOrderByCompanyNameAsc("ACTIVE");
            for (MarketCompany comp : companies) {
                String sym = comp.getSymbol().toUpperCase();
                if (!currentTicks.containsKey(sym)) {
                    BigDecimal basePrice = getBasePriceForSymbol(sym);
                    BigDecimal prevClose = switch (sym) {
                        case "ATG-H" -> new BigDecimal("210.00");
                        case "ATG-M" -> basePrice.multiply(new BigDecimal("1.012")).setScale(4, RoundingMode.HALF_UP);
                        case "ATG-L" -> basePrice.multiply(new BigDecimal("1.007")).setScale(4, RoundingMode.HALF_UP);
                        default -> basePrice.multiply(new BigDecimal("0.992")).setScale(4, RoundingMode.HALF_UP);
                    };
                    BigDecimal diff = basePrice.subtract(prevClose);
                    BigDecimal pct = diff.multiply(new BigDecimal("100")).divide(prevClose, 4, RoundingMode.HALF_UP);
                    BigDecimal high = "ATG-H".equals(sym) ? new BigDecimal("250.00") : basePrice.multiply(new BigDecimal("1.015")).setScale(4, RoundingMode.HALF_UP);
                    BigDecimal low = "ATG-H".equals(sym) ? new BigDecimal("208.00") : basePrice.multiply(new BigDecimal("0.985")).setScale(4, RoundingMode.HALF_UP);
                    long vol = "ATG-H".equals(sym) ? 250000L : 35000L;

                    MarketTickDto tick = MarketTickDto.builder()
                            .symbol(sym)
                            .companyId(comp.getCompanyId())
                            .companyName(comp.getCompanyName())
                            .currentPrice(basePrice)
                            .previousClose(prevClose)
                            .priceChange(diff)
                            .priceChangePercentage(pct)
                            .highPrice(high)
                            .lowPrice(low)
                            .volumeShares(vol)
                            .turnoverValue(basePrice.multiply(BigDecimal.valueOf(vol)).setScale(4, RoundingMode.HALF_UP))
                            .timestamp(OffsetDateTime.now())
                            .build();

                    currentTicks.put(sym, tick);
                    generateOrderBook(sym);
                }
            }
            log.info("[MarketBroadcastService] Initialized {} tradable companies in memory cache (MANUAL ORDERS ONLY)", currentTicks.size());
        } catch (Exception e) {
            log.warn("[MarketBroadcastService] Failed to refresh companies from database: {}", e.getMessage());
        }
    }

    private BigDecimal getBasePriceForSymbol(String symbol) {
        return switch (symbol) {
            case "ATG-H" -> new BigDecimal("245.00");
            case "ATG-T" -> new BigDecimal("1240.80");
            case "ATG-E" -> new BigDecimal("312.40");
            case "ATG-F" -> new BigDecimal("580.00");
            case "ATG-L" -> new BigDecimal("425.60");
            case "ATG-M" -> new BigDecimal("189.20");
            case "ATG-R" -> new BigDecimal("765.10");
            default -> new BigDecimal("500.00");
        };
    }

    /**
     * Builds the real 5-depth Order Book directly from active manual orders in PostgreSQL database.
     */
    public OrderBookUpdateDto generateOrderBook(String symbol) {
        if (symbol == null) return null;
        String canonical = ALIAS_MAP.getOrDefault(symbol.trim().toUpperCase(), symbol.trim().toUpperCase());
        MarketCompany comp = companyRepository.findBySymbolIgnoreCase(canonical).orElse(null);
        if (comp == null) return null;

        MarketTickDto tick = currentTicks.get(canonical);
        BigDecimal currentPrice = tick != null ? tick.getCurrentPrice() : getBasePriceForSymbol(canonical);

        // Fetch actual open manual orders from market_orders table
        List<MarketOrder> openOrders = orderRepository.findByCompany_CompanyIdAndStatusInOrderByPlacedAtDesc(
                comp.getCompanyId(), List.of("PENDING", "OPEN", "PARTIALLY_FILLED", "PENDING_MATCH")
        );

        // Group BUY orders by price descending (Highest Bid first)
        Map<BigDecimal, List<MarketOrder>> buyGroups = openOrders.stream()
                .filter(o -> "BUY".equalsIgnoreCase(o.getOrderSide()) && o.getPricePerShare() != null)
                .collect(Collectors.groupingBy(MarketOrder::getPricePerShare));

        List<OrderBookUpdateDto.OrderBookLevelDto> bids = buyGroups.entrySet().stream()
                .sorted(Map.Entry.<BigDecimal, List<MarketOrder>>comparingByKey().reversed())
                .limit(5)
                .map(e -> new OrderBookUpdateDto.OrderBookLevelDto(
                        e.getKey(),
                        e.getValue().stream().mapToLong(o -> o.getQuantity() != null ? o.getQuantity() : 0L).sum(),
                        e.getValue().size()
                ))
                .collect(Collectors.toList());

        // Group SELL orders by price ascending (Lowest Ask first)
        Map<BigDecimal, List<MarketOrder>> sellGroups = openOrders.stream()
                .filter(o -> "SELL".equalsIgnoreCase(o.getOrderSide()) && o.getPricePerShare() != null)
                .collect(Collectors.groupingBy(MarketOrder::getPricePerShare));

        List<OrderBookUpdateDto.OrderBookLevelDto> asks = sellGroups.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .limit(5)
                .map(e -> new OrderBookUpdateDto.OrderBookLevelDto(
                        e.getKey(),
                        e.getValue().stream().mapToLong(o -> o.getQuantity() != null ? o.getQuantity() : 0L).sum(),
                        e.getValue().size()
                ))
                .collect(Collectors.toList());

        BigDecimal spread = BigDecimal.ZERO;
        if (!asks.isEmpty() && !bids.isEmpty()) {
            spread = asks.get(0).getPrice().subtract(bids.get(0).getPrice()).max(BigDecimal.ZERO);
        }

        OrderBookUpdateDto ob = OrderBookUpdateDto.builder()
                .symbol(canonical)
                .companyId(comp.getCompanyId())
                .currentPrice(currentPrice)
                .spread(spread)
                .bids(bids)
                .asks(asks)
                .timestamp(OffsetDateTime.now())
                .build();

        currentOrderBooks.put(canonical, ob);
        return ob;
    }

    /**
     * Broadcasts the updated Order Book whenever a user manually places, cancels, or modifies an order.
     */
    public void broadcastOrderBook(String symbol) {
        if (symbol == null) return;
        String canonical = ALIAS_MAP.getOrDefault(symbol.trim().toUpperCase(), symbol.trim().toUpperCase());
        OrderBookUpdateDto orderBook = generateOrderBook(canonical);
        if (orderBook == null) return;

        messagingTemplate.convertAndSend("/topic/orderbook", orderBook);
        messagingTemplate.convertAndSend("/topic/orderbook/" + canonical, orderBook);
        rawWebSocketHandler.broadcastSymbolEvent(canonical, MarketWebSocketMessage.of("ORDER_BOOK", orderBook));
        log.info("[MarketBroadcastService] Real order book broadcasted for {}: {} bids, {} asks",
                canonical, orderBook.getBids().size(), orderBook.getAsks().size());
    }

    /**
     * Broadcasts an executed trade when counterparty matching/settlement occurs.
     */
    public void broadcastTrade(LiveTradeDto tradeDto) {
        if (tradeDto == null || tradeDto.getSymbol() == null) return;
        String sym = tradeDto.getSymbol().toUpperCase();
        messagingTemplate.convertAndSend("/topic/trades", tradeDto);
        messagingTemplate.convertAndSend("/topic/trades/" + sym, tradeDto);
        rawWebSocketHandler.broadcastSymbolEvent(sym, MarketWebSocketMessage.of("TRADE", tradeDto));
    }

    public List<MarketTickDto> getAllTicks() {
        if (currentTicks.isEmpty()) {
            refreshCompanies();
        }
        return new ArrayList<>(currentTicks.values());
    }

    public MarketTickDto getTick(String symbol) {
        if (symbol == null) return null;
        if (currentTicks.isEmpty()) {
            refreshCompanies();
        }
        String clean = symbol.trim().toUpperCase();
        MarketTickDto tick = currentTicks.get(clean);
        if (tick == null) {
            String canonical = ALIAS_MAP.get(clean);
            if (canonical != null) {
                tick = currentTicks.get(canonical);
            }
        }
        return tick;
    }

    public OrderBookUpdateDto getOrderBook(String symbol) {
        if (symbol == null) return null;
        String clean = symbol.trim().toUpperCase();
        String canonical = ALIAS_MAP.getOrDefault(clean, clean);
        return generateOrderBook(canonical);
    }
}
