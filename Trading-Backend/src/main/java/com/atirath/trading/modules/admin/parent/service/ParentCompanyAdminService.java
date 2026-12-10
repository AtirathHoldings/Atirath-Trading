package com.atirath.trading.modules.admin.parent.service;

import com.atirath.trading.modules.admin.common.AdminDbQueryHelper;
import com.atirath.trading.modules.admin.parent.dto.*;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ParentCompanyAdminService {

    private AdminUserHeaderDto adminHeader;

    @Autowired(required = false)
    private AdminDbQueryHelper db;

    @Autowired(required = false)
    private com.atirath.trading.modules.market.repository.MarketCompanyRepository marketCompanyRepository;
    @Autowired(required = false)
    private com.atirath.trading.modules.auth.repository.UserAccountRepository userAccountRepository;
    @Autowired(required = false)
    private com.atirath.trading.modules.market.repository.MarketTradeRepository marketTradeRepository;
    @Autowired(required = false)
    private com.atirath.trading.modules.market.repository.EscrowRepository escrowRepository;

    private final List<SubsidiarySummaryDto> customSubsidiaries = new CopyOnWriteArrayList<>();
    private final Map<String, SubsidiaryDetailDto> subsidiaryDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger subsidiaryCounter = new AtomicInteger(100);

    private final List<GroupShareholdersPageDto.ShareholderItemDto> customShareholders = new CopyOnWriteArrayList<>();
    private final AtomicInteger shareholderCounter = new AtomicInteger(100);

    private final List<EscrowSettlementGroupPageDto.EscrowTransactionItemDto> customEscrowTransactions = new CopyOnWriteArrayList<>();
    private final AtomicInteger escrowCounter = new AtomicInteger(100);

    private final List<ApprovalsPageDto.ApprovalItemDto> customApprovalsList = new CopyOnWriteArrayList<>();
    private final Map<String, ApprovalDetailDto> approvalDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger approvalCounter = new AtomicInteger(100);

    private final List<ExternalInvestorRequestsPageDto.InvestorRequestItemDto> customInvestorRequests = new CopyOnWriteArrayList<>();
    private final Map<String, InvestorRequestDetailDto> investorDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger investorCounter = new AtomicInteger(100);

    @PostConstruct
    public void init() {
        log.info("[ParentCompanyAdminService] Initialized with live database queries.");
        adminHeader = AdminUserHeaderDto.builder()
                .name("Admin User")
                .initials("AD")
                .role("Parent Company Admin")
                .currentDate(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .unreadNotifications(0)
                .build();
    }

    // ==========================================
    // 1. PARENT COMPANY DASHBOARD
    // ==========================================
    public ParentDashboardDto getDashboard() {
        return getDashboard(null, null);
    }

    public ParentDashboardDto getDashboard(String dateRange, String company) {
        String activeDateFilter = dateRange != null && !dateRange.isBlank() ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now());

        long subCount = db != null ? db.queryLong("SELECT COUNT(*) FROM market_companies") : (marketCompanyRepository != null ? marketCompanyRepository.count() : 0);
        long memberCount = db != null ? db.queryLong("SELECT COUNT(*) FROM user_accounts") : (userAccountRepository != null ? userAccountRepository.count() : 0);
        BigDecimal totalVolume = db != null
                ? db.queryBigDecimal("SELECT COALESCE(SUM(trade_value), 0) FROM market_trades WHERE status = 'EXECUTED'")
                : (marketTradeRepository != null ? marketTradeRepository.calculateTotalTradedValue() : BigDecimal.ZERO);
        if (totalVolume == null) totalVolume = BigDecimal.ZERO;

        BigDecimal totalSettled = db != null
                ? db.queryBigDecimal("SELECT COALESCE(SUM(gross_amount), 0) FROM settlements WHERE settlement_status = 'COMPLETED'")
                : BigDecimal.ZERO;
        BigDecimal escrowTotal = db != null
                ? db.queryBigDecimal("SELECT COALESCE(SUM(amount), 0) FROM escrows")
                : BigDecimal.ZERO;

        String volStr = AdminDbQueryHelper.formatCrores(totalVolume);
        String settlStr = totalSettled.compareTo(BigDecimal.ZERO) > 0 ? AdminDbQueryHelper.formatCrores(totalSettled) : volStr;
        String escStr = AdminDbQueryHelper.formatCrores(escrowTotal);

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Subsidiaries").value(String.valueOf(subCount)).change("+0").comparisonText("vs last month").trend("positive").icon("building").color("blue").build(),
                KpiCardDto.builder().title("Total Members").value(String.valueOf(memberCount)).change("+0%").comparisonText("vs last month").trend("positive").icon("users").color("green").build(),
                KpiCardDto.builder().title("Total Trade Volume").value(volStr).change("+0%").comparisonText("vs last month").trend("positive").icon("bar-chart").color("orange").build(),
                KpiCardDto.builder().title("Total Settlement Value").value(settlStr).change("+0%").comparisonText("vs last month").trend("positive").icon("rupee").color("purple").build(),
                KpiCardDto.builder().title("Escrow Balance").value(escStr).change("+0%").comparisonText("vs last month").trend("positive").icon("wallet").color("red").build()
        );

        // Subsidiaries dropdown list
        List<Map<String, Object>> compRows = db != null
                ? db.queryList("SELECT company_id, company_name FROM market_companies ORDER BY company_id")
                : List.of();
        List<Map<String, Object>> subDropdown = new ArrayList<>();
        for (Map<String, Object> r : compRows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.get("company_id"));
            m.put("name", r.get("company_name"));
            m.put("label", r.get("company_name"));
            subDropdown.add(m);
        }

        // Group Company Performance (Top 8 companies by trade volume in Crores)
        List<ParentDashboardDto.GroupCompanyPerformanceDto> groupPerformance = new ArrayList<>();
        List<Map<String, Object>> perfRows = db != null ? db.queryList(
                "SELECT mc.company_name, COALESCE(SUM(mt.trade_value), 0) AS vol " +
                "FROM market_companies mc LEFT JOIN market_trades mt ON mt.company_id = mc.company_id AND mt.status = 'EXECUTED' " +
                "GROUP BY mc.company_id, mc.company_name ORDER BY vol DESC LIMIT 8"
        ) : List.of();
        for (int i = 0; i < perfRows.size(); i++) {
            Map<String, Object> r = perfRows.get(i);
            BigDecimal v = AdminDbQueryHelper.toBigDecimal(r.get("vol"));
            groupPerformance.add(ParentDashboardDto.GroupCompanyPerformanceDto.builder()
                    .company(AdminDbQueryHelper.str(r.get("company_name")))
                    .volumeCr(AdminDbQueryHelper.toCrores(v))
                    .color(AdminDbQueryHelper.colorAt(i))
                    .build());
        }

        // Trade Activity Trends (last 7 trade dates)
        List<ParentDashboardDto.TradeActivityTrendDto> tradeTrends = new ArrayList<>();
        List<Map<String, Object>> trendRows = db != null ? db.queryList(
                "SELECT DATE(executed_at) AS td, COALESCE(SUM(trade_value), 0) AS vol " +
                "FROM market_trades WHERE status = 'EXECUTED' " +
                "GROUP BY DATE(executed_at) ORDER BY td DESC LIMIT 7"
        ) : List.of();
        Collections.reverse(trendRows);
        for (Map<String, Object> r : trendRows) {
            double cr = AdminDbQueryHelper.toCrores(AdminDbQueryHelper.toBigDecimal(r.get("vol")));
            tradeTrends.add(ParentDashboardDto.TradeActivityTrendDto.builder()
                    .date(AdminDbQueryHelper.formatDate(r.get("td")))
                    .buyVolume(cr)
                    .sellVolume(cr)
                    .build());
        }

        // Market Overview
        List<ParentDashboardDto.MarketShareSliceDto> overviewSlices = new ArrayList<>();
        double totalVolNum = totalVolume.doubleValue();
        for (int i = 0; i < Math.min(6, perfRows.size()); i++) {
            Map<String, Object> r = perfRows.get(i);
            double v = AdminDbQueryHelper.toDouble(r.get("vol"));
            double pct = totalVolNum > 0 ? Math.round((v / totalVolNum) * 1000000.0) / 10000.0 : 0.0;
            overviewSlices.add(ParentDashboardDto.MarketShareSliceDto.builder()
                    .company(AdminDbQueryHelper.str(r.get("company_name")))
                    .percentage(pct)
                    .color(AdminDbQueryHelper.colorAt(i))
                    .build());
        }
        String selectedLabel = (company != null && !company.isBlank() && !"All".equalsIgnoreCase(company)) ? company : "All Subsidiaries";
        BigDecimal selectedVol = totalVolume;
        if (!"All Subsidiaries".equals(selectedLabel) && db != null) {
            selectedVol = db.queryBigDecimal(
                    "SELECT COALESCE(SUM(mt.trade_value), 0) FROM market_trades mt JOIN market_companies mc ON mt.company_id = mc.company_id WHERE LOWER(mc.company_name) = LOWER(?)",
                    selectedLabel);
        }
        ParentDashboardDto.MarketOverviewDto marketOverview = ParentDashboardDto.MarketOverviewDto.builder()
                .totalVolume(AdminDbQueryHelper.formatCrores(selectedVol))
                .volume(String.format(Locale.ENGLISH, "%.4f", AdminDbQueryHelper.toCrores(selectedVol)))
                .label(selectedLabel)
                .slices(overviewSlices)
                .build();

        // Top Traded Securities
        List<ParentDashboardDto.TopTradedSecurityDto> topSecurities = new ArrayList<>();
        List<Map<String, Object>> topSecRows = db != null ? db.queryList(
                "SELECT mc.symbol, mc.company_name, COALESCE(SUM(mt.quantity), 0) AS qty, " +
                "(SELECT mph.close_price FROM market_price_history mph WHERE mph.company_id = mc.company_id ORDER BY mph.price_time DESC LIMIT 1) AS ltp " +
                "FROM market_companies mc LEFT JOIN market_trades mt ON mt.company_id = mc.company_id " +
                "GROUP BY mc.company_id, mc.symbol, mc.company_name ORDER BY qty DESC LIMIT 5"
        ) : List.of();
        for (Map<String, Object> r : topSecRows) {
            BigDecimal ltp = AdminDbQueryHelper.toBigDecimal(r.get("ltp"));
            topSecurities.add(ParentDashboardDto.TopTradedSecurityDto.builder()
                    .security(AdminDbQueryHelper.str(r.get("symbol")))
                    .company(AdminDbQueryHelper.str(r.get("company_name")))
                    .volume(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("qty"))))
                    .ltp("₹ " + AdminDbQueryHelper.formatInr(ltp))
                    .change("+0.0%")
                    .trend("positive")
                    .build());
        }

        // Pending Approvals Widget
        long pendingOrders = db != null ? db.queryLong("SELECT COUNT(*) FROM market_orders WHERE status IN ('PENDING', 'IN_ESCROW')") : 0;
        long activeNegs = db != null ? db.queryLong("SELECT COUNT(*) FROM negotiations WHERE status = 'ACTIVE'") : 0;
        long openEscrows = db != null ? db.queryLong("SELECT COUNT(*) FROM escrows WHERE escrow_status NOT IN ('RELEASED', 'Completed', 'Cancelled')") : 0;
        long pendingKyc = db != null ? db.queryLong("SELECT COUNT(*) FROM user_accounts ua WHERE NOT EXISTS (SELECT 1 FROM identity_kyc_details ik WHERE ik.user_id = ua.user_id)") : 0;

        List<ParentDashboardDto.PendingApprovalItemDto> pendingApprovals = List.of(
                ParentDashboardDto.PendingApprovalItemDto.builder().title("Pending Orders").count((int) pendingOrders).icon("file-text").theme("blue").bg("#eff6ff").color("#3b82f6").build(),
                ParentDashboardDto.PendingApprovalItemDto.builder().title("Active Negotiations").count((int) activeNegs).icon("users").theme("purple").bg("#f5f3ff").color("#8b5cf6").build(),
                ParentDashboardDto.PendingApprovalItemDto.builder().title("Pending Escrows").count((int) openEscrows).icon("wallet").theme("orange").bg("#fff7ed").color("#f97316").build(),
                ParentDashboardDto.PendingApprovalItemDto.builder().title("Pending KYC Reviews").count((int) pendingKyc).icon("shield").theme("green").bg("#ecfdf5").color("#10b981").build()
        );

        // Recent Trade Activities (Latest 8)
        List<ParentDashboardDto.RecentTradeActivityDto> recentTrades = new ArrayList<>();
        List<Map<String, Object>> tradeRows = db != null ? db.queryList(
                "SELECT mt.executed_at, mc.symbol, mc.company_name, mt.quantity, mt.trade_price, mt.trade_value, mt.status " +
                "FROM market_trades mt JOIN market_companies mc ON mt.company_id = mc.company_id " +
                "ORDER BY mt.executed_at DESC LIMIT 8"
        ) : List.of();
        for (Map<String, Object> r : tradeRows) {
            recentTrades.add(ParentDashboardDto.RecentTradeActivityDto.builder()
                    .time(AdminDbQueryHelper.formatDateTime(r.get("executed_at")))
                    .security(AdminDbQueryHelper.str(r.get("symbol")))
                    .company(AdminDbQueryHelper.str(r.get("company_name")))
                    .type("Buy")
                    .quantity(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))))
                    .price("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_price"))))
                    .value("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_value"))))
                    .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status"))))
                    .build());
        }

        // Recent Member & Investor Activity (Latest 8 orders placed by real members)
        List<ParentDashboardDto.RecentMemberActivityDto> recentMembers = new ArrayList<>();
        List<Map<String, Object>> memRows = db != null ? db.queryList(
                "SELECT mo.placed_at, mo.order_no, mo.order_side, mo.quantity, mo.status, mc.symbol, " +
                "COALESCE(ip.full_name, cp.contact_person_name, cp.company_name, ua.email, 'System Order') AS member_name " +
                "FROM market_orders mo " +
                "LEFT JOIN market_companies mc ON mo.company_id = mc.company_id " +
                "LEFT JOIN user_accounts ua ON mo.user_id = ua.user_id " +
                "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                "WHERE mo.user_id IS NOT NULL " +
                "ORDER BY mo.placed_at DESC LIMIT 8"
        ) : List.of();
        for (Map<String, Object> r : memRows) {
            String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")));
            recentMembers.add(ParentDashboardDto.RecentMemberActivityDto.builder()
                    .time(AdminDbQueryHelper.formatDateTime(r.get("placed_at")))
                    .memberOrInvestor(AdminDbQueryHelper.str(r.get("member_name")))
                    .activity(AdminDbQueryHelper.str(r.get("order_side")) + " " + AdminDbQueryHelper.toLong(r.get("quantity")) + " " + AdminDbQueryHelper.str(r.get("symbol")) + " (" + AdminDbQueryHelper.str(r.get("order_no")) + ")")
                    .status(st)
                    .statusType(st)
                    .build());
        }

        return ParentDashboardDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Parent Company Dashboard")
                .pageSubtitle("Overview of group companies, trading activity, investments and key metrics.")
                .dateFilter(activeDateFilter)
                .kpis(kpis)
                .groupCompanyPerformance(groupPerformance)
                .tradeActivityTrends(tradeTrends)
                .marketOverview(marketOverview)
                .subsidiaries(subDropdown)
                .topTradedSecurities(topSecurities)
                .pendingApprovals(pendingApprovals)
                .recentTradeActivities(recentTrades)
                .recentMemberActivities(recentMembers)
                .build();
    }

    // ==========================================
    // 2. SUBSIDIARY COMPANIES PAGE
    // ==========================================
    private List<SubsidiarySummaryDto> loadAllSubsidiaries() {
        List<SubsidiarySummaryDto> list = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT mc.company_id, mc.company_code, mc.company_name, mc.symbol, mc.sector, mc.description, " +
                    "mc.status, mc.founded_date, mc.headquarters, " +
                    "COALESCE((SELECT COUNT(DISTINCT ush.user_id) FROM user_share_holdings ush WHERE ush.company_id = mc.company_id AND ush.total_shares > 0), 0) AS holders, " +
                    "COALESCE((SELECT SUM(mt.trade_value) FROM market_trades mt WHERE mt.company_id = mc.company_id AND mt.status = 'EXECUTED'), 0) AS trade_val " +
                    "FROM market_companies mc ORDER BY mc.company_id ASC"
            );
            for (Map<String, Object> r : rows) {
                long cid = AdminDbQueryHelper.toLong(r.get("company_id"));
                String name = AdminDbQueryHelper.str(r.get("company_name"));
                String desc = AdminDbQueryHelper.str(r.get("description"));
                if (desc.length() > 75) desc = desc.substring(0, 72) + "...";
                BigDecimal val = AdminDbQueryHelper.toBigDecimal(r.get("trade_val"));

                list.add(SubsidiarySummaryDto.builder()
                        .id("sub-" + cid)
                        .number((int) cid)
                        .companyName(name)
                        .initials(AdminDbQueryHelper.initials(name))
                        .subIndustry(desc.isEmpty() ? AdminDbQueryHelper.str(r.get("symbol")) : desc)
                        .sector(AdminDbQueryHelper.str(r.get("sector")))
                        .incorporationDate(AdminDbQueryHelper.formatDate(r.get("founded_date")))
                        .cin(AdminDbQueryHelper.str(r.get("company_code")))
                        .headquarters(AdminDbQueryHelper.strOr(r.get("headquarters"), "-"))
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status"))))
                        .totalMembers((int) AdminDbQueryHelper.toLong(r.get("holders")))
                        .totalTradeValue(AdminDbQueryHelper.formatCrores(val))
                        .build());
            }
        }
        for (SubsidiarySummaryDto custom : customSubsidiaries) {
            if (list.stream().noneMatch(s -> s.getId().equalsIgnoreCase(custom.getId()))) {
                list.add(custom);
            }
        }
        return list;
    }

    public SubsidiariesPageDto getSubsidiariesPage(String query, String statusFilter, String sectorFilter) {
        List<SubsidiarySummaryDto> all = loadAllSubsidiaries();
        long activeCount = all.stream().filter(s -> "Active".equalsIgnoreCase(s.getStatus())).count();
        long underSetupCount = all.stream().filter(s -> "Under Setup".equalsIgnoreCase(s.getStatus())).count();
        long inactiveCount = all.stream().filter(s -> "Inactive".equalsIgnoreCase(s.getStatus())).count();
        long totalDbMembers = db != null ? db.queryLong("SELECT COUNT(*) FROM user_accounts") : all.stream().mapToInt(SubsidiarySummaryDto::getTotalMembers).sum();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Subsidiaries").value(String.valueOf(all.size())).change("Active companies").comparisonText("").trend("neutral").icon("building").color("blue").build(),
                KpiCardDto.builder().title("Active").value(String.valueOf(activeCount)).change("Currently operational").comparisonText("").trend("positive").icon("check-circle").color("green").build(),
                KpiCardDto.builder().title("Under Setup").value(String.valueOf(underSetupCount)).change("Incorporation / Setup").comparisonText("").trend("neutral").icon("pause-circle").color("orange").build(),
                KpiCardDto.builder().title("Inactive").value(String.valueOf(inactiveCount)).change("Not operational").comparisonText("").trend("negative").icon("x-circle").color("red").build(),
                KpiCardDto.builder().title("Total Members").value(String.valueOf(totalDbMembers)).change("Across all subsidiaries").comparisonText("").trend("positive").icon("users").color("purple").build()
        );

        List<SubsidiarySummaryDto> filtered = all.stream()
                .filter(s -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!s.getCompanyName().toLowerCase().contains(q) &&
                            !s.getCin().toLowerCase().contains(q) &&
                            !s.getSector().toLowerCase().contains(q)) {
                            return false;
                        }
                    }
                    if (statusFilter != null && !statusFilter.isBlank() && !statusFilter.equalsIgnoreCase("All Status")) {
                        if (!s.getStatus().equalsIgnoreCase(statusFilter)) return false;
                    }
                    if (sectorFilter != null && !sectorFilter.isBlank() && !sectorFilter.equalsIgnoreCase("All Sectors")) {
                        if (!s.getSector().equalsIgnoreCase(sectorFilter)) return false;
                    }
                    return true;
                })
                .collect(Collectors.toList());

        List<SubsidiariesPageDto.SectorShareSliceDto> sectorSlices = new ArrayList<>();
        BigDecimal grandTotal = BigDecimal.ZERO;
        List<Map<String, Object>> secRows = db != null ? db.queryList(
                "SELECT mc.sector, COALESCE(SUM(mt.trade_value), 0) AS val " +
                "FROM market_companies mc LEFT JOIN market_trades mt ON mt.company_id = mc.company_id AND mt.status = 'EXECUTED' " +
                "GROUP BY mc.sector ORDER BY val DESC"
        ) : List.of();
        for (Map<String, Object> r : secRows) {
            grandTotal = grandTotal.add(AdminDbQueryHelper.toBigDecimal(r.get("val")));
        }
        for (int i = 0; i < secRows.size(); i++) {
            Map<String, Object> r = secRows.get(i);
            BigDecimal val = AdminDbQueryHelper.toBigDecimal(r.get("val"));
            double pct = grandTotal.compareTo(BigDecimal.ZERO) > 0
                    ? Math.round((val.doubleValue() / grandTotal.doubleValue()) * 1000000.0) / 10000.0 : 0.0;
            sectorSlices.add(SubsidiariesPageDto.SectorShareSliceDto.builder()
                    .sector(AdminDbQueryHelper.str(r.get("sector")))
                    .valueCr(AdminDbQueryHelper.toCrores(val))
                    .percentage(pct)
                    .color(AdminDbQueryHelper.colorAt(i))
                    .build());
        }
        SubsidiariesPageDto.SectorDistributionDto sectorDistribution = SubsidiariesPageDto.SectorDistributionDto.builder()
                .totalTradeValue(AdminDbQueryHelper.formatCrores(grandTotal))
                .slices(sectorSlices)
                .build();

        List<SubsidiariesPageDto.SubsidiaryUpdateItemDto> updates = new ArrayList<>();
        List<Map<String, Object>> annRows = db != null ? db.queryList(
                "SELECT ca.announcement_date, ca.title, mc.company_name FROM company_announcements ca " +
                "JOIN market_companies mc ON ca.company_id = mc.company_id ORDER BY ca.announcement_date DESC LIMIT 6"
        ) : List.of();
        for (Map<String, Object> r : annRows) {
            updates.add(SubsidiariesPageDto.SubsidiaryUpdateItemDto.builder()
                    .time(AdminDbQueryHelper.formatDate(r.get("announcement_date")))
                    .description(AdminDbQueryHelper.str(r.get("company_name")) + ": " + AdminDbQueryHelper.str(r.get("title")))
                    .build());
        }

        return SubsidiariesPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Subsidiary Companies")
                .pageSubtitle("Manage and monitor all subsidiary companies under the group.")
                .kpis(kpis)
                .subsidiaries(filtered)
                .totalCompanies(filtered.size())
                .currentPage(1)
                .totalPages(1)
                .sectorDistribution(sectorDistribution)
                .recentUpdates(updates)
                .build();
    }

    public SubsidiarySummaryDto addSubsidiary(AddSubsidiaryRequestDto req) {
        int nextNum = subsidiaryCounter.incrementAndGet();
        String id = "sub-" + nextNum;
        String initials = AdminDbQueryHelper.initials(req.getCompanyName());

        SubsidiarySummaryDto newSub = SubsidiarySummaryDto.builder()
                .id(id)
                .number(nextNum)
                .companyName(req.getCompanyName())
                .initials(initials)
                .subIndustry(req.getSubIndustry() != null ? req.getSubIndustry() : "General Business")
                .sector(req.getSector() != null ? req.getSector() : "Diversified")
                .incorporationDate(req.getIncorporationDate() != null ? req.getIncorporationDate() : AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .cin(req.getCin() != null ? req.getCin() : "CMP-NEW-" + nextNum)
                .headquarters(req.getHeadquarters() != null ? req.getHeadquarters() : "Hyderabad, TG")
                .status(req.getStatus() != null ? req.getStatus() : "Under Setup")
                .totalMembers(req.getInitialMembers() != null ? req.getInitialMembers() : 0)
                .totalTradeValue(req.getInitialTradeValue() != null ? req.getInitialTradeValue() : "₹ 0")
                .build();

        customSubsidiaries.add(newSub);
        SubsidiaryDetailDto detail = createDefaultDetailFor(newSub);
        subsidiaryDetailsMap.put(id, detail);
        return newSub;
    }

    public Map<String, String> exportSubsidiaries() {
        return Map.of(
                "status", "READY",
                "fileName", "subsidiary_companies_report.xlsx",
                "downloadUrl", "/api/v1/admin/parent/subsidiaries/export"
        );
    }

    // ==========================================
    // 3. SUBSIDIARY DETAIL VIEW
    // ==========================================
    public SubsidiaryDetailDto getSubsidiaryDetail(String id) {
        return getSubsidiaryDetail(id, null);
    }

    public SubsidiaryDetailDto getSubsidiaryDetail(String id, String tab) {
        if (id == null || id.isBlank()) return null;
        String cleanId = id.trim();
        SubsidiaryDetailDto detail = subsidiaryDetailsMap.get(cleanId);
        if (detail == null) {
            SubsidiarySummaryDto found = findSubsidiarySummary(cleanId);
            if (found != null) {
                detail = buildRichDetailFromDb(found);
                subsidiaryDetailsMap.put(found.getId(), detail);
            }
        }
        if (detail != null && tab != null && !tab.isBlank()) {
            detail.setActiveTab(tab);
        }
        return detail;
    }

    private SubsidiarySummaryDto findSubsidiarySummary(String identifier) {
        List<SubsidiarySummaryDto> all = loadAllSubsidiaries();
        if (all.isEmpty()) return null;
        if (identifier == null) return all.get(0);
        String lower = identifier.trim().toLowerCase();
        String numericPart = lower.replace("sub-", "");
        return all.stream()
                .filter(s -> s.getId().equalsIgnoreCase(identifier)
                        || String.valueOf(s.getNumber()).equals(numericPart)
                        || s.getCin().equalsIgnoreCase(identifier)
                        || s.getCompanyName().toLowerCase().contains(lower)
                        || s.getCompanyName().toLowerCase().replace(" ", "-").contains(lower))
                .findFirst()
                .orElse(null);
    }

    private SubsidiaryDetailDto buildRichDetailFromDb(SubsidiarySummaryDto summary) {
        long cid = summary.getNumber();
        SubsidiaryDetailDto.CompanyInfoDto info = SubsidiaryDetailDto.CompanyInfoDto.builder()
                .companyName(summary.getCompanyName())
                .cin(summary.getCin())
                .incorporationDate(summary.getIncorporationDate())
                .sector(summary.getSector())
                .industry(summary.getSubIndustry())
                .registeredAddress(summary.getHeadquarters())
                .headquarters(summary.getHeadquarters())
                .pan("-")
                .gstNumber("-")
                .status(summary.getStatus())
                .build();

        if (db == null) return createDefaultDetailFor(summary);

        // Financials
        List<Map<String, Object>> finRows = db.queryList(
                "SELECT financial_year, revenue, ebitda, net_profit, net_profit_margin FROM company_annual_financials WHERE company_id = ? ORDER BY financial_year DESC", cid);
        List<SubsidiaryDetailDto.FinancialStatementDto> statements = new ArrayList<>();
        List<SubsidiaryDetailDto.MonthlyDataPointDto> revPoints = new ArrayList<>();
        List<SubsidiaryDetailDto.MonthlyDataPointDto> profPoints = new ArrayList<>();
        for (Map<String, Object> r : finRows) {
            double revVal = AdminDbQueryHelper.toDouble(r.get("revenue"));
            double profVal = AdminDbQueryHelper.toDouble(r.get("net_profit"));
            statements.add(SubsidiaryDetailDto.FinancialStatementDto.builder()
                    .period(AdminDbQueryHelper.str(r.get("financial_year")))
                    .revenue("₹ " + revVal + " Cr")
                    .expenses("₹ " + Math.round((revVal - profVal) * 10000.0) / 10000.0 + " Cr")
                    .netProfit("₹ " + profVal + " Cr")
                    .profitMargin(AdminDbQueryHelper.toDouble(r.get("net_profit_margin")) + "%")
                    .filingStatus("Filed")
                    .build());
            revPoints.add(new SubsidiaryDetailDto.MonthlyDataPointDto(AdminDbQueryHelper.str(r.get("financial_year")), revVal));
            profPoints.add(new SubsidiaryDetailDto.MonthlyDataPointDto(AdminDbQueryHelper.str(r.get("financial_year")), profVal));
        }

        // Shareholding
        Map<String, Object> compRow = db.queryList("SELECT issued_shares, available_shares FROM market_companies WHERE company_id = ?", cid).stream().findFirst().orElse(Map.of());
        long issuedShares = AdminDbQueryHelper.toLong(compRow.get("issued_shares"));
        List<Map<String, Object>> shRows = db.queryList("SELECT holder_category, shares_held, percentage FROM company_shareholding WHERE company_id = ? ORDER BY percentage DESC", cid);
        List<SubsidiaryDetailDto.CategoryShareDto> catBreakdown = new ArrayList<>();
        for (int i = 0; i < shRows.size(); i++) {
            Map<String, Object> r = shRows.get(i);
            catBreakdown.add(new SubsidiaryDetailDto.CategoryShareDto(
                    AdminDbQueryHelper.str(r.get("holder_category")),
                    AdminDbQueryHelper.toDouble(r.get("percentage")),
                    AdminDbQueryHelper.colorAt(i)));
        }
        List<Map<String, Object>> userHoldings = db.queryList(
                "SELECT ush.total_shares, ush.average_buy_price, ua.user_id, ua.email, ua.account_type, ua.account_status, ua.created_at, " +
                "COALESCE(ip.full_name, cp.company_name, ua.email) AS mname, " +
                "CASE WHEN ik.kyc_id IS NOT NULL THEN 'Verified' ELSE 'Pending' END AS kyc_st " +
                "FROM user_share_holdings ush JOIN user_accounts ua ON ush.user_id = ua.user_id " +
                "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                "LEFT JOIN identity_kyc_details ik ON ua.user_id = ik.user_id " +
                "WHERE ush.company_id = ? AND ush.total_shares > 0 ORDER BY ush.total_shares DESC", cid);

        List<SubsidiaryDetailDto.ShareholderItemDto> topSh = new ArrayList<>();
        List<SubsidiaryDetailDto.MemberItemDto> memberList = new ArrayList<>();
        for (Map<String, Object> r : userHoldings) {
            long shares = AdminDbQueryHelper.toLong(r.get("total_shares"));
            double pct = issuedShares > 0 ? Math.round((shares * 1000000.0) / issuedShares) / 10000.0 : 0.0;
            String mname = AdminDbQueryHelper.str(r.get("mname"));
            String acctType = AdminDbQueryHelper.str(r.get("account_type"));
            topSh.add(new SubsidiaryDetailDto.ShareholderItemDto(mname, acctType, AdminDbQueryHelper.formatNumber(shares), pct, "Active"));
            memberList.add(SubsidiaryDetailDto.MemberItemDto.builder()
                    .id("usr-" + r.get("user_id"))
                    .memberName(mname)
                    .type(acctType)
                    .email(AdminDbQueryHelper.str(r.get("email")))
                    .joinDate(AdminDbQueryHelper.formatDate(r.get("created_at")))
                    .kycStatus(AdminDbQueryHelper.str(r.get("kyc_st")))
                    .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("account_status"))))
                    .build());
        }

        // Trading activity for company
        List<Map<String, Object>> trRows = db.queryList(
                "SELECT trade_no, executed_at, quantity, trade_price, trade_value, status FROM market_trades WHERE company_id = ? ORDER BY executed_at DESC LIMIT 15", cid);
        List<SubsidiaryDetailDto.SubsidiaryTradeItemDto> recentTrades = new ArrayList<>();
        for (Map<String, Object> r : trRows) {
            recentTrades.add(SubsidiaryDetailDto.SubsidiaryTradeItemDto.builder()
                    .tradeId(AdminDbQueryHelper.str(r.get("trade_no")))
                    .dateTime(AdminDbQueryHelper.formatDateTime(r.get("executed_at")))
                    .orderType("Buy")
                    .quantity(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))))
                    .price("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_price"))))
                    .totalValue("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_value"))))
                    .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status"))))
                    .build());
        }
        long compTradeCount = db.queryLong("SELECT COUNT(*) FROM market_trades WHERE company_id = ?", cid);
        long openOrders = db.queryLong("SELECT COUNT(*) FROM market_orders WHERE company_id = ? AND status IN ('PENDING', 'IN_ESCROW')", cid);

        // Documents
        List<Map<String, Object>> docRows = db.queryList(
                "SELECT document_id, document_name, category, mime_type, created_at, is_verified, file_url FROM company_documents WHERE company_id = ? ORDER BY created_at DESC LIMIT 20", cid);
        List<SubsidiaryDetailDto.DocumentItemDto> docList = new ArrayList<>();
        int verifiedDocs = 0;
        for (Map<String, Object> r : docRows) {
            boolean ver = Boolean.TRUE.equals(r.get("is_verified"));
            if (ver) verifiedDocs++;
            docList.add(SubsidiaryDetailDto.DocumentItemDto.builder()
                    .id("doc-" + r.get("document_id"))
                    .documentName(AdminDbQueryHelper.str(r.get("document_name")))
                    .category(AdminDbQueryHelper.str(r.get("category")))
                    .fileType("PDF")
                    .uploadDate(AdminDbQueryHelper.formatDate(r.get("created_at")))
                    .status(ver ? "Verified" : "Pending")
                    .downloadUrl(AdminDbQueryHelper.str(r.get("file_url")))
                    .build());
        }

        // Activities from announcements
        List<Map<String, Object>> actRows = db.queryList(
                "SELECT announcement_date, title, announcement_type FROM company_announcements WHERE company_id = ? ORDER BY announcement_date DESC LIMIT 6", cid);
        List<SubsidiaryDetailDto.SubsidiaryActivityDto> activities = new ArrayList<>();
        for (Map<String, Object> r : actRows) {
            activities.add(new SubsidiaryDetailDto.SubsidiaryActivityDto(
                    AdminDbQueryHelper.formatDate(r.get("announcement_date")),
                    AdminDbQueryHelper.str(r.get("title")),
                    "Company Secretary",
                    AdminDbQueryHelper.strOr(r.get("announcement_type"), "Published")));
        }

        List<KpiCardDto> overviewKpis = List.of(
                KpiCardDto.builder().title("Issued Shares").value(AdminDbQueryHelper.formatNumber(issuedShares)).change("Total shares").trend("positive").icon("pie-chart").color("blue").build(),
                KpiCardDto.builder().title("Shareholders").value(String.valueOf(memberList.size())).change("Active holders").trend("positive").icon("users").color("green").build(),
                KpiCardDto.builder().title("Total Trades").value(AdminDbQueryHelper.formatNumber(compTradeCount)).change("Executed trades").trend("positive").icon("activity").color("orange").build(),
                KpiCardDto.builder().title("Trade Volume").value(summary.getTotalTradeValue()).change("Total traded").trend("positive").icon("rupee").color("purple").build()
        );

        return SubsidiaryDetailDto.builder()
                .adminUser(adminHeader)
                .id(summary.getId())
                .companyName(summary.getCompanyName())
                .initials(summary.getInitials())
                .status(summary.getStatus())
                .subIndustry(summary.getSubIndustry())
                .cin(summary.getCin())
                .incorporationDate(summary.getIncorporationDate())
                .headquarters(summary.getHeadquarters())
                .sector(summary.getSector())
                .totalMembers(memberList.size())
                .totalTradeValue(summary.getTotalTradeValue())
                .availableTabs(List.of("Overview", "Financials", "Shareholding", "Members", "Trading Activity", "Compliance", "Documents", "Settings"))
                .activeTab("Overview")
                .overviewKpis(overviewKpis)
                .companyInfo(info)
                .recentActivities(activities)
                .complianceStatus(List.of(new SubsidiaryDetailDto.ComplianceItemDto("ROC / Statutory Filings", verifiedDocs + " verified company documents on record", "Compliant")))
                .financials(SubsidiaryDetailDto.FinancialsTabDto.builder()
                        .kpis(overviewKpis)
                        .revenueTrend(new SubsidiaryDetailDto.MetricChartDto("Revenue (₹ Cr)", statements.isEmpty() ? "₹ 0 Cr" : statements.get(0).getRevenue(), revPoints))
                        .profitTrend(new SubsidiaryDetailDto.MetricChartDto("Net Profit (₹ Cr)", statements.isEmpty() ? "₹ 0 Cr" : statements.get(0).getNetProfit(), profPoints))
                        .statements(statements)
                        .build())
                .shareholding(SubsidiaryDetailDto.ShareholdingTabDto.builder()
                        .authorizedCapital(AdminDbQueryHelper.formatNumber(issuedShares))
                        .issuedCapital(AdminDbQueryHelper.formatNumber(issuedShares))
                        .paidUpCapital(AdminDbQueryHelper.formatNumber(issuedShares - AdminDbQueryHelper.toLong(compRow.get("available_shares"))))
                        .totalShares(AdminDbQueryHelper.formatNumber(issuedShares))
                        .faceValue("₹ 10")
                        .topShareholders(topSh)
                        .categoryBreakdown(catBreakdown)
                        .build())
                .members(SubsidiaryDetailDto.MembersTabDto.builder()
                        .totalMembers(memberList.size())
                        .activeMembers(memberList.size())
                        .pendingKyc((int) memberList.stream().filter(m -> "Pending".equalsIgnoreCase(m.getKycStatus())).count())
                        .corporateMembers((int) memberList.stream().filter(m -> "CORPORATE".equalsIgnoreCase(m.getType())).count())
                        .individualMembers((int) memberList.stream().filter(m -> "INDIVIDUAL".equalsIgnoreCase(m.getType())).count())
                        .memberList(memberList)
                        .build())
                .tradingActivity(SubsidiaryDetailDto.TradingActivityTabDto.builder()
                        .totalTrades((int) compTradeCount)
                        .tradeVolume(summary.getTotalTradeValue())
                        .buyVolume(summary.getTotalTradeValue())
                        .sellVolume("₹ 0")
                        .openOrdersCount((int) openOrders)
                        .recentTrades(recentTrades)
                        .build())
                .compliance(SubsidiaryDetailDto.ComplianceTabDto.builder()
                        .overallStatus("Compliant")
                        .lastAuditDate(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                        .nextFilingDueDate("-")
                        .items(List.of(new SubsidiaryDetailDto.ComplianceItemDto("Annual Filings", statements.size() + " annual financial statements filed", "Compliant")))
                        .records(List.of())
                        .build())
                .documents(SubsidiaryDetailDto.DocumentsTabDto.builder()
                        .totalDocuments(docList.size())
                        .verifiedDocuments(verifiedDocs)
                        .pendingVerification(docList.size() - verifiedDocs)
                        .documentList(docList)
                        .build())
                .settings(SubsidiaryDetailDto.SettingsTabDto.builder()
                        .tradingStatus(summary.getStatus())
                        .minOrderQuantity("1")
                        .maxOrderQuantity("100000")
                        .circuitBreakerPercentage("20%")
                        .primaryContactName("Company Secretary")
                        .primaryContactEmail("compliance@atirathgroup.com")
                        .primaryContactPhone("-")
                        .build())
                .build();
    }

    public SubsidiaryDetailDto updateSubsidiaryInfo(String id, UpdateCompanyInfoDto req) {
        SubsidiaryDetailDto detail = getSubsidiaryDetail(id);
        if (detail == null) return null;
        if (req.getRegisteredAddress() != null && detail.getCompanyInfo() != null) detail.getCompanyInfo().setRegisteredAddress(req.getRegisteredAddress());
        if (req.getHeadquarters() != null) {
            if (detail.getCompanyInfo() != null) detail.getCompanyInfo().setHeadquarters(req.getHeadquarters());
            detail.setHeadquarters(req.getHeadquarters());
        }
        if (req.getPan() != null && detail.getCompanyInfo() != null) detail.getCompanyInfo().setPan(req.getPan());
        if (req.getGstNumber() != null && detail.getCompanyInfo() != null) detail.getCompanyInfo().setGstNumber(req.getGstNumber());
        if (req.getStatus() != null) {
            if (detail.getCompanyInfo() != null) detail.getCompanyInfo().setStatus(req.getStatus());
            detail.setStatus(req.getStatus());
        }
        return detail;
    }

    public SubsidiaryDetailDto updateSubsidiaryStatus(String id, String newStatus) {
        SubsidiaryDetailDto detail = getSubsidiaryDetail(id);
        if (detail == null) return null;
        detail.setStatus(newStatus);
        if (detail.getCompanyInfo() != null) detail.getCompanyInfo().setStatus(newStatus);
        return detail;
    }

    public boolean deleteSubsidiary(String id) {
        SubsidiarySummaryDto found = findSubsidiarySummary(id);
        if (found != null) {
            customSubsidiaries.removeIf(s -> s.getId().equals(found.getId()));
            subsidiaryDetailsMap.remove(found.getId());
            return true;
        }
        return false;
    }

    public SubsidiaryDetailDto.FinancialsTabDto getSubsidiaryFinancials(String id) {
        SubsidiaryDetailDto d = getSubsidiaryDetail(id);
        return d != null ? d.getFinancials() : null;
    }

    public SubsidiaryDetailDto.ShareholdingTabDto getSubsidiaryShareholding(String id) {
        SubsidiaryDetailDto d = getSubsidiaryDetail(id);
        return d != null ? d.getShareholding() : null;
    }

    public SubsidiaryDetailDto.MembersTabDto getSubsidiaryMembers(String id) {
        SubsidiaryDetailDto d = getSubsidiaryDetail(id);
        return d != null ? d.getMembers() : null;
    }

    public SubsidiaryDetailDto.TradingActivityTabDto getSubsidiaryTradingActivity(String id) {
        SubsidiaryDetailDto d = getSubsidiaryDetail(id);
        return d != null ? d.getTradingActivity() : null;
    }

    public SubsidiaryDetailDto.ComplianceTabDto getSubsidiaryCompliance(String id) {
        SubsidiaryDetailDto d = getSubsidiaryDetail(id);
        return d != null ? d.getCompliance() : null;
    }

    public SubsidiaryDetailDto.DocumentsTabDto getSubsidiaryDocuments(String id) {
        SubsidiaryDetailDto d = getSubsidiaryDetail(id);
        return d != null ? d.getDocuments() : null;
    }

    public SubsidiaryDetailDto.SettingsTabDto getSubsidiarySettings(String id) {
        SubsidiaryDetailDto d = getSubsidiaryDetail(id);
        return d != null ? d.getSettings() : null;
    }

    public SubsidiaryDetailDto addSubsidiaryActivity(String id, SubsidiaryDetailDto.SubsidiaryActivityDto activity) {
        SubsidiaryDetailDto detail = getSubsidiaryDetail(id);
        if (detail != null) {
            List<SubsidiaryDetailDto.SubsidiaryActivityDto> list = detail.getRecentActivities() != null
                    ? new ArrayList<>(detail.getRecentActivities()) : new ArrayList<>();
            list.add(0, activity);
            detail.setRecentActivities(list);
        }
        return detail;
    }

    // ==========================================
    // 4. GROUP SHARE CAPITAL PAGE
    // ==========================================
    public GroupShareCapitalPageDto getShareCapitalPage(String query, String sectorFilter) {
        List<GroupShareCapitalPageDto.SubsidiaryShareCapitalItemDto> allItems = new ArrayList<>();
        BigDecimal totalAuth = BigDecimal.ZERO;
        BigDecimal totalIssued = BigDecimal.ZERO;
        BigDecimal totalPaidUp = BigDecimal.ZERO;
        long totalShareholders = db != null ? db.queryLong("SELECT COUNT(DISTINCT user_id) FROM user_share_holdings WHERE total_shares > 0") : 0;

        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT company_id, company_name, sector, status, issued_shares, available_shares FROM market_companies ORDER BY company_id"
            );
            for (Map<String, Object> r : rows) {
                long issued = AdminDbQueryHelper.toLong(r.get("issued_shares"));
                long avail = AdminDbQueryHelper.toLong(r.get("available_shares"));
                long paidShares = Math.max(0, issued - avail);
                int faceVal = 10;
                BigDecimal authVal = BigDecimal.valueOf(issued * faceVal);
                BigDecimal issVal = BigDecimal.valueOf(issued * faceVal);
                BigDecimal paidVal = BigDecimal.valueOf(paidShares * faceVal);
                totalAuth = totalAuth.add(authVal);
                totalIssued = totalIssued.add(issVal);
                totalPaidUp = totalPaidUp.add(paidVal);

                String name = AdminDbQueryHelper.str(r.get("company_name"));
                allItems.add(GroupShareCapitalPageDto.SubsidiaryShareCapitalItemDto.builder()
                        .id("sc-" + r.get("company_id"))
                        .number((int) AdminDbQueryHelper.toLong(r.get("company_id")))
                        .companyName(name)
                        .initials(AdminDbQueryHelper.initials(name))
                        .sector(AdminDbQueryHelper.str(r.get("sector")))
                        .authorizedCapitalCr(AdminDbQueryHelper.toCrores(authVal))
                        .issuedCapitalCr(AdminDbQueryHelper.toCrores(issVal))
                        .paidUpCapitalCr(AdminDbQueryHelper.toCrores(paidVal))
                        .numberOfShares(AdminDbQueryHelper.formatNumber(issued))
                        .faceValue(faceVal)
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status"))))
                        .build());
            }
        }

        double authCr = AdminDbQueryHelper.toCrores(totalAuth);
        double issCr = AdminDbQueryHelper.toCrores(totalIssued);
        double paidCr = AdminDbQueryHelper.toCrores(totalPaidUp);
        double paidPct = issCr > 0 ? Math.round((paidCr / issCr) * 1000000.0) / 10000.0 : 0.0;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Authorized Capital").value(AdminDbQueryHelper.formatCrores(totalAuth)).change("100% authorized").comparisonText("").trend("neutral").icon("database").color("blue").build(),
                KpiCardDto.builder().title("Total Issued Capital").value(AdminDbQueryHelper.formatCrores(totalIssued)).change("100% of authorized").comparisonText("").trend("positive").icon("wallet").color("orange").build(),
                KpiCardDto.builder().title("Total Paid-up Capital").value(AdminDbQueryHelper.formatCrores(totalPaidUp)).change(paidPct + "% of issued").comparisonText("").trend("positive").icon("trending-up").color("green").build(),
                KpiCardDto.builder().title("Total Shareholders").value(String.valueOf(totalShareholders)).change("Active holders").comparisonText("").trend("positive").icon("users").color("purple").build()
        );

        List<GroupShareCapitalPageDto.CapitalStructureSliceDto> slices = new ArrayList<>();
        for (int i = 0; i < Math.min(6, allItems.size()); i++) {
            GroupShareCapitalPageDto.SubsidiaryShareCapitalItemDto item = allItems.get(i);
            double pct = authCr > 0 ? Math.round((item.getAuthorizedCapitalCr() / authCr) * 1000000.0) / 10000.0 : 0.0;
            slices.add(GroupShareCapitalPageDto.CapitalStructureSliceDto.builder()
                    .company(item.getCompanyName())
                    .percentage(pct)
                    .color(AdminDbQueryHelper.colorAt(i))
                    .build());
        }

        List<GroupShareCapitalPageDto.SubsidiaryShareCapitalItemDto> filtered = allItems.stream()
                .filter(item -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!item.getCompanyName().toLowerCase().contains(q) && !item.getSector().toLowerCase().contains(q)) {
                            return false;
                        }
                    }
                    if (sectorFilter != null && !sectorFilter.isBlank() && !sectorFilter.equalsIgnoreCase("All Sectors")) {
                        if (!item.getSector().equalsIgnoreCase(sectorFilter)) return false;
                    }
                    return true;
                })
                .collect(Collectors.toList());

        List<GroupShareCapitalPageDto.ShareCapitalActivityItemDto> activities = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> trRows = db.queryList(
                    "SELECT st.transferred_at, st.quantity, mc.company_name, st.transfer_status " +
                    "FROM share_transfers st JOIN market_companies mc ON st.company_id = mc.company_id ORDER BY st.transferred_at DESC LIMIT 6"
            );
            for (Map<String, Object> r : trRows) {
                activities.add(GroupShareCapitalPageDto.ShareCapitalActivityItemDto.builder()
                        .dateTime(AdminDbQueryHelper.formatDateTime(r.get("transferred_at")))
                        .company(AdminDbQueryHelper.str(r.get("company_name")))
                        .activity("Share Transfer")
                        .activityTheme("teal")
                        .description(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))) + " shares transferred")
                        .performedBy("System Settlement")
                        .build());
            }
        }

        List<GroupShareCapitalPageDto.KeyInsightItemDto> insights = List.of(
                GroupShareCapitalPageDto.KeyInsightItemDto.builder().metric("100.0%").label("Overall issued capital utilization").icon("wallet").theme("blue").build(),
                GroupShareCapitalPageDto.KeyInsightItemDto.builder().metric(paidPct + "%").label("Overall paid-up capital ratio").icon("shield").theme("green").build(),
                GroupShareCapitalPageDto.KeyInsightItemDto.builder().metric(String.valueOf(totalShareholders)).label("Active shareholders in holdings").icon("users").theme("purple").build(),
                GroupShareCapitalPageDto.KeyInsightItemDto.builder().metric(String.valueOf(allItems.size())).label("Active group companies").icon("briefcase").theme("orange").build()
        );

        return GroupShareCapitalPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Group Share Capital")
                .pageSubtitle("View and manage the authorized, issued and paid-up share capital across the group companies.")
                .dateFilter(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(kpis)
                .shareCapitalStructure(GroupShareCapitalPageDto.ShareCapitalStructureDto.builder()
                        .totalAuthorizedCapital(AdminDbQueryHelper.formatCrores(totalAuth))
                        .slices(slices)
                        .build())
                .capitalComparisonChart(GroupShareCapitalPageDto.CapitalComparisonChartDto.builder()
                        .authorizedCapitalCr(authCr)
                        .issuedCapitalCr(issCr)
                        .paidUpCapitalCr(paidCr)
                        .build())
                .shareCapitalDetails(filtered)
                .recentActivities(activities)
                .keyInsights(insights)
                .build();
    }

    public Map<String, String> exportShareCapital() {
        return Map.of(
                "status", "READY",
                "fileName", "group_share_capital_report.pdf",
                "downloadUrl", "/api/v1/admin/parent/share-capital/export"
        );
    }

    // ==========================================
    // 5. GROUP SHAREHOLDERS PAGE
    // ==========================================
    public GroupShareholdersPageDto getShareholdersPage(String query, String categoryFilter, String companyFilter) {
        return getShareholdersPage(query, categoryFilter, companyFilter, 1, 10);
    }

    public GroupShareholdersPageDto getShareholdersPage(String query, String categoryFilter, String companyFilter, Integer page, Integer size) {
        int pageNum = page != null && page > 0 ? page : 1;
        int pageSize = size != null && size > 0 ? size : 10;

        List<GroupShareholdersPageDto.ShareholderItemDto> allShareholders = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT ua.user_id, ua.email, ua.account_type, ua.account_status, " +
                    "COALESCE(ip.full_name, cp.company_name, ua.email) AS sh_name, " +
                    "COALESCE(SUM(ush.total_shares), 0) AS shares, " +
                    "COALESCE(SUM(ush.total_shares * ush.average_buy_price), 0) AS total_val, " +
                    "CASE WHEN MAX(ik.kyc_id) IS NOT NULL THEN 'Verified' ELSE 'Pending' END AS kyc_st " +
                    "FROM user_share_holdings ush " +
                    "JOIN user_accounts ua ON ush.user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                    "LEFT JOIN identity_kyc_details ik ON ua.user_id = ik.user_id " +
                    "WHERE ush.total_shares > 0 " +
                    "GROUP BY ua.user_id, ua.email, ua.account_type, ua.account_status, ip.full_name, cp.company_name " +
                    "ORDER BY shares DESC"
            );
            long totalSharesGroup = rows.stream().mapToLong(r -> AdminDbQueryHelper.toLong(r.get("shares"))).sum();
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String name = AdminDbQueryHelper.str(r.get("sh_name"));
                String acctType = AdminDbQueryHelper.str(r.get("account_type"));
                String category = "CORPORATE".equalsIgnoreCase(acctType) ? "Institutional" : "Individual";
                long shares = AdminDbQueryHelper.toLong(r.get("shares"));
                double pct = totalSharesGroup > 0 ? Math.round((shares * 1000000.0) / totalSharesGroup) / 10000.0 : 0.0;
                BigDecimal val = AdminDbQueryHelper.toBigDecimal(r.get("total_val"));

                allShareholders.add(GroupShareholdersPageDto.ShareholderItemDto.builder()
                        .id("sh-" + r.get("user_id"))
                        .number(idx++)
                        .shareholderName(name)
                        .initials(AdminDbQueryHelper.initials(name))
                        .type("CORPORATE".equalsIgnoreCase(acctType) ? "Corporate" : "Individual")
                        .category(category)
                        .categoryTheme("Institutional".equals(category) ? "indigo" : "blue")
                        .country("India")
                        .countryFlag("🇮🇳")
                        .noOfShares(AdminDbQueryHelper.formatNumber(shares))
                        .shareholdingPercent(pct)
                        .totalValue("₹ " + AdminDbQueryHelper.formatInr(val))
                        .kycStatus(AdminDbQueryHelper.str(r.get("kyc_st")))
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("account_status"))))
                        .build());
            }
        }
        allShareholders.addAll(customShareholders);

        long totalCount = allShareholders.size();
        long indivCount = allShareholders.stream().filter(s -> "Individual".equalsIgnoreCase(s.getCategory())).count();
        long instCount = allShareholders.stream().filter(s -> "Institutional".equalsIgnoreCase(s.getCategory())).count();
        long promCount = allShareholders.stream().filter(s -> "Promoter".equalsIgnoreCase(s.getCategory())).count();
        long forCount = allShareholders.stream().filter(s -> "Foreign".equalsIgnoreCase(s.getCategory())).count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Shareholders").value(String.valueOf(totalCount)).change("Active holders").comparisonText("").trend("positive").icon("users").color("purple").build(),
                KpiCardDto.builder().title("Individual Shareholders").value(String.valueOf(indivCount)).change((totalCount > 0 ? Math.round(indivCount * 1000000.0 / totalCount) / 10000.0 : 0.0) + "% of total").comparisonText("").trend("neutral").icon("user").color("blue").build(),
                KpiCardDto.builder().title("Institutional Shareholders").value(String.valueOf(instCount)).change((totalCount > 0 ? Math.round(instCount * 1000000.0 / totalCount) / 10000.0 : 0.0) + "% of total").comparisonText("").trend("neutral").icon("building").color("indigo").build(),
                KpiCardDto.builder().title("Promoter Shareholders").value(String.valueOf(promCount)).change((totalCount > 0 ? Math.round(promCount * 1000000.0 / totalCount) / 10000.0 : 0.0) + "% of total").comparisonText("").trend("neutral").icon("shield").color("green").build(),
                KpiCardDto.builder().title("Foreign Shareholders").value(String.valueOf(forCount)).change((totalCount > 0 ? Math.round(forCount * 1000000.0 / totalCount) / 10000.0 : 0.0) + "% of total").comparisonText("").trend("neutral").icon("globe").color("red").build()
        );

        GroupShareholdersPageDto.ShareholderCategoryDistributionDto catDist = GroupShareholdersPageDto.ShareholderCategoryDistributionDto.builder()
                .totalShareholders(String.valueOf(totalCount))
                .slices(List.of(
                        GroupShareholdersPageDto.CategorySliceDto.builder().category("Individual").percentage(totalCount > 0 ? Math.round(indivCount * 1000000.0 / totalCount) / 10000.0 : 0.0).count((int) indivCount).color("#3b82f6").build(),
                        GroupShareholdersPageDto.CategorySliceDto.builder().category("Institutional").percentage(totalCount > 0 ? Math.round(instCount * 1000000.0 / totalCount) / 10000.0 : 0.0).count((int) instCount).color("#f87171").build(),
                        GroupShareholdersPageDto.CategorySliceDto.builder().category("Promoter").percentage(totalCount > 0 ? Math.round(promCount * 1000000.0 / totalCount) / 10000.0 : 0.0).count((int) promCount).color("#22c55e").build(),
                        GroupShareholdersPageDto.CategorySliceDto.builder().category("Foreign").percentage(totalCount > 0 ? Math.round(forCount * 1000000.0 / totalCount) / 10000.0 : 0.0).count((int) forCount).color("#f59e0b").build()
                ))
                .build();

        List<GroupShareholdersPageDto.TopShareholderBarDto> topShareholders = new ArrayList<>();
        for (int i = 0; i < Math.min(10, allShareholders.size()); i++) {
            GroupShareholdersPageDto.ShareholderItemDto s = allShareholders.get(i);
            topShareholders.add(GroupShareholdersPageDto.TopShareholderBarDto.builder()
                    .shareholderName(s.getShareholderName())
                    .category(s.getCategory())
                    .percentage(s.getShareholdingPercent())
                    .color(AdminDbQueryHelper.colorAt(i))
                    .build());
        }

        List<GroupShareholdersPageDto.ShareholderItemDto> filtered = allShareholders.stream()
                .filter(s -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!s.getShareholderName().toLowerCase().contains(q) &&
                            !s.getCategory().toLowerCase().contains(q) &&
                            !s.getCountry().toLowerCase().contains(q)) {
                            return false;
                        }
                    }
                    if (categoryFilter != null && !categoryFilter.isBlank() && !categoryFilter.equalsIgnoreCase("All Categories")) {
                        if (!s.getCategory().equalsIgnoreCase(categoryFilter)) return false;
                    }
                    return true;
                })
                .collect(Collectors.toList());

        int totalPages = Math.max(1, (int) Math.ceil((double) filtered.size() / pageSize));

        return GroupShareholdersPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Group Shareholders")
                .pageSubtitle("View and manage all shareholders across the group companies.")
                .dateFilter(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(kpis)
                .categoryDistribution(catDist)
                .topShareholders(topShareholders)
                .shareholders(filtered)
                .totalShareholders(filtered.size())
                .currentPage(pageNum)
                .totalPages(totalPages)
                .build();
    }

    public GroupShareholdersPageDto.ShareholderItemDto addShareholder(AddShareholderRequestDto req) {
        int nextNum = shareholderCounter.incrementAndGet();
        GroupShareholdersPageDto.ShareholderItemDto item = GroupShareholdersPageDto.ShareholderItemDto.builder()
                .id("sh-" + nextNum)
                .number(nextNum)
                .shareholderName(req.getShareholderName())
                .initials(AdminDbQueryHelper.initials(req.getShareholderName()))
                .type(req.getType() != null ? req.getType() : "Individual")
                .category(req.getCategory() != null ? req.getCategory() : "Individual")
                .categoryTheme("blue")
                .country(req.getCountry() != null ? req.getCountry() : "India")
                .countryFlag("🇮🇳")
                .noOfShares(req.getNoOfShares() != null ? req.getNoOfShares() : "0")
                .shareholdingPercent(req.getShareholdingPercent() != null ? req.getShareholdingPercent() : 0.0)
                .totalValue(req.getTotalValue() != null ? req.getTotalValue() : "₹ 0")
                .kycStatus("Verified")
                .status("Active")
                .build();
        customShareholders.add(0, item);
        return item;
    }

    public Map<String, String> exportShareholders() {
        return Map.of(
                "status", "READY",
                "fileName", "group_shareholders_report.xlsx",
                "downloadUrl", "/api/v1/admin/parent/shareholders/export"
        );
    }

    // ==========================================
    // 6. GROUP HOLDINGS PAGE
    // ==========================================
    public GroupHoldingsPageDto getGroupHoldingsPage(String query, String sectorFilter) {
        List<GroupHoldingsPageDto.GroupHoldingItemDto> allHoldings = new ArrayList<>();
        BigDecimal totalValuation = BigDecimal.ZERO;
        long totalSharesHeld = 0;

        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT mc.company_id, mc.company_name, mc.sector, mc.issued_shares, mc.available_shares, " +
                    "COALESCE((SELECT mph.close_price FROM market_price_history mph WHERE mph.company_id = mc.company_id ORDER BY mph.price_time DESC LIMIT 1), 100) AS ltp, " +
                    "COALESCE((SELECT SUM(ush.total_shares) FROM user_share_holdings ush WHERE ush.company_id = mc.company_id), 0) AS member_shares " +
                    "FROM market_companies mc ORDER BY mc.company_id"
            );
            for (Map<String, Object> r : rows) {
                long issued = AdminDbQueryHelper.toLong(r.get("issued_shares"));
                long held = AdminDbQueryHelper.toLong(r.get("member_shares"));
                BigDecimal ltp = AdminDbQueryHelper.toBigDecimal(r.get("ltp"));
                BigDecimal val = ltp.multiply(BigDecimal.valueOf(issued));
                totalValuation = totalValuation.add(val);
                totalSharesHeld += held;
            }
            for (Map<String, Object> r : rows) {
                long cid = AdminDbQueryHelper.toLong(r.get("company_id"));
                String name = AdminDbQueryHelper.str(r.get("company_name"));
                long issued = AdminDbQueryHelper.toLong(r.get("issued_shares"));
                BigDecimal ltp = AdminDbQueryHelper.toBigDecimal(r.get("ltp"));
                BigDecimal val = ltp.multiply(BigDecimal.valueOf(issued));
                double sharePct = totalValuation.compareTo(BigDecimal.ZERO) > 0
                        ? Math.round((val.doubleValue() / totalValuation.doubleValue()) * 1000000.0) / 10000.0 : 0.0;

                allHoldings.add(GroupHoldingsPageDto.GroupHoldingItemDto.builder()
                        .id("hld-" + cid)
                        .number((int) cid)
                        .companyName(name)
                        .initials(AdminDbQueryHelper.initials(name))
                        .sector(AdminDbQueryHelper.str(r.get("sector")))
                        .totalShares(AdminDbQueryHelper.formatNumber(issued))
                        .shareholdingPercent(sharePct)
                        .totalValue(AdminDbQueryHelper.formatCrores(val))
                        .lastValuation(AdminDbQueryHelper.formatCrores(val))
                        .change24h("+0.0%")
                        .changeTrend("positive")
                        .build());
            }
        }

        long activeHolders = db != null ? db.queryLong("SELECT COUNT(DISTINCT user_id) FROM user_share_holdings WHERE total_shares > 0") : 0;
        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Group Holdings Value").value(AdminDbQueryHelper.formatCrores(totalValuation)).change("Live market valuation").comparisonText("").trend("positive").icon("building").color("blue").build(),
                KpiCardDto.builder().title("Total Shares Held").value(AdminDbQueryHelper.formatNumber(totalSharesHeld)).change("Across member holdings").comparisonText("").trend("positive").icon("pie-chart").color("green").build(),
                KpiCardDto.builder().title("Companies in Group").value(String.valueOf(allHoldings.size())).change("Active group entities").comparisonText("").trend("neutral").icon("users").color("purple").build(),
                KpiCardDto.builder().title("Total Shareholders").value(String.valueOf(activeHolders)).change("Distinct investors").comparisonText("").trend("positive").icon("user").color("blue").build()
        );

        List<GroupHoldingsPageDto.CompanyHoldingBarDto> companyBars = new ArrayList<>();
        for (int i = 0; i < Math.min(8, allHoldings.size()); i++) {
            GroupHoldingsPageDto.GroupHoldingItemDto h = allHoldings.get(i);
            double cr = 0.0;
            try { cr = Double.parseDouble(h.getTotalValue().replaceAll("[^0-9.]", "")); } catch (Exception ignored) {}
            companyBars.add(GroupHoldingsPageDto.CompanyHoldingBarDto.builder()
                    .company(h.getCompanyName())
                    .valueCr(cr)
                    .color(AdminDbQueryHelper.colorAt(i))
                    .build());
        }

        // Sector breakdown
        Map<String, Double> sectorMap = new LinkedHashMap<>();
        for (GroupHoldingsPageDto.GroupHoldingItemDto h : allHoldings) {
            double cr = 0.0;
            try { cr = Double.parseDouble(h.getTotalValue().replaceAll("[^0-9.]", "")); } catch (Exception ignored) {}
            sectorMap.merge(h.getSector(), cr, Double::sum);
        }
        double totalCrSum = sectorMap.values().stream().mapToDouble(Double::doubleValue).sum();
        List<GroupHoldingsPageDto.SectorSliceDto> sectorSlices = new ArrayList<>();
        int sIdx = 0;
        for (Map.Entry<String, Double> entry : sectorMap.entrySet()) {
            double pct = totalCrSum > 0 ? Math.round((entry.getValue() / totalCrSum) * 1000000.0) / 10000.0 : 0.0;
            sectorSlices.add(GroupHoldingsPageDto.SectorSliceDto.builder()
                    .sector(entry.getKey())
                    .percentage(pct)
                    .valueFormatted(String.format(Locale.ENGLISH, "₹ %.4f Cr", entry.getValue()))
                    .color(AdminDbQueryHelper.colorAt(sIdx++))
                    .build());
        }

        List<GroupHoldingsPageDto.GroupHoldingItemDto> filtered = allHoldings.stream()
                .filter(h -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!h.getCompanyName().toLowerCase().contains(q) && !h.getSector().toLowerCase().contains(q)) return false;
                    }
                    if (sectorFilter != null && !sectorFilter.isBlank() && !sectorFilter.equalsIgnoreCase("All Sectors")) {
                        if (!h.getSector().equalsIgnoreCase(sectorFilter)) return false;
                    }
                    return true;
                })
                .collect(Collectors.toList());

        List<GroupHoldingsPageDto.HoldingActivityItemDto> activities = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> actRows = db.queryList(
                    "SELECT st.transferred_at, mc.company_name, st.quantity, COALESCE(ip.full_name, ua.email, 'System') AS actor " +
                    "FROM share_transfers st JOIN market_companies mc ON st.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts ua ON st.to_user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "ORDER BY st.transferred_at DESC LIMIT 6"
            );
            for (Map<String, Object> r : actRows) {
                activities.add(GroupHoldingsPageDto.HoldingActivityItemDto.builder()
                        .dateTime(AdminDbQueryHelper.formatDateTime(r.get("transferred_at")))
                        .company(AdminDbQueryHelper.str(r.get("company_name")))
                        .activity("Share Transfer")
                        .activityTheme("teal")
                        .details(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))) + " shares transferred")
                        .performedBy(AdminDbQueryHelper.str(r.get("actor")))
                        .build());
            }
        }

        List<GroupHoldingsPageDto.HoldingInsightItemDto> insights = List.of(
                GroupHoldingsPageDto.HoldingInsightItemDto.builder().title("Companies Tracked").description(allHoldings.size() + " group companies valued from market price history").icon("shield").theme("green").build(),
                GroupHoldingsPageDto.HoldingInsightItemDto.builder().title("Sector Diversification").description("Holdings spread across " + sectorMap.size() + " sectors").icon("layers").theme("blue").build(),
                GroupHoldingsPageDto.HoldingInsightItemDto.builder().title("Member Holdings").description(AdminDbQueryHelper.formatNumber(totalSharesHeld) + " shares currently held by members").icon("trending-up").theme("purple").build()
        );

        return GroupHoldingsPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Group Holdings")
                .pageSubtitle("View and analyze shareholding structure and holdings across all group companies.")
                .dateFilter(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(kpis)
                .holdingsByCompany(companyBars)
                .sectorHoldings(GroupHoldingsPageDto.SectorHoldingsDistributionDto.builder()
                        .totalValue(AdminDbQueryHelper.formatCrores(totalValuation))
                        .slices(sectorSlices)
                        .build())
                .holdingsDetails(filtered)
                .recentActivities(activities)
                .keyInsights(insights)
                .build();
    }

    public Map<String, String> exportHoldings() {
        return Map.of(
                "status", "READY",
                "fileName", "group_holdings_valuation_report.xlsx",
                "downloadUrl", "/api/v1/admin/parent/holdings/export"
        );
    }

    // ==========================================
    // 7. MARKET ACTIVITY (GROUP LEVEL) PAGE
    // ==========================================
    public MarketActivityGroupPageDto getMarketActivityPage(String query, String sectorFilter, String companyFilter) {
        return getMarketActivityPage(query, sectorFilter, companyFilter, 1, 10, null);
    }

    public MarketActivityGroupPageDto getMarketActivityPage(String query, String sectorFilter, String companyFilter, Integer page, Integer size, String dateRange) {
        int pageNum = page != null && page > 0 ? page : 1;
        int pageSize = size != null && size > 0 ? size : 20;
        String effectiveDate = (dateRange != null && !dateRange.isBlank()) ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now());

        long totalTrades = db != null ? db.queryLong("SELECT COUNT(*) FROM market_trades") : 0;
        BigDecimal totalVolume = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(trade_value), 0) FROM market_trades WHERE status = 'EXECUTED'") : BigDecimal.ZERO;
        long activeMembers = db != null ? db.queryLong("SELECT COUNT(*) FROM user_accounts WHERE account_status = 'ACTIVE'") : 0;
        long companiesTraded = db != null ? db.queryLong("SELECT COUNT(DISTINCT company_id) FROM market_trades") : 0;
        BigDecimal avgVal = totalTrades > 0 ? totalVolume.divide(BigDecimal.valueOf(totalTrades), 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Trade Volume").value(AdminDbQueryHelper.formatCrores(totalVolume)).change("Executed trades").comparisonText("").trend("positive").icon("bar-chart").color("blue").build(),
                KpiCardDto.builder().title("Total Trades").value(AdminDbQueryHelper.formatNumber(totalTrades)).change("Live order book executions").comparisonText("").trend("positive").icon("wallet").color("orange").build(),
                KpiCardDto.builder().title("Active Members").value(String.valueOf(activeMembers)).change("Verified accounts").comparisonText("").trend("positive").icon("users").color("purple").build(),
                KpiCardDto.builder().title("Companies Traded").value(String.valueOf(companiesTraded)).change("Across all sectors").comparisonText("").trend("neutral").icon("building").color("purple").build(),
                KpiCardDto.builder().title("Avg. Trade Value").value("₹ " + AdminDbQueryHelper.formatInr(avgVal)).change("Per execution").comparisonText("").trend("positive").icon("trending-up").color("green").build()
        );

        // Monthly trends
        List<MarketActivityGroupPageDto.MonthlyTrendPointDto> monthlyTrends = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> mRows = db.queryList(
                    "SELECT TO_CHAR(executed_at, 'Mon YYYY') AS mlabel, DATE_TRUNC('month', executed_at) AS msort, " +
                    "COALESCE(SUM(trade_value), 0) AS val, COUNT(*) AS cnt " +
                    "FROM market_trades GROUP BY mlabel, msort ORDER BY msort DESC LIMIT 6"
            );
            Collections.reverse(mRows);
            for (Map<String, Object> r : mRows) {
                monthlyTrends.add(new MarketActivityGroupPageDto.MonthlyTrendPointDto(
                        AdminDbQueryHelper.str(r.get("mlabel")),
                        AdminDbQueryHelper.toCrores(AdminDbQueryHelper.toBigDecimal(r.get("val"))),
                        (int) AdminDbQueryHelper.toLong(r.get("cnt"))
                ));
            }
        }

        // Sector distribution
        List<MarketActivityGroupPageDto.SectorTradeSliceDto> sectorSlices = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> sRows = db.queryList(
                    "SELECT mc.sector, COALESCE(SUM(mt.trade_value), 0) AS val " +
                    "FROM market_trades mt JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "GROUP BY mc.sector ORDER BY val DESC"
            );
            for (int i = 0; i < sRows.size(); i++) {
                Map<String, Object> r = sRows.get(i);
                BigDecimal v = AdminDbQueryHelper.toBigDecimal(r.get("val"));
                double pct = totalVolume.compareTo(BigDecimal.ZERO) > 0
                        ? Math.round((v.doubleValue() / totalVolume.doubleValue()) * 1000000.0) / 10000.0 : 0.0;
                sectorSlices.add(MarketActivityGroupPageDto.SectorTradeSliceDto.builder()
                        .sector(AdminDbQueryHelper.str(r.get("sector")))
                        .percentage(pct)
                        .valueFormatted(AdminDbQueryHelper.formatCrores(v))
                        .color(AdminDbQueryHelper.colorAt(i))
                        .build());
            }
        }

        // Recent Trades table (latest 50)
        List<MarketActivityGroupPageDto.MarketActivityTradeDto> trades = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> tRows = db.queryList(
                    "SELECT mt.trade_id, mt.trade_no, mt.executed_at, mc.company_name, mc.symbol, mc.sector, " +
                    "mt.quantity, mt.trade_price, mt.trade_value, mt.status, " +
                    "COALESCE(bip.full_name, bcp.company_name, bua.email, 'Buyer') AS buyer_name, " +
                    "COALESCE(sip.full_name, scp.company_name, sua.email, 'Seller') AS seller_name " +
                    "FROM market_trades mt " +
                    "JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts bua ON mt.buyer_user_id = bua.user_id " +
                    "LEFT JOIN individual_profiles bip ON bua.user_id = bip.user_id " +
                    "LEFT JOIN corporate_profiles bcp ON bua.user_id = bcp.user_id " +
                    "LEFT JOIN user_accounts sua ON mt.seller_user_id = sua.user_id " +
                    "LEFT JOIN individual_profiles sip ON sua.user_id = sip.user_id " +
                    "LEFT JOIN corporate_profiles scp ON sua.user_id = scp.user_id " +
                    "ORDER BY mt.executed_at DESC LIMIT 50"
            );
            int idx = 1;
            for (Map<String, Object> r : tRows) {
                String compName = AdminDbQueryHelper.str(r.get("company_name"));
                trades.add(MarketActivityGroupPageDto.MarketActivityTradeDto.builder()
                        .id(AdminDbQueryHelper.str(r.get("trade_no")))
                        .number(idx++)
                        .dateTime(AdminDbQueryHelper.formatDateTime(r.get("executed_at")))
                        .company(compName)
                        .companyInitials(AdminDbQueryHelper.initials(compName))
                        .type("Buy")
                        .security(AdminDbQueryHelper.str(r.get("symbol")))
                        .quantity(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))))
                        .price(AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_price"))))
                        .tradeValue(AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_value"))))
                        .buyer(AdminDbQueryHelper.str(r.get("buyer_name")))
                        .seller(AdminDbQueryHelper.str(r.get("seller_name")))
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status"))))
                        .build());
            }
        }

        List<MarketActivityGroupPageDto.MarketActivityTradeDto> filtered = trades.stream()
                .filter(t -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!t.getCompany().toLowerCase().contains(q) &&
                            !t.getBuyer().toLowerCase().contains(q) &&
                            !t.getSeller().toLowerCase().contains(q) &&
                            !t.getId().toLowerCase().contains(q)) {
                            return false;
                        }
                    }
                    if (companyFilter != null && !companyFilter.isBlank() && !companyFilter.equalsIgnoreCase("All Companies")) {
                        if (!t.getCompany().equalsIgnoreCase(companyFilter)) return false;
                    }
                    return true;
                })
                .collect(Collectors.toList());

        // Top traded companies
        List<MarketActivityGroupPageDto.TopTradedCompanyBarDto> topCompanies = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> cRows = db.queryList(
                    "SELECT mc.company_name, COALESCE(SUM(mt.trade_value), 0) AS val " +
                    "FROM market_trades mt JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "GROUP BY mc.company_id, mc.company_name ORDER BY val DESC LIMIT 5"
            );
            for (int i = 0; i < cRows.size(); i++) {
                Map<String, Object> r = cRows.get(i);
                String name = AdminDbQueryHelper.str(r.get("company_name"));
                BigDecimal v = AdminDbQueryHelper.toBigDecimal(r.get("val"));
                topCompanies.add(MarketActivityGroupPageDto.TopTradedCompanyBarDto.builder()
                        .rank(i + 1)
                        .company(name)
                        .initials(AdminDbQueryHelper.initials(name))
                        .tradeValue(AdminDbQueryHelper.formatCrores(v))
                        .valueCr(AdminDbQueryHelper.toCrores(v))
                        .color(AdminDbQueryHelper.colorAt(i))
                        .build());
            }
        }

        List<MarketActivityGroupPageDto.MarketHighlightItemDto> highlights = List.of(
                MarketActivityGroupPageDto.MarketHighlightItemDto.builder().description(AdminDbQueryHelper.formatNumber(totalTrades) + " total trades executed across " + companiesTraded + " companies").icon("refresh-cw").theme("purple").build(),
                MarketActivityGroupPageDto.MarketHighlightItemDto.builder().description("Total cumulative traded volume: " + AdminDbQueryHelper.formatCrores(totalVolume)).icon("trending-up").theme("green").build(),
                MarketActivityGroupPageDto.MarketHighlightItemDto.builder().description("Average trade value: ₹ " + AdminDbQueryHelper.formatInr(avgVal)).icon("pie-chart").theme("blue").build()
        );

        return MarketActivityGroupPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Market Activity (Group Level)")
                .pageSubtitle("Monitor and analyze trading activity across all group companies in real-time.")
                .dateFilter(effectiveDate)
                .kpis(kpis)
                .tradeVolumeTrend(MarketActivityGroupPageDto.TradeVolumeTrendChartDto.builder()
                        .filterRange("Last 6 Months")
                        .monthlyTrends(monthlyTrends)
                        .build())
                .sectorTradeDistribution(MarketActivityGroupPageDto.SectorTradeDistributionDto.builder()
                        .totalTradeValue(AdminDbQueryHelper.formatCrores(totalVolume))
                        .slices(sectorSlices)
                        .build())
                .recentTrades(filtered)
                .totalTrades((int) totalTrades)
                .currentPage(pageNum)
                .totalPages(Math.max(1, (int) Math.ceil((double) totalTrades / pageSize)))
                .topTradedCompanies(topCompanies)
                .highlights(highlights)
                .build();
    }

    public Map<String, String> exportMarketActivity() {
        return Map.of(
                "status", "READY",
                "fileName", "group_market_activity_report.csv",
                "downloadUrl", "/api/v1/admin/parent/market-activity/export"
        );
    }

    // ==========================================
    // 8. GROUP TRADE MONITORING PAGE
    // ==========================================
    public GroupTradeMonitoringPageDto getTradeMonitoringPage(String query, String companyFilter, String sectorFilter, String typeFilter) {
        return getTradeMonitoringPage(query, companyFilter, sectorFilter, typeFilter, 1, 20, null);
    }

    public GroupTradeMonitoringPageDto getTradeMonitoringPage(String query, String companyFilter, String sectorFilter, String typeFilter, Integer page, Integer size, String dateRange) {
        int pageNum = page != null && page > 0 ? page : 1;
        int pageSize = size != null && size > 0 ? size : 20;
        String effectiveDateRange = (dateRange != null && !dateRange.isBlank()) ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now());

        long totalTrades = db != null ? db.queryLong("SELECT COUNT(*) FROM market_trades") : 0;
        BigDecimal totalVolume = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(trade_value), 0) FROM market_trades WHERE status = 'EXECUTED'") : BigDecimal.ZERO;
        long activeTraders = db != null ? db.queryLong("SELECT COUNT(DISTINCT buyer_user_id) FROM market_trades") : 0;
        long companiesInvolved = db != null ? db.queryLong("SELECT COUNT(DISTINCT company_id) FROM market_trades") : 0;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Trades").value(AdminDbQueryHelper.formatNumber(totalTrades)).change("Executed in DB").comparisonText("").trend("positive").icon("refresh-cw").color("blue").build(),
                KpiCardDto.builder().title("Total Trade Value").value(AdminDbQueryHelper.formatCrores(totalVolume)).change("Cumulative value").comparisonText("").trend("positive").icon("rupee").color("orange").build(),
                KpiCardDto.builder().title("Active Traders").value(String.valueOf(activeTraders)).change("Unique buyers").comparisonText("").trend("positive").icon("users").color("purple").build(),
                KpiCardDto.builder().title("Companies Involved").value(String.valueOf(companiesInvolved)).change("Across all sectors").comparisonText("").trend("neutral").icon("building").color("pink").build(),
                KpiCardDto.builder().title("Pending Orders").value(String.valueOf(db != null ? db.queryLong("SELECT COUNT(*) FROM market_orders WHERE status = 'PENDING'") : 0)).change("Open order book").comparisonText("").trend("positive").icon("clock").color("green").build()
        );

        List<GroupTradeMonitoringPageDto.MonthlyMonitoringPointDto> monthlyTrends = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> mRows = db.queryList(
                    "SELECT TO_CHAR(executed_at, 'Mon YYYY') AS mlabel, DATE_TRUNC('month', executed_at) AS msort, " +
                    "COALESCE(SUM(trade_value), 0) AS val, COUNT(*) AS cnt " +
                    "FROM market_trades GROUP BY mlabel, msort ORDER BY msort DESC LIMIT 6"
            );
            Collections.reverse(mRows);
            for (Map<String, Object> r : mRows) {
                monthlyTrends.add(new GroupTradeMonitoringPageDto.MonthlyMonitoringPointDto(
                        AdminDbQueryHelper.str(r.get("mlabel")),
                        AdminDbQueryHelper.toCrores(AdminDbQueryHelper.toBigDecimal(r.get("val"))),
                        (int) AdminDbQueryHelper.toLong(r.get("cnt"))
                ));
            }
        }

        List<MarketActivityGroupPageDto.SectorTradeSliceDto> sectorSlices = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> sRows = db.queryList(
                    "SELECT mc.sector, COALESCE(SUM(mt.trade_value), 0) AS val " +
                    "FROM market_trades mt JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "GROUP BY mc.sector ORDER BY val DESC"
            );
            for (int i = 0; i < sRows.size(); i++) {
                Map<String, Object> r = sRows.get(i);
                BigDecimal v = AdminDbQueryHelper.toBigDecimal(r.get("val"));
                double pct = totalVolume.compareTo(BigDecimal.ZERO) > 0
                        ? Math.round((v.doubleValue() / totalVolume.doubleValue()) * 1000000.0) / 10000.0 : 0.0;
                sectorSlices.add(MarketActivityGroupPageDto.SectorTradeSliceDto.builder()
                        .sector(AdminDbQueryHelper.str(r.get("sector")))
                        .percentage(pct)
                        .valueFormatted(AdminDbQueryHelper.formatCrores(v))
                        .color(AdminDbQueryHelper.colorAt(i))
                        .build());
            }
        }

        List<GroupTradeMonitoringPageDto.TradeMonitoringItemDto> allTrades = new ArrayList<>();
        List<GroupTradeMonitoringPageDto.UnusualTradeActivityItemDto> unusualActivities = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> tRows = db.queryList(
                    "SELECT mt.trade_id, mt.trade_no, mt.executed_at, mc.company_name, mc.symbol, " +
                    "mt.quantity, mt.trade_price, mt.trade_value, mt.status, " +
                    "COALESCE(bip.full_name, bcp.company_name, bua.email, 'Buyer') AS buyer_name, " +
                    "COALESCE(sip.full_name, scp.company_name, sua.email, 'Seller') AS seller_name " +
                    "FROM market_trades mt " +
                    "JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts bua ON mt.buyer_user_id = bua.user_id " +
                    "LEFT JOIN individual_profiles bip ON bua.user_id = bip.user_id " +
                    "LEFT JOIN corporate_profiles bcp ON bua.user_id = bcp.user_id " +
                    "LEFT JOIN user_accounts sua ON mt.seller_user_id = sua.user_id " +
                    "LEFT JOIN individual_profiles sip ON sua.user_id = sip.user_id " +
                    "LEFT JOIN corporate_profiles scp ON sua.user_id = scp.user_id " +
                    "ORDER BY mt.executed_at DESC LIMIT 50"
            );
            int idx = 1;
            for (Map<String, Object> r : tRows) {
                BigDecimal tv = AdminDbQueryHelper.toBigDecimal(r.get("trade_value"));
                String tradeNo = AdminDbQueryHelper.str(r.get("trade_no"));
                String compName = AdminDbQueryHelper.str(r.get("company_name"));
                String dt = AdminDbQueryHelper.formatDateTime(r.get("executed_at"));
                allTrades.add(GroupTradeMonitoringPageDto.TradeMonitoringItemDto.builder()
                        .id("tm-" + r.get("trade_id"))
                        .number(idx++)
                        .tradeId(tradeNo)
                        .dateTime(dt)
                        .buyer(AdminDbQueryHelper.str(r.get("buyer_name")))
                        .seller(AdminDbQueryHelper.str(r.get("seller_name")))
                        .company(compName)
                        .security(AdminDbQueryHelper.str(r.get("symbol")))
                        .quantity(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))))
                        .price("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_price"))))
                        .tradeValue("₹ " + AdminDbQueryHelper.formatInr(tv))
                        .type("Buy")
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status"))))
                        .settlementDate(AdminDbQueryHelper.formatDate(r.get("executed_at")))
                        .build());

                if (tv.compareTo(new BigDecimal("100000")) >= 0 && unusualActivities.size() < 5) {
                    unusualActivities.add(GroupTradeMonitoringPageDto.UnusualTradeActivityItemDto.builder()
                            .dateTime(dt)
                            .tradeId(tradeNo)
                            .company(compName)
                            .alertType("High Value Trade (₹ " + AdminDbQueryHelper.formatInr(tv) + ")")
                            .alertTheme("yellow")
                            .build());
                }
            }
        }

        List<GroupTradeMonitoringPageDto.TradeMonitoringItemDto> filtered = allTrades.stream()
                .filter(t -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!t.getTradeId().toLowerCase().contains(q) &&
                            !t.getBuyer().toLowerCase().contains(q) &&
                            !t.getSeller().toLowerCase().contains(q) &&
                            !t.getCompany().toLowerCase().contains(q)) {
                            return false;
                        }
                    }
                    if (companyFilter != null && !companyFilter.isBlank() && !companyFilter.equalsIgnoreCase("All Companies")) {
                        if (!t.getCompany().equalsIgnoreCase(companyFilter)) return false;
                    }
                    if (typeFilter != null && !typeFilter.isBlank() && !typeFilter.equalsIgnoreCase("All Trade Types")) {
                        if (!t.getType().equalsIgnoreCase(typeFilter)) return false;
                    }
                    return true;
                })
                .collect(Collectors.toList());

        List<GroupTradeMonitoringPageDto.MonitoringInsightItemDto> insights = List.of(
                GroupTradeMonitoringPageDto.MonitoringInsightItemDto.builder().description(AdminDbQueryHelper.formatNumber(totalTrades) + " live executed trades recorded").icon("trending-up").theme("green").build(),
                GroupTradeMonitoringPageDto.MonitoringInsightItemDto.builder().description(companiesInvolved + " companies actively traded").icon("building").theme("purple").build(),
                GroupTradeMonitoringPageDto.MonitoringInsightItemDto.builder().description(unusualActivities.size() + " high-value trades highlighted").icon("alert-triangle").theme("red").build()
        );

        return GroupTradeMonitoringPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Group Trade Monitoring")
                .pageSubtitle("Monitor, track and analyze all trades happening across group companies in real-time.")
                .dateRange(effectiveDateRange)
                .kpis(kpis)
                .trendChart(GroupTradeMonitoringPageDto.TradeValueVolumeTrendDto.builder()
                        .filterRange("Last 6 Months")
                        .monthlyTrends(monthlyTrends)
                        .build())
                .sectorDistribution(MarketActivityGroupPageDto.SectorTradeDistributionDto.builder()
                        .totalTradeValue(AdminDbQueryHelper.formatCrores(totalVolume))
                        .slices(sectorSlices)
                        .build())
                .recentTrades(filtered)
                .totalTrades((int) totalTrades)
                .currentPage(pageNum)
                .totalPages(Math.max(1, (int) Math.ceil((double) totalTrades / pageSize)))
                .unusualActivities(unusualActivities)
                .insights(insights)
                .build();
    }

    public Map<String, String> exportTradeMonitoring() {
        return Map.of(
                "status", "READY",
                "fileName", "group_trade_monitoring_report.pdf",
                "downloadUrl", "/api/v1/admin/parent/trade-monitoring/export"
        );
    }

    // ==========================================
    // 9. ESCROW & SETTLEMENT (GROUP LEVEL) PAGE
    // ==========================================
    public EscrowSettlementGroupPageDto getEscrowSettlementPage(String query, String company, String tradeType, String status) {
        return getEscrowSettlementPage(query, company, tradeType, status, "Escrow Transactions", 1, 20, null);
    }

    public EscrowSettlementGroupPageDto getEscrowSettlementPage(String query, String company, String tradeType, String status, String tab, Integer page, Integer size, String dateRange) {
        int pageNum = page != null && page > 0 ? page : 1;
        int pageSize = size != null && size > 0 ? size : 20;
        String effectiveTab = (tab != null && !tab.isBlank()) ? tab : "Escrow Transactions";
        String effectiveDateRange = (dateRange != null && !dateRange.isBlank()) ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now());

        BigDecimal totalEscrowBal = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(amount), 0) FROM escrows") : BigDecimal.ZERO;
        BigDecimal settledAmt = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(gross_amount), 0) FROM settlements WHERE settlement_status = 'COMPLETED'") : BigDecimal.ZERO;
        BigDecimal pendingAmt = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(amount), 0) FROM escrows WHERE escrow_status NOT IN ('RELEASED', 'Completed', 'Cancelled')") : BigDecimal.ZERO;
        long totalTxnCount = db != null ? db.queryLong("SELECT COUNT(*) FROM escrows") : 0;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Escrow Balance").value(AdminDbQueryHelper.formatCrores(totalEscrowBal)).change("All escrow records").comparisonText("").trend("positive").icon("building").color("blue").build(),
                KpiCardDto.builder().title("Total Settled Amount").value(AdminDbQueryHelper.formatCrores(settledAmt)).change("Completed settlements").comparisonText("").trend("positive").icon("rupee").color("green").build(),
                KpiCardDto.builder().title("Pending Settlement").value(AdminDbQueryHelper.formatCrores(pendingAmt)).change("Active escrows").comparisonText("").trend("positive").icon("clock").color("orange").build(),
                KpiCardDto.builder().title("Total Transactions").value(String.valueOf(totalTxnCount)).change("Escrow ledger").comparisonText("").trend("positive").icon("file-text").color("purple").build(),
                KpiCardDto.builder().title("Dispute Amount").value("₹ 0").change("0 disputes").comparisonText("").trend("positive").icon("shield").color("blue").build()
        );

        List<EscrowSettlementGroupPageDto.MonthlyEscrowPointDto> monthlyData = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> mRows = db.queryList(
                    "SELECT TO_CHAR(created_at, 'Mon YYYY') AS mlabel, DATE_TRUNC('month', created_at) AS msort, COALESCE(SUM(amount), 0) AS val " +
                    "FROM escrows GROUP BY mlabel, msort ORDER BY msort DESC LIMIT 6"
            );
            Collections.reverse(mRows);
            for (Map<String, Object> r : mRows) {
                monthlyData.add(new EscrowSettlementGroupPageDto.MonthlyEscrowPointDto(
                        AdminDbQueryHelper.str(r.get("mlabel")),
                        AdminDbQueryHelper.toCrores(AdminDbQueryHelper.toBigDecimal(r.get("val")))
                ));
            }
        }

        List<EscrowSettlementGroupPageDto.SettlementStatusSliceDto> statusSlices = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> sRows = db.queryList("SELECT escrow_status, COALESCE(SUM(amount), 0) AS val FROM escrows GROUP BY escrow_status");
            for (int i = 0; i < sRows.size(); i++) {
                Map<String, Object> r = sRows.get(i);
                BigDecimal v = AdminDbQueryHelper.toBigDecimal(r.get("val"));
                double pct = totalEscrowBal.compareTo(BigDecimal.ZERO) > 0
                        ? Math.round((v.doubleValue() / totalEscrowBal.doubleValue()) * 1000000.0) / 10000.0 : 0.0;
                statusSlices.add(EscrowSettlementGroupPageDto.SettlementStatusSliceDto.builder()
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("escrow_status"))))
                        .percentage(pct)
                        .amountFormatted("₹ " + AdminDbQueryHelper.formatInr(v))
                        .color(AdminDbQueryHelper.colorAt(i))
                        .build());
            }
        }

        List<EscrowSettlementGroupPageDto.EscrowTransactionItemDto> allEscrows = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> eRows = db.queryList(
                    "SELECT e.escrow_id, e.escrow_reference, e.amount, e.escrow_status, e.created_at, e.released_at, " +
                    "COALESCE(bip.full_name, bcp.company_name, bua.email, 'Buyer') AS buyer_name, " +
                    "COALESCE(sip.full_name, scp.company_name, sua.email, 'Seller') AS seller_name, " +
                    "COALESCE(mc.company_name, 'Atirath Group') AS company_name " +
                    "FROM escrows e " +
                    "LEFT JOIN market_trades mt ON e.trade_id = mt.trade_id " +
                    "LEFT JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts bua ON e.buyer_user_id = bua.user_id " +
                    "LEFT JOIN individual_profiles bip ON bua.user_id = bip.user_id " +
                    "LEFT JOIN corporate_profiles bcp ON bua.user_id = bcp.user_id " +
                    "LEFT JOIN user_accounts sua ON e.seller_user_id = sua.user_id " +
                    "LEFT JOIN individual_profiles sip ON sua.user_id = sip.user_id " +
                    "LEFT JOIN corporate_profiles scp ON sua.user_id = scp.user_id " +
                    "ORDER BY e.created_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : eRows) {
                String dispSt = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("escrow_status")));
                String amtFmt = AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("amount")));
                allEscrows.add(EscrowSettlementGroupPageDto.EscrowTransactionItemDto.builder()
                        .id("esc-" + r.get("escrow_id"))
                        .number(idx++)
                        .tradeId(AdminDbQueryHelper.str(r.get("escrow_reference")))
                        .dateTime(AdminDbQueryHelper.formatDateTime(r.get("created_at")))
                        .buyer(AdminDbQueryHelper.str(r.get("buyer_name")))
                        .seller(AdminDbQueryHelper.str(r.get("seller_name")))
                        .company(AdminDbQueryHelper.str(r.get("company_name")))
                        .escrowAmount(amtFmt)
                        .tradeValue(amtFmt)
                        .settlementDate(r.get("released_at") != null ? AdminDbQueryHelper.formatDate(r.get("released_at")) : "-")
                        .status(dispSt)
                        .statusTheme(AdminDbQueryHelper.statusTheme(dispSt))
                        .build());
            }
        }
        allEscrows.addAll(customEscrowTransactions);

        List<EscrowSettlementGroupPageDto.EscrowTransactionItemDto> filtered = allEscrows.stream()
                .filter(e -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!e.getTradeId().toLowerCase().contains(q) &&
                            !e.getBuyer().toLowerCase().contains(q) &&
                            !e.getSeller().toLowerCase().contains(q) &&
                            !e.getCompany().toLowerCase().contains(q)) return false;
                    }
                    if (company != null && !company.isBlank() && !company.equalsIgnoreCase("All Companies")) {
                        if (!e.getCompany().equalsIgnoreCase(company)) return false;
                    }
                    if (status != null && !status.isBlank() && !status.equalsIgnoreCase("All Status")) {
                        if (!e.getStatus().equalsIgnoreCase(status)) return false;
                    }
                    return true;
                }).collect(Collectors.toList());

        List<EscrowSettlementGroupPageDto.RecentSettlementActivityItemDto> recentSettlements = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> stRows = db.queryList(
                    "SELECT s.settlement_reference, s.gross_amount, s.settlement_status, s.settled_at, COALESCE(mc.company_name, 'Atirath Group') AS company_name " +
                    "FROM settlements s LEFT JOIN market_trades mt ON s.trade_id = mt.trade_id LEFT JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "ORDER BY s.settled_at DESC LIMIT 8"
            );
            for (Map<String, Object> r : stRows) {
                recentSettlements.add(EscrowSettlementGroupPageDto.RecentSettlementActivityItemDto.builder()
                        .dateTime(AdminDbQueryHelper.formatDateTime(r.get("settled_at")))
                        .tradeId(AdminDbQueryHelper.str(r.get("settlement_reference")))
                        .company(AdminDbQueryHelper.str(r.get("company_name")))
                        .amount(AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("gross_amount"))))
                        .status(AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("settlement_status"))))
                        .build());
            }
        }

        List<EscrowSettlementGroupPageDto.SettlementInsightItemDto> insights = List.of(
                EscrowSettlementGroupPageDto.SettlementInsightItemDto.builder().description(totalTxnCount + " total escrow transactions tracked").icon("shield").theme("blue").build(),
                EscrowSettlementGroupPageDto.SettlementInsightItemDto.builder().description(AdminDbQueryHelper.formatCrores(settledAmt) + " settled via completed settlements").icon("check-circle").theme("green").build(),
                EscrowSettlementGroupPageDto.SettlementInsightItemDto.builder().description(AdminDbQueryHelper.formatCrores(pendingAmt) + " currently pending in escrow").icon("clock").theme("orange").build()
        );

        return EscrowSettlementGroupPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Escrow & Settlement (Group Level)")
                .pageSubtitle("Manage escrow accounts, monitor settlements and track fund flows across all group companies.")
                .dateRange(effectiveDateRange)
                .kpis(kpis)
                .escrowTrend(EscrowSettlementGroupPageDto.EscrowTrendChartDto.builder()
                        .filterRange("Last 6 Months")
                        .monthlyData(monthlyData)
                        .build())
                .settlementStatus(EscrowSettlementGroupPageDto.SettlementStatusDonutDto.builder()
                        .totalTrades(AdminDbQueryHelper.formatCrores(totalEscrowBal))
                        .slices(statusSlices)
                        .build())
                .tabs(List.of("Escrow Transactions", "Pending Settlements", "Dispute Management", "Escrow Accounts", "Settlement Reports"))
                .activeTab(effectiveTab)
                .transactions(filtered)
                .totalTransactions(filtered.size())
                .currentPage(pageNum)
                .totalPages(Math.max(1, (int) Math.ceil((double) filtered.size() / pageSize)))
                .pendingSettlementSummary(List.of())
                .recentSettlementActivity(recentSettlements)
                .keyInsights(insights)
                .build();
    }

    public EscrowSettlementGroupPageDto.EscrowTransactionItemDto addEscrowTransaction(AddEscrowRequestDto req) {
        int nextNum = escrowCounter.incrementAndGet();
        String tradeId = req.getTradeId() != null ? req.getTradeId() : "ESC-NEW-" + nextNum;
        EscrowSettlementGroupPageDto.EscrowTransactionItemDto item = EscrowSettlementGroupPageDto.EscrowTransactionItemDto.builder()
                .id("esc-" + nextNum)
                .number(nextNum)
                .tradeId(tradeId)
                .dateTime(AdminDbQueryHelper.formatDateTime(java.time.OffsetDateTime.now()))
                .buyer(req.getBuyer() != null ? req.getBuyer() : "Buyer")
                .seller(req.getSeller() != null ? req.getSeller() : "Seller")
                .company(req.getCompany() != null ? req.getCompany() : "Atirath Holdings")
                .escrowAmount(req.getEscrowAmount() != null ? req.getEscrowAmount() : "0")
                .tradeValue(req.getTradeValue() != null ? req.getTradeValue() : "0")
                .settlementDate(req.getSettlementDate() != null ? req.getSettlementDate() : "-")
                .status("Pending")
                .statusTheme("orange")
                .build();
        customEscrowTransactions.add(0, item);
        return item;
    }

    public Map<String, String> exportEscrowSettlement() {
        return Map.of(
                "status", "READY",
                "fileName", "group_escrow_settlement_report.pdf",
                "downloadUrl", "/api/v1/admin/parent/escrow-settlement/export"
        );
    }

    // ==========================================
    // 10. APPROVALS PAGE
    // ==========================================
    private List<ApprovalsPageDto.ApprovalItemDto> loadApprovalsFromDb() {
        List<ApprovalsPageDto.ApprovalItemDto> items = new ArrayList<>();
        int idx = 1;
        if (db != null) {
            // Pending market orders requiring admin oversight
            List<Map<String, Object>> ordRows = db.queryList(
                    "SELECT mo.order_id, mo.order_no, mo.placed_at, mo.order_side, mo.quantity, mo.order_value, mo.status, " +
                    "mc.company_name, COALESCE(ip.full_name, cp.company_name, ua.email, 'Member') AS req_by " +
                    "FROM market_orders mo " +
                    "JOIN market_companies mc ON mo.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts ua ON mo.user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                    "WHERE mo.status IN ('PENDING', 'IN_ESCROW') " +
                    "ORDER BY mo.placed_at DESC LIMIT 30"
            );
            for (Map<String, Object> r : ordRows) {
                String reqId = AdminDbQueryHelper.str(r.get("order_no"));
                String dt = AdminDbQueryHelper.formatDateTime(r.get("placed_at"));
                String comp = AdminDbQueryHelper.str(r.get("company_name"));
                String reqBy = AdminDbQueryHelper.str(r.get("req_by"));
                BigDecimal val = AdminDbQueryHelper.toBigDecimal(r.get("order_value"));
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")));
                String prio = val.compareTo(new BigDecimal("100000")) >= 0 ? "High" : "Medium";

                ApprovalsPageDto.ApprovalItemDto item = ApprovalsPageDto.ApprovalItemDto.builder()
                        .id("ord-" + r.get("order_id"))
                        .number(idx++)
                        .requestId(reqId)
                        .dateTime(dt)
                        .approvalType("Trade Order (" + AdminDbQueryHelper.str(r.get("order_side")) + ")")
                        .company(comp)
                        .requestedBy(reqBy)
                        .amountOrDetails("₹ " + AdminDbQueryHelper.formatInr(val) + " (" + AdminDbQueryHelper.toLong(r.get("quantity")) + " shares)")
                        .priority(prio)
                        .priorityTheme("High".equals(prio) ? "red" : "yellow")
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .build();
                items.add(item);

                approvalDetailsMap.putIfAbsent(reqId, ApprovalDetailDto.builder()
                        .requestId(reqId)
                        .title("Order Approval - " + comp)
                        .requestedOn("Requested on " + dt)
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .tabs(List.of("Details", "History", "Comments", "Related Docs"))
                        .activeTab("Details")
                        .approvalType(item.getApprovalType())
                        .company(comp)
                        .requestedBy(reqBy)
                        .dateTime(dt)
                        .shares(String.valueOf(AdminDbQueryHelper.toLong(r.get("quantity"))))
                        .shareholder(reqBy)
                        .consideration("₹ " + AdminDbQueryHelper.formatInr(val))
                        .priority(prio)
                        .description("Live market order awaiting execution/approval")
                        .attachments(List.of())
                        .build());
            }

            // Active negotiations
            List<Map<String, Object>> negRows = db.queryList(
                    "SELECT n.negotiation_id, n.negotiation_no, n.created_at, n.quantity, n.proposed_price, n.status, " +
                    "mc.company_name, COALESCE(ip.full_name, cp.company_name, ua.email, 'Member') AS req_by " +
                    "FROM negotiations n " +
                    "JOIN market_companies mc ON n.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts ua ON n.initiator_user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                    "ORDER BY n.created_at DESC LIMIT 20"
            );
            for (Map<String, Object> r : negRows) {
                String reqId = AdminDbQueryHelper.str(r.get("negotiation_no"));
                String dt = AdminDbQueryHelper.formatDateTime(r.get("created_at"));
                String comp = AdminDbQueryHelper.str(r.get("company_name"));
                String reqBy = AdminDbQueryHelper.str(r.get("req_by"));
                BigDecimal val = AdminDbQueryHelper.toBigDecimal(r.get("proposed_price")).multiply(BigDecimal.valueOf(AdminDbQueryHelper.toLong(r.get("quantity"))));
                String rawSt = AdminDbQueryHelper.str(r.get("status"));
                String st = "ACTIVE".equalsIgnoreCase(rawSt) ? "Pending" : AdminDbQueryHelper.toDisplayStatus(rawSt);

                ApprovalsPageDto.ApprovalItemDto item = ApprovalsPageDto.ApprovalItemDto.builder()
                        .id("neg-" + r.get("negotiation_id"))
                        .number(idx++)
                        .requestId(reqId)
                        .dateTime(dt)
                        .approvalType("Share Negotiation")
                        .company(comp)
                        .requestedBy(reqBy)
                        .amountOrDetails("₹ " + AdminDbQueryHelper.formatInr(val) + " (" + AdminDbQueryHelper.toLong(r.get("quantity")) + " shares)")
                        .priority("Medium")
                        .priorityTheme("yellow")
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .build();
                items.add(item);

                approvalDetailsMap.putIfAbsent(reqId, ApprovalDetailDto.builder()
                        .requestId(reqId)
                        .title("Negotiation Request - " + comp)
                        .requestedOn("Requested on " + dt)
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .tabs(List.of("Details", "History", "Comments", "Related Docs"))
                        .activeTab("Details")
                        .approvalType("Share Negotiation")
                        .company(comp)
                        .requestedBy(reqBy)
                        .dateTime(dt)
                        .shares(String.valueOf(AdminDbQueryHelper.toLong(r.get("quantity"))))
                        .shareholder(reqBy)
                        .consideration("₹ " + AdminDbQueryHelper.formatInr(val))
                        .priority("Medium")
                        .description("Bilateral share negotiation record")
                        .attachments(List.of())
                        .build());
            }
        }
        items.addAll(0, customApprovalsList);
        return items;
    }

    public ApprovalsPageDto getApprovalsPage(String query, String company, String approvalType, String status, String priority) {
        return getApprovalsPage(query, company, approvalType, status, priority, "All", 1, 20, null);
    }

    public ApprovalsPageDto getApprovalsPage(String query, String company, String approvalType, String status, String priority, String tab, Integer page, Integer size, String dateRange) {
        int pageNum = page != null && page > 0 ? page : 1;
        int pageSize = size != null && size > 0 ? size : 20;
        String effectiveTab = (tab != null && !tab.isBlank()) ? tab : "All";
        String effectiveDateRange = (dateRange != null && !dateRange.isBlank()) ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now());

        List<ApprovalsPageDto.ApprovalItemDto> all = loadApprovalsFromDb();
        long pendCount = all.stream().filter(a -> "Pending".equalsIgnoreCase(a.getStatus()) || "Funds in Escrow".equalsIgnoreCase(a.getStatus())).count();
        long revCount = all.stream().filter(a -> "Under Review".equalsIgnoreCase(a.getStatus())).count();
        long appCount = all.stream().filter(a -> "Approved".equalsIgnoreCase(a.getStatus()) || "Completed".equalsIgnoreCase(a.getStatus())).count();
        long rejCount = all.stream().filter(a -> "Rejected".equalsIgnoreCase(a.getStatus()) || "Cancelled".equalsIgnoreCase(a.getStatus())).count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Requests").value(String.valueOf(all.size())).change("Live items").comparisonText("").trend("positive").icon("file-text").color("purple").build(),
                KpiCardDto.builder().title("Pending").value(String.valueOf(pendCount)).change("Action needed").comparisonText("").trend("neutral").icon("clock").color("orange").build(),
                KpiCardDto.builder().title("Approved").value(String.valueOf(appCount)).change("Processed").comparisonText("").trend("positive").icon("check-circle").color("green").build(),
                KpiCardDto.builder().title("Rejected").value(String.valueOf(rejCount)).change("Declined").comparisonText("").trend("negative").icon("x-circle").color("red").build(),
                KpiCardDto.builder().title("Under Review").value(String.valueOf(revCount)).change("In progress").comparisonText("").trend("positive").icon("users").color("blue").build()
        );

        List<ApprovalsPageDto.TabCountDto> tabs = List.of(
                new ApprovalsPageDto.TabCountDto("All", "All Approvals", all.size()),
                new ApprovalsPageDto.TabCountDto("Pending", "Pending", (int) pendCount),
                new ApprovalsPageDto.TabCountDto("UnderReview", "Under Review", (int) revCount),
                new ApprovalsPageDto.TabCountDto("Approved", "Approved", (int) appCount),
                new ApprovalsPageDto.TabCountDto("Rejected", "Rejected", (int) rejCount)
        );

        List<ApprovalsPageDto.ApprovalItemDto> filtered = all.stream()
                .filter(a -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!a.getRequestId().toLowerCase().contains(q) &&
                            !a.getCompany().toLowerCase().contains(q) &&
                            !a.getRequestedBy().toLowerCase().contains(q) &&
                            !a.getApprovalType().toLowerCase().contains(q)) return false;
                    }
                    if (company != null && !company.isBlank() && !company.equalsIgnoreCase("All Companies")) {
                        if (!a.getCompany().equalsIgnoreCase(company)) return false;
                    }
                    if (approvalType != null && !approvalType.isBlank() && !approvalType.equalsIgnoreCase("All Approval Types")) {
                        if (!a.getApprovalType().toLowerCase().contains(approvalType.toLowerCase())) return false;
                    }
                    if (status != null && !status.isBlank() && !status.equalsIgnoreCase("All Status")) {
                        if (!a.getStatus().equalsIgnoreCase(status)) return false;
                    }
                    if (priority != null && !priority.isBlank() && !priority.equalsIgnoreCase("All Priority")) {
                        if (!a.getPriority().equalsIgnoreCase(priority)) return false;
                    }
                    if (tab != null && !tab.isBlank() && !tab.equalsIgnoreCase("All") && !tab.equalsIgnoreCase("All Approvals")) {
                        if (tab.equalsIgnoreCase("UnderReview") || tab.equalsIgnoreCase("Under Review")) {
                            if (!a.getStatus().equalsIgnoreCase("Under Review")) return false;
                        } else if (!a.getStatus().equalsIgnoreCase(tab)) {
                            return false;
                        }
                    }
                    return true;
                }).collect(Collectors.toList());

        Map<String, Long> typeCounts = all.stream().collect(Collectors.groupingBy(ApprovalsPageDto.ApprovalItemDto::getApprovalType, Collectors.counting()));
        List<ApprovalsPageDto.TypeSliceDto> slices = new ArrayList<>();
        int ti = 0;
        for (Map.Entry<String, Long> e : typeCounts.entrySet()) {
            double pct = !all.isEmpty() ? Math.round(e.getValue() * 1000000.0 / all.size()) / 10000.0 : 0.0;
            slices.add(new ApprovalsPageDto.TypeSliceDto(e.getKey(), e.getValue().intValue(), pct, AdminDbQueryHelper.colorAt(ti++)));
        }

        ApprovalDetailDto selected = !filtered.isEmpty() ? approvalDetailsMap.get(filtered.get(0).getRequestId()) : null;

        return ApprovalsPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Approvals")
                .pageSubtitle("Review and process pending approvals across all group companies.")
                .dateRange(effectiveDateRange)
                .kpis(kpis)
                .tabs(tabs)
                .activeTab(effectiveTab)
                .approvals(filtered)
                .totalRequests(filtered.size())
                .currentPage(pageNum)
                .totalPages(Math.max(1, (int) Math.ceil((double) filtered.size() / pageSize)))
                .selectedApprovalDetail(selected)
                .approvalsByType(ApprovalsPageDto.ApprovalsByTypeDonutDto.builder()
                        .totalRequests(String.valueOf(all.size()))
                        .slices(slices)
                        .build())
                .approvalTrend(ApprovalsPageDto.ApprovalTrendChartDto.builder()
                        .filterRange("Live Status")
                        .monthlyData(List.of(new ApprovalsPageDto.MonthlyApprovalTrendDto("Current", (int) pendCount, (int) appCount, (int) rejCount)))
                        .build())
                .build();
    }

    public ApprovalDetailDto getApprovalDetail(String id) {
        if (!approvalDetailsMap.containsKey(id)) loadApprovalsFromDb();
        return approvalDetailsMap.get(id);
    }

    public ApprovalDetailDto addApprovalRequest(AddApprovalRequestDto req) {
        int nextNum = approvalCounter.incrementAndGet();
        String reqId = "APR-2026-" + nextNum;
        String nowDt = AdminDbQueryHelper.formatDateTime(java.time.OffsetDateTime.now());

        ApprovalsPageDto.ApprovalItemDto item = ApprovalsPageDto.ApprovalItemDto.builder()
                .id("apr-" + nextNum)
                .number(nextNum)
                .requestId(reqId)
                .dateTime(nowDt)
                .approvalType(req.getApprovalType() != null ? req.getApprovalType() : "General Approval")
                .company(req.getCompany() != null ? req.getCompany() : "Atirath Holdings")
                .requestedBy(req.getRequestedBy() != null ? req.getRequestedBy() : "Admin User")
                .amountOrDetails(req.getAmountOrDetails() != null ? req.getAmountOrDetails() : "-")
                .priority(req.getPriority() != null ? req.getPriority() : "Medium")
                .priorityTheme("yellow")
                .status("Pending")
                .statusTheme("yellow")
                .build();
        customApprovalsList.add(0, item);

        ApprovalDetailDto detail = ApprovalDetailDto.builder()
                .requestId(reqId)
                .title(item.getApprovalType() + " Request")
                .requestedOn("Requested on " + nowDt)
                .status("Pending")
                .statusTheme("yellow")
                .tabs(List.of("Details", "History", "Comments", "Related Docs"))
                .activeTab("Details")
                .approvalType(item.getApprovalType())
                .company(item.getCompany())
                .requestedBy(item.getRequestedBy())
                .dateTime(nowDt)
                .priority(item.getPriority())
                .description(req.getDescription() != null ? req.getDescription() : "Approval request")
                .attachments(List.of())
                .build();
        approvalDetailsMap.put(reqId, detail);
        return detail;
    }

    public ApprovalDetailDto approveRequest(String id) {
        ApprovalDetailDto detail = getApprovalDetail(id);
        if (detail != null) {
            detail.setStatus("Approved");
            detail.setStatusTheme("green");
        }
        customApprovalsList.stream().filter(a -> a.getRequestId().equalsIgnoreCase(id)).findFirst().ifPresent(a -> {
            a.setStatus("Approved");
            a.setStatusTheme("green");
        });
        return detail;
    }

    public ApprovalDetailDto rejectRequest(String id) {
        ApprovalDetailDto detail = getApprovalDetail(id);
        if (detail != null) {
            detail.setStatus("Rejected");
            detail.setStatusTheme("red");
        }
        customApprovalsList.stream().filter(a -> a.getRequestId().equalsIgnoreCase(id)).findFirst().ifPresent(a -> {
            a.setStatus("Rejected");
            a.setStatusTheme("red");
        });
        return detail;
    }

    // ==========================================
    // 11. EXTERNAL INVESTOR REQUESTS PAGE
    // ==========================================
    private List<ExternalInvestorRequestsPageDto.InvestorRequestItemDto> loadInvestorRequestsFromDb() {
        List<ExternalInvestorRequestsPageDto.InvestorRequestItemDto> items = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT n.negotiation_id, n.negotiation_no, n.created_at, n.quantity, n.proposed_price, n.status, " +
                    "mc.company_name, mc.sector, " +
                    "COALESCE(ip.full_name, cp.company_name, ua.email, 'Investor') AS inv_name, " +
                    "ua.email, ua.mobile_number, ua.account_type " +
                    "FROM negotiations n " +
                    "JOIN market_companies mc ON n.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts ua ON n.initiator_user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                    "ORDER BY n.created_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String reqId = AdminDbQueryHelper.str(r.get("negotiation_no"));
                String dt = AdminDbQueryHelper.formatDateTime(r.get("created_at"));
                String invName = AdminDbQueryHelper.str(r.get("inv_name"));
                String comp = AdminDbQueryHelper.str(r.get("company_name"));
                String sector = AdminDbQueryHelper.str(r.get("sector"));
                BigDecimal val = AdminDbQueryHelper.toBigDecimal(r.get("proposed_price")).multiply(BigDecimal.valueOf(AdminDbQueryHelper.toLong(r.get("quantity"))));
                String rawSt = AdminDbQueryHelper.str(r.get("status"));
                String st = "ACTIVE".equalsIgnoreCase(rawSt) ? "Pending" : AdminDbQueryHelper.toDisplayStatus(rawSt);

                items.add(ExternalInvestorRequestsPageDto.InvestorRequestItemDto.builder()
                        .id("inv-" + r.get("negotiation_id"))
                        .number(idx++)
                        .requestId(reqId)
                        .dateTime(dt)
                        .investorName(invName)
                        .company(comp)
                        .sector(sector)
                        .investmentAmount(AdminDbQueryHelper.formatInr(val))
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .build());

                investorDetailsMap.putIfAbsent(reqId, InvestorRequestDetailDto.builder()
                        .requestId(reqId)
                        .investorName(invName)
                        .requestedOn("Requested on " + dt)
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .tabs(List.of("Details", "Documents", "Comments", "History"))
                        .activeTab("Details")
                        .investorType(AdminDbQueryHelper.strOr(r.get("account_type"), "INDIVIDUAL"))
                        .contactEmail(AdminDbQueryHelper.strOr(r.get("email"), "-"))
                        .contactPhone(AdminDbQueryHelper.strOr(r.get("mobile_number"), "-"))
                        .company(comp)
                        .sector(sector)
                        .investmentType("Equity Negotiation")
                        .proposedAmount("₹ " + AdminDbQueryHelper.formatInr(val))
                        .proposedEquity(AdminDbQueryHelper.toLong(r.get("quantity")) + " shares")
                        .purpose("Direct Equity Acquisition")
                        .expectedRoi("-")
                        .timeline("-")
                        .assignedTo("Admin Review")
                        .description("Negotiation " + reqId + " for " + AdminDbQueryHelper.toLong(r.get("quantity")) + " shares @ ₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("proposed_price"))))
                        .build());
            }
        }
        items.addAll(0, customInvestorRequests);
        return items;
    }

    public ExternalInvestorRequestsPageDto getInvestorRequestsPage(String query, String sector, String investmentType, String status) {
        return getInvestorRequestsPage(query, sector, investmentType, status, "All", 1, 20, null);
    }

    public ExternalInvestorRequestsPageDto getInvestorRequestsPage(String query, String sector, String investmentType, String status, String tab, Integer page, Integer size, String dateRange) {
        int pageNum = page != null && page > 0 ? page : 1;
        int pageSize = size != null && size > 0 ? size : 20;
        String effectiveTab = (tab != null && !tab.isBlank()) ? tab : "All";
        String effectiveDateRange = (dateRange != null && !dateRange.isBlank()) ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now());

        List<ExternalInvestorRequestsPageDto.InvestorRequestItemDto> all = loadInvestorRequestsFromDb();
        long pendCount = all.stream().filter(r -> "Pending".equalsIgnoreCase(r.getStatus())).count();
        long evalCount = all.stream().filter(r -> "Under Review".equalsIgnoreCase(r.getStatus())).count();
        long appCount = all.stream().filter(r -> "Approved".equalsIgnoreCase(r.getStatus()) || "Completed".equalsIgnoreCase(r.getStatus())).count();
        long rejCount = all.stream().filter(r -> "Rejected".equalsIgnoreCase(r.getStatus()) || "Cancelled".equalsIgnoreCase(r.getStatus())).count();

        BigDecimal totalVal = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(proposed_price * quantity), 0) FROM negotiations") : BigDecimal.ZERO;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Requests").value(String.valueOf(all.size())).change("Negotiations & proposals").comparisonText("").trend("positive").icon("users").color("blue").build(),
                KpiCardDto.builder().title("Pending Review").value(String.valueOf(pendCount)).change("Open negotiations").comparisonText("").trend("neutral").icon("clock").color("orange").build(),
                KpiCardDto.builder().title("Approved").value(String.valueOf(appCount)).change("Accepted").comparisonText("").trend("positive").icon("check-circle").color("green").build(),
                KpiCardDto.builder().title("Rejected").value(String.valueOf(rejCount)).change("Declined").comparisonText("").trend("negative").icon("x-circle").color("red").build(),
                KpiCardDto.builder().title("Total Investment Value").value(AdminDbQueryHelper.formatCrores(totalVal)).change("Proposed value").comparisonText("").trend("positive").icon("rupee").color("green").build()
        );

        List<ApprovalsPageDto.TabCountDto> tabs = List.of(
                new ApprovalsPageDto.TabCountDto("All", "All Requests", all.size()),
                new ApprovalsPageDto.TabCountDto("Pending", "Pending", (int) pendCount),
                new ApprovalsPageDto.TabCountDto("UnderEvaluation", "Under Evaluation", (int) evalCount),
                new ApprovalsPageDto.TabCountDto("Approved", "Approved", (int) appCount),
                new ApprovalsPageDto.TabCountDto("Rejected", "Rejected", (int) rejCount)
        );

        List<ExternalInvestorRequestsPageDto.InvestorRequestItemDto> filtered = all.stream()
                .filter(r -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!r.getRequestId().toLowerCase().contains(q) &&
                            !r.getInvestorName().toLowerCase().contains(q) &&
                            !r.getCompany().toLowerCase().contains(q) &&
                            !r.getSector().toLowerCase().contains(q)) return false;
                    }
                    if (sector != null && !sector.isBlank() && !sector.equalsIgnoreCase("All Sectors")) {
                        if (!r.getSector().equalsIgnoreCase(sector)) return false;
                    }
                    if (status != null && !status.isBlank() && !status.equalsIgnoreCase("All Status")) {
                        if (!r.getStatus().equalsIgnoreCase(status)) return false;
                    }
                    if (tab != null && !tab.isBlank() && !tab.equalsIgnoreCase("All") && !tab.equalsIgnoreCase("All Requests")) {
                        if (tab.equalsIgnoreCase("UnderEvaluation") || tab.equalsIgnoreCase("Under Evaluation")) {
                            if (!r.getStatus().equalsIgnoreCase("Under Review")) return false;
                        } else if (!r.getStatus().equalsIgnoreCase(tab)) {
                            return false;
                        }
                    }
                    return true;
                }).collect(Collectors.toList());

        Map<String, Long> byCompCount = all.stream().collect(Collectors.groupingBy(ExternalInvestorRequestsPageDto.InvestorRequestItemDto::getCompany, Collectors.counting()));
        List<ExternalInvestorRequestsPageDto.CompanyRequestSliceDto> compSlices = new ArrayList<>();
        int ci = 0;
        for (Map.Entry<String, Long> e : byCompCount.entrySet()) {
            double pct = !all.isEmpty() ? Math.round(e.getValue() * 1000000.0 / all.size()) / 10000.0 : 0.0;
            compSlices.add(new ExternalInvestorRequestsPageDto.CompanyRequestSliceDto(e.getKey(), e.getValue().intValue(), pct, AdminDbQueryHelper.colorAt(ci++)));
        }

        InvestorRequestDetailDto selected = !filtered.isEmpty() ? investorDetailsMap.get(filtered.get(0).getRequestId()) : null;

        return ExternalInvestorRequestsPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("External Investor Requests")
                .pageSubtitle("Manage, review and process investment requests from external investors.")
                .dateRange(effectiveDateRange)
                .kpis(kpis)
                .tabs(tabs)
                .activeTab(effectiveTab)
                .requests(filtered)
                .totalRequests(filtered.size())
                .currentPage(pageNum)
                .totalPages(Math.max(1, (int) Math.ceil((double) filtered.size() / pageSize)))
                .selectedRequestDetail(selected)
                .requestsByCompany(ExternalInvestorRequestsPageDto.InvestmentRequestsByCompanyDonutDto.builder()
                        .totalRequests(String.valueOf(all.size()))
                        .slices(compSlices)
                        .build())
                .statusTrend(ApprovalsPageDto.ApprovalTrendChartDto.builder()
                        .filterRange("Current")
                        .monthlyData(List.of(new ApprovalsPageDto.MonthlyApprovalTrendDto("Active", (int) pendCount, (int) appCount, (int) rejCount)))
                        .build())
                .topInvestorTypes(List.of())
                .build();
    }

    public InvestorRequestDetailDto getInvestorRequestDetail(String id) {
        if (!investorDetailsMap.containsKey(id)) loadInvestorRequestsFromDb();
        return investorDetailsMap.get(id);
    }

    public InvestorRequestDetailDto addInvestorRequest(AddInvestorRequestDto req) {
        int nextNum = investorCounter.incrementAndGet();
        String reqId = "INV-2026-" + nextNum;
        String nowDt = AdminDbQueryHelper.formatDateTime(java.time.OffsetDateTime.now());

        ExternalInvestorRequestsPageDto.InvestorRequestItemDto item = ExternalInvestorRequestsPageDto.InvestorRequestItemDto.builder()
                .id("inv-" + nextNum)
                .number(nextNum)
                .requestId(reqId)
                .dateTime(nowDt)
                .investorName(req.getInvestorName())
                .company(req.getCompany() != null ? req.getCompany() : "Atirath Holdings")
                .sector(req.getSector() != null ? req.getSector() : "Diversified")
                .investmentAmount(req.getProposedAmount() != null ? req.getProposedAmount() : "0")
                .status("Pending")
                .statusTheme("yellow")
                .build();
        customInvestorRequests.add(0, item);

        InvestorRequestDetailDto detail = InvestorRequestDetailDto.builder()
                .requestId(reqId)
                .investorName(req.getInvestorName())
                .requestedOn("Requested on " + nowDt)
                .status("Pending")
                .statusTheme("yellow")
                .tabs(List.of("Details", "Documents", "Comments", "History"))
                .activeTab("Details")
                .investorType(req.getInvestorType() != null ? req.getInvestorType() : "Individual")
                .contactEmail(req.getContactEmail() != null ? req.getContactEmail() : "-")
                .contactPhone(req.getContactPhone() != null ? req.getContactPhone() : "-")
                .company(item.getCompany())
                .sector(item.getSector())
                .investmentType(req.getInvestmentType() != null ? req.getInvestmentType() : "Equity")
                .proposedAmount("₹ " + item.getInvestmentAmount())
                .proposedEquity(req.getProposedEquity() != null ? req.getProposedEquity() : "-")
                .purpose(req.getPurpose() != null ? req.getPurpose() : "Expansion")
                .expectedRoi("-")
                .timeline("-")
                .assignedTo("Admin Team")
                .description(req.getDescription() != null ? req.getDescription() : "External investor proposal")
                .build();
        investorDetailsMap.put(reqId, detail);
        return detail;
    }

    public InvestorRequestDetailDto approveInvestorRequest(String id) {
        InvestorRequestDetailDto detail = getInvestorRequestDetail(id);
        if (detail != null) {
            detail.setStatus("Approved");
            detail.setStatusTheme("green");
        }
        customInvestorRequests.stream().filter(r -> r.getRequestId().equalsIgnoreCase(id)).findFirst().ifPresent(r -> {
            r.setStatus("Approved");
            r.setStatusTheme("green");
        });
        return detail;
    }

    public InvestorRequestDetailDto rejectInvestorRequest(String id) {
        InvestorRequestDetailDto detail = getInvestorRequestDetail(id);
        if (detail != null) {
            detail.setStatus("Rejected");
            detail.setStatusTheme("red");
        }
        customInvestorRequests.stream().filter(r -> r.getRequestId().equalsIgnoreCase(id)).findFirst().ifPresent(r -> {
            r.setStatus("Rejected");
            r.setStatusTheme("red");
        });
        return detail;
    }

    // ==========================================
    // 12. GROUP REPORTS PAGE
    // ==========================================
    public GroupReportsPageDto getReportsPage(String companyFilter, String dateRange) {
        List<GroupReportsPageDto.CompanyPerformanceReportItemDto> allPerf = new ArrayList<>();
        double totalRev = 0.0;
        double totalProf = 0.0;
        double totalInv = 0.0;
        long totalMembers = db != null ? db.queryLong("SELECT COUNT(*) FROM user_accounts") : 0;

        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT mc.company_id, mc.company_name, mc.sector, mc.status, mc.issued_shares, " +
                    "COALESCE((SELECT SUM(mt.trade_value) FROM market_trades mt WHERE mt.company_id = mc.company_id), 0) AS trade_val, " +
                    "COALESCE((SELECT caf.revenue FROM company_annual_financials caf WHERE caf.company_id = mc.company_id ORDER BY caf.financial_year DESC LIMIT 1), 0) AS rev_cr, " +
                    "COALESCE((SELECT caf.net_profit FROM company_annual_financials caf WHERE caf.company_id = mc.company_id ORDER BY caf.financial_year DESC LIMIT 1), 0) AS prof_cr, " +
                    "COALESCE((SELECT COUNT(DISTINCT ush.user_id) FROM user_share_holdings ush WHERE ush.company_id = mc.company_id AND ush.total_shares > 0), 0) AS holders " +
                    "FROM market_companies mc ORDER BY mc.company_id"
            );
            int idx = 1;
            for (Map<String, Object> r : rows) {
                double invCr = AdminDbQueryHelper.toCrores(AdminDbQueryHelper.toBigDecimal(r.get("trade_val")));
                double revCr = AdminDbQueryHelper.toDouble(r.get("rev_cr"));
                double profCr = AdminDbQueryHelper.toDouble(r.get("prof_cr"));
                totalInv += invCr;
                totalRev += revCr;
                totalProf += profCr;

                allPerf.add(new GroupReportsPageDto.CompanyPerformanceReportItemDto(
                        idx++,
                        AdminDbQueryHelper.str(r.get("company_name")),
                        AdminDbQueryHelper.str(r.get("sector")),
                        invCr,
                        revCr,
                        profCr,
                        (int) AdminDbQueryHelper.toLong(r.get("holders")),
                        "+0%",
                        AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")))
                ));
            }
        }

        List<GroupReportsPageDto.CompanyPerformanceReportItemDto> filteredPerf = allPerf.stream()
                .filter(c -> {
                    if (companyFilter != null && !companyFilter.isBlank() && !companyFilter.equalsIgnoreCase("All Group Companies")) {
                        return c.getCompanyName().equalsIgnoreCase(companyFilter);
                    }
                    return true;
                }).collect(Collectors.toList());

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Group Companies").value(String.valueOf(allPerf.size())).change("Active subsidiaries").comparisonText("").trend("positive").icon("building").color("blue").build(),
                KpiCardDto.builder().title("Total Investment Value").value(String.format(Locale.ENGLISH, "₹ %.4f Cr", totalInv)).change("Trade volume").comparisonText("").trend("positive").icon("rupee").color("green").build(),
                KpiCardDto.builder().title("Total Revenue (YTD)").value(String.format(Locale.ENGLISH, "₹ %.4f Cr", totalRev)).change("Annual financials").comparisonText("").trend("positive").icon("bar-chart").color("orange").build(),
                KpiCardDto.builder().title("Total Profit (YTD)").value(String.format(Locale.ENGLISH, "₹ %.4f Cr", totalProf)).change("Net profit").comparisonText("").trend("positive").icon("pie-chart").color("purple").build(),
                KpiCardDto.builder().title("Total Members").value(String.valueOf(totalMembers)).change("Registered users").comparisonText("").trend("positive").icon("users").color("red").build()
        );

        // Yearly trend from company_annual_financials
        List<GroupReportsPageDto.MonthlyReportPointDto> fyTrends = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> fyRows = db.queryList(
                    "SELECT financial_year, COALESCE(SUM(revenue), 0) AS rev, COALESCE(SUM(net_profit), 0) AS prof " +
                    "FROM company_annual_financials GROUP BY financial_year ORDER BY financial_year ASC"
            );
            for (Map<String, Object> r : fyRows) {
                fyTrends.add(new GroupReportsPageDto.MonthlyReportPointDto(
                        AdminDbQueryHelper.str(r.get("financial_year")),
                        AdminDbQueryHelper.toDouble(r.get("rev")),
                        AdminDbQueryHelper.toDouble(r.get("prof")),
                        0.0
                ));
            }
        }

        // Segment & revenue slices
        List<GroupReportsPageDto.SegmentSliceDto> segSlices = new ArrayList<>();
        List<GroupReportsPageDto.CompanyRevenueSliceDto> revSlices = new ArrayList<>();
        List<GroupReportsPageDto.EmployeeDistributionBarDto> empBars = new ArrayList<>();
        for (int i = 0; i < Math.min(8, allPerf.size()); i++) {
            GroupReportsPageDto.CompanyPerformanceReportItemDto p = allPerf.get(i);
            double invPct = totalInv > 0 ? Math.round((p.getInvestmentCr() / totalInv) * 1000000.0) / 10000.0 : 0.0;
            double revPct = totalRev > 0 ? Math.round((p.getRevenueCr() / totalRev) * 1000000.0) / 10000.0 : 0.0;
            segSlices.add(new GroupReportsPageDto.SegmentSliceDto(p.getSector(), invPct, String.format(Locale.ENGLISH, "₹ %.4f Cr", p.getInvestmentCr()), AdminDbQueryHelper.colorAt(i)));
            revSlices.add(new GroupReportsPageDto.CompanyRevenueSliceDto(p.getCompanyName(), revPct, String.format(Locale.ENGLISH, "₹ %.4f Cr", p.getRevenueCr()), AdminDbQueryHelper.colorAt(i)));
            empBars.add(new GroupReportsPageDto.EmployeeDistributionBarDto(p.getCompanyName(), p.getEmployees()));
        }

        List<GroupReportsPageDto.TopPerformingCompanyProfitDto> topProfits = allPerf.stream()
                .sorted(Comparator.comparingDouble(GroupReportsPageDto.CompanyPerformanceReportItemDto::getProfitCr).reversed())
                .limit(5)
                .map(p -> new GroupReportsPageDto.TopPerformingCompanyProfitDto(0, p.getCompanyName(), p.getProfitCr(), "+0%"))
                .collect(Collectors.toList());
        for (int i = 0; i < topProfits.size(); i++) {
            topProfits.get(i).setRank(i + 1);
        }

        List<GroupReportsPageDto.KeyFinancialMetricItemDto> metrics = List.of(
                new GroupReportsPageDto.KeyFinancialMetricItemDto("Total Revenue", String.format(Locale.ENGLISH, "%.4f Cr", totalRev), "-", "+0%", "positive"),
                new GroupReportsPageDto.KeyFinancialMetricItemDto("Total Profit", String.format(Locale.ENGLISH, "%.4f Cr", totalProf), "-", "+0%", "positive"),
                new GroupReportsPageDto.KeyFinancialMetricItemDto("Total Trade Value", String.format(Locale.ENGLISH, "%.4f Cr", totalInv), "-", "+0%", "positive")
        );

        return GroupReportsPageDto.builder()
                .adminUser(adminHeader)
                .pageTitle("Group Reports")
                .pageSubtitle("Consolidated view of all group companies, financials, operations and investment activities.")
                .dateRange(dateRange != null ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .selectedCompany(companyFilter != null ? companyFilter : "All Group Companies")
                .kpis(kpis)
                .financialTrend(GroupReportsPageDto.RevenueProfitInvestmentTrendDto.builder()
                        .filterRange("Annual Financials")
                        .monthlyTrends(fyTrends)
                        .build())
                .segmentWiseInvestment(GroupReportsPageDto.SegmentWiseInvestmentDonutDto.builder()
                        .totalInvestment(String.format(Locale.ENGLISH, "₹ %.4f Cr", totalInv))
                        .slices(segSlices)
                        .build())
                .companyPerformance(filteredPerf)
                .revenueContribution(GroupReportsPageDto.RevenueContributionDonutDto.builder().slices(revSlices).build())
                .keyFinancialMetrics(metrics)
                .employeeDistribution(empBars)
                .topPerformingCompanies(topProfits)
                .build();
    }

    public Map<String, String> exportReports() {
        return Map.of(
                "status", "READY",
                "fileName", "consolidated_group_report.pdf",
                "downloadUrl", "/api/v1/admin/parent/reports/export"
        );
    }

    private SubsidiaryDetailDto createDefaultDetailFor(SubsidiarySummaryDto summary) {
        if (summary == null) return null;
        return SubsidiaryDetailDto.builder()
                .id(summary.getId())
                .companyName(summary.getCompanyName())
                .initials(summary.getInitials())
                .status(summary.getStatus())
                .subIndustry(summary.getSubIndustry())
                .cin(summary.getCin())
                .incorporationDate(summary.getIncorporationDate())
                .headquarters(summary.getHeadquarters())
                .sector(summary.getSector())
                .totalMembers(summary.getTotalMembers())
                .totalTradeValue(summary.getTotalTradeValue())
                .availableTabs(List.of("Overview", "Financials", "Shareholding", "Members", "Trading Activity", "Compliance", "Documents", "Settings"))
                .activeTab("Overview")
                .overviewKpis(List.of())
                .recentActivities(new ArrayList<>())
                .complianceStatus(new ArrayList<>())
                .build();
    }
}
