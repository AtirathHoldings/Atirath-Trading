package com.atirath.trading.modules.admin.subsidiary.service;

import com.atirath.trading.modules.admin.common.AdminDbQueryHelper;
import com.atirath.trading.modules.admin.parent.dto.AdminUserHeaderDto;
import com.atirath.trading.modules.admin.parent.dto.KpiCardDto;
import com.atirath.trading.modules.admin.subsidiary.dto.*;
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
public class SubsidiaryAdminService {

    private AdminUserHeaderDto adminUser;

    @Autowired(required = false)
    private AdminDbQueryHelper db;

    @Autowired(required = false)
    private com.atirath.trading.modules.market.repository.MarketCompanyRepository marketCompanyRepository;

    private final Map<String, SubsidiaryCompanyProfileDto> profilesMap = new ConcurrentHashMap<>();
    private final List<SubsidiaryShareClassesPageDto.ShareClassItemDto> customShareClasses = new CopyOnWriteArrayList<>();
    private final Map<String, ShareClassDetailDto> shareClassDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger shareClassCounter = new AtomicInteger(100);

    private final List<SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto> customIssuanceRequests = new CopyOnWriteArrayList<>();
    private final List<SubsidiaryShareIssuancePageDto.IssuanceApprovalDto> recentApprovalsList = new CopyOnWriteArrayList<>();
    private final List<SubsidiaryShareIssuancePageDto.IssuanceActivityLogDto> issuanceActivityLogList = new CopyOnWriteArrayList<>();
    private final AtomicInteger issuanceCounter = new AtomicInteger(100);

    private final List<SubsidiaryShareholdersPageDto.ShareholderItemDto> customShareholders = new CopyOnWriteArrayList<>();
    private final Map<String, ShareholderDetailDto> shareholderDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger shareholderCounter = new AtomicInteger(100);

    private final List<SubsidiaryCapTablePageDto.CapTableTransactionDto> customCapTableTransactions = new CopyOnWriteArrayList<>();

    private final List<SubsidiaryShareTransferRulesPageDto.ShareTransferRuleItemDto> customShareTransferRules = new CopyOnWriteArrayList<>();
    private final Map<String, ShareTransferRuleDetailDto> shareTransferRuleDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger shareTransferRuleCounter = new AtomicInteger(100);

    private final List<SubsidiaryTradingRulesPageDto.TradingRuleItemDto> customTradingRules = new CopyOnWriteArrayList<>();
    private final Map<String, TradingRuleDetailDto> tradingRuleDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger tradingRuleCounter = new AtomicInteger(100);

    private final List<SubsidiaryApproversPageDto.CompanyApproverItemDto> customApprovers = new CopyOnWriteArrayList<>();
    private final Map<String, CompanyApproverDetailDto> companyApproverDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger approverCounter = new AtomicInteger(100);

    private final List<SubsidiaryDocumentsPageDto.CompanyDocumentItemDto> customDocuments = new CopyOnWriteArrayList<>();
    private final Map<String, CompanyDocumentDetailDto> companyDocumentDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger documentCounter = new AtomicInteger(100);

    private final List<SubsidiaryTransactionsPageDto.CompanyTransactionItemDto> customTransactions = new CopyOnWriteArrayList<>();
    private final Map<String, CompanyTransactionDetailDto> companyTransactionDetailsMap = new ConcurrentHashMap<>();
    private final AtomicInteger transactionCounter = new AtomicInteger(100);

    private final List<SubsidiaryReportsPageDto.ReportItemDto> customReports = new CopyOnWriteArrayList<>();
    private final AtomicInteger reportCounter = new AtomicInteger(100);

    @PostConstruct
    public void init() {
        log.info("[SubsidiaryAdminService] Initialized with live database queries.");
        adminUser = AdminUserHeaderDto.builder()
                .name("Admin User")
                .initials("AD")
                .role("Subsidiary Administration")
                .currentDate(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .unreadNotifications(0)
                .build();
    }

    private Map<String, Object> resolveCompanyRow(String companyFilter) {
        if (db == null) return null;
        if (companyFilter != null && !companyFilter.isBlank() && !companyFilter.toLowerCase().contains("all")) {
            List<Map<String, Object>> found = db.queryList(
                    "SELECT * FROM market_companies WHERE LOWER(company_name) LIKE LOWER(?) OR LOWER(company_code) = LOWER(?) ORDER BY company_id LIMIT 1",
                    "%" + companyFilter.trim() + "%", companyFilter.trim());
            if (!found.isEmpty()) return found.get(0);
        }
        List<Map<String, Object>> first = db.queryList("SELECT * FROM market_companies ORDER BY company_id LIMIT 1");
        return first.isEmpty() ? null : first.get(0);
    }

    private Long resolveCompanyIdFilter(String companyFilter) {
        if (companyFilter == null || companyFilter.isBlank() || companyFilter.toLowerCase().contains("all")) return null;
        Map<String, Object> row = resolveCompanyRow(companyFilter);
        return row != null ? AdminDbQueryHelper.toLong(row.get("company_id")) : null;
    }

    // ==========================================
    // 1. SUBSIDIARY DASHBOARD
    // ==========================================
    public SubsidiaryAdminDashboardDto getSubsidiaryDashboard(String subsidiaryFilter, String dateRange) {
        long subCount = db != null ? db.queryLong("SELECT COUNT(*) FROM market_companies") : (marketCompanyRepository != null ? marketCompanyRepository.count() : 0);
        long leadershipCount = db != null ? db.queryLong("SELECT COUNT(*) FROM company_leadership WHERE is_active = true") : 0;
        long activeHolders = db != null ? db.queryLong("SELECT COUNT(DISTINCT user_id) FROM user_share_holdings WHERE total_shares > 0") : 0;
        BigDecimal totalTradeVol = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(trade_value), 0) FROM market_trades WHERE status = 'EXECUTED'") : BigDecimal.ZERO;
        double totalRevCr = db != null ? db.queryBigDecimal("SELECT COALESCE(SUM(revenue), 0) FROM company_annual_financials").doubleValue() : 0.0;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Subsidiaries").value(String.valueOf(subCount)).change("Active entities").comparisonText("vs last quarter").trend("positive").icon("building").color("blue").build(),
                KpiCardDto.builder().title("Key Leadership").value(String.valueOf(leadershipCount)).change("Board & officers").comparisonText("vs last quarter").trend("positive").icon("pie-chart").color("green").build(),
                KpiCardDto.builder().title("Active Shareholders").value(String.valueOf(activeHolders)).change("With equity holdings").comparisonText("vs last quarter").trend("positive").icon("users").color("pink").build(),
                KpiCardDto.builder().title("Total Investment").value(AdminDbQueryHelper.formatCrores(totalTradeVol)).change("Trade volume").comparisonText("vs last quarter").trend("positive").icon("rupee").color("green").build(),
                KpiCardDto.builder().title("Total Revenue (YTD)").value(String.format(Locale.ENGLISH, "₹ %.4f Cr", totalRevCr)).change("Reported financials").comparisonText("vs last quarter").trend("positive").icon("bar-chart").color("orange").build()
        );

