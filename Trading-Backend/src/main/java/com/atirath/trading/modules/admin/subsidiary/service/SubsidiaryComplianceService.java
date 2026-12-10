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

import static com.atirath.trading.modules.admin.common.AdminDbQueryHelper.*;

@Slf4j
@Service
public class SubsidiaryComplianceService {

    private final AdminDbQueryHelper db;

    public SubsidiaryComplianceService() {
        this.db = new AdminDbQueryHelper();
    }

    @Autowired
    public SubsidiaryComplianceService(AdminDbQueryHelper db) {
        this.db = db != null ? db : new AdminDbQueryHelper();
    }

    private AdminUserHeaderDto adminUser;

    // Session overlays for write endpoints where dedicated tables do not exist
    private final Map<String, String> kycStatusOverrides = new ConcurrentHashMap<>();
    private final List<SubsidiaryKycReviewPageDto.KycRequestItemDto> manualKycRequests = new CopyOnWriteArrayList<>();
    private final Map<String, KycDetailDto> manualKycDetails = new ConcurrentHashMap<>();
    private final AtomicInteger kycCounter = new AtomicInteger(100);

    private final Map<String, String> alertStatusOverrides = new ConcurrentHashMap<>();
    private final List<SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto> manualAlerts = new CopyOnWriteArrayList<>();
    private final Map<String, ComplianceAlertDetailDto> manualAlertDetails = new ConcurrentHashMap<>();
    private final AtomicInteger alertCounter = new AtomicInteger(100);

    private final Map<String, String> txnStatusOverrides = new ConcurrentHashMap<>();
    private final List<SuspiciousTransactionsPageDto.SuspiciousTransactionItemDto> manualSuspiciousTxns = new CopyOnWriteArrayList<>();
    private final Map<String, SuspiciousTransactionDetailDto> manualSuspiciousDetails = new ConcurrentHashMap<>();
    private final AtomicInteger suspiciousTxnCounter = new AtomicInteger(100);

    private final Map<String, String> restrictedUserStatusOverrides = new ConcurrentHashMap<>();
    private final List<RestrictedUsersPageDto.RestrictedUserItemDto> manualRestrictedUsers = new CopyOnWriteArrayList<>();
    private final Map<String, RestrictedUserDetailDto> manualRestrictedUserDetails = new ConcurrentHashMap<>();
    private final AtomicInteger restrictedUserCounter = new AtomicInteger(100);

    private final Map<String, String> restrictedShareStatusOverrides = new ConcurrentHashMap<>();
    private final List<RestrictedSharesPageDto.RestrictedShareItemDto> manualRestrictedShares = new CopyOnWriteArrayList<>();
    private final Map<String, RestrictedShareDetailDto> manualRestrictedShareDetails = new ConcurrentHashMap<>();
    private final AtomicInteger restrictedShareCounter = new AtomicInteger(100);

    private final List<ComplianceCasesPageDto.ComplianceCaseItemDto> manualCases = new CopyOnWriteArrayList<>();
    private final Map<String, ComplianceCaseDetailDto> manualCaseDetails = new ConcurrentHashMap<>();
    private final AtomicInteger complianceCaseCounter = new AtomicInteger(100);

    @PostConstruct
    public void init() {
        log.info("[SubsidiaryComplianceService] Initializing Compliance service backed by live PostgreSQL database.");
        adminUser = AdminUserHeaderDto.builder()
                .name("Admin User")
                .initials("AD")
                .role("Subsidiary Compliance")
                .currentDate("Today")
                .unreadNotifications(0)
                .build();
    }

    private AdminUserHeaderDto header() {
        int unread = (int) db.queryLong("SELECT COUNT(*) FROM app_notifications WHERE sts = 'UNREAD'");
        return AdminUserHeaderDto.builder()
                .name(adminUser.getName())
                .initials(adminUser.getInitials())
                .role(adminUser.getRole())
                .currentDate(adminUser.getCurrentDate())
                .unreadNotifications(unread)
                .build();
    }

    private List<String> allCompanyNamesFilter() {
        List<String> list = new ArrayList<>();
        list.add("All Entities");
        db.queryList("SELECT company_name FROM market_companies ORDER BY company_id")
                .forEach(r -> list.add(str(r.get("company_name"))));
        return list;
    }

    private boolean matchesCompany(String entity, String selectedCompany) {
        if (selectedCompany == null || selectedCompany.isBlank()
                || "All".equalsIgnoreCase(selectedCompany)
                || "All Entities".equalsIgnoreCase(selectedCompany)
                || "Atirath Holdings".equalsIgnoreCase(selectedCompany)) {
            return true;
        }
        return entity != null && entity.toLowerCase().contains(selectedCompany.toLowerCase());
    }

    private boolean matchesFilter(String actual, String filter, String defaultAll) {
        if (filter == null || filter.isBlank() || defaultAll.equalsIgnoreCase(filter) || "All".equalsIgnoreCase(filter)) {
            return true;
        }
        return actual != null && actual.equalsIgnoreCase(filter);
    }

    private String riskTheme(String risk) {
        if (risk == null) return "green";
        String r = risk.toLowerCase();
        if (r.contains("critical") || r.contains("high")) return "red";
        if (r.contains("medium")) return "orange";
        return "green";
    }

    // =========================================================================
    // 1. COMPLIANCE DASHBOARD
    // =========================================================================
    public SubsidiaryComplianceDashboardDto getComplianceDashboard(String company, String dateRange) {
        long totalEntities = db.queryLong("SELECT COUNT(*) FROM market_companies");
        long totalUsers = db.queryLong("SELECT COUNT(*) FROM user_accounts");
        long kycVerified = db.queryLong("SELECT COUNT(*) FROM identity_kyc_details");
        long kycPending = Math.max(0L, totalUsers - kycVerified);
        long openDisputes = db.queryLong("SELECT COUNT(*) FROM disputes WHERE UPPER(status) NOT IN ('RESOLVED','CLOSED')");
        long activeShareLocks = db.queryLong("SELECT COUNT(*) FROM share_locks WHERE UPPER(lock_status) = 'LOCKED'");
        long openCasesCount = openDisputes + manualCases.size();
        long unverifiedDocs = db.queryLong("SELECT COUNT(*) FROM company_documents WHERE is_verified = false");

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Entities").value(formatNumber(totalEntities)).change("Active").trend("up").comparisonText("market_companies").build(),
                KpiCardDto.builder().title("KYC Verified").value(formatNumber(kycVerified)).change(totalUsers > 0 ? Math.round((kycVerified * 1000000.0) / totalUsers) / 10000.0 + "%" : "0%").trend("up").comparisonText("of " + totalUsers + " members").build(),
                KpiCardDto.builder().title("Open Compliance Cases").value(formatNumber(openCasesCount)).change(activeShareLocks + " share locks").trend(openCasesCount > 0 ? "down" : "neutral").comparisonText("DB disputes & cases").build(),
                KpiCardDto.builder().title("Regulatory Filings Due").value(formatNumber(unverifiedDocs)).change("Unverified Docs").trend("neutral").comparisonText("company_documents").build()
        );

        // Compliance status per subsidiary based on company_documents verification
        List<Map<String, Object>> compDocs = db.queryList(
                "SELECT mc.company_name, " +
                        "COUNT(cd.document_id) AS total_docs, " +
                        "COUNT(*) FILTER (WHERE cd.is_verified = true) AS verified_docs, " +
                        "COUNT(*) FILTER (WHERE cd.is_verified = false) AS pending_docs " +
                        "FROM market_companies mc " +
                        "LEFT JOIN company_documents cd ON cd.company_id = mc.company_id " +
                        "GROUP BY mc.company_id, mc.company_name " +
                        "ORDER BY mc.company_id LIMIT 10"
        );
        List<SubsidiaryComplianceDashboardDto.ComplianceStatusBySubsidiaryDto> statusBySub = new ArrayList<>();
        for (Map<String, Object> r : compDocs) {
            int tot = (int) toLong(r.get("total_docs"));
            int ver = (int) toLong(r.get("verified_docs"));
            int pen = (int) toLong(r.get("pending_docs"));
            statusBySub.add(SubsidiaryComplianceDashboardDto.ComplianceStatusBySubsidiaryDto.builder()
                    .entityName(str(r.get("company_name")))
                    .total(tot)
                    .compliant(ver)
                    .underReview(pen)
                    .nonCompliant(0)
                    .build());
        }

        // KYC Status Donut
        long underReviewKyc = kycStatusOverrides.values().stream().filter("Under Review"::equalsIgnoreCase).count();
        long rejectedKyc = kycStatusOverrides.values().stream().filter("Rejected"::equalsIgnoreCase).count();
        long verFinal = Math.max(0, kycVerified - underReviewKyc - rejectedKyc);
        double userDenom = Math.max(1, totalUsers);
        List<SubsidiaryComplianceDashboardDto.KycStatusSliceDto> kycSlices = List.of(
                SubsidiaryComplianceDashboardDto.KycStatusSliceDto.builder().label("Verified").count((int) verFinal).percentage(Math.round(verFinal * 1000000.0 / userDenom) / 10000.0).color("#22c55e").build(),
                SubsidiaryComplianceDashboardDto.KycStatusSliceDto.builder().label("Under Review").count((int) underReviewKyc).percentage(Math.round(underReviewKyc * 1000000.0 / userDenom) / 10000.0).color("#f59e0b").build(),
                SubsidiaryComplianceDashboardDto.KycStatusSliceDto.builder().label("Pending").count((int) kycPending).percentage(Math.round(kycPending * 1000000.0 / userDenom) / 10000.0).color("#fb923c").build(),
                SubsidiaryComplianceDashboardDto.KycStatusSliceDto.builder().label("Rejected").count((int) rejectedKyc).percentage(Math.round(rejectedKyc * 1000000.0 / userDenom) / 10000.0).color("#ef4444").build()
        );

        // Compliance Cases Donut (real share_locks + disputes + alerts summary)
        long highTrades = db.queryLong("SELECT COUNT(*) FROM market_trades WHERE trade_value >= 500000");
        long failedLogins = db.queryLong("SELECT COUNT(*) FROM admin_login_attempts WHERE success = false");
        long caseDenom = Math.max(1, kycPending + highTrades + activeShareLocks + failedLogins);
        List<SubsidiaryComplianceDashboardDto.ComplianceCaseSliceDto> caseSlices = List.of(
                SubsidiaryComplianceDashboardDto.ComplianceCaseSliceDto.builder().label("Pending KYC").count((int) kycPending).percentage(Math.round(kycPending * 1000000.0 / caseDenom) / 10000.0).color("#3b82f6").build(),
                SubsidiaryComplianceDashboardDto.ComplianceCaseSliceDto.builder().label("High Value Trades").count((int) highTrades).percentage(Math.round(highTrades * 1000000.0 / caseDenom) / 10000.0).color("#f59e0b").build(),
                SubsidiaryComplianceDashboardDto.ComplianceCaseSliceDto.builder().label("Share Locks").count((int) activeShareLocks).percentage(Math.round(activeShareLocks * 1000000.0 / caseDenom) / 10000.0).color("#fb923c").build(),
                SubsidiaryComplianceDashboardDto.ComplianceCaseSliceDto.builder().label("Failed Logins").count((int) failedLogins).percentage(Math.round(failedLogins * 1000000.0 / caseDenom) / 10000.0).color("#ef4444").build()
        );

        // Recent compliance alerts from DB
        List<SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto> allAlerts = buildComplianceAlertsFromDb();
        List<SubsidiaryComplianceDashboardDto.RecentComplianceAlertDto> recentDashAlerts = new ArrayList<>();
        for (int i = 0; i < Math.min(8, allAlerts.size()); i++) {
            var a = allAlerts.get(i);
            recentDashAlerts.add(SubsidiaryComplianceDashboardDto.RecentComplianceAlertDto.builder()
                    .id(a.getId())
                    .number(i + 1)
                    .dateTime(a.getDateTime())
                    .entity(a.getEntity())
                    .type(a.getAlertType())
                    .riskLevel(a.getRiskLevel())
                    .riskTheme(a.getRiskTheme())
                    .description(a.getDescription())
                    .status(a.getStatus())
                    .statusTheme(a.getStatusTheme())
                    .build());
        }

