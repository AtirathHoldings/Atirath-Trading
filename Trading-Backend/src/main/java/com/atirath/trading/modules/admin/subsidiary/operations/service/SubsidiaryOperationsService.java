package com.atirath.trading.modules.admin.subsidiary.operations.service;

import com.atirath.trading.modules.admin.common.AdminDbQueryHelper;
import com.atirath.trading.modules.admin.model.Dispute;
import com.atirath.trading.modules.admin.model.SupportTicket;
import com.atirath.trading.modules.admin.parent.dto.AdminUserHeaderDto;
import com.atirath.trading.modules.admin.parent.dto.KpiCardDto;
import com.atirath.trading.modules.admin.repository.DisputeRepository;
import com.atirath.trading.modules.admin.repository.SupportTicketRepository;
import com.atirath.trading.modules.admin.subsidiary.operations.dto.*;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Slf4j
@Service
public class SubsidiaryOperationsService {

    private AdminUserHeaderDto adminUser;

    @Autowired(required = false)
    private AdminDbQueryHelper db;

    @Autowired(required = false)
    private DisputeRepository disputeRepository;

    @Autowired(required = false)
    private SupportTicketRepository supportTicketRepository;

    private final List<PendingTradesPageDto.PendingTradeItemDto> customTrades = new CopyOnWriteArrayList<>();
    private final Map<String, TradeDetailDto> tradeDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger tradeCounter = new AtomicInteger(100);

    private final List<PendingTransfersPageDto.PendingTransferItemDto> customTransfers = new CopyOnWriteArrayList<>();
    private final Map<String, TransferDetailDto> transferDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger transferCounter = new AtomicInteger(100);

    private final List<EscrowMonitoringPageDto.EscrowAccountItemDto> customEscrows = new CopyOnWriteArrayList<>();
    private final Map<String, EscrowDetailDto> escrowDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger escrowCounter = new AtomicInteger(100);

    private final Map<String, SettlementDetailDto> settlementDetailsMap = new ConcurrentHashMap<>();

    private final Map<String, FailedTransactionDetailDto> failedDetailsMap = new ConcurrentHashMap<>();

    private final List<ReconciliationPageDto.ReconciliationRecordItemDto> customReconciliations = new CopyOnWriteArrayList<>();
    private final Map<String, ReconciliationDetailDto> reconciliationDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger reconciliationCounter = new AtomicInteger(100);

    private final Map<String, DisputeDetailDto> disputeDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger disputeCounter = new AtomicInteger(100);

    private final Map<String, SupportTicketDetailDto> supportTicketDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger ticketCounter = new AtomicInteger(100);

    @PostConstruct
    public void init() {
        log.info("[SubsidiaryOperationsService] Initialized with live database queries.");
        adminUser = AdminUserHeaderDto.builder()
                .name("Admin User")
                .initials("AD")
                .role("Subsidiary Operations")
                .currentDate(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .unreadNotifications(0)
                .build();
    }

    // ==========================================
    // 1. OPERATIONS DASHBOARD
    // ==========================================
    public OperationsDashboardDto getOperationsDashboard(String company, String dateRange) {
        long tradeCount = db != null ? db.queryLong("SELECT COUNT(*) FROM market_trades") : 0;
        long transferCount = db != null ? db.queryLong("SELECT COUNT(*) FROM share_transfers") : 0;
        long settlementCount = db != null ? db.queryLong("SELECT COUNT(*) FROM settlements") : 0;
        long failedCount = db != null ? db.queryLong("SELECT COUNT(*) FROM escrows WHERE escrow_status IN ('Cancelled', 'REFUNDED', 'FAILED')") : 0;
        long disputeCount = disputeRepository != null ? disputeRepository.count() : 0;
        long ticketCount = supportTicketRepository != null ? supportTicketRepository.count() : 0;
        BigDecimal escrowTotal = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(amount), 0) FROM escrows") : BigDecimal.ZERO;
        BigDecimal escrowOnHold = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(amount), 0) FROM escrows WHERE escrow_status IN ('CREATED', 'Pending Funding', 'Shares Locked')") : BigDecimal.ZERO;