        List<SubsidiaryAdminDashboardDto.SubsidiaryPerformanceItemDto> perfItems = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT mc.company_id, mc.company_name, mc.sector, mc.status, " +
                    "(SELECT COUNT(*) FROM company_leadership cl WHERE cl.company_id = mc.company_id) AS leaders, " +
                    "(SELECT COUNT(DISTINCT ush.user_id) FROM user_share_holdings ush WHERE ush.company_id = mc.company_id AND ush.total_shares > 0) AS holders, " +
                    "COALESCE((SELECT SUM(mt.trade_value) FROM market_trades mt WHERE mt.company_id = mc.company_id), 0) AS inv, " +
                    "COALESCE((SELECT caf.revenue FROM company_annual_financials caf WHERE caf.company_id = mc.company_id ORDER BY caf.financial_year DESC LIMIT 1), 0) AS rev " +
                    "FROM market_companies mc ORDER BY mc.company_id"
            );
            for (Map<String, Object> r : rows) {
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")));
                perfItems.add(SubsidiaryAdminDashboardDto.SubsidiaryPerformanceItemDto.builder()
                        .number((int) AdminDbQueryHelper.toLong(r.get("company_id")))
                        .subsidiaryName(AdminDbQueryHelper.str(r.get("company_name")))
                        .sector(AdminDbQueryHelper.str(r.get("sector")))
                        .activeProjects((int) AdminDbQueryHelper.toLong(r.get("leaders")))
                        .employees((int) AdminDbQueryHelper.toLong(r.get("holders")))
                        .investmentCr(AdminDbQueryHelper.toCrores(AdminDbQueryHelper.toBigDecimal(r.get("inv"))))
                        .revenueCr(AdminDbQueryHelper.toDouble(r.get("rev")))
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .build());
            }
        }

        // Documents verification breakdown as compliance/project slices
        long verifiedDocs = db != null ? db.queryLong("SELECT COUNT(*) FROM company_documents WHERE is_verified = true") : 0;
        long pendingDocs = db != null ? db.queryLong("SELECT COUNT(*) FROM company_documents WHERE is_verified = false") : 0;
        long totalDocs = verifiedDocs + pendingDocs;
        List<SubsidiaryAdminDashboardDto.ProjectStatusSliceDto> statusSlices = new ArrayList<>();
        if (totalDocs > 0) {
            statusSlices.add(new SubsidiaryAdminDashboardDto.ProjectStatusSliceDto("Verified Filings", (int) verifiedDocs, Math.round(verifiedDocs * 1000000.0 / totalDocs) / 10000.0, "#22c55e"));
            statusSlices.add(new SubsidiaryAdminDashboardDto.ProjectStatusSliceDto("Pending Review", (int) pendingDocs, Math.round(pendingDocs * 1000000.0 / totalDocs) / 10000.0, "#f59e0b"));
        }

        List<SubsidiaryAdminDashboardDto.MonthlyInvestmentRevenueDto> trend = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> fyRows = db.queryList(
                    "SELECT financial_year, COALESCE(SUM(revenue), 0) AS rev, COALESCE(SUM(net_profit), 0) AS prof " +
                    "FROM company_annual_financials GROUP BY financial_year ORDER BY financial_year ASC LIMIT 6"
            );
            for (Map<String, Object> r : fyRows) {
                trend.add(new SubsidiaryAdminDashboardDto.MonthlyInvestmentRevenueDto(
                        AdminDbQueryHelper.str(r.get("financial_year")),
                        AdminDbQueryHelper.toDouble(r.get("prof")),
                        AdminDbQueryHelper.toDouble(r.get("rev"))));
            }
        }

        List<SubsidiaryAdminDashboardDto.SubsidiaryActivityItemDto> activities = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> annRows = db.queryList(
                    "SELECT ca.announcement_date, mc.company_name, ca.title, COALESCE(ca.announcement_type, 'Corporate') AS cat " +
                    "FROM company_announcements ca JOIN market_companies mc ON ca.company_id = mc.company_id " +
                    "ORDER BY ca.announcement_date DESC LIMIT 8"
            );
            for (Map<String, Object> r : annRows) {
                activities.add(new SubsidiaryAdminDashboardDto.SubsidiaryActivityItemDto(
                        AdminDbQueryHelper.formatDate(r.get("announcement_date")),
                        AdminDbQueryHelper.str(r.get("company_name")),
                        AdminDbQueryHelper.str(r.get("title")),
                        AdminDbQueryHelper.str(r.get("cat"))));
            }
        }

        return SubsidiaryAdminDashboardDto.builder()
                .adminUser(adminUser)
                .pageTitle("Subsidiary Dashboard")
                .pageSubtitle("Overview of subsidiary operations, performance, compliance and key activities.")
                .dateRange(dateRange != null ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .selectedSubsidiary(subsidiaryFilter != null ? subsidiaryFilter : "All Subsidiaries")
                .kpis(kpis)
                .performanceOverview(perfItems)
                .projectsStatus(SubsidiaryAdminDashboardDto.ProjectsStatusDonutDto.builder()
                        .totalProjects((int) totalDocs)
                        .slices(statusSlices)
                        .build())
                .complianceStatus(List.of(new SubsidiaryAdminDashboardDto.ComplianceCategoryItemDto("Company Documents Verified", totalDocs > 0 ? (int) (verifiedDocs * 100 / totalDocs) : 100, "#22c55e")))
                .investmentVsRevenueTrend(trend)
                .employeeDistribution(SubsidiaryAdminDashboardDto.EmployeeDistributionDonutDto.builder()
                        .totalEmployees((int) leadershipCount)
                        .slices(List.of())
                        .build())
                .recentActivities(activities)
                .upcomingMilestones(List.of())
                .build();
    }

    // ==========================================
    // 2. SUBSIDIARY COMPANY PROFILE
    // ==========================================
    public SubsidiaryCompanyProfileDto getCompanyProfile(String companyName) {
        String key = (companyName != null && !companyName.isBlank()) ? companyName.toLowerCase() : "atirath holdings";
        if (profilesMap.containsKey(key)) {
            return profilesMap.get(key);
        }

        Map<String, Object> comp = resolveCompanyRow(companyName);
        if (comp == null) {
            return SubsidiaryCompanyProfileDto.builder()
                    .adminUser(adminUser)
                    .pageTitle("Company Profile")
                    .pageSubtitle("No company found in database")
                    .selectedCompany(companyName)
                    .status("Active")
                    .kpis(List.of())
                    .keyManagement(List.of())
                    .financialSummary(List.of())
                    .recentActivities(List.of())
                    .build();
        }

        long cid = AdminDbQueryHelper.toLong(comp.get("company_id"));
        String name = AdminDbQueryHelper.str(comp.get("company_name"));
        String code = AdminDbQueryHelper.str(comp.get("company_code"));
        String sector = AdminDbQueryHelper.str(comp.get("sector"));
        String hq = AdminDbQueryHelper.strOr(comp.get("headquarters"), "-");
        String desc = AdminDbQueryHelper.strOr(comp.get("description"), "-");
        String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(comp.get("status")));
        long issuedShares = AdminDbQueryHelper.toLong(comp.get("issued_shares"));
        long availShares = AdminDbQueryHelper.toLong(comp.get("available_shares"));

        List<Map<String, Object>> shRows = db.queryList("SELECT holder_category, percentage FROM company_shareholding WHERE company_id = ? ORDER BY percentage DESC", cid);
        List<SubsidiaryCompanyProfileDto.ShareholdingSliceDto> shSlices = new ArrayList<>();
        for (int i = 0; i < shRows.size(); i++) {
            Map<String, Object> r = shRows.get(i);
            shSlices.add(new SubsidiaryCompanyProfileDto.ShareholdingSliceDto(
                    AdminDbQueryHelper.str(r.get("holder_category")),
                    AdminDbQueryHelper.toDouble(r.get("percentage")),
                    AdminDbQueryHelper.colorAt(i)));
        }

        List<Map<String, Object>> leadRows = db.queryList("SELECT person_name, designation FROM company_leadership WHERE company_id = ? AND is_active = true ORDER BY display_order", cid);
        List<SubsidiaryCompanyProfileDto.ManagementPersonDto> leadership = new ArrayList<>();
        for (Map<String, Object> r : leadRows) {
            String pname = AdminDbQueryHelper.str(r.get("person_name"));
            leadership.add(new SubsidiaryCompanyProfileDto.ManagementPersonDto(
                    pname, AdminDbQueryHelper.initials(pname), AdminDbQueryHelper.str(r.get("designation")), "-"));
        }

        List<Map<String, Object>> finRows = db.queryList("SELECT financial_year, revenue, ebitda, net_profit FROM company_annual_financials WHERE company_id = ? ORDER BY financial_year DESC", cid);
        List<SubsidiaryCompanyProfileDto.YearlyFinancialDto> fins = new ArrayList<>();
        for (Map<String, Object> r : finRows) {
            fins.add(new SubsidiaryCompanyProfileDto.YearlyFinancialDto(
                    AdminDbQueryHelper.str(r.get("financial_year")),
                    AdminDbQueryHelper.toDouble(r.get("revenue")),
                    AdminDbQueryHelper.toDouble(r.get("ebitda")),
                    AdminDbQueryHelper.toDouble(r.get("net_profit"))));
        }

        List<Map<String, Object>> annRows = db.queryList("SELECT announcement_date, title FROM company_announcements WHERE company_id = ? ORDER BY announcement_date DESC LIMIT 6", cid);
        List<SubsidiaryCompanyProfileDto.ProfileActivityItemDto> acts = new ArrayList<>();
        for (Map<String, Object> r : annRows) {
            acts.add(new SubsidiaryCompanyProfileDto.ProfileActivityItemDto(
                    AdminDbQueryHelper.formatDate(r.get("announcement_date")),
                    AdminDbQueryHelper.str(r.get("title")),
                    "Company Desk"));
        }

        long holders = db.queryLong("SELECT COUNT(DISTINCT user_id) FROM user_share_holdings WHERE company_id = ? AND total_shares > 0", cid);
        BigDecimal tradeVol = db.queryBigDecimal("SELECT COALESCE(SUM(trade_value), 0) FROM market_trades WHERE company_id = ?", cid);

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Issued Shares").value(AdminDbQueryHelper.formatNumber(issuedShares)).change("Total shares").trend("positive").icon("layers").color("blue").build(),
                KpiCardDto.builder().title("Available Shares").value(AdminDbQueryHelper.formatNumber(availShares)).change("Open float").trend("positive").icon("pie-chart").color("green").build(),
                KpiCardDto.builder().title("Active Holders").value(String.valueOf(holders)).change("Shareholders").trend("positive").icon("users").color("purple").build(),
                KpiCardDto.builder().title("Trade Volume").value(AdminDbQueryHelper.formatCrores(tradeVol)).change("Executed trades").trend("positive").icon("rupee").color("orange").build(),
                KpiCardDto.builder().title("Leadership").value(String.valueOf(leadership.size())).change("Key executives").trend("positive").icon("user-check").color("blue").build()
        );

        SubsidiaryCompanyProfileDto profile = SubsidiaryCompanyProfileDto.builder()
                .adminUser(adminUser)
                .pageTitle("Company Profile")
                .pageSubtitle("Detailed corporate profile, shareholding pattern, leadership, and financial summaries.")
                .selectedCompany(name)
                .status(st)
                .hero(SubsidiaryCompanyProfileDto.CompanyHeroDto.builder()
                        .companyName(name)
                        .status(st)
                        .cin(code)
                        .incorporationDate(AdminDbQueryHelper.formatDate(comp.get("founded_date")))
                        .description(desc)
                        .companyType("Subsidiary")
                        .industry(sector)
                        .headOffice(hq)
                        .registeredOffice(hq)
                        .website(AdminDbQueryHelper.strOr(comp.get("website_url"), "-"))
                        .imageUrl(AdminDbQueryHelper.str(comp.get("logo_url")))
                        .build())
                .tabs(List.of("Overview", "Key Details", "Financials", "Shareholding", "Management", "Documents"))
                .activeTab("Overview")
                .kpis(kpis)
                .companyInformation(SubsidiaryCompanyProfileDto.CompanyFullInformationDto.builder()
                        .companyName(name)
                        .cin(code)
                        .pan("-")
                        .gstin("-")
                        .incorporationDate(AdminDbQueryHelper.formatDate(comp.get("founded_date")))
                        .companyType("Private / Unlisted")
                        .industry(sector)
                        .authorisedCapital(AdminDbQueryHelper.formatNumber(issuedShares) + " shares")
                        .paidUpCapital(AdminDbQueryHelper.formatNumber(Math.max(0, issuedShares - availShares)) + " shares")
                        .registeredOffice(hq)
                        .headOffice(hq)
                        .website(AdminDbQueryHelper.strOr(comp.get("website_url"), "-"))
                        .email("info@atirathgroup.com")
                        .phone("-")
                        .build())
                .shareholdingPattern(SubsidiaryCompanyProfileDto.ShareholdingPatternDto.builder()
                        .totalShares(AdminDbQueryHelper.formatNumber(issuedShares))
                        .slices(shSlices)
                        .build())
                .keyManagement(leadership)
                .financialSummary(fins)
                .recentActivities(acts)
                .build();

        profilesMap.put(key, profile);
        return profile;
    }

    public SubsidiaryCompanyProfileDto updateCompanyProfile(String companyName, UpdateSubsidiaryCompanyProfileDto req) {
        SubsidiaryCompanyProfileDto profile = getCompanyProfile(companyName);
        if (profile == null) return null;
        if (req.getCompanyName() != null) {
            if (profile.getHero() != null) profile.getHero().setCompanyName(req.getCompanyName());
            if (profile.getCompanyInformation() != null) profile.getCompanyInformation().setCompanyName(req.getCompanyName());
        }
        if (req.getDescription() != null && profile.getHero() != null) profile.getHero().setDescription(req.getDescription());
        if (req.getIndustry() != null) {
            if (profile.getHero() != null) profile.getHero().setIndustry(req.getIndustry());
            if (profile.getCompanyInformation() != null) profile.getCompanyInformation().setIndustry(req.getIndustry());
        }
        if (req.getCompanyType() != null) {
            if (profile.getHero() != null) profile.getHero().setCompanyType(req.getCompanyType());
            if (profile.getCompanyInformation() != null) profile.getCompanyInformation().setCompanyType(req.getCompanyType());
        }
        if (req.getPan() != null && profile.getCompanyInformation() != null) profile.getCompanyInformation().setPan(req.getPan());
        if (req.getGstin() != null && profile.getCompanyInformation() != null) profile.getCompanyInformation().setGstin(req.getGstin());
        if (req.getAuthorisedCapital() != null && profile.getCompanyInformation() != null) profile.getCompanyInformation().setAuthorisedCapital(req.getAuthorisedCapital());
        if (req.getPaidUpCapital() != null && profile.getCompanyInformation() != null) profile.getCompanyInformation().setPaidUpCapital(req.getPaidUpCapital());
        if (req.getRegisteredOffice() != null) {
            if (profile.getHero() != null) profile.getHero().setRegisteredOffice(req.getRegisteredOffice());
            if (profile.getCompanyInformation() != null) profile.getCompanyInformation().setRegisteredOffice(req.getRegisteredOffice());
        }
        if (req.getHeadOffice() != null) {
            if (profile.getHero() != null) profile.getHero().setHeadOffice(req.getHeadOffice());
            if (profile.getCompanyInformation() != null) profile.getCompanyInformation().setHeadOffice(req.getHeadOffice());
        }
        if (req.getWebsite() != null) {
            if (profile.getHero() != null) profile.getHero().setWebsite(req.getWebsite());
            if (profile.getCompanyInformation() != null) profile.getCompanyInformation().setWebsite(req.getWebsite());
        }
        if (req.getEmail() != null && profile.getCompanyInformation() != null) profile.getCompanyInformation().setEmail(req.getEmail());
        if (req.getPhone() != null && profile.getCompanyInformation() != null) profile.getCompanyInformation().setPhone(req.getPhone());
        return profile;
    }

    // ==========================================
    // 3. SHARE CLASSES
    // ==========================================
    public SubsidiaryShareClassesPageDto getShareClassesPage(String company, String tab, String query) {
        Long cid = resolveCompanyIdFilter(company);
        List<SubsidiaryShareClassesPageDto.ShareClassItemDto> list = new ArrayList<>();
        long totalShares = 0;

        if (db != null) {
            String sql = "SELECT cs.shareholding_id, cs.holder_category, cs.shares_held, cs.percentage, mc.company_name, mc.issued_shares " +
                    "FROM company_shareholding cs JOIN market_companies mc ON cs.company_id = mc.company_id " +
                    (cid != null ? "WHERE cs.company_id = " + cid + " " : "") +
                    "ORDER BY cs.shares_held DESC";
            List<Map<String, Object>> rows = db.queryList(sql);
            int idx = 1;
            for (Map<String, Object> r : rows) {
                long shares = AdminDbQueryHelper.toLong(r.get("shares_held"));
                long issued = AdminDbQueryHelper.toLong(r.get("issued_shares"));
                totalShares += shares;
                String id = "sc-" + r.get("shareholding_id");
                String className = AdminDbQueryHelper.str(r.get("company_name")) + " - " + AdminDbQueryHelper.str(r.get("holder_category"));
                SubsidiaryShareClassesPageDto.ShareClassItemDto item = SubsidiaryShareClassesPageDto.ShareClassItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .className(className)
                        .classType("Equity")
                        .classTypeTheme("blue")
                        .faceValue(10.0)
                        .issuedShares(AdminDbQueryHelper.formatNumber(shares))
                        .authorizedShares(AdminDbQueryHelper.formatNumber(issued))
                        .votingRights("1 vote / share")
                        .dividendRights("Pro-rata")
                        .status("Active")
                        .statusTheme("green")
                        .build();
                list.add(item);

                shareClassDetailsMap.putIfAbsent(id, ShareClassDetailDto.builder()
                        .id(id)
                        .className(className)
                        .subheader(AdminDbQueryHelper.toDouble(r.get("percentage")) + "% of company equity")
                        .status("Active")
                        .statusTheme("green")
                        .tabs(List.of("Details", "Rights", "Terms", "Holders", "History"))
                        .activeTab("Details")
                        .classType("Equity")
                        .faceValue("₹ 10")
                        .issuedShares(AdminDbQueryHelper.formatNumber(shares))
                        .authorizedShares(AdminDbQueryHelper.formatNumber(issued))
                        .approxValue(AdminDbQueryHelper.formatCrores(BigDecimal.valueOf(shares * 10)))
                        .votingRights("1 vote per share")
                        .dividendRights("Pro-rata")
                        .transferability("Board / Rule Compliant")
                        .investorCategory(AdminDbQueryHelper.str(r.get("holder_category")))
                        .createdOn("-")
                        .lastUpdated("-")
                        .description("Shareholding allocation class from database")
                        .build());
            }
        }
        list.addAll(customShareClasses);

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Share Classes").value(String.valueOf(list.size())).change("Active categories").comparisonText("").trend("neutral").icon("layers").color("blue").build(),
                KpiCardDto.builder().title("Total Issued Shares").value(AdminDbQueryHelper.formatNumber(totalShares)).change("Allocated shares").comparisonText("").trend("positive").icon("pie-chart").color("green").build(),
                KpiCardDto.builder().title("Total Equity Value").value(AdminDbQueryHelper.formatCrores(BigDecimal.valueOf(totalShares * 10))).change("At face value ₹10").comparisonText("").trend("positive").icon("coins").color("orange").build(),
                KpiCardDto.builder().title("Investor Categories").value(String.valueOf(list.stream().map(SubsidiaryShareClassesPageDto.ShareClassItemDto::getClassType).distinct().count())).change("Distinct classes").comparisonText("").trend("positive").icon("users").color("purple").build()
        );

        List<SubsidiaryShareClassesPageDto.ShareClassItemDto> filtered = list.stream()
                .filter(sc -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!sc.getClassName().toLowerCase().contains(q) && !sc.getClassType().toLowerCase().contains(q)) return false;
                    }
                    if (tab != null && !tab.isBlank() && !tab.equalsIgnoreCase("All") && !tab.startsWith("All Share Classes")) {
                        if (!sc.getClassType().equalsIgnoreCase(tab)) return false;
                    }
                    return true;
                }).collect(Collectors.toList());

        ShareClassDetailDto selected = !filtered.isEmpty() ? shareClassDetailsMap.get(filtered.get(0).getId()) : null;

        List<SubsidiaryShareClassesPageDto.ShareClassDistributionSliceDto> distSlices = new ArrayList<>();
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            SubsidiaryShareClassesPageDto.ShareClassItemDto it = list.get(i);
            long shVal = Long.parseLong(it.getIssuedShares().replace(",", ""));
            double pct = totalShares > 0 ? Math.round(shVal * 1000000.0 / totalShares) / 10000.0 : 0.0;
            distSlices.add(new SubsidiaryShareClassesPageDto.ShareClassDistributionSliceDto(it.getClassName(), pct, it.getIssuedShares(), AdminDbQueryHelper.colorAt(i)));
        }

        return SubsidiaryShareClassesPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Share Classes")
                .pageSubtitle("Manage share classes, rights, voting, and distribution rules for the subsidiary.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("All Share Classes (" + list.size() + ")", "Equity (" + list.size() + ")"))
                .activeTab(tab != null ? tab : "All Share Classes (" + list.size() + ")")
                .shareClasses(filtered)
                .totalClasses(filtered.size())
                .selectedShareClassDetail(selected)
                .shareClassDistribution(SubsidiaryShareClassesPageDto.ShareClassDistributionDonutDto.builder()
                        .totalShares(AdminDbQueryHelper.formatNumber(totalShares))
                        .slices(distSlices)
                        .build())
                .authorizedVsIssued(List.of())
                .investorCategories(SubsidiaryShareClassesPageDto.InvestorCategoriesDonutDto.builder()
                        .totalShares(AdminDbQueryHelper.formatNumber(totalShares))
                        .slices(List.of())
                        .build())
                .build();
    }

    public ShareClassDetailDto getShareClassDetail(String id) {
        if (id == null) return null;
        if (!shareClassDetailsMap.containsKey(id)) getShareClassesPage(null, null, null);
        return shareClassDetailsMap.get(id);
    }

    public ShareClassDetailDto addShareClass(AddShareClassRequestDto req) {
        int nextNum = shareClassCounter.incrementAndGet();
        String id = "sc-" + nextNum;
        SubsidiaryShareClassesPageDto.ShareClassItemDto item = SubsidiaryShareClassesPageDto.ShareClassItemDto.builder()
                .id(id)
                .number(nextNum)
                .className(req.getClassName())
                .classType(req.getClassType() != null ? req.getClassType() : "Equity")
                .classTypeTheme("blue")
                .faceValue(req.getFaceValue() > 0 ? req.getFaceValue() : 10.0)
                .issuedShares(req.getIssuedShares() != null ? req.getIssuedShares() : "0")
                .authorizedShares(req.getAuthorizedShares() != null ? req.getAuthorizedShares() : "0")
                .votingRights(req.getVotingRights() != null ? req.getVotingRights() : "1 vote / share")
                .dividendRights(req.getDividendRights() != null ? req.getDividendRights() : "Yes")
                .status("Active")
                .statusTheme("green")
                .build();
        customShareClasses.add(item);
        ShareClassDetailDto detail = ShareClassDetailDto.builder()
                .id(id)
                .className(req.getClassName())
                .subheader("Registered share class")
                .status("Active")
                .statusTheme("green")
                .tabs(List.of("Details", "Rights", "Terms", "Holders", "History"))
                .activeTab("Details")
                .classType(req.getClassType())
                .faceValue("₹ " + (req.getFaceValue() > 0 ? (int) req.getFaceValue() : 10))
                .issuedShares(req.getIssuedShares())
                .authorizedShares(req.getAuthorizedShares())
                .approxValue("-")
                .votingRights(req.getVotingRights())
                .dividendRights(req.getDividendRights())
                .transferability(req.getTransferability() != null ? req.getTransferability() : "Restricted")
                .investorCategory(req.getInvestorCategory() != null ? req.getInvestorCategory() : "All Eligible Investors")
                .createdOn(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .lastUpdated(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .description(req.getDescription() != null ? req.getDescription() : "Newly registered subsidiary share class.")
                .build();
        shareClassDetailsMap.put(id, detail);
        return detail;
    }

    // ==========================================
    // 4. SHARE ISSUANCE
    // ==========================================
    public SubsidiaryShareIssuancePageDto getShareIssuancePage(String company, String tab, String query) {
        Long cid = resolveCompanyIdFilter(company);
        List<SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto> list = new ArrayList<>();
        long totalSharesIssued = 0;
        BigDecimal totalCapRaised = BigDecimal.ZERO;

        if (db != null) {
            String sql = "SELECT st.transfer_id, st.transfer_ref_no, st.quantity, st.status, st.transferred_at, " +
                    "mc.company_name, COALESCE(mt.trade_price, 100) AS price, " +
                    "COALESCE(ip.full_name, cp.company_name, ua.email, 'Investor') AS inv_name " +
                    "FROM share_transfers st " +
                    "JOIN market_companies mc ON st.company_id = mc.company_id " +
                    "LEFT JOIN market_trades mt ON st.trade_id = mt.trade_id " +
                    "LEFT JOIN user_accounts ua ON st.to_user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                    (cid != null ? "WHERE st.company_id = " + cid + " " : "") +
                    "ORDER BY st.transferred_at DESC";
            List<Map<String, Object>> rows = db.queryList(sql);
            int idx = 1;
            for (Map<String, Object> r : rows) {
                long qty = AdminDbQueryHelper.toLong(r.get("quantity"));
                BigDecimal price = AdminDbQueryHelper.toBigDecimal(r.get("price"));
                BigDecimal totalAmt = price.multiply(BigDecimal.valueOf(qty));
                totalSharesIssued += qty;
                totalCapRaised = totalCapRaised.add(totalAmt);
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")));
                String dispSt = "Completed".equalsIgnoreCase(st) ? "Approved" : st;

                list.add(SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto.builder()
                        .id("si-" + r.get("transfer_id"))
                        .number(idx++)
                        .requestId(AdminDbQueryHelper.strOr(r.get("transfer_ref_no"), "SI-" + r.get("transfer_id")))
                        .shareClass(AdminDbQueryHelper.str(r.get("company_name")) + " Equity")
                        .noOfShares(AdminDbQueryHelper.formatNumber(qty))
                        .faceValue("10")
                        .issuePrice(AdminDbQueryHelper.formatInr(price))
                        .totalAmount(AdminDbQueryHelper.formatInr(totalAmt))
                        .investor(AdminDbQueryHelper.str(r.get("inv_name")))
                        .status(dispSt)
                        .statusTheme(AdminDbQueryHelper.statusTheme(dispSt))
                        .requestedOn(AdminDbQueryHelper.formatDate(r.get("transferred_at")))
                        .build());
            }
        }
        list.addAll(0, customIssuanceRequests);

        long pendCount = list.stream().filter(i -> !"Approved".equalsIgnoreCase(i.getStatus()) && !"Issued".equalsIgnoreCase(i.getStatus())).count();
        long appCount = list.size() - pendCount;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Shares Issued").value(AdminDbQueryHelper.formatNumber(totalSharesIssued)).change("Allotted / transferred").comparisonText("").trend("positive").icon("file-text").color("blue").build(),
                KpiCardDto.builder().title("Total Capital Raised").value(AdminDbQueryHelper.formatCrores(totalCapRaised)).change("Cumulative value").comparisonText("").trend("positive").icon("rupee").color("green").build(),
                KpiCardDto.builder().title("Total Investors").value(String.valueOf(list.stream().map(SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto::getInvestor).distinct().count())).change("Distinct allottees").comparisonText("").trend("positive").icon("users").color("pink").build(),
                KpiCardDto.builder().title("Pending Issuances").value(String.valueOf(pendCount)).change("Open requests").comparisonText("").trend("neutral").icon("check-circle").color("purple").build()
        );

        List<SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto> filtered = list.stream()
                .filter(i -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        if (!i.getRequestId().toLowerCase().contains(q) &&
                            !i.getInvestor().toLowerCase().contains(q) &&
                            !i.getShareClass().toLowerCase().contains(q)) return false;
                    }
                    if (tab != null && !tab.isBlank() && !tab.startsWith("All")) {
                        if (tab.equalsIgnoreCase("Approved") || tab.startsWith("Approved Issuances")) {
                            if (!i.getStatus().equalsIgnoreCase("Approved") && !i.getStatus().equalsIgnoreCase("Issued")) return false;
                        } else if (tab.equalsIgnoreCase("Requests") || tab.startsWith("Issuance Requests")) {
                            if (i.getStatus().equalsIgnoreCase("Approved") || i.getStatus().equalsIgnoreCase("Issued")) return false;
                        }
                    }
                    return true;
                }).collect(Collectors.toList());

        return SubsidiaryShareIssuancePageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Share Issuance")
                .pageSubtitle("Issue new shares, manage allotments, and track issuance history.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("All Issuances (" + list.size() + ")", "Issuance Requests (" + pendCount + ")", "Approved Issuances (" + appCount + ")"))
                .activeTab(tab != null ? tab : "All Issuances (" + list.size() + ")")
                .requests(filtered)
                .totalRequests(filtered.size())
                .currentPage(1)
                .totalPages(1)
                .issuanceTrend(List.of())
                .shareClassWiseIssuance(SubsidiaryShareIssuancePageDto.ShareClassWiseIssuanceDonutDto.builder()
                        .totalShares(AdminDbQueryHelper.formatNumber(totalSharesIssued))
                        .slices(List.of())
                        .build())
                .recentApprovals(recentApprovalsList)
                .activityLog(issuanceActivityLogList)
                .build();
    }

    public SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto submitShareIssuance(SubmitShareIssuanceRequestDto req) {
        int nextNum = issuanceCounter.incrementAndGet();
        String reqId = "SI-2026-" + nextNum;
        double totalAmt = req.getTotalAmount() > 0 ? req.getTotalAmount() : (req.getFaceValue() * 1000);
        String nowDate = AdminDbQueryHelper.formatDate(java.time.LocalDate.now());

        SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto item = SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto.builder()
                .id("si-" + nextNum)
                .number(nextNum)
                .requestId(reqId)
                .shareClass(req.getShareClass() != null ? req.getShareClass() : "Equity Shares")
                .noOfShares(req.getNumberOfShares() != null ? req.getNumberOfShares() : "0")
                .faceValue(String.valueOf((int) (req.getFaceValue() > 0 ? req.getFaceValue() : 10)))
                .issuePrice(String.valueOf((int) (req.getIssuePrice() > 0 ? req.getIssuePrice() : 100)))
                .totalAmount(String.format("%,.0f", totalAmt))
                .investor(req.getInvestor() != null ? req.getInvestor() : "Investor")
                .status("Pending Approval")
                .statusTheme("orange")
                .requestedOn(nowDate)
                .build();
        customIssuanceRequests.add(0, item);
        issuanceActivityLogList.add(0, new SubsidiaryShareIssuancePageDto.IssuanceActivityLogDto(
                AdminDbQueryHelper.formatDateTime(java.time.OffsetDateTime.now()),
                "New issuance request created (" + reqId + ")",
                "Admin User"));
        return item;
    }

    public SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto approveIssuance(String requestId) {
        for (SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto item : customIssuanceRequests) {
            if (item.getRequestId().equalsIgnoreCase(requestId)) {
                item.setStatus("Approved");
                item.setStatusTheme("green");
                recentApprovalsList.add(0, new SubsidiaryShareIssuancePageDto.IssuanceApprovalDto(
                        recentApprovalsList.size() + 1, item.getRequestId(), item.getShareClass(),
                        item.getNoOfShares(), item.getInvestor(), AdminDbQueryHelper.formatDate(java.time.LocalDate.now()), "Admin User"));
                return item;
            }
        }
        return null;
    }

    public SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto rejectIssuance(String requestId) {
        for (SubsidiaryShareIssuancePageDto.ShareIssuanceItemDto item : customIssuanceRequests) {
            if (item.getRequestId().equalsIgnoreCase(requestId)) {
                item.setStatus("Rejected");
                item.setStatusTheme("red");
                return item;
            }
        }
        return null;
    }

    // ==========================================
    // 5. SUBSIDIARY SHAREHOLDERS
    // ==========================================
    public SubsidiaryShareholdersPageDto getSubsidiaryShareholdersPage(String company, String tab, String query) {
        Long cid = resolveCompanyIdFilter(company);
        List<SubsidiaryShareholdersPageDto.ShareholderItemDto> list = new ArrayList<>();
        long totalSharesSum = 0;

        if (db != null) {
            String sql = "SELECT ush.holding_id, ush.total_shares, ush.locked_shares, ush.average_buy_price, ush.updated_at, " +
                    "mc.company_name, mc.issued_shares, ua.user_id, ua.email, ua.mobile_number, ua.account_type, ua.account_status, " +
                    "COALESCE(ip.full_name, cp.company_name, ua.email) AS sh_name, " +
                    "ik.pan_number, ik.kyc_id " +
                    "FROM user_share_holdings ush " +
                    "JOIN market_companies mc ON ush.company_id = mc.company_id " +
                    "JOIN user_accounts ua ON ush.user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                    "LEFT JOIN identity_kyc_details ik ON ua.user_id = ik.user_id " +
                    "WHERE ush.total_shares > 0 " +
                    (cid != null ? "AND ush.company_id = " + cid + " " : "") +
                    "ORDER BY ush.total_shares DESC";
            List<Map<String, Object>> rows = db.queryList(sql);
            int idx = 1;
            for (Map<String, Object> r : rows) {
                long shares = AdminDbQueryHelper.toLong(r.get("total_shares"));
                long issued = AdminDbQueryHelper.toLong(r.get("issued_shares"));
                totalSharesSum += shares;
                double pct = issued > 0 ? Math.round(shares * 1000000.0 / issued) / 10000.0 : 0.0;
                BigDecimal avgP = AdminDbQueryHelper.toBigDecimal(r.get("average_buy_price"));
                BigDecimal invAmt = avgP.multiply(BigDecimal.valueOf(shares));
                String shName = AdminDbQueryHelper.str(r.get("sh_name"));
                String acctType = AdminDbQueryHelper.str(r.get("account_type"));
                String cat = "CORPORATE".equalsIgnoreCase(acctType) ? "Institutional" : "Individual";
                String id = "sh-" + r.get("holding_id");

                list.add(SubsidiaryShareholdersPageDto.ShareholderItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .shareholderName(shName)
                        .initials(AdminDbQueryHelper.initials(shName))
                        .category(cat)
                        .categoryTheme("Institutional".equals(cat) ? "blue" : "purple")
                        .type("CORPORATE".equalsIgnoreCase(acctType) ? "Corporate" : "Individual")
                        .noOfShares(AdminDbQueryHelper.formatNumber(shares))
                        .ownershipPercentage(pct)
                        .investmentCr(AdminDbQueryHelper.toCrores(invAmt))
                        .status("Active")
                        .statusTheme("green")
                        .build());

                boolean hasKyc = r.get("kyc_id") != null;
                shareholderDetailsMap.putIfAbsent(id, ShareholderDetailDto.builder()
                        .id(id)
                        .shareholderName(shName)
                        .initials(AdminDbQueryHelper.initials(shName))
                        .status("Active")
                        .statusTheme("green")
                        .categoryBadge(cat)
                        .typeBadge("CORPORATE".equalsIgnoreCase(acctType) ? "Corporate" : "Individual")
                        .tabs(List.of("Overview", "Holdings", "Transactions", "Documents"))
                        .activeTab("Overview")
                        .category(cat)
                        .type(AdminDbQueryHelper.str(r.get("company_name")))
                        .noOfShares(AdminDbQueryHelper.formatNumber(shares))
                        .ownershipPercentage(pct)
                        .investmentAmount("₹ " + AdminDbQueryHelper.formatInr(invAmt))
                        .pan(AdminDbQueryHelper.strOr(r.get("pan_number"), "-"))
                        .country("India")
                        .registeredAddress("-")
                        .contactPerson(shName)
                        .email(AdminDbQueryHelper.strOr(r.get("email"), "-"))
                        .phone(AdminDbQueryHelper.strOr(r.get("mobile_number"), "-"))
                        .kycStatus(hasKyc ? "Verified" : "Pending")
                        .kycStatusTheme(hasKyc ? "green" : "orange")
                        .lastUpdated(AdminDbQueryHelper.formatDateTime(r.get("updated_at")))
                        .build());
            }
        }
        list.addAll(customShareholders);

        long instCount = list.stream().filter(s -> "Institutional".equalsIgnoreCase(s.getCategory())).count();
        long indivCount = list.stream().filter(s -> "Individual".equalsIgnoreCase(s.getCategory())).count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Shareholders").value(String.valueOf(list.size())).change("Active holders").comparisonText("").trend("positive").icon("users").color("blue").build(),
                KpiCardDto.builder().title("Institutional").value(String.valueOf(instCount)).change("Corporate / funds").comparisonText("").trend("positive").icon("building").color("purple").build(),
                KpiCardDto.builder().title("Individual").value(String.valueOf(indivCount)).change("Retail & HNI").comparisonText("").trend("positive").icon("user-check").color("green").build(),
                KpiCardDto.builder().title("Total Shares Held").value(AdminDbQueryHelper.formatNumber(totalSharesSum)).change("In member accounts").comparisonText("").trend("positive").icon("pie-chart").color("orange").build()
        );

        List<SubsidiaryShareholdersPageDto.ShareholderItemDto> filtered = list.stream()
                .filter(s -> {
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return s.getShareholderName().toLowerCase().contains(q) || s.getCategory().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        List<SubsidiaryShareholdersPageDto.ShareholderSliceDto> slices = new ArrayList<>();
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            SubsidiaryShareholdersPageDto.ShareholderItemDto s = list.get(i);
            slices.add(new SubsidiaryShareholdersPageDto.ShareholderSliceDto(s.getShareholderName(), s.getOwnershipPercentage(), AdminDbQueryHelper.colorAt(i)));
        }

        List<SubsidiaryShareholdersPageDto.TopShareholderBarDto> topBars = new ArrayList<>();
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            SubsidiaryShareholdersPageDto.ShareholderItemDto s = list.get(i);
            topBars.add(new SubsidiaryShareholdersPageDto.TopShareholderBarDto(s.getShareholderName(), s.getOwnershipPercentage(), AdminDbQueryHelper.colorAt(i)));
        }

        ShareholderDetailDto selectedDetail = !filtered.isEmpty() ? shareholderDetailsMap.get(filtered.get(0).getId()) : null;

        return SubsidiaryShareholdersPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Shareholders")
                .pageSubtitle("Manage subsidiary equity holders and cap table allocations.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("All Shareholders", "Institutional", "Individual"))
                .activeTab(tab != null ? tab : "All Shareholders")
                .shareholders(filtered)
                .totalShareholders(filtered.size())
                .currentPage(1)
                .totalPages(1)
                .selectedShareholderDetail(selectedDetail)
                .shareholdingPattern(SubsidiaryShareholdersPageDto.ShareholdingPatternDonutDto.builder()
                        .totalShares(AdminDbQueryHelper.formatNumber(totalSharesSum))
                        .slices(slices)
                        .build())
                .shareholdersByCategory(List.of(
                        new SubsidiaryShareholdersPageDto.CategoryCountBarDto("Individual", (int) indivCount, "#3b82f6"),
                        new SubsidiaryShareholdersPageDto.CategoryCountBarDto("Institutional", (int) instCount, "#a855f7")
                ))
                .topShareholders(topBars)
                .build();
    }

    public ShareholderDetailDto getShareholderDetail(String id) {
        if (id == null || id.isBlank()) return null;
        if (!shareholderDetailsMap.containsKey(id.trim())) getSubsidiaryShareholdersPage(null, null, null);
        return shareholderDetailsMap.get(id.trim());
    }

    public ShareholderDetailDto addShareholder(AddSubsidiaryShareholderRequestDto request) {
        String id = "sh-" + shareholderCounter.incrementAndGet();
        String initials = AdminDbQueryHelper.initials(request.getShareholderName());
        ShareholderDetailDto detail = ShareholderDetailDto.builder()
                .id(id)
                .shareholderName(request.getShareholderName())
                .initials(initials)
                .status("Active")
                .statusTheme("green")
                .categoryBadge(request.getCategory())
                .typeBadge(request.getType())
                .tabs(List.of("Overview", "Holdings", "Transactions", "Documents"))
                .activeTab("Overview")
                .category(request.getCategory())
                .type(request.getType())
                .noOfShares(request.getNoOfShares())
                .ownershipPercentage(request.getOwnershipPercentage())
                .investmentAmount("₹ " + request.getInvestmentCr() + " Cr")
                .pan(request.getPan())
                .country(request.getCountry())
                .registeredAddress(request.getRegisteredAddress())
                .contactPerson(request.getContactPerson())
                .email(request.getEmail())
                .phone(request.getPhone())
                .kycStatus("Verified")
                .kycStatusTheme("green")
                .lastUpdated(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .build();
        customShareholders.add(SubsidiaryShareholdersPageDto.ShareholderItemDto.builder()
                .id(id)
                .number(shareholderCounter.get())
                .shareholderName(request.getShareholderName())
                .initials(initials)
                .category(request.getCategory())
                .categoryTheme("blue")
                .type(request.getType())
                .noOfShares(request.getNoOfShares())
                .ownershipPercentage(request.getOwnershipPercentage())
                .investmentCr(request.getInvestmentCr())
                .status("Active")
                .statusTheme("green")
                .build());
        shareholderDetailsMap.put(id, detail);
        return detail;
    }

    // ==========================================
    // 6. CAP TABLE
    // ==========================================
    public SubsidiaryCapTablePageDto getCapTablePage(String company, String tab, String query) {
        Long cid = resolveCompanyIdFilter(company);
        List<SubsidiaryCapTablePageDto.CapTableRowDto> rowsList = new ArrayList<>();
        long totalMemberShares = 0;
        BigDecimal totalInvested = BigDecimal.ZERO;

        if (db != null) {
            String sql = "SELECT ush.holding_id, ush.total_shares, ush.average_buy_price, mc.company_name, mc.issued_shares, " +
                    "ua.account_type, COALESCE(ip.full_name, cp.company_name, ua.email) AS sh_name " +
                    "FROM user_share_holdings ush " +
                    "JOIN market_companies mc ON ush.company_id = mc.company_id " +
                    "JOIN user_accounts ua ON ush.user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "LEFT JOIN corporate_profiles cp ON ua.user_id = cp.user_id " +
                    "WHERE ush.total_shares > 0 " +
                    (cid != null ? "AND ush.company_id = " + cid + " " : "") +
                    "ORDER BY ush.total_shares DESC";
            List<Map<String, Object>> dbRows = db.queryList(sql);
            int idx = 1;
            for (Map<String, Object> r : dbRows) {
                long shares = AdminDbQueryHelper.toLong(r.get("total_shares"));
                long issued = AdminDbQueryHelper.toLong(r.get("issued_shares"));
                BigDecimal avgP = AdminDbQueryHelper.toBigDecimal(r.get("average_buy_price"));
                BigDecimal inv = avgP.multiply(BigDecimal.valueOf(shares));
                totalMemberShares += shares;
                totalInvested = totalInvested.add(inv);
                double pct = issued > 0 ? Math.round(shares * 1000000.0 / issued) / 10000.0 : 0.0;
                String shName = AdminDbQueryHelper.str(r.get("sh_name"));
                String cat = "CORPORATE".equalsIgnoreCase(AdminDbQueryHelper.str(r.get("account_type"))) ? "Institutional" : "Individual";

                rowsList.add(SubsidiaryCapTablePageDto.CapTableRowDto.builder()
                        .id("cap-" + r.get("holding_id"))
                        .number(idx++)
                        .shareholderName(shName)
                        .initials(AdminDbQueryHelper.initials(shName))
                        .category(cat)
                        .categoryTheme("blue")
                        .shareClass(AdminDbQueryHelper.str(r.get("company_name")))
                        .noOfShares(AdminDbQueryHelper.formatNumber(shares))
                        .ownershipPercentage(pct)
                        .investedAmountCr(AdminDbQueryHelper.toCrores(inv))
                        .avgCost(avgP.doubleValue())
                        .status("Active")
                        .statusTheme("green")
                        .build());
            }
        }

        List<SubsidiaryCapTablePageDto.CapTableTransactionDto> txList = new ArrayList<>(customCapTableTransactions);
        if (db != null) {
            List<Map<String, Object>> stRows = db.queryList(
                    "SELECT st.transferred_at, st.quantity, COALESCE(mt.trade_price, 0) AS price " +
                    "FROM share_transfers st LEFT JOIN market_trades mt ON st.trade_id = mt.trade_id " +
                    (cid != null ? "WHERE st.company_id = " + cid + " " : "") +
                    "ORDER BY st.transferred_at DESC LIMIT 10"
            );
            for (Map<String, Object> r : stRows) {
                txList.add(new SubsidiaryCapTablePageDto.CapTableTransactionDto(
                        AdminDbQueryHelper.formatDate(r.get("transferred_at")),
                        "Transfer",
                        "orange",
                        AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))),
                        AdminDbQueryHelper.toDouble(r.get("price"))));
            }
        }

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Shares").value(AdminDbQueryHelper.formatNumber(totalMemberShares)).change("Member cap table").comparisonText("").trend("positive").icon("pie-chart").color("blue").build(),
                KpiCardDto.builder().title("Total Paid Up Capital").value(AdminDbQueryHelper.formatCrores(totalInvested)).change("Invested value").comparisonText("").trend("positive").icon("building").color("green").build(),
                KpiCardDto.builder().title("Total Shareholders").value(String.valueOf(rowsList.size())).change("Active holders").comparisonText("").trend("positive").icon("users").color("purple").build(),
                KpiCardDto.builder().title("Share Transfers").value(String.valueOf(txList.size())).change("Cap table events").comparisonText("").trend("neutral").icon("percent").color("orange").build()
        );

        List<SubsidiaryCapTablePageDto.CapTableSummarySliceDto> slices = new ArrayList<>();
        for (int i = 0; i < Math.min(5, rowsList.size()); i++) {
            SubsidiaryCapTablePageDto.CapTableRowDto c = rowsList.get(i);
            slices.add(new SubsidiaryCapTablePageDto.CapTableSummarySliceDto(c.getShareholderName(), c.getOwnershipPercentage(), AdminDbQueryHelper.colorAt(i)));
        }

        return SubsidiaryCapTablePageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Cap Table")
                .pageSubtitle("Capitalization table overview and transaction histories.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("Current Cap Table", "Fully Diluted", "Investment Rounds", "Dilution Analysis", "Historical Cap Table"))
                .activeTab(tab != null ? tab : "Current Cap Table")
                .capTableRows(rowsList)
                .totalShareholders(rowsList.size())
                .currentPage(1)
                .totalPages(1)
                .shareholdingSummary(SubsidiaryCapTablePageDto.CapTableSummaryDonutDto.builder()
                        .totalShares(AdminDbQueryHelper.formatNumber(totalMemberShares))
                        .slices(slices)
                        .build())
                .keyInformation(SubsidiaryCapTablePageDto.CapTableKeyInfoDto.builder()
                        .authorizedCapital(AdminDbQueryHelper.formatNumber(totalMemberShares))
                        .issuedCapital(AdminDbQueryHelper.formatNumber(totalMemberShares))
                        .paidUpCapital(AdminDbQueryHelper.formatCrores(totalInvested))
                        .totalShares(AdminDbQueryHelper.formatNumber(totalMemberShares))
                        .faceValue("₹ 10")
                        .shareClasses((int) rowsList.stream().map(SubsidiaryCapTablePageDto.CapTableRowDto::getShareClass).distinct().count())
                        .shareholders(rowsList.size())
                        .lastUpdated(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                        .build())
                .ownershipByShareClass(SubsidiaryCapTablePageDto.CapTableOwnershipShareClassDonutDto.builder()
                        .totalShares(AdminDbQueryHelper.formatNumber(totalMemberShares))
                        .slices(List.of())
                        .build())
                .ownershipByCategory(SubsidiaryCapTablePageDto.CapTableOwnershipCategoryDonutDto.builder()
                        .totalShares(AdminDbQueryHelper.formatNumber(totalMemberShares))
                        .slices(List.of())
                        .build())
                .investmentVsOwnership(List.of())
                .recentTransactions(txList)
                .build();
    }

    public SubsidiaryCapTablePageDto.CapTableTransactionDto addCapTableTransaction(AddCapTableTransactionRequestDto request) {
        SubsidiaryCapTablePageDto.CapTableTransactionDto tx = SubsidiaryCapTablePageDto.CapTableTransactionDto.builder()
                .date(request.getTransactionDate() != null ? request.getTransactionDate() : AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .type(request.getType() != null ? request.getType() : "Issuance")
                .typeTheme("green")
                .sharesFormatted(request.getNumberOfShares())
                .price(request.getPricePerShare())
                .build();
        customCapTableTransactions.add(0, tx);
        return tx;
    }

    public Map<String, String> exportCapTable(String company) {
        return Map.of(
                "status", "SUCCESS",
                "message", "Cap table export report generated for " + company,
                "downloadUrl", "/api/v1/admin/subsidiary/cap-table/export"
        );
    }

    // ==========================================
    // 7. SHARE TRANSFER RULES
    // ==========================================
    public SubsidiaryShareTransferRulesPageDto getShareTransferRulesPage(String company, String tab, String query) {
        List<SubsidiaryShareTransferRulesPageDto.ShareTransferRuleItemDto> rules = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> locks = db.queryList(
                    "SELECT sl.share_lock_id, sl.lock_reason, sl.locked_quantity, sl.lock_status, sl.locked_at, " +
                    "mc.company_name, COALESCE(ip.full_name, ua.email, 'User') AS uname " +
                    "FROM share_locks sl JOIN market_companies mc ON sl.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts ua ON sl.user_id = ua.user_id " +
                    "LEFT JOIN individual_profiles ip ON ua.user_id = ip.user_id " +
                    "ORDER BY sl.locked_at DESC"
            );
            int idx = 1;
            for (Map<String, Object> r : locks) {
                String id = "str-" + r.get("share_lock_id");
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("lock_status")));
                String rname = AdminDbQueryHelper.str(r.get("company_name")) + " - " + AdminDbQueryHelper.str(r.get("lock_reason"));
                rules.add(SubsidiaryShareTransferRulesPageDto.ShareTransferRuleItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .ruleName(rname)
                        .ruleType("Restriction")
                        .ruleTypeTheme("red")
                        .applicableShareClasses(AdminDbQueryHelper.str(r.get("company_name")))
                        .conditions("Locked Quantity: " + AdminDbQueryHelper.toLong(r.get("locked_quantity")) + " (" + AdminDbQueryHelper.str(r.get("uname")) + ")")
                        .approvalRequired("Yes")
                        .status("Locked".equalsIgnoreCase(st) ? "Active" : "Inactive")
                        .statusTheme("Locked".equalsIgnoreCase(st) ? "green" : "red")
                        .build());

                shareTransferRuleDetailsMap.putIfAbsent(id, ShareTransferRuleDetailDto.builder()
                        .id(id)
                        .ruleName(rname)
                        .status("Locked".equalsIgnoreCase(st) ? "Active" : "Inactive")
                        .statusTheme("Locked".equalsIgnoreCase(st) ? "green" : "red")
                        .ruleTypeBadge("Restriction")
                        .tabs(List.of("Overview", "Conditions", "Workflows", "History"))
                        .activeTab("Overview")
                        .ruleType("Share Lock Restriction")
                        .applicableShareClasses(AdminDbQueryHelper.str(r.get("company_name")))
                        .description("DB Share Lock enforcement for " + AdminDbQueryHelper.str(r.get("uname")))
                        .conditions("Locked " + AdminDbQueryHelper.toLong(r.get("locked_quantity")) + " shares")
                        .approvalRequired("Yes")
                        .effectiveFrom(AdminDbQueryHelper.formatDate(r.get("locked_at")))
                        .createdBy("Trading Engine")
                        .build());
            }
        }
        rules.addAll(customShareTransferRules);

        long activeCount = rules.stream().filter(r -> "Active".equalsIgnoreCase(r.getStatus())).count();
        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Active Rules").value(String.valueOf(activeCount)).change("Enforced locks").comparisonText("").trend("positive").icon("shield-check").color("blue").build(),
                KpiCardDto.builder().title("Lock-in Periods").value(String.valueOf(rules.size())).change("Total restrictions").comparisonText("").trend("positive").icon("lock").color("green").build(),
                KpiCardDto.builder().title("Approval Workflows").value("0").change("Configured").comparisonText("").trend("positive").icon("git-pull-request").color("purple").build(),
                KpiCardDto.builder().title("Pending Exceptions").value("0").change("No exceptions").comparisonText("").trend("neutral").icon("alert-triangle").color("red").build()
        );

        ShareTransferRuleDetailDto selectedDetail = !rules.isEmpty() ? shareTransferRuleDetailsMap.get(rules.get(0).getId()) : null;

        return SubsidiaryShareTransferRulesPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Share Transfer Rules")
                .pageSubtitle("Configure share restrictions, ROFR, and secondary transfer approvals.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("All Rules", "Restriction", "Approval Workflow"))
                .activeTab(tab != null ? tab : "All Rules")
                .rules(rules)
                .totalRules(rules.size())
                .selectedRuleDetail(selectedDetail)
                .rulesByType(SubsidiaryShareTransferRulesPageDto.RulesByTypeDonutDto.builder().totalRules(rules.size()).slices(List.of()).build())
                .applicableShareClasses(List.of())
                .transferApprovalStatus(SubsidiaryShareTransferRulesPageDto.TransferApprovalStatusDonutDto.builder().totalRequests(0).slices(List.of()).build())
                .build();
    }

    public ShareTransferRuleDetailDto getShareTransferRuleDetail(String id) {
        if (id == null || id.isBlank()) return null;
        if (!shareTransferRuleDetailsMap.containsKey(id.trim())) getShareTransferRulesPage(null, null, null);
        return shareTransferRuleDetailsMap.get(id.trim());
    }

    public ShareTransferRuleDetailDto addShareTransferRule(AddShareTransferRuleRequestDto request) {
        String id = "str-" + shareTransferRuleCounter.incrementAndGet();
        ShareTransferRuleDetailDto detail = ShareTransferRuleDetailDto.builder()
                .id(id)
                .ruleName(request.getRuleName())
                .status("Active")
                .statusTheme("green")
                .ruleTypeBadge(request.getRuleType())
                .tabs(List.of("Overview", "Conditions", "Workflows", "History"))
                .activeTab("Overview")
                .ruleType(request.getRuleType())
                .applicableShareClasses(request.getApplicableShareClasses())
                .description(request.getDescription())
                .conditions(request.getConditions())
                .approvalRequired(request.getApprovalRequired())
                .effectiveFrom(request.getEffectiveFrom())
                .createdBy("Admin User")
                .build();

        customShareTransferRules.add(SubsidiaryShareTransferRulesPageDto.ShareTransferRuleItemDto.builder()
                .id(id)
                .number(shareTransferRuleCounter.get())
                .ruleName(request.getRuleName())
                .ruleType(request.getRuleType())
                .ruleTypeTheme("blue")
                .applicableShareClasses(request.getApplicableShareClasses())
                .conditions(request.getConditions())
                .approvalRequired(request.getApprovalRequired())
                .status("Active")
                .statusTheme("green")
                .build());
        shareTransferRuleDetailsMap.put(id, detail);
        return detail;
    }

    // ==========================================
    // 8. TRADING RULES
    // ==========================================
    public SubsidiaryTradingRulesPageDto getTradingRulesPage(String company, String tab, String query) {
        List<SubsidiaryTradingRulesPageDto.TradingRuleItemDto> rules = new ArrayList<>();
        if (db != null) {
            List<Map<String, Object>> comps = db.queryList(
                    "SELECT company_id, company_name, symbol, status, available_shares, created_at FROM market_companies ORDER BY company_id"
            );
            int idx = 1;
            for (Map<String, Object> r : comps) {
                String id = "tr-" + r.get("company_id");
                String cname = AdminDbQueryHelper.str(r.get("company_name"));
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")));
                String rname = cname + " (" + AdminDbQueryHelper.str(r.get("symbol")) + ") Trading Window";
                rules.add(SubsidiaryTradingRulesPageDto.TradingRuleItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .ruleName(rname)
                        .ruleType("Trading Window")
                        .ruleTypeTheme("blue")
                        .applicableShareClasses(cname)
                        .parameters("Available float: " + AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("available_shares"))) + " shares")
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .effectiveFrom(AdminDbQueryHelper.formatDate(r.get("created_at")))
                        .build());

                tradingRuleDetailsMap.putIfAbsent(id, TradingRuleDetailDto.builder()
                        .id(id)
                        .ruleName(rname)
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .ruleTypeBadge("Trading Window")
                        .tabs(List.of("Overview", "Parameters", "Exemptions", "History"))
                        .activeTab("Overview")
                        .ruleType("Trading Window")
                        .description("Active trading rule for " + cname)
                        .applicableShareClasses(cname)
                        .windowOpenDate("Continuous")
                        .windowCloseDate("Market Close")
                        .restrictedPeriod("None")
                        .conditions("Standard order matching rules apply")
                        .effectiveFrom(AdminDbQueryHelper.formatDate(r.get("created_at")))
                        .createdBy("System")
                        .build());
            }
        }
        rules.addAll(customTradingRules);

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Rules").value(String.valueOf(rules.size())).change("Active company rules").comparisonText("").trend("positive").icon("sliders").color("blue").build(),
                KpiCardDto.builder().title("Trading Windows").value(String.valueOf(rules.size())).change("Open securities").comparisonText("").trend("positive").icon("calendar").color("green").build(),
                KpiCardDto.builder().title("Order Limits").value("0").change("No exceptions").comparisonText("").trend("positive").icon("trending-up").color("purple").build(),
                KpiCardDto.builder().title("Compliance Alerts").value("0").change("Clean").comparisonText("").trend("neutral").icon("alert-circle").color("red").build()
        );

        TradingRuleDetailDto selectedDetail = !rules.isEmpty() ? tradingRuleDetailsMap.get(rules.get(0).getId()) : null;

        return SubsidiaryTradingRulesPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Trading Rules")
                .pageSubtitle("Configure market trading limits, insider trading windows, and compliance policies.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("Trading Windows", "Price Limits", "Order Limits", "Eligibility Rules", "Other Rules"))
                .activeTab(tab != null ? tab : "Trading Windows")
                .rules(rules)
                .totalRules(rules.size())
                .currentPage(1)
                .totalPages(1)
                .selectedRuleDetail(selectedDetail)
                .rulesByType(SubsidiaryTradingRulesPageDto.TradingRulesByTypeDonutDto.builder().totalRules(rules.size()).slices(List.of()).build())
                .ruleStatus(SubsidiaryTradingRulesPageDto.TradingRuleStatusDonutDto.builder().totalRules(rules.size()).slices(List.of()).build())
                .applicableShareClasses(List.of())
                .build();
    }

    public TradingRuleDetailDto getTradingRuleDetail(String id) {
        if (id == null || id.isBlank()) return null;
        if (!tradingRuleDetailsMap.containsKey(id.trim())) getTradingRulesPage(null, null, null);
        return tradingRuleDetailsMap.get(id.trim());
    }

    public TradingRuleDetailDto addTradingRule(AddTradingRuleRequestDto request) {
        String id = "tr-" + tradingRuleCounter.incrementAndGet();
        TradingRuleDetailDto detail = TradingRuleDetailDto.builder()
                .id(id)
                .ruleName(request.getRuleName())
                .status("Active")
                .statusTheme("green")
                .ruleTypeBadge(request.getRuleType())
                .tabs(List.of("Overview", "Parameters", "Exemptions", "History"))
                .activeTab("Overview")
                .ruleType(request.getRuleType())
                .description(request.getDescription())
                .applicableShareClasses(request.getApplicableShareClasses())
                .windowOpenDate("1st day of month")
                .windowCloseDate("25th day of month")
                .restrictedPeriod("None")
                .conditions(request.getConditions())
                .build();

        customTradingRules.add(SubsidiaryTradingRulesPageDto.TradingRuleItemDto.builder()
                .id(id)
                .number(tradingRuleCounter.get())
                .ruleName(request.getRuleName())
                .ruleType(request.getRuleType())
                .ruleTypeTheme("blue")
                .applicableShareClasses(request.getApplicableShareClasses())
                .parameters(request.getParameters())
                .status("Active")
                .statusTheme("green")
                .effectiveFrom(request.getEffectiveFrom() != null ? request.getEffectiveFrom() : AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .build());
        tradingRuleDetailsMap.put(id, detail);
        return detail;
    }

    public TradingRuleDetailDto toggleTradingRuleStatus(String id) {
        if (id == null) return null;
        TradingRuleDetailDto detail = getTradingRuleDetail(id);
        if (detail != null) {
            String newStatus = "Active".equalsIgnoreCase(detail.getStatus()) ? "Suspended" : "Active";
            detail.setStatus(newStatus);
            detail.setStatusTheme("Active".equalsIgnoreCase(newStatus) ? "green" : "red");
        }
        return detail;
    }

    // ==========================================
    // 9. COMPANY APPROVERS
    // ==========================================
    public SubsidiaryApproversPageDto getSubsidiaryApproversPage(String company, String tab, String query) {
        Long cid = resolveCompanyIdFilter(company);
        List<SubsidiaryApproversPageDto.CompanyApproverItemDto> approvers = new ArrayList<>();

        if (db != null) {
            String sql = "SELECT cl.leadership_id, cl.person_name, cl.designation, mc.company_name, cl.is_active " +
                    "FROM company_leadership cl JOIN market_companies mc ON cl.company_id = mc.company_id " +
                    (cid != null ? "WHERE cl.company_id = " + cid + " " : "") +
                    "ORDER BY cl.leadership_id";
            List<Map<String, Object>> rows = db.queryList(sql);
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "app-" + r.get("leadership_id");
                String name = AdminDbQueryHelper.str(r.get("person_name"));
                String desig = AdminDbQueryHelper.str(r.get("designation"));
                String cname = AdminDbQueryHelper.str(r.get("company_name"));
                boolean active = Boolean.TRUE.equals(r.get("is_active"));
                String st = active ? "Active" : "Inactive";

                approvers.add(SubsidiaryApproversPageDto.CompanyApproverItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .approverName(name)
                        .initials(AdminDbQueryHelper.initials(name))
                        .roleOrDesignation(desig)
                        .department(cname)
                        .approvalTypes("Corporate & Share Actions")
                        .approvalLimit("Board Authority")
                        .status(st)
                        .statusTheme(active ? "green" : "red")
                        .build());

                companyApproverDetailsMap.putIfAbsent(id, CompanyApproverDetailDto.builder()
                        .id(id)
                        .approverName(name)
                        .initials(AdminDbQueryHelper.initials(name))
                        .designation(desig)
                        .department(cname)
                        .status(st)
                        .statusTheme(active ? "green" : "red")
                        .tabs(List.of("Overview", "Permissions", "Workflow History", "Activity"))
                        .activeTab("Overview")
                        .fullName(name)
                        .email("-")
                        .phone("-")
                        .approvalLimit("Board Authority")
                        .approvalTypes("Corporate & Share Actions")
                        .build());
            }
        }
        approvers.addAll(customApprovers);

        long activeCount = approvers.stream().filter(a -> "Active".equalsIgnoreCase(a.getStatus())).count();
        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Approvers").value(String.valueOf(approvers.size())).change("Key executives").comparisonText("").trend("positive").icon("users").color("blue").build(),
                KpiCardDto.builder().title("Active Authorities").value(String.valueOf(activeCount)).change("Authorized officers").comparisonText("").trend("positive").icon("user-check").color("green").build(),
                KpiCardDto.builder().title("Pending Decisions").value("0").change("No backlog").comparisonText("").trend("positive").icon("clock").color("purple").build(),
                KpiCardDto.builder().title("SLA Compliance").value("100%").change("On schedule").comparisonText("").trend("positive").icon("check-circle").color("emerald").build()
        );

        CompanyApproverDetailDto selectedDetail = !approvers.isEmpty() ? companyApproverDetailsMap.get(approvers.get(0).getId()) : null;

        return SubsidiaryApproversPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Company Approvers")
                .pageSubtitle("Manage authorized signatories, approval workflows, and limits.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("All Approvers", "Finance", "Legal", "Operations"))
                .activeTab(tab != null ? tab : "All Approvers")
                .approvers(approvers)
                .totalApprovers(approvers.size())
                .selectedApproverDetail(selectedDetail)
                .approversByDepartment(SubsidiaryApproversPageDto.ApproversByDepartmentDonutDto.builder().totalApprovers(approvers.size()).slices(List.of()).build())
                .approversByApprovalType(SubsidiaryApproversPageDto.ApproversByApprovalTypeDonutDto.builder().totalApprovers(approvers.size()).slices(List.of()).build())
                .approvalLimitDistribution(List.of())
                .build();
    }

    public CompanyApproverDetailDto getCompanyApproverDetail(String id) {
        if (id == null || id.isBlank()) return null;
        if (!companyApproverDetailsMap.containsKey(id.trim())) getSubsidiaryApproversPage(null, null, null);
        return companyApproverDetailsMap.get(id.trim());
    }

    public CompanyApproverDetailDto addCompanyApprover(AddCompanyApproverRequestDto request) {
        String id = "app-" + approverCounter.incrementAndGet();
        String initials = AdminDbQueryHelper.initials(request.getFullName());
        CompanyApproverDetailDto detail = CompanyApproverDetailDto.builder()
                .id(id)
                .approverName(request.getFullName())
                .initials(initials)
                .designation(request.getDesignation())
                .department(request.getDepartment())
                .status("Active")
                .statusTheme("green")
                .tabs(List.of("Overview", "Permissions", "Workflow History", "Activity"))
                .activeTab("Overview")
                .fullName(request.getFullName())
                .email(request.getEmail())
                .phone(request.getPhone())
                .approvalLimit(request.getApprovalLimit())
                .approvalTypes(request.getApprovalTypes())
                .build();

        customApprovers.add(SubsidiaryApproversPageDto.CompanyApproverItemDto.builder()
                .id(id)
                .number(approverCounter.get())
                .approverName(request.getFullName())
                .initials(initials)
                .roleOrDesignation(request.getDesignation())
                .department(request.getDepartment())
                .approvalLimit(request.getApprovalLimit())
                .approvalTypes(request.getApprovalTypes())
                .status("Active")
                .statusTheme("green")
                .build());
        companyApproverDetailsMap.put(id, detail);
        return detail;
    }

    public CompanyApproverDetailDto toggleCompanyApproverStatus(String id) {
        if (id == null) return null;
        CompanyApproverDetailDto detail = getCompanyApproverDetail(id);
        if (detail != null) {
            String newStatus = "Active".equalsIgnoreCase(detail.getStatus()) ? "Inactive" : "Active";
            detail.setStatus(newStatus);
            detail.setStatusTheme("Active".equalsIgnoreCase(newStatus) ? "green" : "red");
        }
        return detail;
    }

    // ==========================================
    // 10. COMPANY DOCUMENTS
    // ==========================================
    public SubsidiaryDocumentsPageDto getSubsidiaryDocumentsPage(String company, String tab, String query) {
        Long cid = resolveCompanyIdFilter(company);
        List<SubsidiaryDocumentsPageDto.CompanyDocumentItemDto> docs = new ArrayList<>();
        long verifiedCount = 0;

        if (db != null) {
            String sql = "SELECT cd.document_id, cd.document_name, cd.category, cd.period_date, cd.file_url, cd.file_size_bytes, cd.mime_type, cd.is_verified, cd.created_at, mc.company_name " +
                    "FROM company_documents cd JOIN market_companies mc ON cd.company_id = mc.company_id " +
                    (cid != null ? "WHERE cd.company_id = " + cid + " " : "") +
                    "ORDER BY cd.created_at DESC LIMIT 100";
            List<Map<String, Object>> rows = db.queryList(sql);
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "doc-" + r.get("document_id");
                boolean ver = Boolean.TRUE.equals(r.get("is_verified"));
                if (ver) verifiedCount++;
                String cat = AdminDbQueryHelper.strOr(r.get("category"), "Corporate");
                String st = ver ? "Verified" : "Pending";
                String docName = AdminDbQueryHelper.str(r.get("document_name"));

                docs.add(SubsidiaryDocumentsPageDto.CompanyDocumentItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .documentName(docName)
                        .category(cat)
                        .categoryTheme("blue")
                        .documentType(AdminDbQueryHelper.str(r.get("company_name")))
                        .fileType("PDF")
                        .uploadedOn(AdminDbQueryHelper.formatDate(r.get("created_at")))
                        .expiryDate(AdminDbQueryHelper.formatDate(r.get("period_date")))
                        .status(st)
                        .statusTheme(ver ? "green" : "orange")
                        .build());

                long sz = AdminDbQueryHelper.toLong(r.get("file_size_bytes"));
                companyDocumentDetailsMap.putIfAbsent(id, CompanyDocumentDetailDto.builder()
                        .id(id)
                        .documentName(docName)
                        .fileType("PDF")
                        .status(st)
                        .statusTheme(ver ? "green" : "orange")
                        .categoryBadge(cat)
                        .documentTypeBadge(AdminDbQueryHelper.str(r.get("company_name")))
                        .tabs(List.of("Overview", "Metadata", "Versions", "Access Logs"))
                        .activeTab("Overview")
                        .category(cat)
                        .documentType(AdminDbQueryHelper.str(r.get("company_name")))
                        .fileName(docName + ".pdf")
                        .fileSize(sz > 0 ? String.format(Locale.ENGLISH, "%.2f MB", sz / (1024.0 * 1024.0)) : "-")
                        .uploadedOn(AdminDbQueryHelper.formatDate(r.get("created_at")))
                        .uploadedBy("Company Secretary")
                        .expiryDate(AdminDbQueryHelper.formatDate(r.get("period_date")))
                        .documentNumber("DOC-" + r.get("document_id"))
                        .issuedBy(AdminDbQueryHelper.str(r.get("company_name")))
                        .description(cat + " filing for " + AdminDbQueryHelper.str(r.get("company_name")))
                        .downloadUrl(AdminDbQueryHelper.str(r.get("file_url")))
                        .build());
            }
        }
        docs.addAll(0, customDocuments);

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Documents").value(String.valueOf(docs.size())).change("Stored in DB").comparisonText("").trend("positive").icon("file-text").color("blue").build(),
                KpiCardDto.builder().title("Verified Documents").value(String.valueOf(verifiedCount)).change("Verified").comparisonText("").trend("positive").icon("check-circle").color("green").build(),
                KpiCardDto.builder().title("Pending Verification").value(String.valueOf(docs.size() - verifiedCount)).change("Review").comparisonText("").trend("neutral").icon("clock").color("orange").build(),
                KpiCardDto.builder().title("Expiring Soon").value("0").change("Up to date").comparisonText("").trend("positive").icon("alert-circle").color("red").build()
        );

        CompanyDocumentDetailDto selectedDetail = !docs.isEmpty() ? companyDocumentDetailsMap.get(docs.get(0).getId()) : null;

        return SubsidiaryDocumentsPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Company Documents")
                .pageSubtitle("Statutory, regulatory, and corporate document repository.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("All Documents", "Annual Reports", "Financial Statements", "Regulatory", "Corporate"))
                .activeTab(tab != null ? tab : "All Documents")
                .documents(docs)
                .totalDocuments(docs.size())
                .currentPage(1)
                .totalPages(1)
                .selectedDocumentDetail(selectedDetail)
                .documentsByCategory(SubsidiaryDocumentsPageDto.DocumentsByCategoryDonutDto.builder().totalDocuments(docs.size()).slices(List.of()).build())
                .build();
    }

    public CompanyDocumentDetailDto getCompanyDocumentDetail(String id) {
        if (id == null || id.isBlank()) return null;
        if (!companyDocumentDetailsMap.containsKey(id.trim())) getSubsidiaryDocumentsPage(null, null, null);
        return companyDocumentDetailsMap.get(id.trim());
    }

    public CompanyDocumentDetailDto uploadCompanyDocument(UploadCompanyDocumentRequestDto request) {
        String id = "doc-" + documentCounter.incrementAndGet();
        String nowDate = AdminDbQueryHelper.formatDate(java.time.LocalDate.now());
        CompanyDocumentDetailDto detail = CompanyDocumentDetailDto.builder()
                .id(id)
                .documentName(request.getDocumentName())
                .fileType(request.getFileType() != null ? request.getFileType() : "PDF")
                .status("Active")
                .statusTheme("green")
                .categoryBadge(request.getCategory())
                .documentTypeBadge(request.getDocumentType())
                .tabs(List.of("Overview", "Metadata", "Versions", "Access Logs"))
                .activeTab("Overview")
                .category(request.getCategory())
                .documentType(request.getDocumentType())
                .fileName(request.getFileName() != null ? request.getFileName() : request.getDocumentName() + ".pdf")
                .fileSize(request.getFileSize() != null ? request.getFileSize() : "1.0 MB")
                .uploadedOn(nowDate)
                .build();

        customDocuments.add(SubsidiaryDocumentsPageDto.CompanyDocumentItemDto.builder()
                .id(id)
                .number(documentCounter.get())
                .documentName(request.getDocumentName())
                .category(request.getCategory())
                .documentType(request.getDocumentType())
                .uploadedOn(nowDate)
                .status("Active")
                .statusTheme("green")
                .build());
        companyDocumentDetailsMap.put(id, detail);
        return detail;
    }

    public Map<String, String> downloadCompanyDocument(String id) {
        return Map.of("documentId", id, "downloadUrl", "/api/v1/documents/" + id + "/download");
    }

    // ==========================================
    // 11. COMPANY TRANSACTIONS
    // ==========================================
    public SubsidiaryTransactionsPageDto getSubsidiaryTransactionsPage(String company, String tab, String query) {
        Long cid = resolveCompanyIdFilter(company);
        List<SubsidiaryTransactionsPageDto.CompanyTransactionItemDto> txns = new ArrayList<>();
        BigDecimal totalVol = BigDecimal.ZERO;

        if (db != null) {
            String sql = "SELECT mt.trade_id, mt.trade_no, mt.executed_at, mt.quantity, mt.trade_price, mt.trade_value, mt.status, " +
                    "mc.company_name, COALESCE(bip.full_name, bua.email, 'Counterparty') AS buyer_name " +
                    "FROM market_trades mt JOIN market_companies mc ON mt.company_id = mc.company_id " +
                    "LEFT JOIN user_accounts bua ON mt.buyer_user_id = bua.user_id " +
                    "LEFT JOIN individual_profiles bip ON bua.user_id = bip.user_id " +
                    (cid != null ? "WHERE mt.company_id = " + cid + " " : "") +
                    "ORDER BY mt.executed_at DESC LIMIT 50";
            List<Map<String, Object>> rows = db.queryList(sql);
            int idx = 1;
            for (Map<String, Object> r : rows) {
                String id = "txn-" + r.get("trade_id");
                String tno = AdminDbQueryHelper.str(r.get("trade_no"));
                BigDecimal val = AdminDbQueryHelper.toBigDecimal(r.get("trade_value"));
                totalVol = totalVol.add(val);
                String st = AdminDbQueryHelper.toDisplayStatus(AdminDbQueryHelper.str(r.get("status")));
                String dt = AdminDbQueryHelper.formatDateTime(r.get("executed_at"));

                txns.add(SubsidiaryTransactionsPageDto.CompanyTransactionItemDto.builder()
                        .id(id)
                        .number(idx++)
                        .transactionId(tno)
                        .transactionType("Secondary Trade")
                        .transactionTypeTheme("blue")
                        .date(dt)
                        .shares(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))))
                        .value("₹ " + AdminDbQueryHelper.formatInr(val))
                        .pricePerShare("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_price"))))
                        .counterparty(AdminDbQueryHelper.str(r.get("buyer_name")))
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .build());

                companyTransactionDetailsMap.putIfAbsent(id, CompanyTransactionDetailDto.builder()
                        .id(id)
                        .transactionId(tno)
                        .transactionType("Secondary Trade")
                        .status(st)
                        .statusTheme(AdminDbQueryHelper.statusTheme(st))
                        .tabs(List.of("Overview", "Parties", "Approvals", "Audit Trail"))
                        .activeTab("Overview")
                        .transactionDate(dt)
                        .numberOfShares(AdminDbQueryHelper.formatNumber(AdminDbQueryHelper.toLong(r.get("quantity"))))
                        .pricePerShare("₹ " + AdminDbQueryHelper.formatInr(AdminDbQueryHelper.toBigDecimal(r.get("trade_price"))))
                        .totalValue("₹ " + AdminDbQueryHelper.formatInr(val))
                        .counterparty(AdminDbQueryHelper.str(r.get("buyer_name")))
                        .paymentMode("Escrow")
                        .referenceNo(tno)
                        .build());
            }
        }
        txns.addAll(0, customTransactions);

        long totalAllTrades = db != null
                ? db.queryLong("SELECT COUNT(*) FROM market_trades" + (cid != null ? " WHERE company_id = " + cid : ""))
                : txns.size();
        BigDecimal dbVol = db != null
                ? db.queryBigDecimal("SELECT COALESCE(SUM(trade_value), 0) FROM market_trades" + (cid != null ? " WHERE company_id = " + cid : ""))
                : totalVol;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Transactions").value(AdminDbQueryHelper.formatNumber(totalAllTrades)).change("Executed trades").comparisonText("").trend("positive").icon("repeat").color("blue").build(),
                KpiCardDto.builder().title("Completed").value(AdminDbQueryHelper.formatNumber(totalAllTrades)).change("Settled / executed").comparisonText("").trend("positive").icon("check-circle").color("green").build(),
                KpiCardDto.builder().title("Pending").value("0").change("No pending errors").comparisonText("").trend("positive").icon("clock").color("purple").build(),
                KpiCardDto.builder().title("Transaction Volume").value(AdminDbQueryHelper.formatCrores(dbVol)).change("Total volume").comparisonText("").trend("positive").icon("activity").color("orange").build()
        );

        CompanyTransactionDetailDto selectedDetail = !txns.isEmpty() ? companyTransactionDetailsMap.get(txns.get(0).getId()) : null;

        return SubsidiaryTransactionsPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Company Transactions")
                .pageSubtitle("Audit ledger of secondary transfers, equity issuances, and corporate actions.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .companyStatus("Active")
                .kpis(kpis)
                .tabs(List.of("All Transactions", "Secondary Trades", "Equity Issuances"))
                .activeTab(tab != null ? tab : "All Transactions")
                .transactions(txns)
                .totalTransactions((int) totalAllTrades)
                .currentPage(1)
                .totalPages(1)
                .selectedTransactionDetail(selectedDetail)
                .transactionsByType(SubsidiaryTransactionsPageDto.TransactionsByTypeDonutDto.builder().totalTransactions((int) totalAllTrades).slices(List.of()).build())
                .build();
    }

    public CompanyTransactionDetailDto getCompanyTransactionDetail(String id) {
        if (id == null || id.isBlank()) return null;
        if (!companyTransactionDetailsMap.containsKey(id.trim())) getSubsidiaryTransactionsPage(null, null, null);
        return companyTransactionDetailsMap.get(id.trim());
    }

    public CompanyTransactionDetailDto recordCompanyTransaction(RecordCompanyTransactionRequestDto request) {
        String id = "txn-" + transactionCounter.incrementAndGet();
        String dt = request.getTransactionDate() != null ? request.getTransactionDate() : AdminDbQueryHelper.formatDate(java.time.LocalDate.now());
        CompanyTransactionDetailDto detail = CompanyTransactionDetailDto.builder()
                .id(id)
                .transactionId(id)
                .transactionType(request.getTransactionType())
                .status("Completed")
                .statusTheme("green")
                .tabs(List.of("Overview", "Parties", "Approvals", "Audit Trail"))
                .activeTab("Overview")
                .transactionDate(dt)
                .numberOfShares(request.getNumberOfShares())
                .pricePerShare(String.valueOf(request.getPricePerShare()))
                .totalValue(request.getTotalValue())
                .counterparty(request.getCounterparty())
                .paymentMode(request.getPaymentMode())
                .referenceNo(request.getReferenceNo())
                .build();

        customTransactions.add(SubsidiaryTransactionsPageDto.CompanyTransactionItemDto.builder()
                .id(id)
                .number(transactionCounter.get())
                .transactionId(id)
                .transactionType(request.getTransactionType())
                .transactionTypeTheme("green")
                .date(dt)
                .shares(request.getNumberOfShares())
                .value(request.getTotalValue())
                .pricePerShare(String.valueOf(request.getPricePerShare()))
                .counterparty(request.getCounterparty())
                .status("Completed")
                .statusTheme("green")
                .build());
        companyTransactionDetailsMap.put(id, detail);
        return detail;
    }

    // ==========================================
    // 12. COMPANY REPORTS
    // ==========================================
    public SubsidiaryReportsPageDto getSubsidiaryReportsPage(String company, String tab, String dateRange) {
        Long cid = resolveCompanyIdFilter(company);
        List<SubsidiaryReportsPageDto.ReportItemDto> reports = new ArrayList<>();

        if (db != null) {
            String sql = "SELECT cd.document_id, cd.document_name, cd.category, cd.created_at, cd.file_url, mc.company_name " +
                    "FROM company_documents cd JOIN market_companies mc ON cd.company_id = mc.company_id " +
                    (cid != null ? "WHERE cd.company_id = " + cid + " " : "") +
                    "ORDER BY cd.created_at DESC LIMIT 30";
            List<Map<String, Object>> rows = db.queryList(sql);
            int idx = 1;
            for (Map<String, Object> r : rows) {
                reports.add(SubsidiaryReportsPageDto.ReportItemDto.builder()
                        .id("rep-" + r.get("document_id"))
                        .number(idx++)
                        .reportName(AdminDbQueryHelper.str(r.get("document_name")))
                        .category(AdminDbQueryHelper.strOr(r.get("category"), "Finance"))
                        .description(AdminDbQueryHelper.str(r.get("company_name")) + " - Statutory/Financial document")
                        .lastGenerated(AdminDbQueryHelper.formatDate(r.get("created_at")))
                        .formats(List.of("PDF"))
                        .downloadPdfUrl(AdminDbQueryHelper.str(r.get("file_url")))
                        .build());
            }
        }
        reports.addAll(0, customReports);

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Generated Reports").value(String.valueOf(reports.size())).change("Available files").comparisonText("").trend("positive").icon("file-text").color("blue").build(),
                KpiCardDto.builder().title("Scheduled Reports").value("0").change("Automated").comparisonText("").trend("positive").icon("clock").color("green").build(),
                KpiCardDto.builder().title("Export Formats").value("PDF, Excel").change("Supported").comparisonText("").trend("positive").icon("download").color("purple").build(),
                KpiCardDto.builder().title("Last Run").value(reports.isEmpty() ? "-" : reports.get(0).getLastGenerated()).change("Latest").comparisonText("").trend("positive").icon("calendar").color("orange").build()
        );

        return SubsidiaryReportsPageDto.builder()
                .adminUser(adminUser)
                .pageTitle("Company Reports")
                .pageSubtitle("Generate and download statutory, cap table, and audit reports.")
                .selectedCompany(company != null && !company.isBlank() ? company : "All Subsidiaries")
                .dateRange(dateRange != null ? dateRange : AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .kpis(kpis)
                .tabs(List.of("All Reports", "Equity & Cap Table", "Compliance", "Tax & Audit"))
                .activeTab(tab != null ? tab : "All Reports")
                .subsidiaryWiseInvestment(List.of())
                .shareholdingDistribution(SubsidiaryReportsPageDto.ShareholdingDistributionDonutDto.builder().totalShareCapital("₹ 0").slices(List.of()).build())
                .companyPerformance(List.of())
                .subTabs(List.of("All Reports", "Financial", "Legal", "Operations"))
                .activeSubTab("All Reports")
                .availableReports(reports)
                .totalReports(reports.size())
                .popularReports(List.of())
                .build();
    }

    public SubsidiaryReportsPageDto.ReportItemDto generateSubsidiaryReport(GenerateSubsidiaryReportRequestDto request) {
        String id = "rep-" + reportCounter.incrementAndGet();
        SubsidiaryReportsPageDto.ReportItemDto item = SubsidiaryReportsPageDto.ReportItemDto.builder()
                .id(id)
                .number(reportCounter.get())
                .reportName(request.getReportName())
                .category(request.getCategory() != null ? request.getCategory() : "Finance")
                .description("Custom generated report for " + request.getReportName())
                .lastGenerated(AdminDbQueryHelper.formatDate(java.time.LocalDate.now()))
                .formats(List.of("PDF", "Excel"))
                .build();
        customReports.add(0, item);
        return item;
    }

    public Map<String, String> exportAllReports(String company) {
        return Map.of(
                "status", "SUCCESS",
                "message", "Complete reports bundle export generated for " + company,
                "downloadUrl", "/api/v1/admin/subsidiary/company-reports/export-all"
        );
    }
}