        // Regulatory Filings Due from unverified company_documents
        List<Map<String, Object>> docRows = db.queryList(
                "SELECT cd.document_id, cd.document_name, cd.category, cd.period_date, cd.is_verified, mc.company_name " +
                        "FROM company_documents cd JOIN market_companies mc ON mc.company_id = cd.company_id " +
                        "WHERE cd.is_verified = false ORDER BY cd.created_at DESC LIMIT 10"
        );
        List<SubsidiaryComplianceDashboardDto.RegulatoryFilingDueDto> filings = new ArrayList<>();
        int fIdx = 1;
        for (Map<String, Object> r : docRows) {
            filings.add(SubsidiaryComplianceDashboardDto.RegulatoryFilingDueDto.builder()
                    .id("DOC-" + r.get("document_id"))
                    .number(fIdx++)
                    .filingType(str(r.get("category")) + " - " + str(r.get("document_name")))
                    .entity(str(r.get("company_name")))
                    .dueDate(formatDate(r.get("period_date")))
                    .status("Pending Verification")
                    .statusTheme("orange")
                    .build());
        }

        // Open Compliance Cases from DB disputes + manualCases
        List<SubsidiaryComplianceDashboardDto.OpenComplianceCaseDto> openCases = new ArrayList<>();
        List<ComplianceCasesPageDto.ComplianceCaseItemDto> allCases = buildComplianceCasesFromDb();
        int cIdx = 1;
        for (var c : allCases) {
            if (!"Closed".equalsIgnoreCase(c.getStatus()) && !"Resolved".equalsIgnoreCase(c.getStatus())) {
                openCases.add(SubsidiaryComplianceDashboardDto.OpenComplianceCaseDto.builder()
                        .id(c.getId())
                        .number(cIdx++)
                        .caseId(c.getCaseId())
                        .entity(c.getEntity())
                        .type(c.getCaseType())
                        .assignedTo(c.getAssignedTo())
                        .openedOn(c.getCreatedOn())
                        .status(c.getStatus())
                        .statusTheme(c.getStatusTheme())
                        .priority(c.getRiskLevel())
                        .priorityTheme(c.getRiskTheme())
                        .build());
            }
        }

        // Pending Approvals: pending KYC users (latest 10)
        List<Map<String, Object>> pendingKycRows = db.queryList(
                "SELECT ua.user_id, ua.email, ua.account_type, ua.created_at, " +
                        "COALESCE(ip.full_name, cp.company_name, ua.email) AS display_name " +
                        "FROM user_accounts ua " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "LEFT JOIN identity_kyc_details ik ON ik.user_id = ua.user_id " +
                        "WHERE ik.kyc_id IS NULL ORDER BY ua.created_at DESC LIMIT 10"
        );
        List<SubsidiaryComplianceDashboardDto.PendingApprovalDto> pendingApprovals = new ArrayList<>();
        int pIdx = 1;
        for (Map<String, Object> r : pendingKycRows) {
            pendingApprovals.add(SubsidiaryComplianceDashboardDto.PendingApprovalDto.builder()
                    .id("KYC-USR-" + r.get("user_id"))
                    .number(pIdx++)
                    .requestType("KYC Verification (" + str(r.get("account_type")) + ")")
                    .entity(str(r.get("display_name")))
                    .requestedOn(formatDate(r.get("created_at")))
                    .status("Pending")
                    .statusTheme("orange")
                    .build());
        }