        String escStr = AdminDbQueryHelper.formatCrores(escrowTotal);
        String holdStr = AdminDbQueryHelper.formatCrores(escrowOnHold);

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Trades").value(AdminDbQueryHelper.formatNumber(tradeCount)).change("Executed trades").comparisonText("").trend("positive").icon("repeat").color("blue").build(),
                KpiCardDto.builder().title("Total Transfers").value(String.valueOf(transferCount)).change("Share transfers").comparisonText("").trend("positive").icon("arrow-right-left").color("green").build(),
                KpiCardDto.builder().title("Escrow Value").value(escStr).change("Total escrow").comparisonText("").trend("positive").icon("building").color("yellow").build(),
                KpiCardDto.builder().title("Settlements").value(String.valueOf(settlementCount)).change("Completed").comparisonText("").trend("positive").icon("file-check").color("red").build(),
                KpiCardDto.builder().title("Failed Transactions").value(String.valueOf(failedCount)).change("Cancelled / failed").comparisonText("").trend("negative").icon("alert-circle").color("red").build(),
                KpiCardDto.builder().title("Open Disputes").value(String.valueOf(disputeCount)).change("Active disputes").comparisonText("").trend("negative").icon("headphones").color("blue").build()
        );

        // Volume trend by month
        List<OperationsDashboardDto.VolumeTrendMonthDto> volTrend = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> mRows = db.queryList(
                    "SELECT TO_CHAR(executed_at, 'Mon YY') AS mlabel, DATE_TRUNC('month', executed_at) AS msort, COUNT(*) AS cnt " +
                    "FROM market_trades GROUP BY mlabel, msort ORDER BY msort DESC LIMIT 6"
            );
            Collections.reverse(mRows);
            for (Map<String, Object> r : mRows) {
                volTrend.add(new OperationsDashboardDto.VolumeTrendMonthDto(
                        AdminDbQueryHelper.str(r.get("mlabel")),
                        (int) AdminDbQueryHelper.toLong(r.get("cnt")),
                        (int) transferCount,
                        (int) settlementCount));
            }
        }

        // Donut
        long totalOps = tradeCount + transferCount + settlementCount + failedCount;
        List<OperationsDashboardDto.StatusSliceDto> statusSlices = List.of(
                new OperationsDashboardDto.StatusSliceDto("Trades", totalOps > 0 ? Math.round(tradeCount * 1000000.0 / totalOps) / 10000.0 : 0.0, String.valueOf(tradeCount), "#3b82f6"),
                new OperationsDashboardDto.StatusSliceDto("Transfers", totalOps > 0 ? Math.round(transferCount * 1000000.0 / totalOps) / 10000.0 : 0.0, String.valueOf(transferCount), "#22c55e"),
                new OperationsDashboardDto.StatusSliceDto("Settlements", totalOps > 0 ? Math.round(settlementCount * 1000000.0 / totalOps) / 10000.0 : 0.0, String.valueOf(settlementCount), "#a855f7"),
                new OperationsDashboardDto.StatusSliceDto("Cancelled/Failed", totalOps > 0 ? Math.round(failedCount * 1000000.0 / totalOps) / 10000.0 : 0.0, String.valueOf(failedCount), "#ef4444")
        );

        // Recent Trades
        List<OperationsDashboardDto.RecentTradeItemDto> recentTrades = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT mt.trade_no, mc.company_name, mc.symbol, mt.trade_value, mt.status, mt.executed_at, " +
                    "COALESCE(ip.full_name, ua.email, 'Investor') AS inv " +
                    "FROM market_trades mt JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts ua ON mt.buyer_user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "ORDER BY mt.executed_at DESC LIMIT 8"
            );
            for (Map<String, Object> r : rows) {
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")));
                recentTrades.add(OperationsDashboardDto.RecentTradeItemDto.builder()
                        .tradeId(AdminDbQueryHelper.str(r.get("trade_no")))
                        .company(AdminDbQueryHelper.str(r.get("company_name")))
                        .shareClass(AdminDbQueryHelper.str(r.get("symbol")))
                        .investor(AdminDbQueryHelper.str(r.get("inv")))
                        .value("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_value"))))
                        .status("Executed".equalsIgnoreCase(st) ? "Completed" : st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .date(AdminDbQueryHelper.formatDate(r.get("executed_at")))
                        .build());
            }
        }

        // Recent Transfers
        List<OperationsDashboardDto.RecentTransferItemDto> recentTransfers = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT st.transfer_ref_no, st.quantity, st.status, st.transferred_at, " +
                    "COALESCE(fip.full_name, fua.email, 'From') AS from_p, " +
                    "COALESCE(tip.full_name, tua.email, 'To') AS to_p " +
                    "FROM share_transfers st " +
                    "LEFT JOIN user_accounts fua ON st.from_user_id = fua.user_id LEFT JOIN individual_profiles fip ON fua.user_id = fip.user_id " +
                    "LEFT JOIN user_accounts tua ON st.to_user_id = tua.user_id LEFT JOIN individual_profiles tip ON tua.user_id = tip.user_id " +
                    "ORDER BY st.transferred_at DESC LIMIT 6"
            );
            for (Map<String, Object> r : rows) {
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")));
                recentTransfers.add(OperationsDashboardDto.RecentTransferItemDto.builder()
                        .transferId(AdminDbQueryHelper.str(r.get("transfer_ref_no")))
                        .fromParty(AdminDbQueryHelper.str(r.get("from_p")))
                        .toParty(AdminDbQueryHelper.str(r.get("to_p")))
                        .shares(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))))
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .date(AdminDbQueryHelper.formatDate(r.get("transferred_at")))
                        .build());
            }
        }

        // Escrow summary rows
        List<OperationsDashboardDto.EscrowRowDto> escRows = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT e.escrow_reference, e.amount, e.escrow_status, COALESCE(mc.company_name, 'Atirath Group') AS comp " +
                    "FROM escrows e LEFT JOIN market_trades mt ON e.trade_id = mt.trade_id " +
                    "LEFT JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "ORDER BY e.created_at DESC LIMIT 6"
            );
            for (Map<String, Object> r : rows) {
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("escrow_status")));
                escRows.add(OperationsDashboardDto.EscrowRowDto.builder()
                        .escrowId(AdminDbQueryHelper.str(r.get("escrow_reference")))
                        .company(AdminDbQueryHelper.str(r.get("comp")))
                        .balance("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("amount"))))
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .build());
            }
        }

        // Settlement summary rows
        List<OperationsDashboardDto.SettlementRowDto> settRows = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT s.settlement_reference, COALESCE(mt.trade_no, 'TRD-' || s.trade_id) AS trade_no, s.gross_amount, s.settlement_status " +
                    "FROM settlements s LEFT JOIN market_trades mt ON s.trade_id = mt.trade_id ORDER BY s.settled_at DESC LIMIT 6"
            );
            for (Map<String, Object> r : rows) {
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("settlement_status")));
                settRows.add(OperationsDashboardDto.SettlementRowDto.builder()
                        .settlementId(AdminDbQueryHelper.str(r.get("settlement_reference")))
                        .tradeId(AdminDbQueryHelper.str(r.get("trade_no")))
                        .amount("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("gross_amount"))))
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .build());
            }
        }

        // Failed txns
        List<OperationsDashboardDto.FailedTxnRowDto> failRows = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT escrow_reference, amount, escrow_status FROM escrows WHERE escrow_status IN ('Cancelled', 'REFUNDED', 'FAILED') ORDER BY created_at DESC LIMIT 5"
            );
            for (Map<String, Object> r : rows) {
                failRows.add(new OperationsDashboardDto.FailedTxnRowDto(
                        AdminDbQueryHelper.str(r.get("escrow_reference")),
                        "Escrow",
                        "₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("amount"))),
                        AdminDbQueryHelper.str(r.get("escrow_status"))));
            }
        }

        long pendingOrders = db != null ? db.queryLong("SELECT COUNT(*) FROM market_orders WHERE status IN ('PENDING', 'IN_ESCROW')") : 0;
        List<OperationsDashboardDto.OperationalAlertDto> alerts = List.of(
                new OperationsDashboardDto.OperationalAlertDto("Pending Orders", pendingOrders + " market orders currently open in order book", "Live", "pending"),
                new OperationsDashboardDto.OperationalAlertDto("Escrow Status", escRows.size() + " recent escrow entries active", "Live", "high-value")
        );

        return OperationsDashboardDto.builder()
                .adminUser(adminUser)
                .pageTitle("Operations Dashboard")
                .pageSubtitle("Monitor and manage trading, transfers, escrow, settlement and overall operational activities.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(dateRange != null ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(kpis)
                .operationalAlerts(alerts)
                .transactionVolumeTrend(volTrend)
                .transactionStatus(OperationsDashboardDto.TransactionStatusDonutDto.builder()
                        .totalTransactions(AdminDbQueryHelper.formatNumber(totalOps) + " Total")
                        .slices(statusSlices)
                        .build())
                .recentTrades(recentTrades)
                .recentTransfers(recentTransfers)
                .escrowMonitoring(OperationsDashboardDto.EscrowSummaryWidgetDto.builder()
                        .totalEscrowBalance(escStr)
                        .onHold(holdStr)
                        .accounts(escRows)
                        .build())
                .settlementMonitoring(OperationsDashboardDto.SettlementSummaryWidgetDto.builder()
                        .pendingSettlements((int) db.queryLong("SELECT COUNT(*) FROM escrows WHERE escrow_status NOT IN ('RELEASED', 'Completed', 'Cancelled')"))
                        .avgSettlementTime("T+1 Day")
                        .settlements(settRows)
                        .build())
                .failedTransactions(OperationsDashboardDto.FailedTransactionsWidgetDto.builder()
                        .totalFailed((int) failedCount)
                        .resolutionRate("0%")
                        .transactions(failRows)
                        .build())
                .disputesOverview(OperationsDashboardDto.DisputesOverviewWidgetDto.builder()
                        .openDisputes((int) disputeCount)
                        .resolvedThisQuarter(0)
                        .disputes(List.of())
                        .build())
                .supportTickets(OperationsDashboardDto.SupportTicketsWidgetDto.builder()
                        .openTickets((int) ticketCount)
                        .avgResolutionTime("0 Days")
                        .tickets(List.of())
                        .build())
                .build();
    }

    // ==========================================
    // 2. PENDING TRADES
    // ==========================================
    private List<PendingTradesPageDto.PendingTradeItemDto> loadPendingOrdersFromDb() {
        List<PendingTradesPageDto.PendingTradeItemDto> list = new ArrayList<>(customTrades);
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT mo.order_id, mo.order_no, mo.placed_at, mo.order_side, mo.order_type, mo.quantity, mo.price_per_share, mo.order_value, mo.status, mo.order_source, " +
                    "mc.company_name, mc.symbol, mc.company_code, " +
                    "COALESCE(ip.full_name, cp.company_name, ua.email, 'Investor') AS inv_name " +
                    "FROM market_orders mo " +
                    "JOIN market_companies mc ON mo.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts ua ON mo.user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                    "WHERE mo.status IN ('PENDING', 'IN_ESCROW') " +
                    "ORDER BY mo.placed_at DESC LIMIT 60"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "tr-" + r.get("order_id");
                String ono = AdminDbQueryHelper.str(r.get("order_no"));
                String comp = AdminDbQueryHelper.str(r.get("company_name"));
                String inv = AdminDbQueryHelper.str(r.get("inv_name"));
                String rawSt = AdminDbQueryHelper.str(r.get("status"));
                String uiSt = "IN_ESCROW".equalsIgnoreCase(rawSt) ? "Settlement" : "Approval";
                String dt = AdminDbQueryHelper.formatDate(r.get("placed_at"));
                String side = "SELL".equalsIgnoreCase(AdminDbQueryHelper.str(r.get("order_side"))) ? "Sell" : "Buy";
                String qty = AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity")));
                String val = AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("order_value")));

                list.add(PendingTradesPageDto.PendingTradeItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .tradeId(ono)
                        .tradeDate(dt)
                        .company(comp)
                        .shareClass(AdminDbQueryHelper.str(r.get("symbol")))
                        .investor(inv)
                        .type(side)
                        .qtyOrShares(qty)
                        .value(val)
                        .status(uiSt)
                        .statusTheme("Settlement".equals(uiSt) ? "green" : "orange")
                        .pendingSince("Active")
                        .build());

                tradeDetailsMap.putIfAbsent(id, TradeDetailDto.builder()
                        .id(id)
                        .tradeId(ono)
                        .orderTypeTitle(side + " Order (" + AdminDbQueryHelper.str(r.get("order_type")) + ")")
                        .status(uiSt)
                        .statusTheme("Settlement".equals(uiSt) ? "green" : "orange")
                        .createdInfo("Placed on " + AdminDbQueryHelper.formatDateTime(r.get("placed_at")))
                        .tabs(List.of("Details", "History", "Documents", "Related Transactions"))
                        .activeTab("Details")
                        .type(side)
                        .company(comp)
                        .shareClass(AdminDbQueryHelper.str(r.get("symbol")))
                        .investor(inv)
                        .noOfShares(qty)
                        .pricePerShare("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("price_per_share"))))
                        .totalValue("₹ " + val)
                        .tradeDate(dt)
                        .pendingSince("Open")
                        .settlementDate("-")
                        .complianceReviewStatus("Pending")
                        .riskApprovalStatus("Not Started")
                        .settlementApprovalStatus("Not Started")
                        .isin(AdminDbQueryHelper.str(r.get("company_code")))
                        .orderSource(AdminDbQueryHelper.strOr(r.get("order_source"), "Platform"))
                        .createdBy(inv)
                        .createdOn(AdminDbQueryHelper.formatDateTime(r.get("placed_at")))
                        .remarks("Live market order in " + rawSt + " status")
                        .build());
            }
        }
        return list;
    }

    public PendingTradesPageDto getPendingTradesPage(String company, String tab, String query, String shareClass, String tradeType, String status) {
        List<PendingTradesPageDto.PendingTradeItemDto> all = loadPendingOrdersFromDb();
        long approvalCount = all.stream().filter(t -> "Approval".equalsIgnoreCase(t.getStatus())).count();
        long verCount = all.stream().filter(t -> "Verification".equalsIgnoreCase(t.getStatus())).count();
        long settCount = all.stream().filter(t -> "Settlement".equalsIgnoreCase(t.getStatus())).count();
        long overdueCount = all.stream().filter(t -> "Overdue".equalsIgnoreCase(t.getStatus())).count();
        int total = all.size();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Pending Trades").value(String.valueOf(total)).change("Open orders").comparisonText("").trend("positive").icon("hourglass").color("blue").build(),
                KpiCardDto.builder().title("Awaiting Approval").value(String.valueOf(approvalCount)).change("PENDING orders").comparisonText("").trend("neutral").icon("file-text").color("red").build(),
                KpiCardDto.builder().title("Pending Verification").value(String.valueOf(verCount)).change("Under verification").comparisonText("").trend("neutral").icon("clock").color("orange").build(),
                KpiCardDto.builder().title("Pending Settlement").value(String.valueOf(settCount)).change("IN_ESCROW orders").comparisonText("").trend("positive").icon("building").color("green").build(),
                KpiCardDto.builder().title("Overdue Trades").value(String.valueOf(overdueCount)).change("Past SLA").comparisonText("").trend("negative").icon("alert-triangle").color("red").build()
        );

        PendingTradesPageDto.PendingTradesStatusDonutDto donut = PendingTradesPageDto.PendingTradesStatusDonutDto.builder()
                .totalPendingTrades(total)
                .slices(List.of(
                        new PendingTradesPageDto.TradeStatusSliceDto("Approval", total > 0 ? Math.round(approvalCount * 1000000.0 / total) / 10000.0 : 0.0, (int) approvalCount, "#eab308"),
                        new PendingTradesPageDto.TradeStatusSliceDto("Verification", total > 0 ? Math.round(verCount * 1000000.0 / total) / 10000.0 : 0.0, (int) verCount, "#3b82f6"),
                        new PendingTradesPageDto.TradeStatusSliceDto("Settlement", total > 0 ? Math.round(settCount * 1000000.0 / total) / 10000.0 : 0.0, (int) settCount, "#22c55e"),
                        new PendingTradesPageDto.TradeStatusSliceDto("Overdue", total > 0 ? Math.round(overdueCount * 1000000.0 / total) / 10000.0 : 0.0, (int) overdueCount, "#ef4444")
                )).build();

        List<PendingTradesPageDto.PendingTradeItemDto> filtered = all.stream()
                .filter(t -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!t.getTradeId().toLowerCase().contains(q) &&
                            !t.getCompany().toLowerCase().contains(q) &&
                            !t.getInvestor().toLowerCase().contains(q)) return false;
                    }
                    if (tab != null && !tab.isBlank() && !tab.equalsIgnoreCase("All Pending Trades") && !tab.equalsIgnoreCase("all")) {
                        if (tab.equalsIgnoreCase("Awaiting Approval") && !t.getStatus().equalsIgnoreCase("Approval")) return false;
                        if (tab.equalsIgnoreCase("Pending Verification") && !t.getStatus().equalsIgnoreCase("Verification")) return false;
                        if (tab.equalsIgnoreCase("Pending Settlement") && !t.getStatus().equalsIgnoreCase("Settlement")) return false;
                        if (tab.equalsIgnoreCase("Overdue") && !t.getStatus().equalsIgnoreCase("Overdue")) return false;
                    }
                    if (status != null && !status.isBlank() && !status.equalsIgnoreCase("All Status")) {
                        if (!t.getStatus().equalsIgnoreCase(status)) return false;
                    }
                    return true;
                }).collect(Collectors.toList());

        TradeDetailDto selected = !filtered.isEmpty() ? tradeDetailsMap.get(filtered.get(0).getId()) : null;

        return PendingTradesPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Pending Trades")
                .pageSubtitle("View and process trades pending approval, settlement or additional verification.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(kpis)
                .tabs(List.of("All Pending Trades", "Awaiting Approval", "Pending Verification", "Pending Settlement", "Overdue"))
                .activeTab(tab != null ? tab : "All Pending Trades")
                .companies(List.of("All Companies"))
                .shareClasses(List.of("All Share Classes"))
                .tradeTypes(List.of("All Trade Types", "Buy", "Sell"))
                .statuses(List.of("All Status", "Approval", "Verification", "Settlement", "Overdue"))
                .trades(filtered)
                .totalTrades(filtered.size())
                .currentPage(1)
                .totalPages(Math.max(1, (int) Math.ceil((double) filtered.size() / 10.0)))
                .pageSize(10)
                .pendingTradesByStatus(donut)
                .pendingTradesTrend(List.of())
                .selectedTradeDetail(selected)
                .build();
    }

    public TradeDetailDto getTradeDetail(String id) {
        if (id == null) return null;
        if (!tradeDetailsMap.containsKey(id)) loadPendingOrdersFromDb();
        return tradeDetailsMap.get(id);
    }

    public TradeDetailDto addTrade(AddTradeRequestDto req) {
        int nextNum = tradeCounter.incrementAndGet();
        String id = "tr-c" + nextNum;
        String tid = "TR-NEW-" + nextNum;
        String dt = AdminDbQueryHelper.formatDate(java.time.LocalDate.now());

        customTrades.add(0, PendingTradesPageDto.PendingTradeItemDto.builder()
                .id(id).number(nextNum).tradeId(tid).tradeDate(dt)
                .company(req.getCompany() != null ? req.getCompany() : "Atirath Holdings")
                .shareClass(req.getShareClass() != null ? req.getShareClass() : "Equity")
                .investor(req.getInvestor()).type(req.getType() != null ? req.getType() : "Buy")
                .qtyOrShares(req.getNoOfShares() != null ? req.getNoOfShares() : "0")
                .value(req.getTotalValue() != null ? req.getTotalValue() : "0")
                .status("Approval").statusTheme("orange").pendingSince("0 days").build());

        TradeDetailDto detail = TradeDetailDto.builder()
                .id(id).tradeId(tid).orderTypeTitle((req.getType() != null ? req.getType() : "Buy") + " Order")
                .status("Approval").statusTheme("orange").createdInfo("Created today")
                .tabs(List.of("Details", "History", "Documents", "Related Transactions")).activeTab("Details")
                .type(req.getType() != null ? req.getType() : "Buy").company(req.getCompany()).shareClass(req.getShareClass())
                .investor(req.getInvestor()).noOfShares(req.getNoOfShares()).totalValue(req.getTotalValue()).tradeDate(dt)
                .complianceReviewStatus("Pending").riskApprovalStatus("Not Started").settlementApprovalStatus("Not Started")
                .isin(req.getIsin()).orderSource(req.getOrderSource()).createdBy("Admin User").createdOn(dt).remarks(req.getRemarks()).build();
        tradeDetailsMap.put(id, detail);
        return detail;
    }

    public TradeDetailDto approveTrade(String id) {
        TradeDetailDto detail = getTradeDetail(id);
        if (detail != null) {
            detail.setStatus("Approved");
            detail.setStatusTheme("green");
            detail.setComplianceReviewStatus("Completed");
            detail.setRiskApprovalStatus("Completed");
        }
        return detail;
    }

    public TradeDetailDto rejectTrade(String id) {
        TradeDetailDto detail = getTradeDetail(id);
        if (detail != null) {
            detail.setStatus("Rejected");
            detail.setStatusTheme("red");
            detail.setComplianceReviewStatus("Rejected");
        }
        return detail;
    }

    // ==========================================
    // 3. PENDING TRANSFERS
    // ==========================================
    private List<PendingTransfersPageDto.PendingTransferItemDto> loadTransfersFromDb() {
        List<PendingTransfersPageDto.PendingTransferItemDto> list = new ArrayList<>(customTransfers);
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT st.transfer_id, st.quantity, st.transfer_status, st.transferred_at, " +
                    "mc.company_name, COALESCE(mt.trade_price, 0) AS price, " +
                    "COALESCE(fip.full_name, fua.email, 'From') AS from_p, " +
                    "COALESCE(tip.full_name, tua.email, 'To') AS to_p " +
                    "FROM share_transfers st " +
                    "JOIN market_companies mc ON st.company_id = mc.company_id " +
                    "LEFT JOIN market_trades mt ON st.trade_id = mt.trade_id " +
                    "LEFT JOIN user_accounts fua ON st.from_user_id = fua.user_id LEFT JOIN individual_profiles fip ON fua.user_id = fip.user_id " +
                    "LEFT JOIN user_accounts tua ON st.to_user_id = tua.user_id LEFT JOIN individual_profiles tip ON tua.user_id = tip.user_id " +
                    "ORDER BY st.transferred_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "tf-" + r.get("transfer_id");
                String tref = "TRF-" + r.get("transfer_id");
                String dt = AdminDbQueryHelper.formatDate(r.get("transferred_at"));
                String fromP = AdminDbQueryHelper.str(r.get("from_p"));
                String toP = AdminDbQueryHelper.str(r.get("to_p"));
                long qty = AdminDbQueryHelper.toLong(r.get("quantity"));
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("transfer_status")));

                list.add(PendingTransfersPageDto.PendingTransferItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .transferId(tref)
                        .transferDate(dt)
                        .fromParty(fromP)
                        .toParty(toP)
                        .shares(AdminDbQueryHelper.formatNumber(qty))
                        .shareClass(AdminDbQueryHelper.str(r.get("company_name")))
                        .type("Transfer")
                        .typeTheme("blue")
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .settlementDate(dt)
                        .build());

                BigDecimal price = AdminDbQueryHelper.toBigDecimal(r.get("price"));
                transferDetailsMap.putIfAbsent(id, TransferDetailDto.builder()
                        .id(id)
                        .transferId(tref)
                        .transferTypeTitle("Share Transfer - " + AdminDbQueryHelper.str(r.get("company_name")))
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .createdInfo("Transferred on " + AdminDbQueryHelper.formatDateTime(r.get("transferred_at")))
                        .tabs(List.of("Details", "History", "Documents", "Compliance"))
                        .activeTab("Details")
                        .type("Transfer")
                        .fromParty(fromP)
                        .toParty(toP)
                        .shares(AdminDbQueryHelper.formatNumber(qty))
                        .shareClass(AdminDbQueryHelper.str(r.get("company_name")))
                        .pricePerShare("₹ " + AdminDbQueryHelper.formatInr(price))
                        .totalValue("₹ " + AdminDbQueryHelper.formatInr(price.multiply(BigDecimal.valueOf(qty))))
                        .transferDate(dt)
                        .proposedSettlement(dt)
                        .initiatedDate(dt)
                        .complianceReviewStatus(st)
                        .riskApprovalStatus(st)
                        .finalApprovalStatus(st)
                        .settlementStatus(st)
                        .reason("Trade Settlement Transfer")
                        .remarks("-")
                        .createdBy(fromP)
                        .createdOn(dt)
                        .build());
            }
        }
        return list;
    }

    public PendingTransfersPageDto getPendingTransfersPage(String company, String tab, String query, String shareClass, String transferType, String status) {
        List<PendingTransfersPageDto.PendingTransferItemDto> all = loadTransfersFromDb();
        long completedCount = all.stream().filter(t -> "Completed".equalsIgnoreCase(t.getStatus())).count();
        long pendCount = all.size() - completedCount;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Transfers").value(String.valueOf(all.size())).change("DB records").comparisonText("").trend("positive").icon("file-text").color("blue").build(),
                KpiCardDto.builder().title("Awaiting Approval").value(String.valueOf(pendCount)).change("Pending").comparisonText("").trend("neutral").icon("hourglass").color("red").build(),
                KpiCardDto.builder().title("Completed").value(String.valueOf(completedCount)).change("Settled transfers").comparisonText("").trend("positive").icon("check-circle").color("green").build(),
                KpiCardDto.builder().title("Pending Settlement").value("0").change("Up to date").comparisonText("").trend("positive").icon("building").color("blue").build(),
                KpiCardDto.builder().title("Overdue Transfers").value("0").change("No delays").comparisonText("").trend("positive").icon("alert-triangle").color("red").build()
        );

        TransferDetailDto selected = !all.isEmpty() ? transferDetailsMap.get(all.get(0).getId()) : null;

        return PendingTransfersPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Pending Transfers")
                .pageSubtitle("View and process share transfer requests pending approval, verification or settlement.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(kpis)
                .tabs(List.of("All Transfers", "Awaiting Approval", "Completed"))
                .activeTab(tab != null ? tab : "All Transfers")
                .companies(List.of("All Companies"))
                .shareClasses(List.of("All Share Classes"))
                .transferTypes(List.of("All Transfer Types", "Transfer"))
                .statuses(List.of("All Status", "Completed", "Pending"))
                .transfers(all)
                .totalTransfers(all.size())
                .currentPage(1)
                .totalPages(1)
                .pageSize(10)
                .transfersByStatus(PendingTransfersPageDto.TransfersStatusDonutDto.builder()
                        .totalTransfers(all.size())
                        .slices(List.of(new PendingTransfersPageDto.TransferStatusSliceDto("Completed", all.isEmpty() ? 0 : 100.0, (int) completedCount, "#22c55e")))
                        .build())
                .transfersTrend(List.of())
                .selectedTransferDetail(selected)
                .build();
    }

    public TransferDetailDto getTransferDetail(String id) {
        if (id == null) return null;
        if (!transferDetailsMap.containsKey(id)) loadTransfersFromDb();
        return transferDetailsMap.get(id);
    }

    public TransferDetailDto initiateTransfer(InitiateTransferRequestDto req) {
        int nextNum = transferCounter.incrementAndGet();
        String id = "tf-c" + nextNum;
        String tid = "TF-NEW-" + nextNum;
        String dt = AdminDbQueryHelper.formatDate(java.time.LocalDate.now());
        customTransfers.add(0, PendingTransfersPageDto.PendingTransferItemDto.builder()
                .id(id).number(nextNum).transferId(tid).transferDate(dt)
                .fromParty(req.getFromParty()).toParty(req.getToParty())
                .shares(req.getShares()).shareClass(req.getShareClass())
                .type(req.getType() != null ? req.getType() : "Transfer").typeTheme("gray")
                .status("Approval").statusTheme("orange").settlementDate("-").build());
        TransferDetailDto detail = TransferDetailDto.builder()
                .id(id).transferId(tid).transferTypeTitle("Share Transfer").status("Approval").statusTheme("orange")
                .createdInfo("Created today").tabs(List.of("Details", "History", "Documents", "Compliance")).activeTab("Details")
                .type(req.getType()).fromParty(req.getFromParty()).toParty(req.getToParty()).shares(req.getShares())
                .shareClass(req.getShareClass()).totalValue(req.getTotalValue()).transferDate(dt).reason(req.getReason())
                .remarks(req.getRemarks()).createdBy("Admin User").createdOn(dt).build();
        transferDetailsMap.put(id, detail);
        return detail;
    }

    public TransferDetailDto approveTransfer(String id) {
        TransferDetailDto detail = getTransferDetail(id);
        if (detail != null) { detail.setStatus("Approved"); detail.setStatusTheme("green"); }
        return detail;
    }

    public TransferDetailDto rejectTransfer(String id) {
        TransferDetailDto detail = getTransferDetail(id);
        if (detail != null) { detail.setStatus("Rejected"); detail.setStatusTheme("red"); }
        return detail;
    }

    // ==========================================
    // 4. ESCROW MONITORING
    // ==========================================
    private List<EscrowMonitoringPageDto.EscrowAccountItemDto> loadEscrowsFromDb() {
        List<EscrowMonitoringPageDto.EscrowAccountItemDto> list = new ArrayList<>(customEscrows);
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT e.escrow_id, e.escrow_reference, e.amount, e.escrow_status, e.created_at, e.released_at, " +
                    "COALESCE(mt.trade_no, 'AGR-' || COALESCE(e.agreement_id::text, e.escrow_id::text)) AS trade_ref, " +
                    "COALESCE(mc.company_name, 'Atirath Group') AS comp, " +
                    "COALESCE(mc.symbol, 'Equity') AS sym, " +
                    "COALESCE(bip.full_name, bcp.company_name, bua.email, 'Investor') AS inv_name " +
                    "FROM escrows e " +
                    "LEFT JOIN market_trades mt ON e.trade_id = mt.trade_id " +
                    "LEFT JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts bua ON e.buyer_user_id = bua.user_id " +
                    "LEFT JOIN individual_profiles bip ON bua.user_id = bip.user_id " +
                    "LEFT JOIN corporate_profiles bcp ON bua.user_id = bcp.user_id " +
                    "ORDER BY e.created_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "esc-" + r.get("escrow_id");
                String eref = AdminDbQueryHelper.str(r.get("escrow_reference"));
                String rawSt = AdminDbQueryHelper.str(r.get("escrow_status"));
                String uiSt = "On Hold";
                if ("RELEASED".equalsIgnoreCase(rawSt) || "Completed".equalsIgnoreCase(rawSt)) uiSt = "Released";
                else if ("Funds in Escrow".equalsIgnoreCase(rawSt) || "Shares Locked".equalsIgnoreCase(rawSt) || "Transfer in Progress".equalsIgnoreCase(rawSt)) uiSt = "Pending Release";
                else if ("Cancelled".equalsIgnoreCase(rawSt)) uiSt = "Disputed";

                String amtFmt = AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("amount")));
                String createdDt = AdminDbQueryHelper.formatDate(r.get("created_at"));
                String relDt = r.get("released_at") != null ? AdminDbQueryHelper.formatDate(r.get("released_at")) : "-";
                String comp = AdminDbQueryHelper.str(r.get("comp"));
                String inv = AdminDbQueryHelper.str(r.get("inv_name"));
                String tradeRef = AdminDbQueryHelper.str(r.get("trade_ref"));

                list.add(EscrowMonitoringPageDto.EscrowAccountItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .escrowId(eref)
                        .company(comp)
                        .tradeId(tradeRef)
                        .investor(inv)
                        .shareClass(AdminDbQueryHelper.str(r.get("sym")))
                        .amount(amtFmt)
                        .status(uiSt)
                        .statusTheme(AdminDbQueryHelper.statusTheme(uiSt))
                        .createdOn(createdDt)
                        .expectedRelease(relDt)
                        .build());

                escrowDetailsMap.putIfAbsent(id, EscrowDetailDto.builder()
                        .id(id)
                        .escrowId(eref)
                        .companyTitle(comp)
                        .status(uiSt)
                        .statusTheme(AdminDbQueryHelper.statusTheme(uiSt))
                        .createdInfo("Created on " + AdminDbQueryHelper.formatDateTime(r.get("created_at")))
                        .tabs(List.of("Details", "Transactions", "Compliance", "Related"))
                        .activeTab("Details")
                        .company(comp)
                        .tradeId(tradeRef)
                        .investor(inv)
                        .shareClass(AdminDbQueryHelper.str(r.get("sym")))
                        .amount("₹ " + amtFmt)
                        .createdOn(createdDt)
                        .expectedRelease(relDt)
                        .releasedOn(relDt)
                        .escrowBank("Escrow Ledger")
                        .accountNo(eref)
                        .ifscCode("-")
                        .totalAmount("₹ " + amtFmt)
                        .releasedAmount("Released".equals(uiSt) ? "₹ " + amtFmt : "₹ 0")
                        .onHoldAmount("On Hold".equals(uiSt) ? "₹ " + amtFmt : "₹ 0")
                        .pendingAmount("Pending Release".equals(uiSt) ? "₹ " + amtFmt : "₹ 0")
                        .availableAmount("₹ " + amtFmt)
                        .kycStatus("Verified")
                        .amlCheck("Clear")
                        .sanctionsCheck("Clear")
                        .relatedTrade(tradeRef)
                        .investorProfile(inv)
                        .documentsCount("0 Documents")
                        .build());
            }
        }
        return list;
    }

    public EscrowMonitoringPageDto getEscrowMonitoringPage(String company, String tab, String query, String shareClass, String status) {
        List<EscrowMonitoringPageDto.EscrowAccountItemDto> all = loadEscrowsFromDb();
        BigDecimal totalBal = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(amount), 0) FROM escrows") : BigDecimal.ZERO;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Escrow Balance").value(AdminDbQueryHelper.formatCrores(totalBal)).change(all.size() + " escrows").trend("positive").icon("landmark").color("teal").build()
        );

        List<EscrowMonitoringPageDto.EscrowAccountItemDto> filtered = all.stream()
                .filter(e -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!e.getEscrowId().toLowerCase().contains(q) && !e.getInvestor().toLowerCase().contains(q) && !e.getCompany().toLowerCase().contains(q)) return false;
                    }
                    if (tab != null && !tab.isBlank() && !"all".equalsIgnoreCase(tab) && !"All Escrow Accounts".equalsIgnoreCase(tab)) {
                        String normTab = tab.toLowerCase().replace(" ", "");
                        String normSt = e.getStatus().toLowerCase().replace(" ", "");
                        if (!normSt.contains(normTab)) return false;
                    }
                    return true;
                }).collect(Collectors.toList());

        EscrowDetailDto selected = !filtered.isEmpty() ? escrowDetailsMap.get(filtered.get(0).getId()) : null;

        return EscrowMonitoringPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Escrow Monitoring")
                .pageSubtitle("Monitor escrow accounts, releases and hold statuses.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(kpis)
                .tabs(List.of("All", "On Hold", "Pending Release", "Released", "Disputed"))
                .activeTab(tab != null ? tab : "All")
                .companies(List.of("All Companies"))
                .shareClasses(List.of("All Share Classes"))
                .statuses(List.of("All Status", "Released", "Pending Release", "On Hold", "Disputed"))
                .balanceTrend(List.of())
                .statusDistribution(EscrowMonitoringPageDto.EscrowStatusDonutDto.builder().totalBalance(AdminDbQueryHelper.formatCrores(totalBal)).slices(List.of()).build())
                .accounts(filtered)
                .totalAccounts(filtered.size())
                .currentPage(1)
                .totalPages(Math.max(1, (int) Math.ceil(filtered.size() / 10.0)))
                .pageSize(10)
                .upcomingReleases(List.of())
                .escrowExceptions(List.of())
                .selectedEscrowDetail(selected)
                .build();
    }

    public EscrowDetailDto getEscrowDetail(String id) {
        if (id == null) return null;
        if (!escrowDetailsMap.containsKey(id)) loadEscrowsFromDb();
        return escrowDetailsMap.get(id);
    }

    public EscrowDetailDto createEscrow(CreateEscrowRequestDto req) {
        int nextNum = escrowCounter.incrementAndGet();
        String id = "esc-c" + nextNum;
        String eid = "ESC-NEW-" + nextNum;
        String dt = AdminDbQueryHelper.formatDate(java.time.LocalDate.now());
        customEscrows.add(0, EscrowMonitoringPageDto.EscrowAccountItemDto.builder()
                .id(id).number(nextNum).escrowId(eid).company(req.getCompany()).tradeId(req.getTradeId())
                .investor(req.getInvestor()).shareClass(req.getShareClass()).amount(req.getAmount())
                .status("On Hold").statusTheme("orange").createdOn(dt).expectedRelease(req.getExpectedRelease()).build());
        EscrowDetailDto detail = EscrowDetailDto.builder()
                .id(id).escrowId(eid).companyTitle(req.getCompany()).status("On Hold").statusTheme("orange")
                .company(req.getCompany()).tradeId(req.getTradeId()).investor(req.getInvestor()).amount(req.getAmount())
                .escrowBank(req.getEscrowBank()).accountNo(req.getAccountNo()).ifscCode(req.getIfscCode()).build();
        escrowDetailsMap.put(id, detail);
        return detail;
    }

    public EscrowDetailDto releaseEscrowFunds(String id) {
        EscrowDetailDto d = getEscrowDetail(id);
        if (d != null) { d.setStatus("Released"); d.setStatusTheme("green"); }
        return d;
    }

    public EscrowDetailDto placeEscrowHold(String id) {
        EscrowDetailDto d = getEscrowDetail(id);
        if (d != null) { d.setStatus("On Hold"); d.setStatusTheme("orange"); }
        return d;
    }

    // ==========================================
    // 5. SETTLEMENT MONITORING
    // ==========================================
    private List<SettlementMonitoringPageDto.SettlementItemDto> loadSettlementsFromDb() {
        List<SettlementMonitoringPageDto.SettlementItemDto> list = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT s.settlement_id, s.settlement_reference, s.gross_amount, s.charges_amount, s.net_amount, s.settlement_status, s.settled_at, s.created_at, " +
                    "COALESCE(mt.trade_no, 'TRD-' || s.trade_id) AS trade_no, " +
                    "COALESCE(mc.company_name, 'Atirath Group') AS comp, COALESCE(mc.symbol, 'Equity') AS sym, " +
                    "COALESCE(bip.full_name, bua.email, 'Investor') AS inv_name " +
                    "FROM settlements s " +
                    "LEFT JOIN market_trades mt ON s.trade_id = mt.trade_id " +
                    "LEFT JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts bua ON s.buyer_user_id = bua.user_id " +
                    "LEFT JOIN individual_profiles bip ON bua.user_id = bip.user_id " +
                    "ORDER BY s.settled_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "set-" + r.get("settlement_id");
                String sref = AdminDbQueryHelper.str(r.get("settlement_reference"));
                String tno = AdminDbQueryHelper.str(r.get("trade_no"));
                String comp = AdminDbQueryHelper.str(r.get("comp"));
                String inv = AdminDbQueryHelper.str(r.get("inv_name"));
                String rawSt = AdminDbQueryHelper.str(r.get("settlement_status"));
                String st = "COMPLETED".equalsIgnoreCase(rawSt) ? "Settled" : AdminDbQueryHelper.toDisplayStatus(rawSt);
                String amt = AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("gross_amount")));
                String dt = AdminDbQueryHelper.formatDate(r.get("settled_at"));

                list.add(SettlementMonitoringPageDto.SettlementItemDto.builder()
                        .id(id).number(idx++).settlementId(sref).tradeId(tno).company(comp).investor(inv)
                        .shareClass(AdminDbQueryHelper.str(r.get("sym"))).amount(amt).settlementDate(dt)
                        .status(st).statusTheme(AdminDbQueryHelper.statusTheme(st)).build());

                settlementDetailsMap.putIfAbsent(id, SettlementDetailDto.builder()
                        .id(id).settlementId(sref).tradeSettlementTitle("Trade Settlement - " + comp)
                        .status(st).statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .createdInfo("Settled on " + AdminDbQueryHelper.formatDateTime(r.get("settled_at")))
                        .tabs(List.of("Details", "Steps", "Payment", "Documents")).activeTab("Details")
                        .tradeId(tno).company(comp).investor(inv).shareClass(AdminDbQueryHelper.str(r.get("sym")))
                        .amount("₹ " + amt).settlementDate(dt).expectedDate(dt).settlementBank("Escrow Ledger")
                        .referenceNo(sref).createdBy("Settlement Engine").createdOn(AdminDbQueryHelper.formatDate(r.get("created_at")))
                        .steps(List.of())
                        .paymentMode("Escrow").utrNo(sref).paymentDate(dt)
                        .amountReceived("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("net_amount"))))
                        .expectedAmount("₹ " + amt).remarks("Charges: ₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("charges_amount"))))
                        .attachmentsCount("0")
                        .build());
            }
        }
        return list;
    }

    public SettlementMonitoringPageDto getSettlementMonitoringPage(String company, String tab, String query, String shareClass, String status) {
        List<SettlementMonitoringPageDto.SettlementItemDto> all = loadSettlementsFromDb();
        SettlementDetailDto selected = !all.isEmpty() ? settlementDetailsMap.get(all.get(0).getId()) : null;

        return SettlementMonitoringPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Settlement Monitoring")
                .pageSubtitle("Monitor trade settlements, payout cycles and settlement status.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(List.of(KpiCardDto.builder().title("Total Settlements").value(String.valueOf(all.size())).change("Settled").trend("positive").icon("file-check").color("green").build()))
                .tabs(List.of("All Settlements", "Settled", "Pending", "Failed"))
                .activeTab(tab != null ? tab : "All Settlements")
                .companies(List.of("All Companies"))
                .shareClasses(List.of("All Share Classes"))
                .statuses(List.of("All Status", "Settled", "Pending", "Failed"))
                .volumeTrend(List.of())
                .statusDistribution(SettlementMonitoringPageDto.SettlementStatusDonutDto.builder().totalSettlements(all.size()).slices(List.of()).build())
                .settlements(all)
                .totalSettlements(all.size())
                .currentPage(1)
                .totalPages(1)
                .pageSize(10)
                .upcomingSettlements(List.of())
                .failedSettlements(List.of())
                .selectedSettlementDetail(selected)
                .build();
    }

    public SettlementDetailDto getSettlementDetail(String id) {
        if (id == null) return null;
        if (!settlementDetailsMap.containsKey(id)) loadSettlementsFromDb();
        return settlementDetailsMap.get(id);
    }

    public SettlementDetailDto markSettlementSettled(String id) {
        SettlementDetailDto d = getSettlementDetail(id);
        if (d != null) { d.setStatus("Settled"); d.setStatusTheme("green"); }
        return d;
    }

    public SettlementDetailDto markSettlementFailed(String id) {
        SettlementDetailDto d = getSettlementDetail(id);
        if (d != null) { d.setStatus("Failed"); d.setStatusTheme("red"); }
        return d;
    }

    // ==========================================
    // 6. FAILED TRANSACTIONS
    // ==========================================
    public FailedTransactionsPageDto getFailedTransactionsPage(String company, String tab, String query, String transactionType, String failureReason) {
        List<FailedTransactionsPageDto.FailedTransactionItemDto> list = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT e.escrow_id, e.escrow_reference, e.amount, e.escrow_status, e.created_at, " +
                    "COALESCE(mc.company_name, 'Atirath Group') AS comp, " +
                    "COALESCE(bip.full_name, bua.email, 'Investor') AS inv " +
                    "FROM escrows e LEFT JOIN market_trades mt ON e.trade_id = mt.trade_id " +
                    "LEFT JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts bua ON e.buyer_user_id = bua.user_id " +
                    "LEFT JOIN individual_profiles bip ON bua.user_id = bip.user_id " +
                    "WHERE e.escrow_status IN ('Cancelled', 'REFUNDED', 'FAILED') ORDER BY e.created_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "ft-" + r.get("escrow_id");
                String eref = AdminDbQueryHelper.str(r.get("escrow_reference"));
                String amt = AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("amount")));
                String reason = AdminDbQueryHelper.str(r.get("escrow_status"));
                String dt = AdminDbQueryHelper.formatDateTime(r.get("created_at"));

                list.add(FailedTransactionsPageDto.FailedTransactionItemDto.builder()
                        .id(id).number(idx++).transactionId(eref).type("Escrow").typeTheme("red")
                        .company(AdminDbQueryHelper.str(r.get("comp"))).investor(AdminDbQueryHelper.str(r.get("inv")))
                        .amount(amt).failureReason(reason).failureReasonTheme("red")
                        .failedOn(dt).retryStatus("Closed").retryStatusTheme("gray").build());

                failedDetailsMap.putIfAbsent(id, FailedTransactionDetailDto.builder()
                        .id(id).transactionId(eref).transactionTypeTitle("Escrow Cancelled/Failed").createdInfo("Failed on " + dt)
                        .status("Failed").statusTheme("red").tabs(List.of("Details", "Error Logs", "Retry History")).activeTab("Details")
                        .type("Escrow").company(AdminDbQueryHelper.str(r.get("comp"))).investor(AdminDbQueryHelper.str(r.get("inv")))
                        .totalValue("₹ " + amt).failureReason(reason).failedOn(dt).retryStatus("Closed").build());
            }
        }

        FailedTransactionDetailDto selected = !list.isEmpty() ? failedDetailsMap.get(list.get(0).getId()) : null;

        return FailedTransactionsPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Failed Transactions")
                .pageSubtitle("Review cancelled or failed transactions and retry statuses.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(List.of(KpiCardDto.builder().title("Total Failed").value(String.valueOf(list.size())).change("DB cancelled escrows").trend("negative").icon("alert-triangle").color("red").build()))
                .tabs(List.of("All Failed", "Escrow", "Trade", "Settlement"))
                .activeTab(tab != null ? tab : "All Failed")
                .companies(List.of("All Companies"))
                .transactionTypes(List.of("All Types", "Escrow", "Trade", "Settlement"))
                .failureReasons(List.of("All Reasons", "Cancelled"))
                .transactions(list)
                .totalTransactions(list.size())
                .currentPage(1)
                .totalPages(1)
                .pageSize(10)
                .failedTransactionsByType(FailedTransactionsPageDto.FailedTypesDonutDto.builder().totalFailed(String.valueOf(list.size())).slices(List.of()).build())
                .failureReasonsDistribution(List.of())
                .failedTransactionsTrend(List.of())
                .selectedTransactionDetail(selected)
                .build();
    }

    public FailedTransactionDetailDto getFailedTransactionDetail(String id) {
        if (id == null) return null;
        if (!failedDetailsMap.containsKey(id)) getFailedTransactionsPage(null, null, null, null, null);
        return failedDetailsMap.get(id);
    }

    public FailedTransactionDetailDto retryFailedTransaction(String id) {
        FailedTransactionDetailDto d = getFailedTransactionDetail(id);
        if (d != null) { d.setRetryStatus("Retry Scheduled"); }
        return d;
    }

    public FailedTransactionDetailDto cancelFailedTransaction(String id) {
        FailedTransactionDetailDto d = getFailedTransactionDetail(id);
        if (d != null) { d.setStatus("Cancelled"); }
        return d;
    }

    // ==========================================
    // 7. RECONCILIATION
    // ==========================================
    public ReconciliationPageDto getReconciliationPage(String company, String tab, String query, String recordType, String status) {
        List<ReconciliationPageDto.ReconciliationRecordItemDto> list = new ArrayList<>(customReconciliations);
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT s.settlement_id, s.settlement_reference, s.gross_amount, s.net_amount, s.charges_amount, s.settled_at, " +
                    "COALESCE(e.amount, s.gross_amount) AS escrow_amt, COALESCE(mc.company_name, 'Atirath Group') AS comp " +
                    "FROM settlements s LEFT JOIN escrows e ON s.escrow_id = e.escrow_id " +
                    "LEFT JOIN market_trades mt ON s.trade_id = mt.trade_id LEFT JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "ORDER BY s.settled_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "rec-" + r.get("settlement_id");
                String sref = AdminDbQueryHelper.str(r.get("settlement_reference"));
                BigDecimal exp = AdminDbQueryHelper.toBigDecimal(r.get("escrow_amt"));
                BigDecimal act = AdminDbQueryHelper.toBigDecimal(r.get("gross_amount"));
                BigDecimal var = act.subtract(exp);
                String st = var.compareTo(BigDecimal.ZERO) == 0 ? "Matched" : "Exception";
                String dt = AdminDbQueryHelper.formatDate(r.get("settled_at"));

                list.add(ReconciliationPageDto.ReconciliationRecordItemDto.builder()
                        .id(id).number(idx++).recordId("REC-" + r.get("settlement_id")).recordType("Settlement")
                        .recordTypeTheme("blue").referenceId(sref).company(AdminDbQueryHelper.str(r.get("comp")))
                        .expectedAmount(AdminDbQueryHelper.formatInr(exp)).actualAmount(AdminDbQueryHelper.formatInr(act))
                        .variance(AdminDbQueryHelper.formatInr(var)).varianceTheme("Matched".equals(st) ? "green" : "red")
                        .status(st).statusTheme("Matched".equals(st) ? "green" : "red").reconciledOn(dt).build());

                reconciliationDetailsMap.putIfAbsent(id, ReconciliationDetailDto.builder()
                        .id(id).reconciliationId("REC-" + r.get("settlement_id")).reconciliationTitle("Settlement Reconciliation - " + sref)
                        .createdInfo("Reconciled on " + dt).status(st).statusTheme("Matched".equals(st) ? "green" : "red")
                        .tabs(List.of("Details", "Breakdown", "History")).activeTab("Details")
                        .type("Settlement").period(dt).company(AdminDbQueryHelper.str(r.get("comp")))
                        .dataSources("Escrows & Settlements").totalRecords(1).matchedRecords("Matched".equals(st) ? 1 : 0)
                        .unmatchedRecords("Matched".equals(st) ? 0 : 1).underReview(0).exceptions(0)
                        .startedOn(dt).completedOn(dt).createdBy("System").remarks("Automated DB match").build());
            }
        }

        long matchedCount = list.stream().filter(r -> "Matched".equalsIgnoreCase(r.getStatus())).count();
        ReconciliationDetailDto selected = !list.isEmpty() ? reconciliationDetailsMap.get(list.get(0).getId()) : null;

        return ReconciliationPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Reconciliation")
                .pageSubtitle("Reconcile escrow balances, trades and settlement payouts.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(List.of(
                        KpiCardDto.builder().title("Total Records").value(String.valueOf(list.size())).change("Checked").trend("positive").icon("file-text").color("blue").build(),
                        KpiCardDto.builder().title("Matched").value(String.valueOf(matchedCount)).change("100% matched").trend("positive").icon("check-circle").color("green").build()
                ))
                .reconciliationTrend(List.of())
                .statusDistribution(ReconciliationPageDto.ReconciliationStatusDonutDto.builder().totalRecords(String.valueOf(list.size())).slices(List.of()).build())
                .tabs(List.of("All Records", "Matched", "Exceptions"))
                .activeTab(tab != null ? tab : "All Records")
                .companies(List.of("All Companies"))
                .recordTypes(List.of("All Types", "Settlement"))
                .statuses(List.of("All Status", "Matched", "Exception"))
                .records(list)
                .totalRecords(list.size())
                .currentPage(1)
                .totalPages(1)
                .pageSize(10)
                .varianceByRecordType(List.of())
                .topReconciliationExceptions(List.of())
                .selectedReconciliationDetail(selected)
                .build();
    }

    public ReconciliationDetailDto getReconciliationDetail(String id) {
        if (id == null) return null;
        if (!reconciliationDetailsMap.containsKey(id)) getReconciliationPage(null, null, null, null, null);
        return reconciliationDetailsMap.get(id);
    }

    public ReconciliationDetailDto runReconciliation(RunReconciliationRequestDto req) {
        int nextNum = reconciliationCounter.incrementAndGet();
        String id = "rec-" + nextNum;
        String dt = AdminDbQueryHelper.formatDate(java.time.LocalDate.now());
        ReconciliationDetailDto detail = ReconciliationDetailDto.builder()
                .id(id).reconciliationId("REC-" + nextNum).reconciliationTitle("Manual Reconciliation - " + req.getCompany())
                .status("Matched").statusTheme("green").type(req.getType()).period(req.getPeriod()).company(req.getCompany())
                .dataSources(req.getDataSources()).startedOn(dt).completedOn(dt).createdBy("Admin User").remarks(req.getRemarks()).build();
        reconciliationDetailsMap.put(id, detail);
        return detail;
    }

    public ReconciliationDetailDto approveReconciliation(String id) {
        ReconciliationDetailDto d = getReconciliationDetail(id);
        if (d != null) { d.setStatus("Approved"); d.setStatusTheme("green"); }
        return d;
    }

    public ReconciliationDetailDto rejectReconciliation(String id) {
        ReconciliationDetailDto d = getReconciliationDetail(id);
        if (d != null) { d.setStatus("Rejected"); d.setStatusTheme("red"); }
        return d;
    }

    public ReconciliationDetailDto markReconciliationReviewed(String id) {
        ReconciliationDetailDto d = getReconciliationDetail(id);
        if (d != null) { d.setStatus("Reviewed"); d.setStatusTheme("blue"); }
        return d;
    }

    // ==========================================
    // 8. DISPUTES
    // ==========================================
    private final List<DisputesPageDto.DisputeItemDto> customDisputes = new CopyOnWriteArrayList<>();

    public DisputesPageDto getDisputesPage(String company, String tab, String query, String disputeType, String status, String priority) {
        List<DisputesPageDto.DisputeItemDto> list = new ArrayList<>(customDisputes);
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT d.dispute_id, d.dispute_reference, d.dispute_category, d.trade_id, d.disputed_amount, d.priority, d.status, d.created_at, " +
                    "COALESCE(ip.full_name, ua.email, 'User') AS raised_by " +
                    "FROM disputes d LEFT JOIN user_accounts ua ON d.raised_by_user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id ORDER BY d.created_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "disp-" + r.get("dispute_id");
                String dt = AdminDbQueryHelper.formatDate(r.get("created_at"));
                list.add(DisputesPageDto.DisputeItemDto.builder()
                        .id(id).number(idx++).disputeId(AdminDbQueryHelper.str(r.get("dispute_reference")))
                        .type(AdminDbQueryHelper.strOr(r.get("dispute_category"), "Trade Dispute")).typeTheme("red")
                        .relatedId(r.get("trade_id") != null ? "TRD-" + r.get("trade_id") : "-")
                        .investorOrCounterparty(AdminDbQueryHelper.str(r.get("raised_by")))
                        .amount(AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("disputed_amount"))))
                        .priority(AdminDbQueryHelper.strOr(r.get("priority"), "Medium")).priorityTheme("orange")
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")))).statusTheme("blue")
                        .raisedOn(dt).targetResolution("-").build());
            }
        }
        return DisputesPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Disputes")
                .pageSubtitle("Manage and resolve trade, payment and settlement disputes.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(List.of(KpiCardDto.builder().title("Total Disputes").value(String.valueOf(list.size())).change("From DB").trend("neutral").icon("alert-triangle").color("red").build()))
                .avgResolutionTime("0 Days").avgResolutionTimeChange("0%")
                .tabs(List.of("All Disputes", "Open", "In Progress", "Resolved"))
                .activeTab(tab != null ? tab : "All Disputes")
                .companies(List.of("All Companies")).disputeTypes(List.of("All Types")).statuses(List.of("All Status")).priorities(List.of("All Priority"))
                .disputes(list).totalDisputes(list.size()).currentPage(1).totalPages(1).pageSize(10)
                .disputesByType(DisputesPageDto.DisputesTypeDonutDto.builder().totalDisputes(String.valueOf(list.size())).slices(List.of()).build())
                .disputesByStatus(List.of()).disputesTrend(List.of())
                .selectedDisputeDetail(null)
                .build();
    }

    public DisputeDetailDto getDisputeDetail(String id) {
        return disputeDetailsMap.get(id);
    }

    public DisputeDetailDto raiseDispute(RaiseDisputeRequestDto req) {
        int nextNum = disputeCounter.incrementAndGet();
        String id = "disp-" + nextNum;
        String did = "DSP-" + nextNum;
        String dt = AdminDbQueryHelper.formatDate(java.time.LocalDate.now());
        customDisputes.add(0, DisputesPageDto.DisputeItemDto.builder()
                .id(id).number(nextNum).disputeId(did).type(req.getType() != null ? req.getType() : "Trade Dispute").typeTheme("red")
                .relatedId(req.getRelatedId()).investorOrCounterparty(req.getInvestor()).amount(req.getAmount())
                .priority(req.getPriority() != null ? req.getPriority() : "Medium").priorityTheme("orange")
                .status("Open").statusTheme("blue").raisedOn(dt).targetResolution(req.getTargetResolution()).build());
        DisputeDetailDto detail = DisputeDetailDto.builder()
                .id(id).disputeId(did).disputeTypeTitle(req.getType()).status("Open").statusTheme("red")
                .type(req.getType()).relatedTradeId(req.getRelatedId()).investor(req.getInvestor())
                .counterparty(req.getCounterparty()).amount(req.getAmount()).priority(req.getPriority())
                .description(req.getDescription()).build();
        disputeDetailsMap.put(id, detail);
        return detail;
    }

    public DisputeDetailDto resolveDispute(String id) {
        DisputeDetailDto d = disputeDetailsMap.get(id);
        if (d != null) { d.setStatus("Resolved"); d.setStatusTheme("green"); }
        return d;
    }

    public DisputeDetailDto escalateDispute(String id) {
        DisputeDetailDto d = disputeDetailsMap.get(id);
        if (d != null) { d.setStatus("Escalated"); d.setStatusTheme("red"); }
        return d;
    }

    public DisputeDetailDto addDisputeNote(String id, String note) {
        return disputeDetailsMap.get(id);
    }

    // ==========================================
    // 9. SUPPORT TICKETS
    // ==========================================
    private final List<SupportTicketsPageDto.TicketItemDto> customTickets = new CopyOnWriteArrayList<>();

    public SupportTicketsPageDto getSupportTicketsPage(String company, String tab, String query, String category, String priority, String status) {
        List<SupportTicketsPageDto.TicketItemDto> list = new ArrayList<>(customTickets);
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT t.ticket_id, t.ticket_number, t.subject, t.category, t.priority, t.status, t.created_at, " +
                    "COALESCE(ip.full_name, ua.email, 'User') AS raised_by " +
                    "FROM support_tickets t LEFT JOIN user_accounts ua ON t.user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id ORDER BY t.created_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                list.add(SupportTicketsPageDto.TicketItemDto.builder()
                        .id("tk-" + r.get("ticket_id")).number(idx++).ticketId(AdminDbQueryHelper.str(r.get("ticket_number")))
                        .subject(AdminDbQueryHelper.str(r.get("subject"))).category(AdminDbQueryHelper.str(r.get("category"))).categoryTheme("blue")
                        .company("Atirath Group").raisedBy(AdminDbQueryHelper.str(r.get("raised_by")))
                        .priority(AdminDbQueryHelper.str(r.get("priority"))).priorityTheme("orange")
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")))).statusTheme("blue")
                        .raisedOn(AdminDbQueryHelper.formatDate(r.get("created_at"))).expectedResolution("-").build());
            }
        }
        return SupportTicketsPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Support Tickets")
                .pageSubtitle("Manage operational support requests and SLAs.")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(List.of(KpiCardDto.builder().title("Total Tickets").value(String.valueOf(list.size())).change("From DB").trend("neutral").icon("headphones").color("blue").build()))
                .avgResolutionTime("0 Days").avgResolutionTimeChange("0%")
                .tabs(List.of("All Tickets", "Open", "In Progress", "Resolved"))
                .activeTab(tab != null ? tab : "All Tickets")
                .companies(List.of("All Companies")).categories(List.of("All Categories")).priorities(List.of("All Priority")).statuses(List.of("All Status"))
                .tickets(list).totalTickets(list.size()).currentPage(1).totalPages(1).pageSize(10)
                .ticketsByCategory(SupportTicketsPageDto.TicketsCategoryDonutDto.builder().totalTickets(String.valueOf(list.size())).slices(List.of()).build())
                .ticketsByStatus(List.of()).ticketsTrend(List.of())
                .selectedTicketDetail(null)
                .build();
    }

    public SupportTicketDetailDto getSupportTicketDetail(String id) {
        return supportTicketDetailsMap.get(id);
    }

    public SupportTicketDetailDto createSupportTicket(CreateTicketRequestDto req) {
        int nextNum = ticketCounter.incrementAndGet();
        String id = "tk-" + nextNum;
        String tid = "TKT-" + nextNum;
        String dt = AdminDbQueryHelper.formatDate(java.time.LocalDate.now());
        customTickets.add(0, SupportTicketsPageDto.TicketItemDto.builder()
                .id(id).number(nextNum).ticketId(tid).subject(req.getSubject()).category(req.getCategory()).categoryTheme("blue")
                .company(req.getCompany()).raisedBy(req.getRaisedBy()).priority(req.getPriority()).priorityTheme("orange")
                .status("Open").statusTheme("blue").raisedOn(dt).expectedResolution("-").build());
        SupportTicketDetailDto detail = SupportTicketDetailDto.builder()
                .id(id).ticketId(tid).subject(req.getSubject()).status("Open").statusTheme("blue")
                .category(req.getCategory()).company(req.getCompany()).raisedBy(req.getRaisedBy())
                .priority(req.getPriority()).description(req.getDescription()).build();
        supportTicketDetailsMap.put(id, detail);
        return detail;
    }

    public SupportTicketDetailDto resolveSupportTicket(String id) {
        SupportTicketDetailDto d = supportTicketDetailsMap.get(id);
        if (d != null) { d.setStatus("Resolved"); d.setStatusTheme("green"); }
        return d;
    }

    public SupportTicketDetailDto escalateSupportTicket(String id) {
        SupportTicketDetailDto d = supportTicketDetailsMap.get(id);
        if (d != null) { d.setStatus("Escalated"); d.setStatusTheme("red"); }
        return d;
    }

    public SupportTicketDetailDto assignSupportTicket(String id, String assignee) {
        SupportTicketDetailDto d = supportTicketDetailsMap.get(id);
        if (d != null) { d.setAssignedTo(assignee); }
        return d;
    }

    public SupportTicketDetailDto updateTicketStatus(String id, String status) {
        SupportTicketDetailDto d = supportTicketDetailsMap.get(id);
        if (d != null) {
            String st = AdminDbQueryHelper.toDisplayStatus(status);
            d.setStatus(st);
            d.setStatusTheme(AdminDbQueryHelper.statusTheme(st));
        }
        return d;
    }

    public SupportTicketDetailDto assignTicket(String id, String assignee) {
        return assignSupportTicket(id, assignee);
    }
}