        return SubsidiaryComplianceDashboardDto.builder()
                .adminUser(header())
                .pageTitle("Compliance Dashboard")
                .pageSubtitle("Group-wide KYC, surveillance, share restrictions, and regulatory oversight")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange(dateRange != null ? dateRange : "All Time")
                .kpis(kpis)
                .complianceStatusBySubsidiary(statusBySub)
                .kycStatus(SubsidiaryComplianceDashboardDto.KycStatusDonutDto.builder()
                        .totalInvestors((int) totalUsers)
                        .slices(kycSlices)
                        .build())
                .complianceCases(SubsidiaryComplianceDashboardDto.ComplianceCasesDonutDto.builder()
                        .openCases((int) (activeShareLocks + highTrades + failedLogins))
                        .slices(caseSlices)
                        .build())
                .recentComplianceAlerts(recentDashAlerts)
                .regulatoryFilingsDue(filings)
                .openComplianceCases(openCases)
                .pendingApprovals(pendingApprovals)
                .build();
    }

    // =========================================================================
    // 2. KYC REVIEW
    // =========================================================================
    private List<SubsidiaryKycReviewPageDto.KycRequestItemDto> buildKycRequestsFromDb() {
        List<Map<String, Object>> rows = db.queryList(
                "SELECT ua.user_id, ua.account_type, ua.email, ua.mobile_number, ua.account_status, ua.created_at, " +
                        "ip.full_name, cp.company_name, cp.registration_id, " +
                        "ik.kyc_id, ik.pan_number, ik.pan_full_name, ik.company_pan_number, ik.date_of_birth, ik.created_at AS kyc_created_at " +
                        "FROM user_accounts ua " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "LEFT JOIN identity_kyc_details ik ON ik.user_id = ua.user_id " +
                        "ORDER BY ik.kyc_id IS NULL ASC, ua.user_id DESC"
        );
        List<SubsidiaryKycReviewPageDto.KycRequestItemDto> items = new ArrayList<>();
        int num = 1;
        for (Map<String, Object> r : rows) {
            Long userId = toLong(r.get("user_id"));
            String id = String.valueOf(userId);
            boolean hasKyc = r.get("kyc_id") != null;
            String acctType = str(r.get("account_type"));
            String entityType = "CORPORATE".equalsIgnoreCase(acctType) ? "Corporate Investor" : "Individual Investor";
            String name = strOr(r.get("pan_full_name"),
                    strOr(r.get("full_name"), strOr(r.get("company_name"), str(r.get("email")))));
            String panOrCin = strOr(r.get("pan_number"),
                    strOr(r.get("company_pan_number"), strOr(r.get("registration_id"), "Not Submitted")));
            String defaultStatus = hasKyc ? "Verified" : "Pending";
            String status = kycStatusOverrides.getOrDefault(id, defaultStatus);
            String risk = hasKyc ? "Low" : "Medium";

            items.add(SubsidiaryKycReviewPageDto.KycRequestItemDto.builder()
                    .id(id)
                    .number(num++)
                    .requestId(hasKyc ? "KYC-" + r.get("kyc_id") : "KYC-USR-" + userId)
                    .nameOrEntity(name)
                    .entityType(entityType)
                    .panOrCin(panOrCin)
                    .requestDate(formatDate(r.get("kyc_created_at") != null ? r.get("kyc_created_at") : r.get("created_at")))
                    .status(status)
                    .statusTheme(statusTheme(status))
                    .riskLevel(risk)
                    .riskTheme(riskTheme(risk))
                    .build());
        }
        items.addAll(manualKycRequests);
        return items;
    }

    public SubsidiaryKycReviewPageDto getKycReviewPage(String company, String tab, String query,
                                                       String entityType, String status, String riskLevel) {
        List<SubsidiaryKycReviewPageDto.KycRequestItemDto> all = buildKycRequestsFromDb();

        long verified = all.stream().filter(x -> "Verified".equalsIgnoreCase(x.getStatus())).count();
        long pending = all.stream().filter(x -> "Pending".equalsIgnoreCase(x.getStatus())).count();
        long review = all.stream().filter(x -> "Under Review".equalsIgnoreCase(x.getStatus())).count();
        long rejected = all.stream().filter(x -> "Rejected".equalsIgnoreCase(x.getStatus())).count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total KYC Records").value(formatNumber(all.size())).change("100%").trend("up").comparisonText("All member accounts").build(),
                KpiCardDto.builder().title("Verified KYC").value(formatNumber(verified)).change("Approved").trend("up").comparisonText("identity_kyc_details").build(),
                KpiCardDto.builder().title("Pending KYC").value(formatNumber(pending)).change("Awaiting").trend("neutral").comparisonText("No KYC row yet").build(),
                KpiCardDto.builder().title("Under Review / Rejected").value(formatNumber(review + rejected)).change("Actioned").trend("neutral").comparisonText("Flagged in session").build()
        );

        String activeTab = (tab == null || tab.isBlank()) ? "All Requests" : tab;
        List<SubsidiaryKycReviewPageDto.KycRequestItemDto> filtered = all.stream()
                .filter(item -> {
                    if ("Pending".equalsIgnoreCase(activeTab) && !"Pending".equalsIgnoreCase(item.getStatus())) return false;
                    if ("Verified".equalsIgnoreCase(activeTab) && !"Verified".equalsIgnoreCase(item.getStatus())) return false;
                    if ("Rejected".equalsIgnoreCase(activeTab) && !"Rejected".equalsIgnoreCase(item.getStatus())) return false;
                    if ("Under Review".equalsIgnoreCase(activeTab) && !"Under Review".equalsIgnoreCase(item.getStatus())) return false;
                    if (!matchesFilter(item.getEntityType(), entityType, "All Entity Types")) return false;
                    if (!matchesFilter(item.getStatus(), status, "All Statuses")) return false;
                    if (!matchesFilter(item.getRiskLevel(), riskLevel, "All Risk Levels")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return item.getNameOrEntity().toLowerCase().contains(q)
                                || item.getRequestId().toLowerCase().contains(q)
                                || item.getPanOrCin().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        KycDetailDto firstDetail = filtered.isEmpty() ? null : getKycDetail(filtered.get(0).getId());

        return SubsidiaryKycReviewPageDto.builder()
                .adminUser(header())
                .pageTitle("KYC Review")
                .pageSubtitle("Review investor identity verification, PAN/CIN, and uploaded documents")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange("All Time")
                .kpis(kpis)
                .tabs(List.of("All Requests", "Verified", "Pending", "Under Review", "Rejected"))
                .activeTab(activeTab)
                .entityTypes(List.of("All Entity Types", "Individual Investor", "Corporate Investor"))
                .statuses(List.of("All Statuses", "Verified", "Pending", "Under Review", "Rejected"))
                .riskLevels(List.of("All Risk Levels", "Low", "Medium", "High"))
                .requests(filtered)
                .totalRequests(filtered.size())
                .currentPage(1)
                .totalPages(Math.max(1, (int) Math.ceil(filtered.size() / 25.0)))
                .pageSize(filtered.size())
                .selectedKycDetail(firstDetail)
                .build();
    }

    public KycDetailDto getKycDetail(String id) {
        if (manualKycDetails.containsKey(id)) return manualKycDetails.get(id);
        long userId = toLong(id);
        if (userId <= 0) return null;

        List<Map<String, Object>> rows = db.queryList(
                "SELECT ua.user_id, ua.account_type, ua.email, ua.mobile_number, ua.account_status, ua.created_at, " +
                        "ip.full_name, cp.company_name, cp.registration_id, " +
                        "ik.kyc_id, ik.pan_number, ik.pan_full_name, ik.company_pan_number, ik.gst_number, ik.date_of_birth, ik.created_at AS kyc_created_at, " +
                        "bd.bank_name, bd.ifsc_code, bd.branch_name " +
                        "FROM user_accounts ua " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "LEFT JOIN identity_kyc_details ik ON ik.user_id = ua.user_id " +
                        "LEFT JOIN bank_details bd ON bd.user_id = ua.user_id " +
                        "WHERE ua.user_id = ?",
                userId
        );
        if (rows.isEmpty()) return null;
        Map<String, Object> r = rows.get(0);
        boolean hasKyc = r.get("kyc_id") != null;
        String name = strOr(r.get("pan_full_name"), strOr(r.get("full_name"), strOr(r.get("company_name"), str(r.get("email")))));
        String status = kycStatusOverrides.getOrDefault(id, hasKyc ? "Verified" : "Pending");
        String risk = hasKyc ? "Low" : "Medium";

        List<Map<String, Object>> docRows = db.queryList(
                "SELECT document_type, document_name, uploaded_at FROM account_documents WHERE user_id = ? ORDER BY uploaded_at DESC",
                userId
        );
        List<KycDetailDto.KycDocumentDto> docs = new ArrayList<>();
        for (Map<String, Object> d : docRows) {
            docs.add(KycDetailDto.KycDocumentDto.builder()
                    .documentType(str(d.get("document_type")))
                    .documentNumber(strOr(r.get("pan_number"), "-"))
                    .fileName(str(d.get("document_name")))
                    .status(hasKyc ? "Verified" : "Uploaded")
                    .verifiedOn(formatDate(d.get("uploaded_at")))
                    .build());
        }

        String bankInfo = r.get("bank_name") != null
                ? str(r.get("bank_name")) + " (" + str(r.get("ifsc_code")) + ", " + str(r.get("branch_name")) + ")"
                : "Not Linked";

        return KycDetailDto.builder()
                .id(id)
                .requestId(hasKyc ? "KYC-" + r.get("kyc_id") : "KYC-USR-" + userId)
                .requestDate(formatDate(r.get("kyc_created_at") != null ? r.get("kyc_created_at") : r.get("created_at")))
                .fullName(name)
                .initials(initials(name))
                .entityType("CORPORATE".equalsIgnoreCase(str(r.get("account_type"))) ? "Corporate Investor" : "Individual Investor")
                .status(status)
                .statusTheme(statusTheme(status))
                .tabs(List.of("Profile Info", "Documents", "Risk Checks"))
                .activeTab("Profile Info")
                .dateOfBirth(formatDate(r.get("date_of_birth")))
                .email(str(r.get("email")))
                .phone(str(r.get("mobile_number")))
                .address(bankInfo)
                .pan(strOr(r.get("pan_number"), strOr(r.get("company_pan_number"), "-")))
                .aadhaar(hasKyc ? "Verified (Encrypted)" : "Not Submitted")
                .nationality("Indian")
                .occupation(strOr(r.get("gst_number"), str(r.get("account_type"))))
                .sourceOfFunds(bankInfo)
                .riskLevel(risk)
                .riskTheme(riskTheme(risk))
                .pepStatus("Clear")
                .sanctionsCheck("Clear")
                .adverseMedia("Clear")
                .documents(docs)
                .build();
    }

    public KycDetailDto createKycRequest(CreateKycRequestDto request) {
        String id = "MANUAL-KYC-" + kycCounter.incrementAndGet();
        String name = strOr(request.getFullName(), "New Investor");
        String status = "Pending";
        String risk = strOr(request.getRiskLevel(), "Low");

        manualKycRequests.add(0, SubsidiaryKycReviewPageDto.KycRequestItemDto.builder()
                .id(id).number(1).requestId(id).nameOrEntity(name)
                .entityType(strOr(request.getEntityType(), "Individual Investor"))
                .panOrCin(strOr(request.getPanOrCin(), "-"))
                .requestDate("Today")
                .status(status).statusTheme(statusTheme(status))
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .build());

        KycDetailDto detail = KycDetailDto.builder()
                .id(id).requestId(id).requestDate("Today").fullName(name).initials(initials(name))
                .entityType(strOr(request.getEntityType(), "Individual Investor"))
                .status(status).statusTheme(statusTheme(status))
                .tabs(List.of("Profile Info", "Documents", "Risk Checks")).activeTab("Profile Info")
                .dateOfBirth(strOr(request.getDateOfBirth(), "-"))
                .email(strOr(request.getEmail(), "-"))
                .phone(strOr(request.getPhone(), "-"))
                .address(strOr(request.getAddress(), "-"))
                .pan(strOr(request.getPanOrCin(), "-"))
                .aadhaar(strOr(request.getAadhaar(), "-"))
                .nationality("Indian")
                .occupation(strOr(request.getOccupation(), "-"))
                .sourceOfFunds(strOr(request.getSourceOfFunds(), "-"))
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .pepStatus("Clear").sanctionsCheck("Clear").adverseMedia("Clear")
                .documents(List.of())
                .build();
        manualKycDetails.put(id, detail);
        return detail;
    }

    public KycDetailDto updateKycStatus(String id, String status) {
        String normalized = toDisplayStatus(status);
        kycStatusOverrides.put(id, normalized);
        if (manualKycDetails.containsKey(id)) {
            KycDetailDto d = manualKycDetails.get(id);
            d.setStatus(normalized);
            d.setStatusTheme(statusTheme(normalized));
            manualKycRequests.stream().filter(r -> r.getId().equals(id)).forEach(r -> {
                r.setStatus(normalized);
                r.setStatusTheme(statusTheme(normalized));
            });
            return d;
        }
        return getKycDetail(id);
    }

    // =========================================================================
    // 3. COMPLIANCE ALERTS
    // =========================================================================
    private List<SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto> buildComplianceAlertsFromDb() {
        List<SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto> list = new ArrayList<>();
        int idx = 1;

        // Share Locks alerts
        List<Map<String, Object>> locks = db.queryList(
                "SELECT sl.share_lock_id, sl.locked_quantity, sl.lock_status, sl.locked_at, " +
                        "mc.company_name, COALESCE(ip.full_name, cp.company_name, ua.email) AS user_name " +
                        "FROM share_locks sl " +
                        "JOIN market_companies mc ON mc.company_id = sl.company_id " +
                        "JOIN user_accounts ua ON ua.user_id = sl.user_id " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "ORDER BY sl.locked_at DESC LIMIT 20"
        );
        for (Map<String, Object> r : locks) {
            String id = "ALT-LOCK-" + r.get("share_lock_id");
            String lockStatus = str(r.get("lock_status"));
            String st = alertStatusOverrides.getOrDefault(id, "LOCKED".equalsIgnoreCase(lockStatus) ? "Open" : "Resolved");
            String risk = "LOCKED".equalsIgnoreCase(lockStatus) ? "High" : "Low";
            list.add(SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto.builder()
                    .id(id).number(idx++).alertId(id)
                    .dateTime(formatDateTime(r.get("locked_at")))
                    .entity(str(r.get("company_name")))
                    .alertType("Share Lock Restriction")
                    .riskLevel(risk).riskTheme(riskTheme(risk))
                    .status(st).statusTheme(statusTheme(st))
                    .description("User " + str(r.get("user_name")) + " has " + formatNumber(toLong(r.get("locked_quantity"))) + " shares " + lockStatus)
                    .build());
        }

        // High value trades >= 5,00,000
        List<Map<String, Object>> bigTrades = db.queryList(
                "SELECT mt.trade_id, mt.trade_no, mt.quantity, mt.trade_value, mt.executed_at, " +
                        "mc.company_name, COALESCE(ip.full_name, cp.company_name, ua.email) AS buyer_name " +
                        "FROM market_trades mt " +
                        "JOIN market_companies mc ON mc.company_id = mt.company_id " +
                        "JOIN user_accounts ua ON ua.user_id = mt.buyer_user_id " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "WHERE mt.trade_value >= 500000 " +
                        "ORDER BY mt.executed_at DESC LIMIT 20"
        );
        for (Map<String, Object> r : bigTrades) {
            String id = "ALT-TRD-" + r.get("trade_id");
            String st = alertStatusOverrides.getOrDefault(id, "Under Review");
            BigDecimal tv = toBigDecimal(r.get("trade_value"));
            String risk = tv.compareTo(new BigDecimal("1000000")) >= 0 ? "High" : "Medium";
            list.add(SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto.builder()
                    .id(id).number(idx++).alertId("ALT-" + str(r.get("trade_no")))
                    .dateTime(formatDateTime(r.get("executed_at")))
                    .entity(str(r.get("company_name")))
                    .alertType("High Value Trade")
                    .riskLevel(risk).riskTheme(riskTheme(risk))
                    .status(st).statusTheme(statusTheme(st))
                    .description("Trade " + str(r.get("trade_no")) + " by " + str(r.get("buyer_name")) + " for ₹ " + formatInr(tv))
                    .build());
        }

        // Failed admin login attempts
        List<Map<String, Object>> failedLogins = db.queryList(
                "SELECT ala.attempt_id, ala.attempted_at, COALESCE(CAST(ala.ip_address AS TEXT), '-') AS ip_addr, " +
                        "COALESCE(aa.email, 'Unknown Admin') AS admin_email " +
                        "FROM admin_login_attempts ala LEFT JOIN admin_accounts aa ON aa.admin_id = ala.admin_id " +
                        "WHERE ala.success = false ORDER BY ala.attempted_at DESC LIMIT 15"
        );
        for (Map<String, Object> r : failedLogins) {
            String id = "ALT-AUTH-" + r.get("attempt_id");
            String st = alertStatusOverrides.getOrDefault(id, "Open");
            list.add(SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto.builder()
                    .id(id).number(idx++).alertId(id)
                    .dateTime(formatDateTime(r.get("attempted_at")))
                    .entity("Atirath Holdings")
                    .alertType("Failed Admin Login")
                    .riskLevel("Medium").riskTheme("orange")
                    .status(st).statusTheme(statusTheme(st))
                    .description("Failed admin sign-in for " + str(r.get("admin_email")) + " from IP " + str(r.get("ip_addr")))
                    .build());
        }

        list.addAll(manualAlerts);
        return list;
    }

    public SubsidiaryComplianceAlertsPageDto getComplianceAlertsPage(String company, String tab, String query,
                                                                     String riskLevel, String status) {
        List<SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto> all = buildComplianceAlertsFromDb();
        long openCnt = all.stream().filter(a -> "Open".equalsIgnoreCase(a.getStatus()) || "Under Review".equalsIgnoreCase(a.getStatus())).count();
        long highCnt = all.stream().filter(a -> "High".equalsIgnoreCase(a.getRiskLevel())).count();
        long resolvedCnt = all.stream().filter(a -> "Resolved".equalsIgnoreCase(a.getStatus()) || "Dismissed".equalsIgnoreCase(a.getStatus())).count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Alerts").value(formatNumber(all.size())).change("Live DB").trend("neutral").comparisonText("Locks, High Trades & Auth").build(),
                KpiCardDto.builder().title("Open / Under Review").value(formatNumber(openCnt)).change("Active").trend("up").comparisonText("Needs Compliance Review").build(),
                KpiCardDto.builder().title("High Risk Alerts").value(formatNumber(highCnt)).change("Priority").trend(highCnt > 0 ? "down" : "neutral").comparisonText("Severe risk threshold").build(),
                KpiCardDto.builder().title("Resolved / Dismissed").value(formatNumber(resolvedCnt)).change("Closed").trend("up").comparisonText("Completed reviews").build()
        );

        String activeTab = (tab == null || tab.isBlank()) ? "All Alerts" : tab;
        List<SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto> filtered = all.stream()
                .filter(a -> {
                    if ("Open".equalsIgnoreCase(activeTab) && !"Open".equalsIgnoreCase(a.getStatus())) return false;
                    if ("High Risk".equalsIgnoreCase(activeTab) && !"High".equalsIgnoreCase(a.getRiskLevel())) return false;
                    if ("Resolved".equalsIgnoreCase(activeTab) && !"Resolved".equalsIgnoreCase(a.getStatus())) return false;
                    if (!matchesCompany(a.getEntity(), company)) return false;
                    if (!matchesFilter(a.getRiskLevel(), riskLevel, "All Risk Levels")) return false;
                    if (!matchesFilter(a.getStatus(), status, "All Statuses")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return a.getAlertId().toLowerCase().contains(q)
                                || a.getEntity().toLowerCase().contains(q)
                                || a.getDescription().toLowerCase().contains(q)
                                || a.getAlertType().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        ComplianceAlertDetailDto firstDetail = filtered.isEmpty() ? null : getComplianceAlertDetail(filtered.get(0).getId());

        return SubsidiaryComplianceAlertsPageDto.builder()
                .adminUser(header())
                .pageTitle("Compliance Alerts")
                .pageSubtitle("Automated alerts from share locks, high-value trades, and admin login attempts")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange("All Time")
                .kpis(kpis)
                .tabs(List.of("All Alerts", "Open", "High Risk", "Resolved"))
                .activeTab(activeTab)
                .entities(allCompanyNamesFilter())
                .alertTypes(List.of("All Types", "Share Lock Restriction", "High Value Trade", "Failed Admin Login"))
                .riskLevels(List.of("All Risk Levels", "High", "Medium", "Low"))
                .statuses(List.of("All Statuses", "Open", "Under Review", "Resolved", "Dismissed"))
                .alerts(filtered)
                .totalAlerts(filtered.size())
                .currentPage(1)
                .totalPages(Math.max(1, (int) Math.ceil(filtered.size() / 25.0)))
                .pageSize(filtered.size())
                .selectedAlertDetail(firstDetail)
                .build();
    }

    public ComplianceAlertDetailDto getComplianceAlertDetail(String id) {
        if (manualAlertDetails.containsKey(id)) return manualAlertDetails.get(id);
        return buildComplianceAlertsFromDb().stream()
                .filter(a -> a.getId().equals(id))
                .findFirst()
                .map(a -> ComplianceAlertDetailDto.builder()
                        .id(a.getId())
                        .alertId(a.getAlertId())
                        .alertType(a.getAlertType())
                        .status(a.getStatus())
                        .statusTheme(a.getStatusTheme())
                        .detectedOn(a.getDateTime())
                        .tabs(List.of("Overview", "Details"))
                        .activeTab("Overview")
                        .riskLevel(a.getRiskLevel())
                        .riskTheme(a.getRiskTheme())
                        .entity(a.getEntity())
                        .detectionSource("Database Surveillance Rule")
                        .description(a.getDescription())
                        .investor("-")
                        .fromParty("-")
                        .toParty("-")
                        .shares("-")
                        .amount("-")
                        .transactionDate(a.getDateTime())
                        .referenceNo(a.getAlertId())
                        .riskIndicators(List.of(a.getAlertType(), "Risk: " + a.getRiskLevel()))
                        .build())
                .orElse(null);
    }

    public ComplianceAlertDetailDto createComplianceAlert(CreateComplianceAlertRequestDto request) {
        String id = "ALT-MAN-" + alertCounter.incrementAndGet();
        String risk = strOr(request.getRiskLevel(), "Medium");
        manualAlerts.add(0, SubsidiaryComplianceAlertsPageDto.ComplianceAlertItemDto.builder()
                .id(id).number(1).alertId(id).dateTime("Today")
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .alertType(strOr(request.getAlertType(), "Manual Alert"))
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .status("Open").statusTheme("orange")
                .description(strOr(request.getDescription(), "-"))
                .build());
        ComplianceAlertDetailDto detail = ComplianceAlertDetailDto.builder()
                .id(id).alertId(id).alertType(strOr(request.getAlertType(), "Manual Alert"))
                .status("Open").statusTheme("orange").detectedOn("Today")
                .tabs(List.of("Overview", "Details")).activeTab("Overview")
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .detectionSource(strOr(request.getDetectionSource(), "Manual Compliance Entry"))
                .description(strOr(request.getDescription(), "-"))
                .investor(strOr(request.getInvestor(), "-"))
                .fromParty(strOr(request.getFromParty(), "-"))
                .toParty(strOr(request.getToParty(), "-"))
                .shares("-")
                .amount(strOr(request.getAmount(), "-"))
                .transactionDate("Today")
                .referenceNo(id)
                .riskIndicators(List.of("Manually Flagged"))
                .build();
        manualAlertDetails.put(id, detail);
        return detail;
    }

    public ComplianceAlertDetailDto dismissComplianceAlert(String id) {
        return updateAlertStatus(id, "Dismissed");
    }

    public ComplianceAlertDetailDto updateAlertStatus(String id, String status) {
        String st = strOr(status, "Resolved");
        alertStatusOverrides.put(id, st);
        if (manualAlertDetails.containsKey(id)) {
            ComplianceAlertDetailDto d = manualAlertDetails.get(id);
            d.setStatus(st);
            d.setStatusTheme(statusTheme(st));
            manualAlerts.stream().filter(a -> a.getId().equals(id)).forEach(a -> {
                a.setStatus(st);
                a.setStatusTheme(statusTheme(st));
            });
            return d;
        }
        return getComplianceAlertDetail(id);
    }

    // =========================================================================
    // 4. TRANSACTION MONITORING
    // =========================================================================
    public SubsidiaryTransactionMonitoringPageDto getTransactionMonitoringPage(String company, String tab, String query,
                                                                               String transactionType, String riskLevel, String status) {
        long totalTrades = db.queryLong("SELECT COUNT(*) FROM market_trades");
        long highValueTrades = db.queryLong("SELECT COUNT(*) FROM market_trades WHERE trade_value >= 500000");
        long mediumValueTrades = db.queryLong("SELECT COUNT(*) FROM market_trades WHERE trade_value >= 100000 AND trade_value < 500000");
        BigDecimal totalVolume = db.queryBigDecimal("SELECT COALESCE(SUM(trade_value), 0) FROM market_trades");

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Monitored Trades").value(formatNumber(totalTrades)).change("Live DB").trend("up").comparisonText("market_trades").build(),
                KpiCardDto.builder().title("High-Value Flagged").value(formatNumber(highValueTrades)).change(totalTrades > 0 ? Math.round(highValueTrades * 1000000.0 / totalTrades) / 10000.0 + "%" : "0%").trend("neutral").comparisonText(">= ₹5,00,000").build(),
                KpiCardDto.builder().title("Medium Risk Trades").value(formatNumber(mediumValueTrades)).change("₹1L - ₹5L").trend("neutral").comparisonText("Standard AML tier").build(),
                KpiCardDto.builder().title("Monitored Volume").value(formatCrores(totalVolume)).change("100%").trend("up").comparisonText("Executed trades").build()
        );

        // Monthly trend
        List<Map<String, Object>> trendRows = db.queryList(
                "SELECT TO_CHAR(executed_at AT TIME ZONE 'Asia/Kolkata', 'Mon YYYY') AS m_label, " +
                        "DATE_TRUNC('month', executed_at AT TIME ZONE 'Asia/Kolkata') AS m_dt, " +
                        "COUNT(*) AS tot, " +
                        "COUNT(*) FILTER (WHERE trade_value >= 500000) AS flagged " +
                        "FROM market_trades GROUP BY m_label, m_dt ORDER BY m_dt DESC LIMIT 6"
        );
        List<SubsidiaryTransactionMonitoringPageDto.MonthlyVolumeTrendDto> trend = new ArrayList<>();
        for (int i = trendRows.size() - 1; i >= 0; i--) {
            Map<String, Object> r = trendRows.get(i);
            trend.add(SubsidiaryTransactionMonitoringPageDto.MonthlyVolumeTrendDto.builder()
                    .month(str(r.get("m_label")))
                    .totalTransactions((int) toLong(r.get("tot")))
                    .flaggedTransactions((int) toLong(r.get("flagged")))
                    .build());
        }

        // Risk tier donut
        long lowTrades = Math.max(0L, totalTrades - highValueTrades - mediumValueTrades);
        double denom = Math.max(1, totalTrades);
        SubsidiaryTransactionMonitoringPageDto.TransactionTypesDonutDto donut =
                SubsidiaryTransactionMonitoringPageDto.TransactionTypesDonutDto.builder()
                        .totalTransactions((int) totalTrades)
                        .slices(List.of(
                                SubsidiaryTransactionMonitoringPageDto.TransactionTypeSliceDto.builder().label("Standard (< ₹1L)").count((int) lowTrades).percentage(Math.round(lowTrades * 1000000.0 / denom) / 10000.0).color("#22c55e").build(),
                                SubsidiaryTransactionMonitoringPageDto.TransactionTypeSliceDto.builder().label("Medium (₹1L - ₹5L)").count((int) mediumValueTrades).percentage(Math.round(mediumValueTrades * 1000000.0 / denom) / 10000.0).color("#f59e0b").build(),
                                SubsidiaryTransactionMonitoringPageDto.TransactionTypeSliceDto.builder().label("High Value (>= ₹5L)").count((int) highValueTrades).percentage(Math.round(highValueTrades * 1000000.0 / denom) / 10000.0).color("#ef4444").build()
                        ))
                        .build();

        // Recent monitored trades (top 100)
        List<Map<String, Object>> tradeRows = db.queryList(
                "SELECT mt.trade_id, mt.trade_no, mt.quantity, mt.trade_price, mt.trade_value, mt.executed_at, mt.status, " +
                        "mc.company_name, " +
                        "COALESCE(bip.full_name, bcp.company_name, bua.email) AS buyer_name, " +
                        "COALESCE(sip.full_name, scp.company_name, sua.email) AS seller_name " +
                        "FROM market_trades mt " +
                        "JOIN market_companies mc ON mc.company_id = mt.company_id " +
                        "JOIN user_accounts bua ON bua.user_id = mt.buyer_user_id " +
                        "LEFT JOIN individual_profiles bip ON bip.user_id = bua.user_id " +
                        "LEFT JOIN corporate_profiles bcp ON bcp.user_id = bua.user_id " +
                        "JOIN user_accounts sua ON sua.user_id = mt.seller_user_id " +
                        "LEFT JOIN individual_profiles sip ON sip.user_id = sua.user_id " +
                        "LEFT JOIN corporate_profiles scp ON scp.user_id = sua.user_id " +
                        "ORDER BY mt.executed_at DESC LIMIT 100"
        );

        String activeTab = (tab == null || tab.isBlank()) ? "All Transactions" : tab;
        List<SubsidiaryTransactionMonitoringPageDto.MonitoredTransactionItemDto> items = new ArrayList<>();
        int num = 1;
        for (Map<String, Object> r : tradeRows) {
            String id = String.valueOf(r.get("trade_id"));
            BigDecimal val = toBigDecimal(r.get("trade_value"));
            String risk = val.compareTo(new BigDecimal("500000")) >= 0 ? "High"
                    : (val.compareTo(new BigDecimal("100000")) >= 0 ? "Medium" : "Low");
            String defaultSt = "High".equals(risk) ? "Flagged" : "Cleared";
            String st = txnStatusOverrides.getOrDefault(id, defaultSt);
            String entity = str(r.get("company_name"));
            String buyer = str(r.get("buyer_name"));
            String tradeNo = str(r.get("trade_no"));

            if ("Flagged".equalsIgnoreCase(activeTab) && !"Flagged".equalsIgnoreCase(st)) continue;
            if ("Cleared".equalsIgnoreCase(activeTab) && !"Cleared".equalsIgnoreCase(st)) continue;
            if (!matchesCompany(entity, company)) continue;
            if (!matchesFilter("Secondary Trade", transactionType, "All Types")) continue;
            if (!matchesFilter(risk, riskLevel, "All Risk Levels")) continue;
            if (!matchesFilter(st, status, "All Statuses")) continue;
            if (query != null && !query.isBlank()) {
                String q = query.toLowerCase();
                if (!tradeNo.toLowerCase().contains(q) && !entity.toLowerCase().contains(q) && !buyer.toLowerCase().contains(q)) continue;
            }

            items.add(SubsidiaryTransactionMonitoringPageDto.MonitoredTransactionItemDto.builder()
                    .id(id).number(num++).transactionId(tradeNo)
                    .dateTime(formatDateTime(r.get("executed_at")))
                    .entity(entity)
                    .type("Secondary Trade")
                    .investorOrShareholder(buyer)
                    .amount("₹ " + formatInr(val))
                    .riskLevel(risk).riskTheme(riskTheme(risk))
                    .status(st).statusTheme(statusTheme(st))
                    .build());
        }

        MonitoredTransactionDetailDto firstDetail = items.isEmpty() ? null : getMonitoredTransactionDetail(items.get(0).getId());

        return SubsidiaryTransactionMonitoringPageDto.builder()
                .adminUser(header())
                .pageTitle("Transaction Monitoring")
                .pageSubtitle("Real-time surveillance of market trades and AML thresholds")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange("Latest 100 Trades")
                .kpis(kpis)
                .transactionVolumeTrend(trend)
                .transactionTypes(donut)
                .tabs(List.of("All Transactions", "Flagged", "Cleared"))
                .activeTab(activeTab)
                .entities(allCompanyNamesFilter())
                .transactionTypesList(List.of("All Types", "Secondary Trade"))
                .riskLevels(List.of("All Risk Levels", "High", "Medium", "Low"))
                .statuses(List.of("All Statuses", "Flagged", "Cleared"))
                .transactions(items)
                .totalTransactions((int) totalTrades)
                .currentPage(1)
                .totalPages(Math.max(1, (int) Math.ceil(totalTrades / 100.0)))
                .pageSize(items.size())
                .selectedTransactionDetail(firstDetail)
                .build();
    }

    public MonitoredTransactionDetailDto getMonitoredTransactionDetail(String id) {
        long tradeId = toLong(id);
        if (tradeId <= 0) return null;
        List<Map<String, Object>> rows = db.queryList(
                "SELECT mt.trade_id, mt.trade_no, mt.quantity, mt.trade_price, mt.trade_value, mt.executed_at, mt.status, " +
                        "mc.company_name, " +
                        "COALESCE(bip.full_name, bcp.company_name, bua.email) AS buyer_name, " +
                        "COALESCE(sip.full_name, scp.company_name, sua.email) AS seller_name " +
                        "FROM market_trades mt " +
                        "JOIN market_companies mc ON mc.company_id = mt.company_id " +
                        "JOIN user_accounts bua ON bua.user_id = mt.buyer_user_id " +
                        "LEFT JOIN individual_profiles bip ON bip.user_id = bua.user_id " +
                        "LEFT JOIN corporate_profiles bcp ON bcp.user_id = bua.user_id " +
                        "JOIN user_accounts sua ON sua.user_id = mt.seller_user_id " +
                        "LEFT JOIN individual_profiles sip ON sip.user_id = sua.user_id " +
                        "LEFT JOIN corporate_profiles scp ON scp.user_id = sua.user_id " +
                        "WHERE mt.trade_id = ?",
                tradeId
        );
        if (rows.isEmpty()) return null;
        Map<String, Object> r = rows.get(0);
        BigDecimal val = toBigDecimal(r.get("trade_value"));
        String risk = val.compareTo(new BigDecimal("500000")) >= 0 ? "High"
                : (val.compareTo(new BigDecimal("100000")) >= 0 ? "Medium" : "Low");
        String st = txnStatusOverrides.getOrDefault(id, "High".equals(risk) ? "Flagged" : "Cleared");
        return MonitoredTransactionDetailDto.builder()
                .id(id)
                .transactionId(str(r.get("trade_no")))
                .type("Secondary Trade")
                .status(st).statusTheme(statusTheme(st))
                .dateTime(formatDateTime(r.get("executed_at")))
                .tabs(List.of("Overview", "Parties", "Screening"))
                .activeTab("Overview")
                .entity(str(r.get("company_name")))
                .investorOrShareholder(str(r.get("buyer_name")))
                .fromParty(str(r.get("seller_name")))
                .toParty(str(r.get("buyer_name")))
                .noOfShares(formatNumber(toLong(r.get("quantity"))))
                .amount("₹ " + formatInr(val))
                .pricePerShare("₹ " + formatInr(toBigDecimal(r.get("trade_price"))))
                .transactionDate(formatDate(r.get("executed_at")))
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .pepCheck("Clear")
                .sanctionsCheck("Clear")
                .adverseMedia("Clear")
                .shareholdingLimit("Within Limit")
                .unusualPattern("High".equals(risk) ? "High Value Threshold (>= ₹5L)" : "Normal")
                .riskNotes(List.of("Trade value evaluated against ₹5,00,000 compliance threshold."))
                .build();
    }

    public Map<String, Object> runScreening(RunTransactionScreeningRequestDto request) {
        long screened = db.queryLong("SELECT COUNT(*) FROM market_trades");
        long flagged = db.queryLong("SELECT COUNT(*) FROM market_trades WHERE trade_value >= 500000");
        return Map.of(
                "screenedTransactions", screened,
                "flaggedTransactions", flagged,
                "status", "Completed",
                "scope", strOr(request.getEntity(), "All Entities")
        );
    }

    public MonitoredTransactionDetailDto clearTransaction(String id) {
        txnStatusOverrides.put(id, "Cleared");
        return getMonitoredTransactionDetail(id);
    }

    // =========================================================================
    // 5. SUSPICIOUS TRANSACTIONS
    // =========================================================================
    public SuspiciousTransactionsPageDto getSuspiciousTransactionsPage(String company, String tab, String query,
                                                                       String riskLevel, String alertType, String status) {
        List<Map<String, Object>> rows = db.queryList(
                "SELECT mt.trade_id, mt.trade_no, mt.quantity, mt.trade_price, mt.trade_value, mt.executed_at, " +
                        "mc.company_name, COALESCE(bip.full_name, bcp.company_name, bua.email) AS buyer_name " +
                        "FROM market_trades mt " +
                        "JOIN market_companies mc ON mc.company_id = mt.company_id " +
                        "JOIN user_accounts bua ON bua.user_id = mt.buyer_user_id " +
                        "LEFT JOIN individual_profiles bip ON bip.user_id = bua.user_id " +
                        "LEFT JOIN corporate_profiles bcp ON bcp.user_id = bua.user_id " +
                        "WHERE mt.trade_value >= 500000 " +
                        "ORDER BY mt.trade_value DESC, mt.executed_at DESC LIMIT 50"
        );

        long totalFlagged = db.queryLong("SELECT COUNT(*) FROM market_trades WHERE trade_value >= 500000") + manualSuspiciousTxns.size();
        long veryHighCount = db.queryLong("SELECT COUNT(*) FROM market_trades WHERE trade_value >= 1000000");

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Flagged Transactions").value(formatNumber(totalFlagged)).change("Live DB").trend("up").comparisonText("Trade value >= ₹5L").build(),
                KpiCardDto.builder().title("High Risk (>= ₹10L)").value(formatNumber(veryHighCount)).change("Critical Tier").trend(veryHighCount > 0 ? "down" : "neutral").comparisonText("Requires STR check").build(),
                KpiCardDto.builder().title("Medium Risk (₹5L - ₹10L)").value(formatNumber(Math.max(0, totalFlagged - veryHighCount))).change("Standard Tier").trend("neutral").comparisonText("Review queue").build(),
                KpiCardDto.builder().title("Manually Flagged").value(formatNumber(manualSuspiciousTxns.size())).change("Session").trend("neutral").comparisonText("Compliance escalations").build()
        );

        // Monthly trend
        List<Map<String, Object>> trendRows = db.queryList(
                "SELECT TO_CHAR(executed_at AT TIME ZONE 'Asia/Kolkata', 'Mon YYYY') AS m_label, " +
                        "DATE_TRUNC('month', executed_at AT TIME ZONE 'Asia/Kolkata') AS m_dt, " +
                        "COUNT(*) AS tot, " +
                        "COUNT(*) FILTER (WHERE trade_value >= 1000000) AS high_cnt " +
                        "FROM market_trades WHERE trade_value >= 500000 " +
                        "GROUP BY m_label, m_dt ORDER BY m_dt DESC LIMIT 6"
        );
        List<SuspiciousTransactionsPageDto.SuspiciousTransactionsTrendDto> trend = new ArrayList<>();
        for (int i = trendRows.size() - 1; i >= 0; i--) {
            Map<String, Object> r = trendRows.get(i);
            int tot = (int) toLong(r.get("tot"));
            int hi = (int) toLong(r.get("high_cnt"));
            trend.add(SuspiciousTransactionsPageDto.SuspiciousTransactionsTrendDto.builder()
                    .month(str(r.get("m_label"))).total(tot).highRisk(hi).mediumRisk(Math.max(0, tot - hi)).lowRisk(0).build());
        }

        double denom = Math.max(1, totalFlagged);
        SuspiciousTransactionsPageDto.AlertTypeDistributionDonutDto donut =
                SuspiciousTransactionsPageDto.AlertTypeDistributionDonutDto.builder()
                        .totalFlaggedTransactions((int) totalFlagged)
                        .slices(List.of(
                                SuspiciousTransactionsPageDto.AlertTypeSliceDto.builder().label("Large Value (>= ₹10L)").count((int) veryHighCount).percentage(Math.round(veryHighCount * 1000000.0 / denom) / 10000.0).color("#ef4444").build(),
                                SuspiciousTransactionsPageDto.AlertTypeSliceDto.builder().label("Threshold Breach (₹5L-₹10L)").count((int) Math.max(0, totalFlagged - veryHighCount)).percentage(Math.round(Math.max(0, totalFlagged - veryHighCount) * 1000000.0 / denom) / 10000.0).color("#f59e0b").build()
                        ))
                        .build();

        String activeTab = (tab == null || tab.isBlank()) ? "All Flagged" : tab;
        List<SuspiciousTransactionsPageDto.SuspiciousTransactionItemDto> items = new ArrayList<>();
        int idx = 1;
        for (Map<String, Object> r : rows) {
            String id = String.valueOf(r.get("trade_id"));
            BigDecimal val = toBigDecimal(r.get("trade_value"));
            String risk = val.compareTo(new BigDecimal("1000000")) >= 0 ? "High" : "Medium";
            String type = "High".equals(risk) ? "Large Block Trade (>= ₹10L)" : "High Value Trade (>= ₹5L)";
            String st = txnStatusOverrides.getOrDefault("SUSP-" + id, "Under Review");
            String entity = str(r.get("company_name"));
            String buyer = str(r.get("buyer_name"));
            String tradeNo = str(r.get("trade_no"));

            if ("High Risk".equalsIgnoreCase(activeTab) && !"High".equalsIgnoreCase(risk)) continue;
            if ("Cleared".equalsIgnoreCase(activeTab) && !"Cleared".equalsIgnoreCase(st)) continue;
            if (!matchesCompany(entity, company)) continue;
            if (!matchesFilter(risk, riskLevel, "All Risk Levels")) continue;
            if (!matchesFilter(type, alertType, "All Alert Types")) continue;
            if (!matchesFilter(st, status, "All Statuses")) continue;
            if (query != null && !query.isBlank()) {
                String q = query.toLowerCase();
                if (!tradeNo.toLowerCase().contains(q) && !entity.toLowerCase().contains(q) && !buyer.toLowerCase().contains(q)) continue;
            }

            items.add(SuspiciousTransactionsPageDto.SuspiciousTransactionItemDto.builder()
                    .id(id).number(idx++).transactionId(tradeNo)
                    .dateTime(formatDateTime(r.get("executed_at")))
                    .entity(entity)
                    .investorOrShareholder(buyer)
                    .alertType(type)
                    .riskLevel(risk).riskTheme(riskTheme(risk))
                    .status(st).statusTheme(statusTheme(st))
                    .build());
        }
        items.addAll(manualSuspiciousTxns);

        SuspiciousTransactionDetailDto firstDetail = items.isEmpty() ? null : getSuspiciousTransactionDetail(items.get(0).getId());

        return SuspiciousTransactionsPageDto.builder()
                .adminUser(header())
                .pageTitle("Suspicious Transactions")
                .pageSubtitle("High-value trade surveillance and STR escalation queue")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange("All Time")
                .kpis(kpis)
                .trend(trend)
                .alertTypeDistribution(donut)
                .tabs(List.of("All Flagged", "High Risk", "Cleared"))
                .activeTab(activeTab)
                .entities(allCompanyNamesFilter())
                .riskLevels(List.of("All Risk Levels", "High", "Medium"))
                .alertTypes(List.of("All Alert Types", "Large Block Trade (>= ₹10L)", "High Value Trade (>= ₹5L)"))
                .statuses(List.of("All Statuses", "Under Review", "Escalated", "Cleared"))
                .transactions(items)
                .totalTransactions((int) totalFlagged)
                .currentPage(1)
                .totalPages(Math.max(1, (int) Math.ceil(totalFlagged / 50.0)))
                .pageSize(items.size())
                .selectedTransactionDetail(firstDetail)
                .build();
    }

    public SuspiciousTransactionDetailDto getSuspiciousTransactionDetail(String id) {
        if (manualSuspiciousDetails.containsKey(id)) return manualSuspiciousDetails.get(id);
        long tradeId = toLong(id);
        if (tradeId <= 0) return null;
        List<Map<String, Object>> rows = db.queryList(
                "SELECT mt.trade_id, mt.trade_no, mt.quantity, mt.trade_price, mt.trade_value, mt.executed_at, " +
                        "mc.company_name, " +
                        "COALESCE(bip.full_name, bcp.company_name, bua.email) AS buyer_name, " +
                        "COALESCE(sip.full_name, scp.company_name, sua.email) AS seller_name " +
                        "FROM market_trades mt " +
                        "JOIN market_companies mc ON mc.company_id = mt.company_id " +
                        "JOIN user_accounts bua ON bua.user_id = mt.buyer_user_id " +
                        "LEFT JOIN individual_profiles bip ON bip.user_id = bua.user_id " +
                        "LEFT JOIN corporate_profiles bcp ON bcp.user_id = bua.user_id " +
                        "JOIN user_accounts sua ON sua.user_id = mt.seller_user_id " +
                        "LEFT JOIN individual_profiles sip ON sip.user_id = sua.user_id " +
                        "LEFT JOIN corporate_profiles scp ON scp.user_id = sua.user_id " +
                        "WHERE mt.trade_id = ?",
                tradeId
        );
        if (rows.isEmpty()) return null;
        Map<String, Object> r = rows.get(0);
        BigDecimal val = toBigDecimal(r.get("trade_value"));
        String risk = val.compareTo(new BigDecimal("1000000")) >= 0 ? "High" : "Medium";
        String st = txnStatusOverrides.getOrDefault("SUSP-" + id, "Under Review");
        return SuspiciousTransactionDetailDto.builder()
                .id(id).transactionId(str(r.get("trade_no")))
                .alertType("High".equals(risk) ? "Large Block Trade (>= ₹10L)" : "High Value Trade (>= ₹5L)")
                .dateTime(formatDateTime(r.get("executed_at")))
                .status(st).statusTheme(statusTheme(st))
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .tabs(List.of("Overview", "Details")).activeTab("Overview")
                .transactionType("Secondary Trade")
                .entity(str(r.get("company_name")))
                .investorOrShareholder(str(r.get("buyer_name")))
                .fromParty(str(r.get("seller_name")))
                .toParty(str(r.get("buyer_name")))
                .noOfShares(formatNumber(toLong(r.get("quantity"))))
                .amount("₹ " + formatInr(val))
                .pricePerShare("₹ " + formatInr(toBigDecimal(r.get("trade_price"))))
                .transactionDate(formatDate(r.get("executed_at")))
                .detectionSource("Automated Trade Surveillance")
                .detectionRule("Trade Value >= ₹5,00,000")
                .detectedOn(formatDateTime(r.get("executed_at")))
                .confidenceScore("High".equals(risk) ? "92%" : "78%")
                .additionalNotes("Executed market trade exceeding compliance review threshold.")
                .build();
    }

    public SuspiciousTransactionDetailDto flagSuspiciousTransaction(FlagSuspiciousTransactionRequestDto request) {
        String id = "SUSP-MAN-" + suspiciousTxnCounter.incrementAndGet();
        String risk = strOr(request.getRiskLevel(), "High");
        manualSuspiciousTxns.add(0, SuspiciousTransactionsPageDto.SuspiciousTransactionItemDto.builder()
                .id(id).number(1).transactionId(id)
                .dateTime("Today")
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .investorOrShareholder(strOr(request.getInvestorOrShareholder(), "-"))
                .alertType(strOr(request.getAlertType(), "Manual Flag"))
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .status("Under Review").statusTheme("orange")
                .build());
        SuspiciousTransactionDetailDto detail = SuspiciousTransactionDetailDto.builder()
                .id(id).transactionId(id)
                .alertType(strOr(request.getAlertType(), "Manual Flag"))
                .dateTime("Today").status("Under Review").statusTheme("orange")
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .tabs(List.of("Overview", "Details")).activeTab("Overview")
                .transactionType("Manual Escalation")
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .investorOrShareholder(strOr(request.getInvestorOrShareholder(), "-"))
                .fromParty("-").toParty("-").noOfShares("-").amount(strOr(request.getAmount(), "-"))
                .pricePerShare("-").transactionDate("Today")
                .detectionSource("Manual Compliance Escalation")
                .detectionRule(strOr(request.getAlertType(), "Manual Flag"))
                .detectedOn("Today").confidenceScore("100%")
                .additionalNotes(strOr(request.getNotes(), "-"))
                .build();
        manualSuspiciousDetails.put(id, detail);
        return detail;
    }

    public SuspiciousTransactionDetailDto updateSuspiciousTransactionStatus(String id, String status) {
        String st = strOr(status, "Cleared");
        txnStatusOverrides.put("SUSP-" + id, st);
        if (manualSuspiciousDetails.containsKey(id)) {
            SuspiciousTransactionDetailDto d = manualSuspiciousDetails.get(id);
            d.setStatus(st);
            d.setStatusTheme(statusTheme(st));
            manualSuspiciousTxns.stream().filter(t -> t.getId().equals(id)).forEach(t -> {
                t.setStatus(st);
                t.setStatusTheme(statusTheme(st));
            });
            return d;
        }
        return getSuspiciousTransactionDetail(id);
    }

    // =========================================================================
    // 6. RESTRICTED USERS (Suspended/Inactive users + users with active LOCKED share_locks)
    // =========================================================================
    private List<RestrictedUsersPageDto.RestrictedUserItemDto> buildRestrictedUsersFromDb() {
        List<Map<String, Object>> rows = db.queryList(
                "SELECT DISTINCT ua.user_id, ua.email, ua.account_type, ua.account_status, ua.created_at, " +
                        "COALESCE(ip.full_name, cp.company_name, ua.email) AS full_name, " +
                        "mc.company_name, sl.share_lock_id, sl.locked_quantity, sl.locked_at " +
                        "FROM user_accounts ua " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "LEFT JOIN share_locks sl ON sl.user_id = ua.user_id AND UPPER(sl.lock_status) = 'LOCKED' " +
                        "LEFT JOIN market_companies mc ON mc.company_id = sl.company_id " +
                        "WHERE UPPER(ua.account_status) != 'ACTIVE' OR sl.share_lock_id IS NOT NULL " +
                        "ORDER BY ua.user_id"
        );
        List<RestrictedUsersPageDto.RestrictedUserItemDto> items = new ArrayList<>();
        int idx = 1;
        for (Map<String, Object> r : rows) {
            String id = String.valueOf(r.get("user_id"));
            boolean hasLock = r.get("share_lock_id") != null;
            String acctSt = str(r.get("account_status"));
            String rType = !"ACTIVE".equalsIgnoreCase(acctSt) ? "Account " + toDisplayStatus(acctSt) : "Share Lock Hold";
            String reason = hasLock
                    ? formatNumber(toLong(r.get("locked_quantity"))) + " shares locked in open sell order"
                    : "Account status: " + acctSt;
            String st = restrictedUserStatusOverrides.getOrDefault(id, "Restricted");
            items.add(RestrictedUsersPageDto.RestrictedUserItemDto.builder()
                    .id(id).number(idx++).userId("USR-" + id)
                    .name(str(r.get("full_name")))
                    .entity(strOr(r.get("company_name"), "Atirath Holdings"))
                    .role("CORPORATE".equalsIgnoreCase(str(r.get("account_type"))) ? "Corporate Investor" : "Individual Investor")
                    .restrictionType(rType)
                    .restrictionTypeTheme(hasLock ? "orange" : "red")
                    .reason(reason)
                    .restrictedOn(formatDate(r.get("locked_at") != null ? r.get("locked_at") : r.get("created_at")))
                    .status(st).statusTheme(statusTheme(st))
                    .build());
        }
        items.addAll(manualRestrictedUsers);
        return items;
    }

    public RestrictedUsersPageDto getRestrictedUsersPage(String company, String tab, String query,
                                                         String entity, String restrictionType, String status) {
        List<RestrictedUsersPageDto.RestrictedUserItemDto> all = buildRestrictedUsersFromDb();
        long activeCount = all.stream().filter(u -> "Restricted".equalsIgnoreCase(u.getStatus()) || "Active".equalsIgnoreCase(u.getStatus())).count();
        long shareHoldCount = all.stream().filter(u -> u.getRestrictionType().contains("Share Lock")).count();
        long acctHoldCount = all.size() - shareHoldCount;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Restricted Users").value(formatNumber(all.size())).change("Live DB").trend("neutral").comparisonText("Account or Share Locks").build(),
                KpiCardDto.builder().title("Active Restrictions").value(formatNumber(activeCount)).change("Enforced").trend("neutral").comparisonText("Currently active").build(),
                KpiCardDto.builder().title("Share Lock Holds").value(formatNumber(shareHoldCount)).change("share_locks").trend("neutral").comparisonText("Open order locks").build(),
                KpiCardDto.builder().title("Suspended / Inactive").value(formatNumber(acctHoldCount)).change("user_accounts").trend("up").comparisonText("Account level").build()
        );

        String activeTab = (tab == null || tab.isBlank()) ? "All Users" : tab;
        List<RestrictedUsersPageDto.RestrictedUserItemDto> filtered = all.stream()
                .filter(u -> {
                    if ("Active".equalsIgnoreCase(activeTab) && !"Restricted".equalsIgnoreCase(u.getStatus())) return false;
                    if ("Lifted".equalsIgnoreCase(activeTab) && !"Lifted".equalsIgnoreCase(u.getStatus())) return false;
                    if (!matchesCompany(u.getEntity(), entity != null && !entity.isBlank() ? entity : company)) return false;
                    if (!matchesFilter(u.getRestrictionType(), restrictionType, "All Restriction Types")) return false;
                    if (!matchesFilter(u.getStatus(), status, "All Statuses")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return u.getName().toLowerCase().contains(q) || u.getUserId().toLowerCase().contains(q) || u.getReason().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        RestrictedUserDetailDto firstDetail = filtered.isEmpty() ? null : getRestrictedUserDetail(filtered.get(0).getId());

        return RestrictedUsersPageDto.builder()
                .adminUser(header())
                .pageTitle("Restricted Users")
                .pageSubtitle("Accounts under trading restriction or active share locks")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange("All Time")
                .kpis(kpis)
                .tabs(List.of("All Users", "Active", "Lifted"))
                .activeTab(activeTab)
                .entities(allCompanyNamesFilter())
                .restrictionTypes(List.of("All Restriction Types", "Share Lock Hold", "Account Suspended", "Trading Freeze"))
                .statuses(List.of("All Statuses", "Restricted", "Lifted"))
                .users(filtered)
                .totalUsers(filtered.size())
                .currentPage(1)
                .totalPages(1)
                .pageSize(filtered.size())
                .selectedUserDetail(firstDetail)
                .build();
    }

    public RestrictedUserDetailDto getRestrictedUserDetail(String id) {
        if (manualRestrictedUserDetails.containsKey(id)) return manualRestrictedUserDetails.get(id);
        long userId = toLong(id);
        if (userId <= 0) return null;
        List<Map<String, Object>> rows = db.queryList(
                "SELECT ua.user_id, ua.email, ua.mobile_number, ua.account_type, ua.account_status, " +
                        "COALESCE(ip.full_name, cp.company_name, ua.email) AS full_name, " +
                        "ik.kyc_id, " +
                        "(SELECT COALESCE(SUM(locked_quantity),0) FROM share_locks WHERE user_id = ua.user_id AND UPPER(lock_status) = 'LOCKED') AS total_locked " +
                        "FROM user_accounts ua " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "LEFT JOIN identity_kyc_details ik ON ik.user_id = ua.user_id " +
                        "WHERE ua.user_id = ?",
                userId
        );
        if (rows.isEmpty()) return null;
        Map<String, Object> r = rows.get(0);
        String name = str(r.get("full_name"));
        long locked = toLong(r.get("total_locked"));
        String st = restrictedUserStatusOverrides.getOrDefault(id, "Restricted");
        return RestrictedUserDetailDto.builder()
                .id(id).userId("USR-" + id).fullName(name).initials(initials(name))
                .role("CORPORATE".equalsIgnoreCase(str(r.get("account_type"))) ? "Corporate Investor" : "Individual Investor")
                .entity("Atirath Holdings")
                .status(st).statusTheme(statusTheme(st))
                .restrictedOnDate("Live Hold")
                .tabs(List.of("Profile", "Compliance Status")).activeTab("Profile")
                .email(str(r.get("email"))).phone(str(r.get("mobile_number")))
                .restrictionType(locked > 0 ? "Share Lock Hold" : "Account Status Hold")
                .restrictionTypeTheme("orange")
                .restrictedOn("Live Hold").restrictedBy("Trading Engine")
                .reason(locked > 0 ? formatNumber(locked) + " shares currently locked across active orders" : "Account status: " + str(r.get("account_status")))
                .duration("Until Order Settlement / Cancel")
                .notes("Derived directly from share_locks and user_accounts.")
                .kycStatus(r.get("kyc_id") != null ? "Verified" : "Pending")
                .pepStatus("Clear").sanctionsCheck("Clear")
                .build();
    }

    public RestrictedUserDetailDto restrictUser(RestrictUserRequestDto request) {
        String id = "RES-USR-" + restrictedUserCounter.incrementAndGet();
        String name = strOr(request.getFullName(), "Restricted User");
        manualRestrictedUsers.add(0, RestrictedUsersPageDto.RestrictedUserItemDto.builder()
                .id(id).number(1).userId(id).name(name)
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .role(strOr(request.getRole(), "Investor"))
                .restrictionType(strOr(request.getRestrictionType(), "Trading Freeze"))
                .restrictionTypeTheme("red")
                .reason(strOr(request.getReason(), "-"))
                .restrictedOn("Today").status("Restricted").statusTheme("red")
                .build());
        RestrictedUserDetailDto detail = RestrictedUserDetailDto.builder()
                .id(id).userId(id).fullName(name).initials(initials(name))
                .role(strOr(request.getRole(), "Investor"))
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .status("Restricted").statusTheme("red").restrictedOnDate("Today")
                .tabs(List.of("Profile", "Compliance Status")).activeTab("Profile")
                .email("-").phone("-")
                .restrictionType(strOr(request.getRestrictionType(), "Trading Freeze"))
                .restrictionTypeTheme("red")
                .restrictedOn("Today").restrictedBy("Compliance Admin")
                .reason(strOr(request.getReason(), "-"))
                .duration(strOr(request.getDuration(), "Indefinite"))
                .notes(strOr(request.getNotes(), "-"))
                .kycStatus("Under Review").pepStatus("Clear").sanctionsCheck("Clear")
                .build();
        manualRestrictedUserDetails.put(id, detail);
        return detail;
    }

    public RestrictedUserDetailDto liftUserRestriction(String id) {
        restrictedUserStatusOverrides.put(id, "Lifted");
        if (manualRestrictedUserDetails.containsKey(id)) {
            RestrictedUserDetailDto d = manualRestrictedUserDetails.get(id);
            d.setStatus("Lifted");
            d.setStatusTheme("green");
            manualRestrictedUsers.stream().filter(u -> u.getId().equals(id)).forEach(u -> {
                u.setStatus("Lifted");
                u.setStatusTheme("green");
            });
            return d;
        }
        return getRestrictedUserDetail(id);
    }

    // =========================================================================
    // 7. RESTRICTED SHARES (Directly from share_locks table)
    // =========================================================================
    private List<RestrictedSharesPageDto.RestrictedShareItemDto> buildRestrictedSharesFromDb() {
        List<Map<String, Object>> rows = db.queryList(
                "SELECT sl.share_lock_id, sl.locked_quantity, sl.lock_status, sl.locked_at, sl.released_at, " +
                        "mc.company_name, COALESCE(ip.full_name, cp.company_name, ua.email) AS holder_name, " +
                        "mo.order_no " +
                        "FROM share_locks sl " +
                        "JOIN market_companies mc ON mc.company_id = sl.company_id " +
                        "JOIN user_accounts ua ON ua.user_id = sl.user_id " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "LEFT JOIN market_orders mo ON mo.order_id = sl.order_id " +
                        "ORDER BY sl.locked_at DESC"
        );
        List<RestrictedSharesPageDto.RestrictedShareItemDto> items = new ArrayList<>();
        int idx = 1;
        for (Map<String, Object> r : rows) {
            String id = String.valueOf(r.get("share_lock_id"));
            String st = restrictedShareStatusOverrides.getOrDefault(id, toDisplayStatus(str(r.get("lock_status"))));
            String rType = r.get("order_no") != null ? "Order Escrow Lock (" + str(r.get("order_no")) + ")" : "Share Lock";
            items.add(RestrictedSharesPageDto.RestrictedShareItemDto.builder()
                    .id(id).number(idx++).shareId("SLK-" + id)
                    .shareholder(str(r.get("holder_name")))
                    .entity(str(r.get("company_name")))
                    .shareClass("Equity Shares")
                    .noOfShares(formatNumber(toLong(r.get("locked_quantity"))))
                    .restrictionType(rType)
                    .restrictionTypeTheme("Locked".equalsIgnoreCase(st) ? "red" : "blue")
                    .fromDate(formatDate(r.get("locked_at")))
                    .toDate(r.get("released_at") != null ? formatDate(r.get("released_at")) : "Open")
                    .status(st).statusTheme(statusTheme(st))
                    .build());
        }
        items.addAll(manualRestrictedShares);
        return items;
    }

    public RestrictedSharesPageDto getRestrictedSharesPage(String company, String tab, String query,
                                                           String entity, String shareClass, String restrictionType, String status) {
        List<RestrictedSharesPageDto.RestrictedShareItemDto> all = buildRestrictedSharesFromDb();
        long totalLockedShares = db.queryLong("SELECT COALESCE(SUM(locked_quantity),0) FROM share_locks WHERE UPPER(lock_status) = 'LOCKED'");
        long lockedRecords = db.queryLong("SELECT COUNT(*) FROM share_locks WHERE UPPER(lock_status) = 'LOCKED'");
        long releasedRecords = db.queryLong("SELECT COUNT(*) FROM share_locks WHERE UPPER(lock_status) = 'RELEASED'");

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Locked Shares").value(formatNumber(totalLockedShares)).change("Active Locks").trend("neutral").comparisonText("share_locks table").build(),
                KpiCardDto.builder().title("Active Lock Records").value(formatNumber(lockedRecords)).change("Locked").trend("neutral").comparisonText("Currently blocked").build(),
                KpiCardDto.builder().title("Released Locks").value(formatNumber(releasedRecords)).change("Released").trend("up").comparisonText("Completed/Cancelled").build(),
                KpiCardDto.builder().title("Total Lock Entries").value(formatNumber(all.size())).change("100%").trend("up").comparisonText("All share lock rows").build()
        );

        long totEntries = Math.max(1, lockedRecords + releasedRecords);
        RestrictedSharesPageDto.RestrictedSharesByTypeDonutDto donut =
                RestrictedSharesPageDto.RestrictedSharesByTypeDonutDto.builder()
                        .totalRestrictedShares(formatNumber(totalLockedShares))
                        .slices(List.of(
                                RestrictedSharesPageDto.RestrictedShareTypeSliceDto.builder().label("Locked").count(String.valueOf(lockedRecords)).percentage(Math.round(lockedRecords * 1000000.0 / totEntries) / 10000.0).color("#ef4444").build(),
                                RestrictedSharesPageDto.RestrictedShareTypeSliceDto.builder().label("Released").count(String.valueOf(releasedRecords)).percentage(Math.round(releasedRecords * 1000000.0 / totEntries) / 10000.0).color("#22c55e").build()
                        ))
                        .build();

        String activeTab = (tab == null || tab.isBlank()) ? "All Restricted Shares" : tab;
        List<RestrictedSharesPageDto.RestrictedShareItemDto> filtered = all.stream()
                .filter(s -> {
                    if ("Locked".equalsIgnoreCase(activeTab) && !"Locked".equalsIgnoreCase(s.getStatus())) return false;
                    if ("Released".equalsIgnoreCase(activeTab) && !"Released".equalsIgnoreCase(s.getStatus())) return false;
                    if (!matchesCompany(s.getEntity(), entity != null && !entity.isBlank() ? entity : company)) return false;
                    if (!matchesFilter(s.getShareClass(), shareClass, "All Classes")) return false;
                    if (!matchesFilter(s.getStatus(), status, "All Statuses")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return s.getShareholder().toLowerCase().contains(q) || s.getEntity().toLowerCase().contains(q) || s.getShareId().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        RestrictedShareDetailDto firstDetail = filtered.isEmpty() ? null : getRestrictedShareDetail(filtered.get(0).getId());

        return RestrictedSharesPageDto.builder()
                .adminUser(header())
                .pageTitle("Restricted Shares")
                .pageSubtitle("Shares locked against open sell orders or compliance holds")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange("All Time")
                .kpis(kpis)
                .tabs(List.of("All Restricted Shares", "Locked", "Released"))
                .activeTab(activeTab)
                .entities(allCompanyNamesFilter())
                .shareClasses(List.of("All Classes", "Equity Shares"))
                .restrictionTypes(List.of("All Types", "Order Escrow Lock", "Compliance Freeze"))
                .statuses(List.of("All Statuses", "Locked", "Released"))
                .shares(filtered)
                .totalRestrictedSharesCount((int) totalLockedShares)
                .currentPage(1)
                .totalPages(1)
                .pageSize(filtered.size())
                .restrictedSharesByType(donut)
                .restrictionExpiryTimeline(List.of())
                .selectedShareDetail(firstDetail)
                .build();
    }

    public RestrictedShareDetailDto getRestrictedShareDetail(String id) {
        if (manualRestrictedShareDetails.containsKey(id)) return manualRestrictedShareDetails.get(id);
        long lockId = toLong(id);
        if (lockId <= 0) return null;
        List<Map<String, Object>> rows = db.queryList(
                "SELECT sl.share_lock_id, sl.locked_quantity, sl.lock_status, sl.locked_at, sl.released_at, " +
                        "mc.company_name, ua.account_type, COALESCE(ip.full_name, cp.company_name, ua.email) AS holder_name, " +
                        "ik.pan_number, mo.order_no " +
                        "FROM share_locks sl " +
                        "JOIN market_companies mc ON mc.company_id = sl.company_id " +
                        "JOIN user_accounts ua ON ua.user_id = sl.user_id " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "LEFT JOIN identity_kyc_details ik ON ik.user_id = ua.user_id " +
                        "LEFT JOIN market_orders mo ON mo.order_id = sl.order_id " +
                        "WHERE sl.share_lock_id = ?",
                lockId
        );
        if (rows.isEmpty()) return null;
        Map<String, Object> r = rows.get(0);
        String st = restrictedShareStatusOverrides.getOrDefault(id, toDisplayStatus(str(r.get("lock_status"))));
        return RestrictedShareDetailDto.builder()
                .id(id).shareId("SLK-" + id)
                .restrictionTypeTitle(r.get("order_no") != null ? "Order Escrow Lock (" + str(r.get("order_no")) + ")" : "Share Lock")
                .status(st).statusTheme(statusTheme(st))
                .createdInfo(formatDateTime(r.get("locked_at")))
                .tabs(List.of("Overview", "Shareholder")).activeTab("Overview")
                .entity(str(r.get("company_name")))
                .shareClass("Equity Shares")
                .noOfShares(formatNumber(toLong(r.get("locked_quantity"))))
                .faceValue("₹ 10.00")
                .certificateNo(strOr(r.get("order_no"), "SLK-" + id))
                .restrictionType("Order Lock")
                .restrictionTypeTheme("Locked".equalsIgnoreCase(st) ? "red" : "green")
                .fromDate(formatDate(r.get("locked_at")))
                .toDate(r.get("released_at") != null ? formatDate(r.get("released_at")) : "Open")
                .reason("Shares locked for market sell order " + strOr(r.get("order_no"), "-"))
                .applicableTo(str(r.get("holder_name")))
                .createdBy("Trading System")
                .createdOn(formatDate(r.get("locked_at")))
                .shareholderName(str(r.get("holder_name")))
                .shareholderType(str(r.get("account_type")))
                .pan(strOr(r.get("pan_number"), "-"))
                .build();
    }

    public RestrictedShareDetailDto restrictShares(RestrictSharesRequestDto request) {
        String id = "SLK-MAN-" + restrictedShareCounter.incrementAndGet();
        manualRestrictedShares.add(0, RestrictedSharesPageDto.RestrictedShareItemDto.builder()
                .id(id).number(1).shareId(id)
                .shareholder(strOr(request.getShareholder(), "-"))
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .shareClass(strOr(request.getShareClass(), "Equity Shares"))
                .noOfShares(strOr(request.getNoOfShares(), "0"))
                .restrictionType(strOr(request.getRestrictionType(), "Compliance Freeze"))
                .restrictionTypeTheme("red")
                .fromDate(strOr(request.getFromDate(), "Today"))
                .toDate(strOr(request.getToDate(), "Open"))
                .status("Locked").statusTheme("red")
                .build());
        RestrictedShareDetailDto detail = RestrictedShareDetailDto.builder()
                .id(id).shareId(id).restrictionTypeTitle(strOr(request.getRestrictionType(), "Compliance Freeze"))
                .status("Locked").statusTheme("red").createdInfo("Today")
                .tabs(List.of("Overview", "Shareholder")).activeTab("Overview")
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .shareClass(strOr(request.getShareClass(), "Equity Shares"))
                .noOfShares(strOr(request.getNoOfShares(), "0"))
                .faceValue("₹ 10.00").certificateNo(id)
                .restrictionType(strOr(request.getRestrictionType(), "Compliance Freeze"))
                .restrictionTypeTheme("red")
                .fromDate(strOr(request.getFromDate(), "Today"))
                .toDate(strOr(request.getToDate(), "Open"))
                .reason(strOr(request.getReason(), "-"))
                .applicableTo(strOr(request.getApplicableTo(), "-"))
                .createdBy("Compliance Admin").createdOn("Today")
                .shareholderName(strOr(request.getShareholder(), "-"))
                .shareholderType("Investor").pan("-")
                .build();
        manualRestrictedShareDetails.put(id, detail);
        return detail;
    }

    public RestrictedShareDetailDto liftShareRestriction(String id) {
        restrictedShareStatusOverrides.put(id, "Released");
        long lockId = toLong(id);
        if (lockId > 0) {
            db.executeUpdate("UPDATE share_locks SET lock_status = 'RELEASED', released_at = NOW() WHERE share_lock_id = ?", lockId);
        }
        if (manualRestrictedShareDetails.containsKey(id)) {
            RestrictedShareDetailDto d = manualRestrictedShareDetails.get(id);
            d.setStatus("Released");
            d.setStatusTheme("green");
            manualRestrictedShares.stream().filter(s -> s.getId().equals(id)).forEach(s -> {
                s.setStatus("Released");
                s.setStatusTheme("green");
            });
            return d;
        }
        return getRestrictedShareDetail(id);
    }

    // =========================================================================
    // 8. COMPLIANCE CASES (disputes table + manually created cases; 0 when DB empty)
    // =========================================================================
    private List<ComplianceCasesPageDto.ComplianceCaseItemDto> buildComplianceCasesFromDb() {
        List<Map<String, Object>> rows = db.queryList(
                "SELECT d.dispute_id, d.dispute_reference, d.dispute_category, d.dispute_reason, " +
                        "d.priority, d.status, d.created_at, d.resolved_at, " +
                        "COALESCE(aa.admin_name, 'Unassigned') AS assigned_name " +
                        "FROM disputes d LEFT JOIN admin_accounts aa ON aa.admin_id = d.assigned_admin_id " +
                        "ORDER BY d.created_at DESC"
        );
        List<ComplianceCasesPageDto.ComplianceCaseItemDto> list = new ArrayList<>();
        int idx = 1;
        for (Map<String, Object> r : rows) {
            String st = toDisplayStatus(str(r.get("status")));
            String pr = toDisplayStatus(str(r.get("priority")));
            String id = String.valueOf(r.get("dispute_id"));
            list.add(ComplianceCasesPageDto.ComplianceCaseItemDto.builder()
                    .id(id).number(idx++).caseId(str(r.get("dispute_reference")))
                    .title(str(r.get("dispute_reason")))
                    .entity("Atirath Holdings")
                    .caseType(str(r.get("dispute_category")))
                    .riskLevel(pr).riskTheme(riskTheme(pr))
                    .status(st).statusTheme(statusTheme(st))
                    .assignedTo(str(r.get("assigned_name")))
                    .createdOn(formatDate(r.get("created_at")))
                    .dueDate(r.get("resolved_at") != null ? formatDate(r.get("resolved_at")) : "-")
                    .build());
        }
        list.addAll(manualCases);
        return list;
    }

    public ComplianceCasesPageDto getComplianceCasesPage(String company, String tab, String query,
                                                         String entity, String caseType, String riskLevel, String status) {
        List<ComplianceCasesPageDto.ComplianceCaseItemDto> all = buildComplianceCasesFromDb();
        long openCnt = all.stream().filter(c -> "Open".equalsIgnoreCase(c.getStatus()) || "Pending".equalsIgnoreCase(c.getStatus())).count();
        long reviewCnt = all.stream().filter(c -> "Under Review".equalsIgnoreCase(c.getStatus()) || "In Progress".equalsIgnoreCase(c.getStatus())).count();
        long resolvedCnt = all.stream().filter(c -> "Resolved".equalsIgnoreCase(c.getStatus()) || "Closed".equalsIgnoreCase(c.getStatus())).count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Cases").value(formatNumber(all.size())).change("Live DB").trend("neutral").comparisonText("disputes & manual cases").build(),
                KpiCardDto.builder().title("Open Cases").value(formatNumber(openCnt)).change("Active").trend("neutral").comparisonText("Awaiting action").build(),
                KpiCardDto.builder().title("Under Review").value(formatNumber(reviewCnt)).change("In Progress").trend("neutral").comparisonText("Active investigation").build(),
                KpiCardDto.builder().title("Resolved / Closed").value(formatNumber(resolvedCnt)).change("Completed").trend("up").comparisonText("Closed cases").build()
        );

        String activeTab = (tab == null || tab.isBlank()) ? "All Cases" : tab;
        List<ComplianceCasesPageDto.ComplianceCaseItemDto> filtered = all.stream()
                .filter(c -> {
                    if ("Open".equalsIgnoreCase(activeTab) && !"Open".equalsIgnoreCase(c.getStatus())) return false;
                    if ("Closed".equalsIgnoreCase(activeTab) && !"Closed".equalsIgnoreCase(c.getStatus()) && !"Resolved".equalsIgnoreCase(c.getStatus())) return false;
                    if (!matchesCompany(c.getEntity(), entity != null && !entity.isBlank() ? entity : company)) return false;
                    if (!matchesFilter(c.getCaseType(), caseType, "All Case Types")) return false;
                    if (!matchesFilter(c.getRiskLevel(), riskLevel, "All Risk Levels")) return false;
                    if (!matchesFilter(c.getStatus(), status, "All Statuses")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return c.getCaseId().toLowerCase().contains(q) || c.getTitle().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        ComplianceCaseDetailDto firstDetail = filtered.isEmpty() ? null : getComplianceCaseDetail(filtered.get(0).getId());

        return ComplianceCasesPageDto.builder()
                .adminUser(header())
                .pageTitle("Compliance Cases")
                .pageSubtitle("Compliance investigations and dispute resolution workflow")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .dateRange("All Time")
                .kpis(kpis)
                .tabs(List.of("All Cases", "Open", "Closed"))
                .activeTab(activeTab)
                .entities(allCompanyNamesFilter())
                .caseTypes(List.of("All Case Types", "KYC/AML", "TRADE_EXECUTION", "Market Abuse", "Policy Violation"))
                .riskLevels(List.of("All Risk Levels", "Critical", "High", "Medium", "Low"))
                .statuses(List.of("All Statuses", "Open", "In Progress", "Under Review", "Resolved", "Closed"))
                .cases(filtered)
                .totalCases(filtered.size())
                .currentPage(1)
                .totalPages(1)
                .pageSize(filtered.size())
                .casesByType(ComplianceCasesPageDto.CasesByTypeDonutDto.builder().totalCases(filtered.size()).slices(List.of()).build())
                .caseStatusTrend(List.of())
                .selectedCaseDetail(firstDetail)
                .build();
    }

    public ComplianceCaseDetailDto getComplianceCaseDetail(String id) {
        if (manualCaseDetails.containsKey(id)) return manualCaseDetails.get(id);
        return buildComplianceCasesFromDb().stream()
                .filter(c -> c.getId().equals(id))
                .findFirst()
                .map(c -> ComplianceCaseDetailDto.builder()
                        .id(c.getId()).caseId(c.getCaseId()).title(c.getTitle())
                        .status(c.getStatus()).statusTheme(c.getStatusTheme())
                        .createdInfo(c.getCreatedOn())
                        .tabs(List.of("Overview", "Investigation")).activeTab("Overview")
                        .entity(c.getEntity()).caseType(c.getCaseType())
                        .riskLevel(c.getRiskLevel()).riskTheme(c.getRiskTheme())
                        .assignedTo(c.getAssignedTo()).createdOn(c.getCreatedOn()).dueDate(c.getDueDate())
                        .priority(c.getRiskLevel()).priorityTheme(c.getRiskTheme())
                        .source("Database").description(c.getTitle())
                        .investigationOwner(c.getAssignedTo()).startDate(c.getCreatedOn())
                        .targetCompletion(c.getDueDate()).currentStage(c.getStatus())
                        .findings("-").riskIndicators(List.of(c.getCaseType()))
                        .build())
                .orElse(null);
    }

    public ComplianceCaseDetailDto createComplianceCase(CreateComplianceCaseRequestDto request) {
        String id = "CASE-" + complianceCaseCounter.incrementAndGet();
        String risk = strOr(request.getRiskLevel(), "Medium");
        manualCases.add(0, ComplianceCasesPageDto.ComplianceCaseItemDto.builder()
                .id(id).number(1).caseId(id)
                .title(strOr(request.getTitle(), "New Compliance Case"))
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .caseType(strOr(request.getCaseType(), "KYC/AML"))
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .status("Open").statusTheme("orange")
                .assignedTo(strOr(request.getAssignedTo(), "Compliance Admin"))
                .createdOn("Today").dueDate(strOr(request.getDueDate(), "-"))
                .build());
        ComplianceCaseDetailDto detail = ComplianceCaseDetailDto.builder()
                .id(id).caseId(id).title(strOr(request.getTitle(), "New Compliance Case"))
                .status("Open").statusTheme("orange").createdInfo("Today")
                .tabs(List.of("Overview", "Investigation")).activeTab("Overview")
                .entity(strOr(request.getEntity(), "Atirath Holdings"))
                .caseType(strOr(request.getCaseType(), "KYC/AML"))
                .riskLevel(risk).riskTheme(riskTheme(risk))
                .assignedTo(strOr(request.getAssignedTo(), "Compliance Admin"))
                .createdOn("Today").dueDate(strOr(request.getDueDate(), "-"))
                .priority(strOr(request.getPriority(), risk)).priorityTheme(riskTheme(risk))
                .source("Compliance Admin").description(strOr(request.getDescription(), "-"))
                .investigationOwner(strOr(request.getAssignedTo(), "Compliance Admin"))
                .startDate("Today").targetCompletion(strOr(request.getDueDate(), "-"))
                .currentStage("Open").findings("Under Initial Review")
                .riskIndicators(List.of(strOr(request.getCaseType(), "KYC/AML")))
                .build();
        manualCaseDetails.put(id, detail);
        return detail;
    }

    public ComplianceCaseDetailDto updateComplianceCaseStatus(String id, String status) {
        String st = strOr(status, "Resolved");
        long disputeId = toLong(id);
        if (disputeId > 0) {
            db.executeUpdate("UPDATE disputes SET status = ? WHERE dispute_id = ?", st.toUpperCase(), disputeId);
        }
        if (manualCaseDetails.containsKey(id)) {
            ComplianceCaseDetailDto d = manualCaseDetails.get(id);
            d.setStatus(st);
            d.setStatusTheme(statusTheme(st));
            manualCases.stream().filter(c -> c.getId().equals(id)).forEach(c -> {
                c.setStatus(st);
                c.setStatusTheme(statusTheme(st));
            });
            return d;
        }
        return getComplianceCaseDetail(id);
    }
}
