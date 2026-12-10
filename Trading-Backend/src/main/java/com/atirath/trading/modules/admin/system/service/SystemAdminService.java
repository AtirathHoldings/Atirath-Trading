package com.atirath.trading.modules.admin.system.service;

import com.atirath.trading.modules.admin.common.AdminDbQueryHelper;
import com.atirath.trading.modules.admin.parent.dto.AdminUserHeaderDto;
import com.atirath.trading.modules.admin.parent.dto.KpiCardDto;
import com.atirath.trading.modules.admin.system.dto.*;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static com.atirath.trading.modules.admin.common.AdminDbQueryHelper.*;

@Slf4j
@Service
public class SystemAdminService {

    private final AdminDbQueryHelper db;

    public SystemAdminService() {
        this.db = new AdminDbQueryHelper();
    }

    @Autowired
    public SystemAdminService(AdminDbQueryHelper db) {
        this.db = db != null ? db : new AdminDbQueryHelper();
    }

    @Autowired(required = false)
    private Environment env;

    private AdminUserHeaderDto adminUser;

    // Session overlays for write operations on entities without dedicated admin config tables
    private final List<UserManagementPageDto.UserItemDto> manualUsers = new CopyOnWriteArrayList<>();
    private final Map<String, UserDetailDto> manualUserDetails = new ConcurrentHashMap<>();
    private final AtomicInteger userCounter = new AtomicInteger(1000);

    private final List<RoleManagementPageDto.RoleItemDto> customRoles = new CopyOnWriteArrayList<>();
    private final Map<String, RoleDetailDto> customRoleDetails = new ConcurrentHashMap<>();
    private final Map<String, String> roleStatusOverrides = new ConcurrentHashMap<>();
    private final AtomicInteger roleCounter = new AtomicInteger(100);

    private final List<PermissionManagementPageDto.PermissionItemDto> customPermissions = new CopyOnWriteArrayList<>();
    private final Map<String, PermissionDetailDto> customPermissionDetails = new ConcurrentHashMap<>();
    private final Map<String, String> permissionStatusOverrides = new ConcurrentHashMap<>();
    private final AtomicInteger permissionCounter = new AtomicInteger(100);

    private final List<AccessControlPageDto.AccessItemDto> customAccesses = new CopyOnWriteArrayList<>();
    private final Map<String, AccessDetailDto> customAccessDetails = new ConcurrentHashMap<>();
    private final Map<String, String> accessStatusOverrides = new ConcurrentHashMap<>();
    private final AtomicInteger accessCounter = new AtomicInteger(100);

    private final List<ApprovalWorkflowPageDto.WorkflowItemDto> customWorkflows = new CopyOnWriteArrayList<>();
    private final Map<String, WorkflowDetailDto> customWorkflowDetails = new ConcurrentHashMap<>();
    private final Map<String, String> workflowStatusOverrides = new ConcurrentHashMap<>();
    private final AtomicInteger workflowCounter = new AtomicInteger(100);

    private final List<TradingRuleConfigPageDto.TradingRuleItemDto> customTradingRules = new CopyOnWriteArrayList<>();
    private final Map<String, TradingRuleDetailDto> customTradingRuleDetails = new ConcurrentHashMap<>();
    private final Map<String, String> tradingRuleStatusOverrides = new ConcurrentHashMap<>();
    private final AtomicInteger tradingRuleCounter = new AtomicInteger(100);

    private final List<NotificationConfigPageDto.NotificationItemDto> customNotifications = new CopyOnWriteArrayList<>();
    private final Map<String, NotificationDetailDto> customNotificationDetails = new ConcurrentHashMap<>();
    private final Map<String, String> notificationStatusOverrides = new ConcurrentHashMap<>();
    private final AtomicInteger notificationCounter = new AtomicInteger(100);

    private final List<SystemSettingsPageDto.SettingItemDto> customSettings = new CopyOnWriteArrayList<>();
    private final Map<String, SystemSettingDetailDto> customSettingDetails = new ConcurrentHashMap<>();
    private final Map<String, String> settingValueOverrides = new ConcurrentHashMap<>();
    private final Map<String, String> settingStatusOverrides = new ConcurrentHashMap<>();
    private final List<SystemSettingsPageDto.RecentChangeRowDto> settingChangeLogs = new CopyOnWriteArrayList<>();
    private final AtomicInteger settingCounter = new AtomicInteger(100);

    @PostConstruct
    public void init() {
        log.info("[SystemAdminService] Initializing System Administration service backed by live PostgreSQL database.");
        adminUser = AdminUserHeaderDto.builder()
                .name("Admin User")
                .initials("AD")
                .role("System Administration")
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

    private List<String> companyFilters() {
        List<String> list = new ArrayList<>();
        list.add("All Companies");
        db.queryList("SELECT company_name FROM market_companies ORDER BY company_id")
                .forEach(r -> list.add(str(r.get("company_name"))));
        return list;
    }

    private boolean matchesFilter(String actual, String filter, String defaultAll) {
        if (filter == null || filter.isBlank() || defaultAll.equalsIgnoreCase(filter) || "All".equalsIgnoreCase(filter)) {
            return true;
        }
        return actual != null && actual.equalsIgnoreCase(filter);
    }

    // =========================================================================
    // 1. USER MANAGEMENT (admin_accounts + user_accounts)
    // =========================================================================
    private List<UserManagementPageDto.UserItemDto> buildAllUsersFromDb() {
        List<UserManagementPageDto.UserItemDto> list = new ArrayList<>();
        int idx = 1;

        List<Map<String, Object>> admins = db.queryList(
                "SELECT admin_id, email, admin_name, admin_status, role, last_login_at, created_at " +
                        "FROM admin_accounts ORDER BY admin_id"
        );
        for (Map<String, Object> a : admins) {
            String name = strOr(a.get("admin_name"), str(a.get("email")));
            String st = toDisplayStatus(str(a.get("admin_status")));
            list.add(UserManagementPageDto.UserItemDto.builder()
                    .id("ADM-" + a.get("admin_id"))
                    .number(idx++)
                    .initials(initials(name))
                    .userName(name)
                    .email(str(a.get("email")))
                    .company("Atirath Holdings")
                    .department("Administration")
                    .role(toDisplayStatus(strOr(a.get("role"), "SUPER_ADMIN")))
                    .status(st)
                    .statusTheme(statusTheme(st))
                    .lastLogin(a.get("last_login_at") != null ? formatDateTime(a.get("last_login_at")) : "Never")
                    .createdOn(formatDate(a.get("created_at")))
                    .build());
        }

        List<Map<String, Object>> members = db.queryList(
                "SELECT ua.user_id, ua.account_type, ua.email, ua.account_status, ua.created_at, " +
                        "COALESCE(ip.full_name, cp.company_name, ua.email) AS display_name, " +
                        "ip.company_name AS ind_company, cp.industry " +
                        "FROM user_accounts ua " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "ORDER BY ua.user_id DESC"
        );
        for (Map<String, Object> u : members) {
            String name = strOr(u.get("display_name"), str(u.get("email")));
            String type = str(u.get("account_type"));
            String roleLabel = "CORPORATE".equalsIgnoreCase(type) ? "Corporate Investor" : "Individual Investor";
            String st = toDisplayStatus(str(u.get("account_status")));
            list.add(UserManagementPageDto.UserItemDto.builder()
                    .id("USR-" + u.get("user_id"))
                    .number(idx++)
                    .initials(initials(name))
                    .userName(name)
                    .email(str(u.get("email")))
                    .company(strOr(u.get("ind_company"), "Atirath Holdings"))
                    .department("Investor Member")
                    .role(roleLabel)
                    .status(st)
                    .statusTheme(statusTheme(st))
                    .lastLogin("-")
                    .createdOn(formatDate(u.get("created_at")))
                    .build());
        }
        list.addAll(manualUsers);
        return list;
    }

    public UserManagementPageDto getUserManagementPage(String company, String tab, String query,
                                                       String department, String role, String status) {
        List<UserManagementPageDto.UserItemDto> all = buildAllUsersFromDb();

        long activeCnt = all.stream().filter(u -> "Active".equalsIgnoreCase(u.getStatus())).count();
        long inactiveCnt = all.size() - activeCnt;
        long adminCnt = all.stream().filter(u -> "Administration".equalsIgnoreCase(u.getDepartment())).count();
        long indCnt = all.stream().filter(u -> "Individual Investor".equalsIgnoreCase(u.getRole())).count();
        long corpCnt = all.stream().filter(u -> "Corporate Investor".equalsIgnoreCase(u.getRole())).count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Users").value(formatNumber(all.size())).change("Live DB").trend("up").comparisonText(adminCnt + " admins, " + (all.size() - adminCnt) + " members").build(),
                KpiCardDto.builder().title("Active Users").value(formatNumber(activeCnt)).change("100%").trend("up").comparisonText("ACTIVE status").build(),
                KpiCardDto.builder().title("Inactive / Suspended").value(formatNumber(inactiveCnt)).change("0%").trend("neutral").comparisonText("Non-active").build(),
                KpiCardDto.builder().title("Individual / Corporate").value(indCnt + " / " + corpCnt).change("Members").trend("up").comparisonText("Account split").build()
        );

        double denom = Math.max(1, all.size());
        UserManagementPageDto.UsersByRoleDonutDto roleDonut = UserManagementPageDto.UsersByRoleDonutDto.builder()
                .totalUsers(formatNumber(all.size()))
                .slices(List.of(
                        new UserManagementPageDto.RoleSliceDto("Individual Investor", Math.round(indCnt * 1000000.0 / denom) / 10000.0, (int) indCnt, "#3b82f6"),
                        new UserManagementPageDto.RoleSliceDto("Corporate Investor", Math.round(corpCnt * 1000000.0 / denom) / 10000.0, (int) corpCnt, "#a855f7"),
                        new UserManagementPageDto.RoleSliceDto("System Admins", Math.round(adminCnt * 1000000.0 / denom) / 10000.0, (int) adminCnt, "#22c55e")
                ))
                .build();

        List<UserManagementPageDto.UserStatusBarDto> statusBars = List.of(
                new UserManagementPageDto.UserStatusBarDto("Active", Math.round(activeCnt * 1000000.0 / denom) / 10000.0, (int) activeCnt, "#22c55e"),
                new UserManagementPageDto.UserStatusBarDto("Inactive", Math.round(inactiveCnt * 1000000.0 / denom) / 10000.0, (int) inactiveCnt, "#ef4444")
        );

        List<Map<String, Object>> regRows = db.queryList(
                "SELECT TO_CHAR(created_at AT TIME ZONE 'Asia/Kolkata', 'Mon YYYY') AS m_label, " +
                        "DATE_TRUNC('month', created_at AT TIME ZONE 'Asia/Kolkata') AS m_dt, COUNT(*) AS cnt " +
                        "FROM user_accounts GROUP BY m_label, m_dt ORDER BY m_dt DESC LIMIT 6"
        );
        List<UserManagementPageDto.UserTrendMonthDto> regTrend = new ArrayList<>();
        for (int i = regRows.size() - 1; i >= 0; i--) {
            Map<String, Object> r = regRows.get(i);
            regTrend.add(new UserManagementPageDto.UserTrendMonthDto(str(r.get("m_label")), (int) toLong(r.get("cnt"))));
        }

        String activeTab = (tab == null || tab.isBlank()) ? "All Users" : tab;
        List<UserManagementPageDto.UserItemDto> filtered = all.stream()
                .filter(u -> {
                    if ("Active".equalsIgnoreCase(activeTab) && !"Active".equalsIgnoreCase(u.getStatus())) return false;
                    if ("Admins".equalsIgnoreCase(activeTab) && !"Administration".equalsIgnoreCase(u.getDepartment())) return false;
                    if ("Inactive".equalsIgnoreCase(activeTab) && "Active".equalsIgnoreCase(u.getStatus())) return false;
                    if (!matchesFilter(u.getDepartment(), department, "All Departments")) return false;
                    if (!matchesFilter(u.getRole(), role, "All Roles")) return false;
                    if (!matchesFilter(u.getStatus(), status, "All Statuses")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return u.getUserName().toLowerCase().contains(q)
                                || u.getEmail().toLowerCase().contains(q)
                                || u.getRole().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        UserDetailDto firstDetail = filtered.isEmpty() ? null : getUserDetail(filtered.get(0).getId());

        return UserManagementPageDto.builder()
                .adminUser(header())
                .pageTitle("User Management")
                .pageSubtitle("All platform administrators and registered investor accounts")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Users", "Active", "Admins", "Inactive"))
                .activeTab(activeTab)
                .companies(companyFilters())
                .departments(List.of("All Departments", "Administration", "Investor Member"))
                .roles(List.of("All Roles", "Super Admin", "Individual Investor", "Corporate Investor"))
                .statuses(List.of("All Statuses", "Active", "Inactive", "Suspended"))
                .users(filtered)
                .totalUsers(filtered.size())
                .currentPage(1)
                .totalPages(Math.max(1, (int) Math.ceil(filtered.size() / 25.0)))
                .pageSize(filtered.size())
                .usersByRole(roleDonut)
                .usersByStatus(statusBars)
                .userRegistrationTrend(regTrend)
                .selectedUserDetail(firstDetail)
                .build();
    }

    public UserDetailDto getUserDetail(String id) {
        if (manualUserDetails.containsKey(id)) return manualUserDetails.get(id);
        if (id == null) return null;

        if (id.startsWith("ADM-")) {
            long adminId = toLong(id.substring(4));
            List<Map<String, Object>> rows = db.queryList(
                    "SELECT admin_id, email, admin_name, admin_status, role, last_login_at, created_at " +
                            "FROM admin_accounts WHERE admin_id = ?", adminId);
            if (rows.isEmpty()) return null;
            Map<String, Object> a = rows.get(0);
            String name = strOr(a.get("admin_name"), str(a.get("email")));
            String st = toDisplayStatus(str(a.get("admin_status")));
            long attempts = db.queryLong("SELECT COUNT(*) FROM admin_login_attempts WHERE admin_id = ?", adminId);
            return UserDetailDto.builder()
                    .id(id).initials(initials(name)).fullName(name)
                    .title(strOr(a.get("role"), "SUPER_ADMIN")).email(str(a.get("email")))
                    .status(st).statusTheme(statusTheme(st))
                    .tabs(List.of("Overview", "Permissions", "Activity")).activeTab("Overview")
                    .phone("-").employeeId("ADM-" + adminId).department("Administration")
                    .company("Atirath Holdings").reportingManager("-").location("India").timeZone("Asia/Kolkata")
                    .createdOn(formatDate(a.get("created_at")))
                    .lastLogin(a.get("last_login_at") != null ? formatDateTime(a.get("last_login_at")) : "Never")
                    .loginAttempts((int) attempts).passwordLastChanged("-").mfaEnabled("Disabled").accountExpires("Never")
                    .primaryRole(strOr(a.get("role"), "SUPER_ADMIN")).additionalRoles("-").accessLevel("Full Access")
                    .build();
        }

        long userId = id.startsWith("USR-") ? toLong(id.substring(4)) : toLong(id);
        if (userId <= 0) return null;
        List<Map<String, Object>> rows = db.queryList(
                "SELECT ua.user_id, ua.account_type, ua.email, ua.mobile_number, ua.account_status, ua.created_at, " +
                        "COALESCE(ip.full_name, cp.company_name, ua.email) AS display_name, " +
                        "ip.company_name AS ind_company, ik.pan_number, bd.bank_name, bd.branch_name " +
                        "FROM user_accounts ua " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "LEFT JOIN identity_kyc_details ik ON ik.user_id = ua.user_id " +
                        "LEFT JOIN bank_details bd ON bd.user_id = ua.user_id " +
                        "WHERE ua.user_id = ?", userId);
        if (rows.isEmpty()) return null;
        Map<String, Object> u = rows.get(0);
        String name = strOr(u.get("display_name"), str(u.get("email")));
        String st = toDisplayStatus(str(u.get("account_status")));
        String roleLabel = "CORPORATE".equalsIgnoreCase(str(u.get("account_type"))) ? "Corporate Investor" : "Individual Investor";
        return UserDetailDto.builder()
                .id("USR-" + userId).initials(initials(name)).fullName(name)
                .title(roleLabel).email(str(u.get("email")))
                .status(st).statusTheme(statusTheme(st))
                .tabs(List.of("Overview", "KYC & Bank")).activeTab("Overview")
                .phone(str(u.get("mobile_number"))).employeeId("USR-" + userId).department("Investor Member")
                .company(strOr(u.get("ind_company"), "Atirath Holdings")).reportingManager("-")
                .location(strOr(u.get("branch_name"), "India")).timeZone("Asia/Kolkata")
                .createdOn(formatDate(u.get("created_at"))).lastLogin("-")
                .loginAttempts(0).passwordLastChanged("-").mfaEnabled("Biometric Optional").accountExpires("Never")
                .primaryRole(roleLabel)
                .additionalRoles(u.get("pan_number") != null ? "PAN Verified (" + str(u.get("pan_number")) + ")" : "KYC Pending")
                .accessLevel("Trading Portal")
                .build();
    }

    public UserDetailDto createUser(CreateUserRequestDto req) {
        String id = "MAN-USR-" + userCounter.incrementAndGet();
        String name = strOr(req.getFullName(), "New User");
        manualUsers.add(0, UserManagementPageDto.UserItemDto.builder()
                .id(id).number(1).initials(initials(name)).userName(name)
                .email(strOr(req.getEmail(), "-")).company(strOr(req.getCompany(), "Atirath Holdings"))
                .department(strOr(req.getDepartment(), "Operations")).role(strOr(req.getRole(), "Admin"))
                .status("Active").statusTheme("green").lastLogin("Never").createdOn("Today")
                .build());
        UserDetailDto d = UserDetailDto.builder()
                .id(id).initials(initials(name)).fullName(name).title(strOr(req.getRole(), "Admin"))
                .email(strOr(req.getEmail(), "-")).status("Active").statusTheme("green")
                .tabs(List.of("Overview")).activeTab("Overview")
                .phone(strOr(req.getPhone(), "-")).employeeId(id).department(strOr(req.getDepartment(), "Operations"))
                .company(strOr(req.getCompany(), "Atirath Holdings")).reportingManager(strOr(req.getReportingManager(), "-"))
                .location(strOr(req.getLocation(), "India")).timeZone(strOr(req.getTimeZone(), "Asia/Kolkata"))
                .createdOn("Today").lastLogin("Never").loginAttempts(0).passwordLastChanged("Today")
                .mfaEnabled("Enabled").accountExpires("Never")
                .primaryRole(strOr(req.getRole(), "Admin")).additionalRoles("-").accessLevel(strOr(req.getAccessLevel(), "Standard"))
                .build();
        manualUserDetails.put(id, d);
        return d;
    }

    public UserDetailDto resetPassword(String id) {
        return getUserDetail(id);
    }

    public UserDetailDto deactivateUser(String id) {
        if (id != null && id.startsWith("USR-")) {
            db.executeUpdate("UPDATE user_accounts SET account_status = 'INACTIVE' WHERE user_id = ?", toLong(id.substring(4)));
        } else if (id != null && id.startsWith("ADM-")) {
            db.executeUpdate("UPDATE admin_accounts SET admin_status = 'INACTIVE' WHERE admin_id = ?", toLong(id.substring(4)));
        }
        return getUserDetail(id);
    }

    public UserDetailDto activateUser(String id) {
        if (id != null && id.startsWith("USR-")) {
            db.executeUpdate("UPDATE user_accounts SET account_status = 'ACTIVE' WHERE user_id = ?", toLong(id.substring(4)));
        } else if (id != null && id.startsWith("ADM-")) {
            db.executeUpdate("UPDATE admin_accounts SET admin_status = 'ACTIVE' WHERE admin_id = ?", toLong(id.substring(4)));
        }
        return getUserDetail(id);
    }

    // =========================================================================
    // 2. ROLE MANAGEMENT (Derived from admin_accounts roles + user_accounts types)
    // =========================================================================
    private List<RoleManagementPageDto.RoleItemDto> buildRolesFromDb() {
        List<RoleManagementPageDto.RoleItemDto> list = new ArrayList<>();
        int idx = 1;

        List<Map<String, Object>> adminRoles = db.queryList(
                "SELECT role, COUNT(*) AS cnt, MIN(created_at) AS first_created FROM admin_accounts GROUP BY role"
        );
        for (Map<String, Object> r : adminRoles) {
            String roleName = strOr(r.get("role"), "SUPER_ADMIN");
            String id = "ROLE-ADM-" + roleName;
            String st = roleStatusOverrides.getOrDefault(id, "Active");
            list.add(RoleManagementPageDto.RoleItemDto.builder()
                    .id(id).number(idx++).roleName(roleName).roleType("System").roleTypeTheme("blue")
                    .description("Platform administrator role stored in admin_accounts")
                    .usersAssigned((int) toLong(r.get("cnt")))
                    .status(st).statusTheme(statusTheme(st))
                    .accessLevel("Full Access").accessLevelTheme("red")
                    .createdOn(formatDate(r.get("first_created")))
                    .build());
        }

        List<Map<String, Object>> memberRoles = db.queryList(
                "SELECT account_type, COUNT(*) AS cnt, MIN(created_at) AS first_created FROM user_accounts GROUP BY account_type"
        );
        for (Map<String, Object> r : memberRoles) {
            String acctType = str(r.get("account_type"));
            String id = "ROLE-USR-" + acctType;
            String st = roleStatusOverrides.getOrDefault(id, "Active");
            list.add(RoleManagementPageDto.RoleItemDto.builder()
                    .id(id).number(idx++).roleName(acctType + "_INVESTOR").roleType("System").roleTypeTheme("blue")
                    .description("Registered " + acctType.toLowerCase() + " trading member account")
                    .usersAssigned((int) toLong(r.get("cnt")))
                    .status(st).statusTheme(statusTheme(st))
                    .accessLevel("Limited").accessLevelTheme("yellow")
                    .createdOn(formatDate(r.get("first_created")))
                    .build());
        }

        list.addAll(customRoles);
        return list;
    }

    public RoleManagementPageDto getRoleManagementPage(String company, String tab, String query,
                                                       String roleType, String status, String accessLevel) {
        List<RoleManagementPageDto.RoleItemDto> all = buildRolesFromDb();
        long activeCnt = all.stream().filter(r -> "Active".equalsIgnoreCase(r.getStatus())).count();
        long inactiveCnt = all.size() - activeCnt;
        int totalAssigned = all.stream().mapToInt(r -> r.getUsersAssigned() != null ? r.getUsersAssigned() : 0).sum();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Roles").value(formatNumber(all.size())).change("Live DB").trend("up").comparisonText("admin & member roles").build(),
                KpiCardDto.builder().title("Active Roles").value(formatNumber(activeCnt)).change("Enabled").trend("up").comparisonText("Currently active").build(),
                KpiCardDto.builder().title("Inactive Roles").value(formatNumber(inactiveCnt)).change("Disabled").trend("neutral").comparisonText("Deactivated").build(),
                KpiCardDto.builder().title("Assigned Accounts").value(formatNumber(totalAssigned)).change("100%").trend("up").comparisonText("admin + user accounts").build()
        );

        long sysCnt = all.stream().filter(r -> "System".equalsIgnoreCase(r.getRoleType())).count();
        long custCnt = all.size() - sysCnt;
        double denom = Math.max(1, all.size());
        RoleManagementPageDto.RolesByTypeDonutDto donut = RoleManagementPageDto.RolesByTypeDonutDto.builder()
                .totalRoles(formatNumber(all.size()))
                .slices(List.of(
                        new RoleManagementPageDto.TypeSliceDto("System", Math.round(sysCnt * 1000000.0 / denom) / 10000.0, (int) sysCnt, "#3b82f6"),
                        new RoleManagementPageDto.TypeSliceDto("Custom", Math.round(custCnt * 1000000.0 / denom) / 10000.0, (int) custCnt, "#a855f7")
                ))
                .build();

        long fullCnt = all.stream().filter(r -> "Full Access".equalsIgnoreCase(r.getAccessLevel())).count();
        long limCnt = all.size() - fullCnt;
        List<RoleManagementPageDto.RoleAccessLevelBarDto> levelBars = List.of(
                new RoleManagementPageDto.RoleAccessLevelBarDto("Full Access", Math.round(fullCnt * 1000000.0 / denom) / 10000.0, (int) fullCnt, "#ef4444"),
                new RoleManagementPageDto.RoleAccessLevelBarDto("Limited", Math.round(limCnt * 1000000.0 / denom) / 10000.0, (int) limCnt, "#f59e0b")
        );

        String activeTab = (tab == null || tab.isBlank()) ? "All Roles" : tab;
        List<RoleManagementPageDto.RoleItemDto> filtered = all.stream()
                .filter(r -> {
                    if ("Active".equalsIgnoreCase(activeTab) && !"Active".equalsIgnoreCase(r.getStatus())) return false;
                    if ("Inactive".equalsIgnoreCase(activeTab) && "Active".equalsIgnoreCase(r.getStatus())) return false;
                    if (!matchesFilter(r.getRoleType(), roleType, "All Role Types")) return false;
                    if (!matchesFilter(r.getStatus(), status, "All Statuses")) return false;
                    if (!matchesFilter(r.getAccessLevel(), accessLevel, "All Access Levels")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return r.getRoleName().toLowerCase().contains(q) || r.getDescription().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        RoleDetailDto firstDetail = filtered.isEmpty() ? null : getRoleDetail(filtered.get(0).getId());

        return RoleManagementPageDto.builder()
                .adminUser(header())
                .pageTitle("Role Management")
                .pageSubtitle("Roles derived from platform admin and investor accounts")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Roles", "Active", "Inactive"))
                .activeTab(activeTab)
                .roleTypes(List.of("All Role Types", "System", "Custom"))
                .statuses(List.of("All Statuses", "Active", "Inactive"))
                .accessLevels(List.of("All Access Levels", "Full Access", "High", "Medium", "Limited", "Low"))
                .roles(filtered)
                .totalRoles(filtered.size())
                .currentPage(1)
                .totalPages(1)
                .pageSize(filtered.size())
                .rolesByType(donut)
                .rolesByAccessLevel(levelBars)
                .roleCreationTrend(List.of())
                .selectedRoleDetail(firstDetail)
                .build();
    }

    public RoleDetailDto getRoleDetail(String id) {
        if (customRoleDetails.containsKey(id)) return customRoleDetails.get(id);
        return buildRolesFromDb().stream()
                .filter(r -> r.getId().equals(id))
                .findFirst()
                .map(r -> RoleDetailDto.builder()
                        .id(r.getId()).initials(initials(r.getRoleName()))
                        .roleName(r.getRoleName()).roleType(r.getRoleType())
                        .description(r.getDescription())
                        .status(r.getStatus()).statusTheme(r.getStatusTheme())
                        .tabs(List.of("Overview", "Users")).activeTab("Overview")
                        .accessLevel(r.getAccessLevel()).accessLevelTheme(r.getAccessLevelTheme())
                        .createdOn(r.getCreatedOn()).createdBy("System").lastUpdated(r.getCreatedOn())
                        .totalPermissions(r.getId().startsWith("ROLE-ADM") ? 9 : 4)
                        .usersAssigned(r.getUsersAssigned())
                        .modulesCount(r.getId().startsWith("ROLE-ADM") ? 5 : 2)
                        .permissionsCount(r.getId().startsWith("ROLE-ADM") ? 9 : 4)
                        .usersCount(r.getUsersAssigned())
                        .conditionsCount(0)
                        .recentActivities(List.of())
                        .build())
                .orElse(null);
    }

    public RoleDetailDto createRole(CreateRoleRequestDto req) {
        String id = "ROLE-CUST-" + roleCounter.incrementAndGet();
        String name = strOr(req.getRoleName(), "Custom Role");
        customRoles.add(0, RoleManagementPageDto.RoleItemDto.builder()
                .id(id).number(1).roleName(name).roleType(strOr(req.getRoleType(), "Custom"))
                .roleTypeTheme("purple").description(strOr(req.getDescription(), "-"))
                .usersAssigned(0).status("Active").statusTheme("green")
                .accessLevel(strOr(req.getAccessLevel(), "Medium")).accessLevelTheme("orange")
                .createdOn("Today")
                .build());
        RoleDetailDto d = RoleDetailDto.builder()
                .id(id).initials(initials(name)).roleName(name).roleType(strOr(req.getRoleType(), "Custom"))
                .description(strOr(req.getDescription(), "-")).status("Active").statusTheme("green")
                .tabs(List.of("Overview")).activeTab("Overview")
                .accessLevel(strOr(req.getAccessLevel(), "Medium")).accessLevelTheme("orange")
                .createdOn("Today").createdBy("System Admin").lastUpdated("Today")
                .totalPermissions(req.getPermissions() != null ? req.getPermissions().size() : 0)
                .usersAssigned(0).modulesCount(1)
                .permissionsCount(req.getPermissions() != null ? req.getPermissions().size() : 0)
                .usersCount(0).conditionsCount(0).recentActivities(List.of())
                .build();
        customRoleDetails.put(id, d);
        return d;
    }

    public RoleDetailDto cloneRole(String id) {
        RoleDetailDto src = getRoleDetail(id);
        if (src == null) return null;
        CreateRoleRequestDto req = new CreateRoleRequestDto();
        req.setRoleName(src.getRoleName() + " (Copy)");
        req.setRoleType("Custom");
        req.setDescription(src.getDescription());
        req.setAccessLevel(src.getAccessLevel());
        return createRole(req);
    }

    public RoleDetailDto deactivateRole(String id) {
        roleStatusOverrides.put(id, "Inactive");
        if (customRoleDetails.containsKey(id)) {
            RoleDetailDto d = customRoleDetails.get(id);
            d.setStatus("Inactive");
            d.setStatusTheme("red");
            customRoles.stream().filter(r -> r.getId().equals(id)).forEach(r -> {
                r.setStatus("Inactive");
                r.setStatusTheme("red");
            });
            return d;
        }
        return getRoleDetail(id);
    }

    // =========================================================================
    // 3. PERMISSION MANAGEMENT
    // =========================================================================
    private List<PermissionManagementPageDto.PermissionItemDto> buildPermissionsFromDb() {
        long adminRolesCount = db.queryLong("SELECT COUNT(DISTINCT role) FROM admin_accounts");
        long memberRolesCount = db.queryLong("SELECT COUNT(DISTINCT account_type) FROM user_accounts");
        List<PermissionManagementPageDto.PermissionItemDto> list = new ArrayList<>();
        String[][] matrix = {
                {"PERM-01", "PARENT_PORTFOLIO_VIEW", "Parent Company", "Read", "View group subsidiaries, share capital, and holdings", String.valueOf(adminRolesCount)},
                {"PERM-02", "SUBSIDIARY_MANAGE", "Subsidiary Admin", "Manage", "Manage subsidiary profiles, documents, and cap table", String.valueOf(adminRolesCount)},
                {"PERM-03", "ESCROW_SETTLEMENT_OPS", "Operations", "Approve", "Approve settlements, share transfers, and escrow releases", String.valueOf(adminRolesCount)},
                {"PERM-04", "COMPLIANCE_KYC_REVIEW", "Compliance", "Approve", "Verify investor KYC and monitor high-value trades", String.valueOf(adminRolesCount)},
                {"PERM-05", "SYSTEM_SECURITY_ADMIN", "System Admin", "Manage", "Manage system users, roles, notifications, and audit logs", String.valueOf(adminRolesCount)},
                {"PERM-06", "MARKET_ORDER_EXECUTE", "Trading Engine", "Create", "Place and manage buy/sell market and limit orders", String.valueOf(memberRolesCount)}
        };
        int idx = 1;
        for (String[] row : matrix) {
            String st = permissionStatusOverrides.getOrDefault(row[0], "Active");
            list.add(PermissionManagementPageDto.PermissionItemDto.builder()
                    .id(row[0]).number(idx++).permissionName(row[1]).module(row[2])
                    .permissionType(row[3]).permissionTypeTheme("Manage".equals(row[3]) ? "purple" : ("Approve".equals(row[3]) ? "green" : "blue"))
                    .description(row[4])
                    .assignedRoles((int) toLong(row[5]))
                    .status(st).statusTheme(statusTheme(st))
                    .createdOn("System Core")
                    .build());
        }
        list.addAll(customPermissions);
        return list;
    }

    public PermissionManagementPageDto getPermissionManagementPage(String company, String tab, String query,
                                                                   String module, String permissionType, String status) {
        List<PermissionManagementPageDto.PermissionItemDto> all = buildPermissionsFromDb();
        long activeCnt = all.stream().filter(p -> "Active".equalsIgnoreCase(p.getStatus())).count();
        long distinctModules = all.stream().map(PermissionManagementPageDto.PermissionItemDto::getModule).distinct().count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Permissions").value(formatNumber(all.size())).change("Active").trend("up").comparisonText("Platform RBAC matrix").build(),
                KpiCardDto.builder().title("Active Permissions").value(formatNumber(activeCnt)).change("100%").trend("up").comparisonText("Enforced").build(),
                KpiCardDto.builder().title("Covered Modules").value(formatNumber(distinctModules)).change("Modules").trend("up").comparisonText("Admin & Trading").build(),
                KpiCardDto.builder().title("Inactive Permissions").value(formatNumber(all.size() - activeCnt)).change("0").trend("neutral").comparisonText("Revoked").build()
        );

        Map<String, Long> byMod = all.stream().collect(Collectors.groupingBy(PermissionManagementPageDto.PermissionItemDto::getModule, Collectors.counting()));
        List<PermissionManagementPageDto.ModuleSliceDto> modSlices = new ArrayList<>();
        int ci = 0;
        double denom = Math.max(1, all.size());
        for (var e : byMod.entrySet()) {
            modSlices.add(new PermissionManagementPageDto.ModuleSliceDto(
                    e.getKey(),
                    Math.round(e.getValue() * 1000000.0 / denom) / 10000.0,
                    e.getValue().intValue(),
                    colorAt(ci++)));
        }

        String activeTab = (tab == null || tab.isBlank()) ? "All Permissions" : tab;
        List<PermissionManagementPageDto.PermissionItemDto> filtered = all.stream()
                .filter(p -> {
                    if ("Active".equalsIgnoreCase(activeTab) && !"Active".equalsIgnoreCase(p.getStatus())) return false;
                    if (!matchesFilter(p.getModule(), module, "All Modules")) return false;
                    if (!matchesFilter(p.getPermissionType(), permissionType, "All Types")) return false;
                    if (!matchesFilter(p.getStatus(), status, "All Statuses")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return p.getPermissionName().toLowerCase().contains(q) || p.getDescription().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        PermissionDetailDto firstDetail = filtered.isEmpty() ? null : getPermissionDetail(filtered.get(0).getId());

        return PermissionManagementPageDto.builder()
                .adminUser(header())
                .pageTitle("Permission Management")
                .pageSubtitle("Module capabilities mapped to live DB roles")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Permissions", "Active"))
                .activeTab(activeTab)
                .modules(List.of("All Modules", "Parent Company", "Subsidiary Admin", "Operations", "Compliance", "System Admin", "Trading Engine"))
                .permissionTypes(List.of("All Types", "Read", "Create", "Approve", "Manage"))
                .roles(List.of("All Roles", "SUPER_ADMIN", "INDIVIDUAL_INVESTOR", "CORPORATE_INVESTOR"))
                .statuses(List.of("All Statuses", "Active", "Inactive"))
                .permissions(filtered)
                .totalPermissions(filtered.size())
                .currentPage(1)
                .totalPages(1)
                .pageSize(filtered.size())
                .permissionsByModule(PermissionManagementPageDto.PermissionsByModuleDonutDto.builder().totalPermissions(formatNumber(all.size())).slices(modSlices).build())
                .permissionsByType(List.of())
                .permissionAssignmentTrend(List.of())
                .selectedPermissionDetail(firstDetail)
                .build();
    }

    public PermissionDetailDto getPermissionDetail(String id) {
        if (customPermissionDetails.containsKey(id)) return customPermissionDetails.get(id);
        return buildPermissionsFromDb().stream()
                .filter(p -> p.getId().equals(id))
                .findFirst()
                .map(p -> PermissionDetailDto.builder()
                        .id(p.getId()).permissionName(p.getPermissionName()).permissionId(p.getId())
                        .permissionTypeTitle(p.getPermissionType()).status(p.getStatus()).statusTheme(p.getStatusTheme())
                        .tabs(List.of("Overview")).activeTab("Overview")
                        .module(p.getModule()).permissionType(p.getPermissionType()).description(p.getDescription())
                        .createdOn(p.getCreatedOn()).createdBy("System").lastUpdated("Today").updatedBy("System")
                        .rolesCount(p.getAssignedRoles()).usersCount((int) db.queryLong("SELECT COUNT(*) FROM admin_accounts"))
                        .conditionsCount(0).parentPermission("-").dependencies("-").permissionCode(p.getPermissionName())
                        .build())
                .orElse(null);
    }

    public PermissionDetailDto assignPermission(AssignPermissionRequestDto req) {
        String id = "PERM-CUST-" + permissionCounter.incrementAndGet();
        String name = strOr(req.getPermissionName(), "CUSTOM_PERMISSION");
        customPermissions.add(0, PermissionManagementPageDto.PermissionItemDto.builder()
                .id(id).number(1).permissionName(name).module(strOr(req.getModule(), "System Admin"))
                .permissionType(strOr(req.getPermissionType(), "Read")).permissionTypeTheme("blue")
                .description(strOr(req.getDescription(), "-"))
                .assignedRoles(req.getRoleNames() != null ? req.getRoleNames().size() : 1)
                .status("Active").statusTheme("green").createdOn("Today")
                .build());
        PermissionDetailDto d = PermissionDetailDto.builder()
                .id(id).permissionName(name).permissionId(id).permissionTypeTitle(strOr(req.getPermissionType(), "Read"))
                .status("Active").statusTheme("green").tabs(List.of("Overview")).activeTab("Overview")
                .module(strOr(req.getModule(), "System Admin")).permissionType(strOr(req.getPermissionType(), "Read"))
                .description(strOr(req.getDescription(), "-")).createdOn("Today").createdBy("System Admin")
                .lastUpdated("Today").updatedBy("System Admin")
                .rolesCount(req.getRoleNames() != null ? req.getRoleNames().size() : 1).usersCount(0)
                .conditionsCount(0).parentPermission("-").dependencies("-").permissionCode(strOr(req.getPermissionCode(), name))
                .build();
        customPermissionDetails.put(id, d);
        return d;
    }

    public PermissionDetailDto deactivatePermission(String id) {
        permissionStatusOverrides.put(id, "Inactive");
        return getPermissionDetail(id);
    }

    // =========================================================================
    // 4. ACCESS CONTROL (admin_accounts + user_accounts)
    // =========================================================================
    private List<AccessControlPageDto.AccessItemDto> buildAccessListFromDb() {
        List<AccessControlPageDto.AccessItemDto> list = new ArrayList<>();
        int idx = 1;

        List<Map<String, Object>> admins = db.queryList("SELECT admin_id, admin_name, email, role, admin_status, created_at FROM admin_accounts ORDER BY admin_id");
        for (Map<String, Object> a : admins) {
            String id = "ACC-ADM-" + a.get("admin_id");
            String name = strOr(a.get("admin_name"), str(a.get("email")));
            String st = accessStatusOverrides.getOrDefault(id, toDisplayStatus(str(a.get("admin_status"))));
            list.add(AccessControlPageDto.AccessItemDto.builder()
                    .id(id).number(idx++).initials(initials(name)).userName(name)
                    .roles(strOr(a.get("role"), "SUPER_ADMIN"))
                    .moduleAccess("Parent, Subsidiary, Operations, Compliance, System Admin")
                    .accessLevel("Full Access").accessLevelTheme("green")
                    .status(st).statusTheme(statusTheme(st))
                    .grantedOn(formatDate(a.get("created_at"))).expiresOn("Never")
                    .build());
        }

        List<Map<String, Object>> members = db.queryList(
                "SELECT ua.user_id, ua.account_type, ua.email, ua.account_status, ua.created_at, " +
                        "COALESCE(ip.full_name, cp.company_name, ua.email) AS display_name " +
                        "FROM user_accounts ua " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "ORDER BY ua.user_id DESC"
        );
        for (Map<String, Object> u : members) {
            String id = "ACC-USR-" + u.get("user_id");
            String name = strOr(u.get("display_name"), str(u.get("email")));
            String st = accessStatusOverrides.getOrDefault(id, toDisplayStatus(str(u.get("account_status"))));
            list.add(AccessControlPageDto.AccessItemDto.builder()
                    .id(id).number(idx++).initials(initials(name)).userName(name)
                    .roles(str(u.get("account_type")) + "_INVESTOR")
                    .moduleAccess("Market Trading, Portfolio, Escrow")
                    .accessLevel("Limited").accessLevelTheme("blue")
                    .status(st).statusTheme(statusTheme(st))
                    .grantedOn(formatDate(u.get("created_at"))).expiresOn("Never")
                    .build());
        }
        list.addAll(customAccesses);
        return list;
    }

    public AccessControlPageDto getAccessControlPage(String company, String tab, String query,
                                                     String module, String role, String accessStatus) {
        List<AccessControlPageDto.AccessItemDto> all = buildAccessListFromDb();
        long fullCnt = all.stream().filter(a -> "Full Access".equalsIgnoreCase(a.getAccessLevel())).count();
        long limCnt = all.size() - fullCnt;
        long activeCnt = all.stream().filter(a -> "Active".equalsIgnoreCase(a.getStatus())).count();

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Access Grants").value(formatNumber(all.size())).change("Live DB").trend("up").comparisonText("Admins & Members").build(),
                KpiCardDto.builder().title("Full Admin Access").value(formatNumber(fullCnt)).change("SUPER_ADMIN").trend("up").comparisonText("admin_accounts").build(),
                KpiCardDto.builder().title("Member Portal Access").value(formatNumber(limCnt)).change("Trading").trend("up").comparisonText("user_accounts").build(),
                KpiCardDto.builder().title("Active Grants").value(formatNumber(activeCnt)).change("100%").trend("up").comparisonText("Enabled accounts").build()
        );

        double denom = Math.max(1, all.size());
        AccessControlPageDto.AccessByModuleDonutDto donut = AccessControlPageDto.AccessByModuleDonutDto.builder()
                .totalAccesses(formatNumber(all.size()))
                .slices(List.of(
                        new AccessControlPageDto.ModuleSliceDto("Trading & Portfolio", Math.round(limCnt * 1000000.0 / denom) / 10000.0, (int) limCnt, "#3b82f6"),
                        new AccessControlPageDto.ModuleSliceDto("All Admin Modules", Math.round(fullCnt * 1000000.0 / denom) / 10000.0, (int) fullCnt, "#22c55e")
                ))
                .build();

        String activeTab = (tab == null || tab.isBlank()) ? "All Accesses" : tab;
        List<AccessControlPageDto.AccessItemDto> filtered = all.stream()
                .filter(a -> {
                    if ("Full Access".equalsIgnoreCase(activeTab) && !"Full Access".equalsIgnoreCase(a.getAccessLevel())) return false;
                    if ("Limited".equalsIgnoreCase(activeTab) && !"Limited".equalsIgnoreCase(a.getAccessLevel())) return false;
                    if (module != null && !module.isBlank() && !"All Modules".equalsIgnoreCase(module)
                            && !a.getModuleAccess().toLowerCase().contains(module.toLowerCase())) return false;
                    if (!matchesFilter(a.getRoles(), role, "All Roles")) return false;
                    if (!matchesFilter(a.getStatus(), accessStatus, "All Statuses")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return a.getUserName().toLowerCase().contains(q) || a.getRoles().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        AccessDetailDto firstDetail = filtered.isEmpty() ? null : getAccessDetail(filtered.get(0).getId());

        return AccessControlPageDto.builder()
                .adminUser(header())
                .pageTitle("Access Control")
                .pageSubtitle("Module access permissions across admin and investor accounts")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Accesses", "Full Access", "Limited"))
                .activeTab(activeTab)
                .companies(companyFilters())
                .modules(List.of("All Modules", "Parent", "Subsidiary", "Operations", "Compliance", "System Admin", "Market Trading"))
                .roles(List.of("All Roles", "SUPER_ADMIN", "INDIVIDUAL_INVESTOR", "CORPORATE_INVESTOR"))
                .accessStatuses(List.of("All Statuses", "Active", "Revoked"))
                .accesses(filtered)
                .totalAccesses(filtered.size())
                .currentPage(1)
                .totalPages(Math.max(1, (int) Math.ceil(filtered.size() / 25.0)))
                .pageSize(filtered.size())
                .accessByModule(donut)
                .accessByAccessLevel(List.of(
                        new AccessControlPageDto.AccessLevelBarDto("Full Access", Math.round(fullCnt * 1000000.0 / denom) / 10000.0, (int) fullCnt, "#22c55e"),
                        new AccessControlPageDto.AccessLevelBarDto("Limited", Math.round(limCnt * 1000000.0 / denom) / 10000.0, (int) limCnt, "#3b82f6")
                ))
                .accessTrend(List.of())
                .selectedAccessDetail(firstDetail)
                .build();
    }

    public AccessDetailDto getAccessDetail(String id) {
        if (customAccessDetails.containsKey(id)) return customAccessDetails.get(id);
        return buildAccessListFromDb().stream()
                .filter(a -> a.getId().equals(id))
                .findFirst()
                .map(a -> AccessDetailDto.builder()
                        .id(a.getId()).initials(a.getInitials()).userName(a.getUserName())
                        .role(a.getRoles()).email("-").status(a.getStatus()).statusTheme(a.getStatusTheme())
                        .tabs(List.of("Overview", "Modules")).activeTab("Overview")
                        .userId(a.getId()).department("Full Access".equals(a.getAccessLevel()) ? "Administration" : "Investor Member")
                        .company("Atirath Holdings").accessLevel(a.getAccessLevel()).accessLevelTheme(a.getAccessLevelTheme())
                        .grantedOn(a.getGrantedOn()).expiresOn(a.getExpiresOn()).lastUpdated(a.getGrantedOn()).updatedBy("System")
                        .moduleAccessList(List.of(new AccessDetailDto.ModuleAccessItemDto(
                                a.getModuleAccess(), a.getAccessLevel(), a.getAccessLevelTheme())))
                        .primaryRole(a.getRoles()).additionalRoles("-").inheritedRoles("-")
                        .recentActivities(List.of())
                        .build())
                .orElse(null);
    }

    public AccessDetailDto grantAccess(GrantAccessRequestDto req) {
        String id = "ACC-MAN-" + accessCounter.incrementAndGet();
        String name = strOr(req.getUserName(), "Granted User");
        customAccesses.add(0, AccessControlPageDto.AccessItemDto.builder()
                .id(id).number(1).initials(initials(name)).userName(name)
                .roles(strOr(req.getRole(), "Admin")).moduleAccess(req.getModules() != null ? String.join(", ", req.getModules()) : "General")
                .accessLevel(strOr(req.getAccessLevel(), "Limited")).accessLevelTheme("blue")
                .status("Active").statusTheme("green").grantedOn("Today").expiresOn(strOr(req.getExpiresOn(), "Never"))
                .build());
        AccessDetailDto d = AccessDetailDto.builder()
                .id(id).initials(initials(name)).userName(name).role(strOr(req.getRole(), "Admin"))
                .email("-").status("Active").statusTheme("green").tabs(List.of("Overview")).activeTab("Overview")
                .userId(id).department("Administration").company(strOr(req.getCompany(), "Atirath Holdings"))
                .accessLevel(strOr(req.getAccessLevel(), "Limited")).accessLevelTheme("blue")
                .grantedOn("Today").expiresOn(strOr(req.getExpiresOn(), "Never")).lastUpdated("Today").updatedBy("Admin")
                .moduleAccessList(List.of()).primaryRole(strOr(req.getRole(), "Admin")).additionalRoles("-").inheritedRoles("-")
                .recentActivities(List.of())
                .build();
        customAccessDetails.put(id, d);
        return d;
    }

    public AccessDetailDto revokeAccess(String id) {
        accessStatusOverrides.put(id, "Revoked");
        return getAccessDetail(id);
    }

    // =========================================================================
    // 5. APPROVAL WORKFLOW (admin_approval_workflows table: 0 rows returns 0/empty)
    // =========================================================================
    private List<ApprovalWorkflowPageDto.WorkflowItemDto> buildWorkflowsFromDb() {
        List<Map<String, Object>> rows = db.queryList(
                "SELECT workflow_id, workflow_code, workflow_name, module, trigger_condition, min_approvals, is_active, updated_at " +
                        "FROM admin_approval_workflows ORDER BY workflow_id DESC"
        );
        List<ApprovalWorkflowPageDto.WorkflowItemDto> list = new ArrayList<>();
        int idx = 1;
        for (Map<String, Object> r : rows) {
            String id = String.valueOf(r.get("workflow_id"));
            boolean active = Boolean.TRUE.equals(r.get("is_active"));
            String st = workflowStatusOverrides.getOrDefault(id, active ? "Active" : "Inactive");
            list.add(ApprovalWorkflowPageDto.WorkflowItemDto.builder()
                    .id(id).number(idx++).workflowName(str(r.get("workflow_name")))
                    .module(str(r.get("module"))).description(strOr(r.get("trigger_condition"), "-"))
                    .approvalLevels(str(r.get("min_approvals")) + " Level(s)")
                    .status(st).statusTheme(statusTheme(st)).lastUpdated(formatDate(r.get("updated_at")))
                    .build());
        }
        list.addAll(customWorkflows);
        return list;
    }

    public ApprovalWorkflowPageDto getApprovalWorkflowPage(String company, String tab, String query,
                                                           String module, String status, String approvalLevel) {
        List<ApprovalWorkflowPageDto.WorkflowItemDto> all = buildWorkflowsFromDb();
        long activeCnt = all.stream().filter(w -> "Active".equalsIgnoreCase(w.getStatus())).count();
        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Workflows").value(formatNumber(all.size())).change("Live DB").trend("neutral").comparisonText("admin_approval_workflows").build(),
                KpiCardDto.builder().title("Active Workflows").value(formatNumber(activeCnt)).change("Enabled").trend("neutral").comparisonText("Currently active").build(),
                KpiCardDto.builder().title("Inactive Workflows").value(formatNumber(all.size() - activeCnt)).change("Disabled").trend("neutral").comparisonText("Paused").build(),
                KpiCardDto.builder().title("Modules Covered").value(formatNumber(all.stream().map(ApprovalWorkflowPageDto.WorkflowItemDto::getModule).distinct().count())).change("Active").trend("neutral").comparisonText("Configured").build()
        );
        List<ApprovalWorkflowPageDto.WorkflowItemDto> filtered = all.stream()
                .filter(w -> matchesFilter(w.getModule(), module, "All Modules") && matchesFilter(w.getStatus(), status, "All Statuses"))
                .collect(Collectors.toList());
        WorkflowDetailDto first = filtered.isEmpty() ? null : getWorkflowDetail(filtered.get(0).getId());
        return ApprovalWorkflowPageDto.builder()
                .adminUser(header())
                .pageTitle("Approval Workflows")
                .pageSubtitle("Multi-level approval rules from admin_approval_workflows")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Workflows", "Active", "Inactive"))
                .activeTab(tab != null && !tab.isBlank() ? tab : "All Workflows")
                .modules(List.of("All Modules", "Trading", "Settlement", "Compliance", "System"))
                .statuses(List.of("All Statuses", "Active", "Inactive"))
                .approvalLevels(List.of("All Levels", "1 Level(s)", "2 Level(s)", "3 Level(s)"))
                .workflows(filtered)
                .totalWorkflows(filtered.size())
                .currentPage(1).totalPages(1).pageSize(filtered.size())
                .workflowsByModule(ApprovalWorkflowPageDto.WorkflowsByModuleDonutDto.builder().totalWorkflows(String.valueOf(all.size())).slices(List.of()).build())
                .workflowsByStatus(List.of())
                .approvalLevelsDistribution(List.of())
                .selectedWorkflowDetail(first)
                .build();
    }

    public WorkflowDetailDto getWorkflowDetail(String id) {
        if (customWorkflowDetails.containsKey(id)) return customWorkflowDetails.get(id);
        return buildWorkflowsFromDb().stream().filter(w -> w.getId().equals(id)).findFirst()
                .map(w -> WorkflowDetailDto.builder()
                        .id(w.getId()).workflowName(w.getWorkflowName()).module(w.getModule())
                        .description(w.getDescription()).status(w.getStatus()).statusTheme(w.getStatusTheme())
                        .tabs(List.of("Overview")).activeTab("Overview")
                        .createdOn(w.getLastUpdated()).createdBy("System").lastUpdated(w.getLastUpdated()).updatedBy("System")
                        .totalApprovalLevels(1).approvalType("Sequential").approvalRequired("All Levels")
                        .allowDelegation("Yes").autoEscalation("No").escalationTime("24h").conditions(List.of())
                        .build())
                .orElse(null);
    }

    public WorkflowDetailDto createWorkflow(CreateWorkflowRequestDto req) {
        String id = "WF-" + workflowCounter.incrementAndGet();
        customWorkflows.add(0, ApprovalWorkflowPageDto.WorkflowItemDto.builder()
                .id(id).number(1).workflowName(strOr(req.getWorkflowName(), "New Workflow"))
                .module(strOr(req.getModule(), "System")).description(strOr(req.getDescription(), "-"))
                .approvalLevels((req.getApprovalLevels() != null ? req.getApprovalLevels() : 1) + " Level(s)")
                .status("Active").statusTheme("green").lastUpdated("Today").build());
        WorkflowDetailDto d = WorkflowDetailDto.builder()
                .id(id).workflowName(strOr(req.getWorkflowName(), "New Workflow")).module(strOr(req.getModule(), "System"))
                .description(strOr(req.getDescription(), "-")).status("Active").statusTheme("green")
                .tabs(List.of("Overview")).activeTab("Overview").createdOn("Today").createdBy("Admin")
                .lastUpdated("Today").updatedBy("Admin")
                .totalApprovalLevels(req.getApprovalLevels() != null ? req.getApprovalLevels() : 1)
                .approvalType(strOr(req.getApprovalType(), "Sequential"))
                .approvalRequired(strOr(req.getApprovalRequired(), "All Levels"))
                .allowDelegation(Boolean.TRUE.equals(req.getAllowDelegation()) ? "Yes" : "No")
                .autoEscalation(Boolean.TRUE.equals(req.getAutoEscalation()) ? "Yes" : "No")
                .escalationTime(strOr(req.getEscalationTime(), "-")).conditions(List.of())
                .build();
        customWorkflowDetails.put(id, d);
        return d;
    }

    public WorkflowDetailDto cloneWorkflow(String id) {
        WorkflowDetailDto src = getWorkflowDetail(id);
        if (src == null) return null;
        CreateWorkflowRequestDto req = new CreateWorkflowRequestDto();
        req.setWorkflowName(src.getWorkflowName() + " (Copy)");
        req.setModule(src.getModule());
        req.setDescription(src.getDescription());
        req.setApprovalLevels(src.getTotalApprovalLevels());
        return createWorkflow(req);
    }

    public WorkflowDetailDto deactivateWorkflow(String id) {
        workflowStatusOverrides.put(id, "Inactive");
        return getWorkflowDetail(id);
    }

    // =========================================================================
    // 6. TRADING RULE CONFIGURATION (Per-company active trading rules from market_companies)
    // =========================================================================
    private List<TradingRuleConfigPageDto.TradingRuleItemDto> buildTradingRulesFromDb() {
        List<Map<String, Object>> comps = db.queryList(
                "SELECT company_id, company_code, company_name, symbol, sector, status, issued_shares FROM market_companies ORDER BY company_id"
        );
        List<TradingRuleConfigPageDto.TradingRuleItemDto> list = new ArrayList<>();
        int idx = 1;
        for (Map<String, Object> c : comps) {
            String id = "RULE-CMP-" + c.get("company_id");
            String st = tradingRuleStatusOverrides.getOrDefault(id, toDisplayStatus(str(c.get("status"))));
            list.add(TradingRuleConfigPageDto.TradingRuleItemDto.builder()
                    .id(id).number(idx++).ruleName(str(c.get("company_name")) + " Trading Rule")
                    .category("Market Rule").categoryTheme("blue")
                    .type("Order & Share Cap")
                    .description("Symbol " + str(c.get("symbol")) + " (" + str(c.get("sector")) + ") | Issued shares: " + formatNumber(toLong(c.get("issued_shares"))))
                    .status(st).statusTheme(statusTheme(st))
                    .priority("High").priorityTheme("orange")
                    .lastUpdated("Active Market Config")
                    .build());
        }
        list.addAll(customTradingRules);
        return list;
    }

    public TradingRuleConfigPageDto getTradingRulesPage(String company, String tab, String query,
                                                        String category, String status, String module) {
        List<TradingRuleConfigPageDto.TradingRuleItemDto> all = buildTradingRulesFromDb();
        long activeCnt = all.stream().filter(r -> "Active".equalsIgnoreCase(r.getStatus())).count();
        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Trading Rules").value(formatNumber(all.size())).change("Live DB").trend("up").comparisonText("1 rule per listed subsidiary").build(),
                KpiCardDto.builder().title("Active Rules").value(formatNumber(activeCnt)).change("Enforced").trend("up").comparisonText("Trading enabled").build(),
                KpiCardDto.builder().title("Inactive Rules").value(formatNumber(all.size() - activeCnt)).change("Halted").trend("neutral").comparisonText("Suspended").build(),
                KpiCardDto.builder().title("Market Categories").value("1").change("Market Rule").trend("neutral").comparisonText("Order & share limits").build()
        );

        String activeTab = (tab == null || tab.isBlank()) ? "All Rules" : tab;
        List<TradingRuleConfigPageDto.TradingRuleItemDto> filtered = all.stream()
                .filter(r -> {
                    if ("Active".equalsIgnoreCase(activeTab) && !"Active".equalsIgnoreCase(r.getStatus())) return false;
                    if (!matchesFilter(r.getCategory(), category, "All Categories")) return false;
                    if (!matchesFilter(r.getStatus(), status, "All Statuses")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return r.getRuleName().toLowerCase().contains(q) || r.getDescription().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        TradingRuleDetailDto first = filtered.isEmpty() ? null : getTradingRuleDetail(filtered.get(0).getId());
        return TradingRuleConfigPageDto.builder()
                .adminUser(header())
                .pageTitle("Trading Rule Configuration")
                .pageSubtitle("Trading availability and share caps from market_companies")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Rules", "Active"))
                .activeTab(activeTab)
                .ruleCategories(List.of("All Categories", "Market Rule", "Trading Limit", "Compliance"))
                .statuses(List.of("All Statuses", "Active", "Inactive"))
                .modules(List.of("All Modules", "Trading", "Escrow", "Compliance"))
                .rules(filtered)
                .totalRules(filtered.size())
                .currentPage(1).totalPages(1).pageSize(filtered.size())
                .rulesByCategory(TradingRuleConfigPageDto.RulesByCategoryDonutDto.builder()
                        .totalRules(formatNumber(all.size()))
                        .slices(List.of(new TradingRuleConfigPageDto.CategorySliceDto("Market Rule", 100.0, all.size(), "#3b82f6")))
                        .build())
                .rulesByStatus(List.of(new TradingRuleConfigPageDto.RuleStatusBarDto("Active", 100.0, (int) activeCnt, "#22c55e")))
                .rulesByPriority(List.of(new TradingRuleConfigPageDto.RulePriorityBarDto("High", 100.0, all.size(), "#f59e0b")))
                .selectedRuleDetail(first)
                .build();
    }

    public TradingRuleDetailDto getTradingRuleDetail(String id) {
        if (customTradingRuleDetails.containsKey(id)) return customTradingRuleDetails.get(id);
        return buildTradingRulesFromDb().stream().filter(r -> r.getId().equals(id)).findFirst()
                .map(r -> TradingRuleDetailDto.builder()
                        .id(r.getId()).ruleName(r.getRuleName()).ruleCategory(r.getCategory())
                        .shortDescription(r.getDescription()).status(r.getStatus()).statusTheme(r.getStatusTheme())
                        .tabs(List.of("Overview", "Conditions")).activeTab("Overview")
                        .ruleId(r.getId()).category(r.getCategory()).type(r.getType()).description(r.getDescription())
                        .priority(r.getPriority()).priorityTheme(r.getPriorityTheme())
                        .createdOn("Listed").createdBy("System").lastUpdated(r.getLastUpdated()).updatedBy("System")
                        .limitType("Issued Share Cap").maximumValue("100% Issued Shares").currency("INR")
                        .appliesTo("All Registered Investors").overrideAllowed("No").alertThreshold("₹ 5,00,000").autoBlock("Yes")
                        .conditions(List.of(new TradingRuleDetailDto.TradingRuleConditionDto("Verified KYC / Active User Account required", true)))
                        .build())
                .orElse(null);
    }

    public TradingRuleDetailDto createTradingRule(CreateTradingRuleRequestDto req) {
        String id = "RULE-CUST-" + tradingRuleCounter.incrementAndGet();
        customTradingRules.add(0, TradingRuleConfigPageDto.TradingRuleItemDto.builder()
                .id(id).number(1).ruleName(strOr(req.getRuleName(), "New Rule"))
                .category(strOr(req.getCategory(), "Market Rule")).categoryTheme("blue")
                .type(strOr(req.getType(), "Validation")).description(strOr(req.getDescription(), "-"))
                .status("Active").statusTheme("green").priority(strOr(req.getPriority(), "Medium")).priorityTheme("orange")
                .lastUpdated("Today").build());
        TradingRuleDetailDto d = TradingRuleDetailDto.builder()
                .id(id).ruleName(strOr(req.getRuleName(), "New Rule")).ruleCategory(strOr(req.getCategory(), "Market Rule"))
                .shortDescription(strOr(req.getDescription(), "-")).status("Active").statusTheme("green")
                .tabs(List.of("Overview")).activeTab("Overview").ruleId(id).category(strOr(req.getCategory(), "Market Rule"))
                .type(strOr(req.getType(), "Validation")).description(strOr(req.getDescription(), "-"))
                .priority(strOr(req.getPriority(), "Medium")).priorityTheme("orange")
                .createdOn("Today").createdBy("Admin").lastUpdated("Today").updatedBy("Admin")
                .limitType(strOr(req.getLimitType(), "-")).maximumValue(strOr(req.getMaximumValue(), "-"))
                .currency(strOr(req.getCurrency(), "INR")).appliesTo(strOr(req.getAppliesTo(), "All"))
                .overrideAllowed(Boolean.TRUE.equals(req.getOverrideAllowed()) ? "Yes" : "No")
                .alertThreshold(strOr(req.getAlertThreshold(), "-")).autoBlock(Boolean.TRUE.equals(req.getAutoBlock()) ? "Yes" : "No")
                .conditions(List.of())
                .build();
        customTradingRuleDetails.put(id, d);
        return d;
    }

    public TradingRuleDetailDto cloneTradingRule(String id) {
        TradingRuleDetailDto src = getTradingRuleDetail(id);
        if (src == null) return null;
        CreateTradingRuleRequestDto req = new CreateTradingRuleRequestDto();
        req.setRuleName(src.getRuleName() + " (Copy)");
        req.setCategory(src.getCategory());
        req.setType(src.getType());
        req.setDescription(src.getDescription());
        return createTradingRule(req);
    }

    public TradingRuleDetailDto deactivateTradingRule(String id) {
        tradingRuleStatusOverrides.put(id, "Inactive");
        return getTradingRuleDetail(id);
    }

    // =========================================================================
    // 7. NOTIFICATION CONFIGURATION (app_notifications: 55 DB rows)
    // =========================================================================
    private List<NotificationConfigPageDto.NotificationItemDto> buildNotificationsFromDb() {
        List<Map<String, Object>> rows = db.queryList(
                "SELECT n.notification_id, n.title, n.message, n.notification_type, n.ref_typ, n.mode_of_notification, " +
                        "n.sts, n.created_at, COALESCE(ip.full_name, cp.company_name, ua.email) AS recipient " +
                        "FROM app_notifications n " +
                        "LEFT JOIN user_accounts ua ON ua.user_id = n.user_id " +
                        "LEFT JOIN individual_profiles ip ON ip.user_id = ua.user_id " +
                        "LEFT JOIN corporate_profiles cp ON cp.user_id = ua.user_id " +
                        "ORDER BY n.created_at DESC LIMIT 100"
        );
        List<NotificationConfigPageDto.NotificationItemDto> list = new ArrayList<>();
        int idx = 1;
        for (Map<String, Object> r : rows) {
            String id = String.valueOf(r.get("notification_id"));
            String st = notificationStatusOverrides.getOrDefault(id, toDisplayStatus(str(r.get("sts"))));
            String cat = strOr(r.get("notification_type"), strOr(r.get("ref_typ"), "System"));
            list.add(NotificationConfigPageDto.NotificationItemDto.builder()
                    .id(id).number(idx++).notificationName(str(r.get("title")))
                    .eventTrigger(strOr(r.get("recipient"), "All Users"))
                    .category(cat).categoryTheme("blue")
                    .channels(strOr(r.get("mode_of_notification"), "IN_APP")).channelsTheme("teal")
                    .status(st).statusTheme(statusTheme(st))
                    .lastUpdated(formatDateTime(r.get("created_at")))
                    .build());
        }
        list.addAll(customNotifications);
        return list;
    }

    public NotificationConfigPageDto getNotificationConfigPage(String company, String tab, String query,
                                                               String category, String channel, String status) {
        List<NotificationConfigPageDto.NotificationItemDto> all = buildNotificationsFromDb();
        long total = db.queryLong("SELECT COUNT(*) FROM app_notifications") + customNotifications.size();
        long unread = db.queryLong("SELECT COUNT(*) FROM app_notifications WHERE sts = 'UNREAD'");
        long read = db.queryLong("SELECT COUNT(*) FROM app_notifications WHERE sts = 'READ'");
        long prefEnabled = db.queryLong("SELECT COUNT(*) FROM member_notification_preferences WHERE is_enabled = true");

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Notifications").value(formatNumber(total)).change("Live DB").trend("up").comparisonText("app_notifications").build(),
                KpiCardDto.builder().title("Unread Dispatches").value(formatNumber(unread)).change("UNREAD").trend("neutral").comparisonText("Pending read").build(),
                KpiCardDto.builder().title("Read Dispatches").value(formatNumber(read)).change("READ").trend("up").comparisonText("Delivered & opened").build(),
                KpiCardDto.builder().title("Enabled User Prefs").value(formatNumber(prefEnabled)).change("Channels").trend("up").comparisonText("member_notification_preferences").build()
        );

        Map<String, Long> byCat = all.stream().collect(Collectors.groupingBy(NotificationConfigPageDto.NotificationItemDto::getCategory, Collectors.counting()));
        List<NotificationConfigPageDto.CategorySliceDto> slices = new ArrayList<>();
        double denom = Math.max(1, all.size());
        int ci = 0;
        for (var e : byCat.entrySet()) {
            slices.add(new NotificationConfigPageDto.CategorySliceDto(
                    e.getKey(),
                    Math.round(e.getValue() * 1000000.0 / denom) / 10000.0,
                    e.getValue().intValue(),
                    colorAt(ci++)));
        }

        String activeTab = (tab == null || tab.isBlank()) ? "All Notifications" : tab;
        List<NotificationConfigPageDto.NotificationItemDto> filtered = all.stream()
                .filter(n -> matchesFilter(n.getCategory(), category, "All Categories")
                        && matchesFilter(n.getChannels(), channel, "All Channels")
                        && matchesFilter(n.getStatus(), status, "All Statuses"))
                .filter(n -> query == null || query.isBlank()
                        || n.getNotificationName().toLowerCase().contains(query.toLowerCase())
                        || n.getEventTrigger().toLowerCase().contains(query.toLowerCase()))
                .collect(Collectors.toList());

        NotificationDetailDto first = filtered.isEmpty() ? null : getNotificationDetail(filtered.get(0).getId());
        return NotificationConfigPageDto.builder()
                .adminUser(header())
                .pageTitle("Notification Configuration")
                .pageSubtitle("Live platform notification records and user channel preferences")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Notifications", "UNREAD", "READ"))
                .activeTab(activeTab)
                .categories(List.of("All Categories", "ORDER", "TRADE", "ESCROW", "KYC", "System"))
                .channels(List.of("All Channels", "IN_APP", "EMAIL", "SMS"))
                .statuses(List.of("All Statuses", "UNREAD", "READ", "Inactive"))
                .notifications(filtered)
                .totalNotifications(filtered.size())
                .currentPage(1).totalPages(1).pageSize(filtered.size())
                .notificationsByCategory(NotificationConfigPageDto.NotificationsByCategoryDonutDto.builder().totalNotifications(formatNumber(total)).slices(slices).build())
                .notificationsByChannel(List.of())
                .notificationTrend(List.of())
                .selectedNotificationDetail(first)
                .build();
    }

    public NotificationDetailDto getNotificationDetail(String id) {
        if (customNotificationDetails.containsKey(id)) return customNotificationDetails.get(id);
        long nid = toLong(id);
        if (nid <= 0) return null;
        List<Map<String, Object>> rows = db.queryList(
                "SELECT n.notification_id, n.title, n.message, n.notification_type, n.ref_typ, n.mode_of_notification, " +
                        "n.sts, n.created_at, ua.email FROM app_notifications n LEFT JOIN user_accounts ua ON ua.user_id = n.user_id " +
                        "WHERE n.notification_id = ?", nid);
        if (rows.isEmpty()) return null;
        Map<String, Object> r = rows.get(0);
        String st = notificationStatusOverrides.getOrDefault(id, str(r.get("sts")));
        return NotificationDetailDto.builder()
                .id(id).notificationName(str(r.get("title"))).notificationTitle(str(r.get("title")))
                .description(str(r.get("message"))).status(st).statusTheme(statusTheme(st))
                .tabs(List.of("Overview", "Message")).activeTab("Overview")
                .eventTrigger(strOr(r.get("ref_typ"), "Event")).category(strOr(r.get("notification_type"), "System"))
                .channels(strOr(r.get("mode_of_notification"), "IN_APP"))
                .createdOn(formatDateTime(r.get("created_at"))).createdBy("Notification Engine")
                .lastUpdated(formatDateTime(r.get("created_at"))).updatedBy("System")
                .subject(str(r.get("title"))).message(str(r.get("message")))
                .recipients(strOr(r.get("email"), "Investor"))
                .sendEmail("EMAIL".equalsIgnoreCase(str(r.get("mode_of_notification"))) ? "Yes" : "No")
                .sendInApp("IN_APP".equalsIgnoreCase(str(r.get("mode_of_notification"))) ? "Yes" : "No")
                .sendSms("SMS".equalsIgnoreCase(str(r.get("mode_of_notification"))) ? "Yes" : "No")
                .retryOnFailure("Yes").maximumRetries(3)
                .build();
    }

    public NotificationDetailDto createNotification(CreateNotificationRequestDto req) {
        String id = "NOTIF-" + notificationCounter.incrementAndGet();
        String ch = req.getChannels() != null && !req.getChannels().isEmpty() ? String.join(", ", req.getChannels()) : "IN_APP";
        customNotifications.add(0, NotificationConfigPageDto.NotificationItemDto.builder()
                .id(id).number(1).notificationName(strOr(req.getNotificationName(), "Custom Notification"))
                .eventTrigger(strOr(req.getEventTrigger(), "Manual")).category(strOr(req.getCategory(), "System"))
                .categoryTheme("blue").channels(ch).channelsTheme("teal").status("Active").statusTheme("green").lastUpdated("Today").build());
        NotificationDetailDto d = NotificationDetailDto.builder()
                .id(id).notificationName(strOr(req.getNotificationName(), "Custom Notification"))
                .notificationTitle(strOr(req.getSubject(), req.getNotificationName())).description(strOr(req.getMessage(), "-"))
                .status("Active").statusTheme("green").tabs(List.of("Overview")).activeTab("Overview")
                .eventTrigger(strOr(req.getEventTrigger(), "Manual")).category(strOr(req.getCategory(), "System"))
                .channels(ch).createdOn("Today").createdBy("Admin").lastUpdated("Today").updatedBy("Admin")
                .subject(strOr(req.getSubject(), "-")).message(strOr(req.getMessage(), "-"))
                .recipients(strOr(req.getRecipients(), "All Users"))
                .sendEmail(Boolean.TRUE.equals(req.getSendEmail()) ? "Yes" : "No")
                .sendInApp(Boolean.TRUE.equals(req.getSendInApp()) ? "Yes" : "No")
                .sendSms(Boolean.TRUE.equals(req.getSendSms()) ? "Yes" : "No")
                .retryOnFailure(Boolean.TRUE.equals(req.getRetryOnFailure()) ? "Yes" : "No")
                .maximumRetries(req.getMaximumRetries() != null ? req.getMaximumRetries() : 3)
                .build();
        customNotificationDetails.put(id, d);
        return d;
    }

    public NotificationDetailDto cloneNotification(String id) {
        NotificationDetailDto src = getNotificationDetail(id);
        if (src == null) return null;
        CreateNotificationRequestDto req = new CreateNotificationRequestDto();
        req.setNotificationName(src.getNotificationName() + " (Copy)");
        req.setCategory(src.getCategory());
        req.setEventTrigger(src.getEventTrigger());
        req.setMessage(src.getMessage());
        return createNotification(req);
    }

    public NotificationDetailDto deactivateNotification(String id) {
        notificationStatusOverrides.put(id, "Inactive");
        return getNotificationDetail(id);
    }

    // =========================================================================
    // 8. SYSTEM SETTINGS (Live runtime & DB configuration values)
    // =========================================================================
    private List<SystemSettingsPageDto.SettingItemDto> buildSettingsFromRuntime() {
        String activeProfile = env != null ? String.join(",", env.getActiveProfiles()) : "postgres";
        String port = env != null ? env.getProperty("server.port", "8081") : "8081";
        String ddl = env != null ? env.getProperty("spring.jpa.hibernate.ddl-auto", "none") : "none";
        String mailHost = env != null ? env.getProperty("spring.mail.host", "Configured") : "Configured";
        String dbState = db.isReady() ? "Connected" : "Unavailable";

        List<SystemSettingsPageDto.SettingItemDto> list = new ArrayList<>();
        String[][] rows = {
                {"SET-1", "Server HTTP Port", "server.port", "System", "Number", port},
                {"SET-2", "Active Spring Profile", "spring.profiles.active", "General", "Text", activeProfile.isBlank() ? "postgres" : activeProfile},
                {"SET-3", "PostgreSQL Database Status", "spring.datasource.status", "System", "Text", dbState},
                {"SET-4", "Hibernate Schema Mode", "spring.jpa.hibernate.ddl-auto", "System", "Text", ddl},
                {"SET-5", "SMTP Mail Server", "spring.mail.host", "Notifications", "Text", mailHost},
                {"SET-6", "JWT Bearer Authentication", "security.jwt.enabled", "Security", "Boolean", "true"}
        };
        int idx = 1;
        for (String[] r : rows) {
            String id = r[0];
            String val = settingValueOverrides.getOrDefault(id, r[5]);
            String st = settingStatusOverrides.getOrDefault(id, "Active");
            list.add(SystemSettingsPageDto.SettingItemDto.builder()
                    .id(id).number(idx++).settingName(r[1]).settingKey(r[2]).module(r[3]).dataType(r[4])
                    .currentValue(val).status(st).statusTheme(statusTheme(st)).lastUpdated("Runtime Config")
                    .build());
        }
        list.addAll(customSettings);
        return list;
    }

    public SystemSettingsPageDto getSystemSettingsPage(String company, String tab, String query,
                                                       String module, String status, String dataType) {
        List<SystemSettingsPageDto.SettingItemDto> all = buildSettingsFromRuntime();
        long activeCnt = all.stream().filter(s -> "Active".equalsIgnoreCase(s.getStatus())).count();
        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Settings").value(formatNumber(all.size())).change("Live").trend("up").comparisonText("Runtime parameters").build(),
                KpiCardDto.builder().title("Active Settings").value(formatNumber(activeCnt)).change("100%").trend("up").comparisonText("In effect").build(),
                KpiCardDto.builder().title("Inactive Settings").value(formatNumber(all.size() - activeCnt)).change("0").trend("neutral").comparisonText("Disabled").build(),
                KpiCardDto.builder().title("Modules").value(formatNumber(all.stream().map(SystemSettingsPageDto.SettingItemDto::getModule).distinct().count())).change("Configured").trend("up").comparisonText("Subsystems").build()
        );

        List<SystemSettingsPageDto.SettingItemDto> filtered = all.stream()
                .filter(s -> matchesFilter(s.getModule(), module, "All Modules")
                        && matchesFilter(s.getStatus(), status, "All Status")
                        && matchesFilter(s.getDataType(), dataType, "All Data Types"))
                .filter(s -> query == null || query.isBlank()
                        || s.getSettingName().toLowerCase().contains(query.toLowerCase())
                        || s.getSettingKey().toLowerCase().contains(query.toLowerCase()))
                .collect(Collectors.toList());

        SystemSettingDetailDto first = filtered.isEmpty() ? null : getSystemSettingDetail(filtered.get(0).getId());
        return SystemSettingsPageDto.builder()
                .adminUser(header())
                .pageTitle("System Settings")
                .pageSubtitle("Live runtime Spring Boot and PostgreSQL platform settings")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Settings", "System", "Security", "Notifications", "General"))
                .activeTab(tab != null && !tab.isBlank() ? tab : "All Settings")
                .modules(List.of("All Modules", "General", "Security", "Notifications", "System"))
                .statuses(List.of("All Status", "Active", "Inactive"))
                .dataTypes(List.of("All Data Types", "Text", "Number", "Boolean"))
                .settings(filtered)
                .totalSettings(filtered.size())
                .currentPage(1).totalPages(1).pageSize(filtered.size())
                .settingsByModule(SystemSettingsPageDto.SettingsByModuleDonutDto.builder().totalSettings(formatNumber(all.size())).slices(List.of()).build())
                .settingsByStatus(List.of(new SystemSettingsPageDto.SettingStatusBarDto("Active", 100.0, (int) activeCnt, "#22c55e")))
                .recentConfigurationChanges(settingChangeLogs)
                .selectedSettingDetail(first)
                .build();
    }

    public SystemSettingDetailDto getSystemSettingDetail(String id) {
        if (customSettingDetails.containsKey(id)) return customSettingDetails.get(id);
        return buildSettingsFromRuntime().stream().filter(s -> s.getId().equals(id)).findFirst()
                .map(s -> SystemSettingDetailDto.builder()
                        .id(s.getId()).settingName(s.getSettingName()).settingCategory(s.getModule())
                        .description("Active runtime configuration key " + s.getSettingKey())
                        .status(s.getStatus()).statusTheme(s.getStatusTheme())
                        .tabs(List.of("Details")).activeTab("Details")
                        .settingKey(s.getSettingKey()).module(s.getModule()).dataType(s.getDataType())
                        .currentValue(s.getCurrentValue()).defaultValue(s.getCurrentValue())
                        .minimumValue("-").maximumValue("-").createdOn("Runtime").createdBy("System")
                        .lastUpdated("Runtime").updatedBy("System")
                        .validationRules(List.of()).affectedModules(List.of(s.getModule()))
                        .build())
                .orElse(null);
    }

    public SystemSettingDetailDto addSystemSetting(AddSystemSettingRequestDto req) {
        String id = "SET-" + settingCounter.incrementAndGet();
        customSettings.add(0, SystemSettingsPageDto.SettingItemDto.builder()
                .id(id).number(1).settingName(strOr(req.getSettingName(), "Setting"))
                .settingKey(strOr(req.getSettingKey(), "custom.key")).module(strOr(req.getModule(), "System"))
                .dataType(strOr(req.getDataType(), "Text")).currentValue(strOr(req.getCurrentValue(), ""))
                .status("Active").statusTheme("green").lastUpdated("Today").build());
        SystemSettingDetailDto d = SystemSettingDetailDto.builder()
                .id(id).settingName(strOr(req.getSettingName(), "Setting")).settingCategory(strOr(req.getModule(), "System"))
                .description(strOr(req.getDescription(), "-")).status("Active").statusTheme("green")
                .tabs(List.of("Details")).activeTab("Details").settingKey(strOr(req.getSettingKey(), "custom.key"))
                .module(strOr(req.getModule(), "System")).dataType(strOr(req.getDataType(), "Text"))
                .currentValue(strOr(req.getCurrentValue(), "")).defaultValue(strOr(req.getDefaultValue(), ""))
                .minimumValue(strOr(req.getMinimumValue(), "-")).maximumValue(strOr(req.getMaximumValue(), "-"))
                .createdOn("Today").createdBy("Admin").lastUpdated("Today").updatedBy("Admin")
                .validationRules(req.getValidationRules() != null ? req.getValidationRules() : List.of())
                .affectedModules(req.getAffectedModules() != null ? req.getAffectedModules() : List.of())
                .build();
        customSettingDetails.put(id, d);
        return d;
    }

    public SystemSettingDetailDto updateSystemSetting(String id, UpdateSystemSettingRequestDto req) {
        String newVal = strOr(req.getCurrentValue(), str(req.getValue()));
        SystemSettingDetailDto existing = getSystemSettingDetail(id);
        String oldVal = existing != null ? existing.getCurrentValue() : "-";
        settingValueOverrides.put(id, newVal);
        if (req.getStatus() != null && !req.getStatus().isBlank()) {
            settingStatusOverrides.put(id, req.getStatus());
        }
        settingChangeLogs.add(0, new SystemSettingsPageDto.RecentChangeRowDto(
                "Today", existing != null ? existing.getSettingName() : id,
                oldVal, newVal, "Admin User"));
        return getSystemSettingDetail(id);
    }

    public SystemSettingDetailDto deactivateSystemSetting(String id) {
        settingStatusOverrides.put(id, "Inactive");
        return getSystemSettingDetail(id);
    }

    // =========================================================================
    // 9. AUDIT & ACTIVITY LOGS (admin_audit_logs + admin_login_attempts 77 rows + order_events)
    // =========================================================================
    private List<AuditActivityLogsPageDto.AuditLogItemDto> buildAuditLogsFromDb() {
        List<AuditActivityLogsPageDto.AuditLogItemDto> list = new ArrayList<>();
        int idx = 1;

        List<Map<String, Object>> auditRows = db.queryList(
                "SELECT log_id, admin_name, action_type, module_name, description, ip_address, status, created_at " +
                        "FROM admin_audit_logs ORDER BY created_at DESC LIMIT 50"
        );
        for (Map<String, Object> r : auditRows) {
            String name = strOr(r.get("admin_name"), "Admin");
            String st = toDisplayStatus(str(r.get("status")));
            list.add(AuditActivityLogsPageDto.AuditLogItemDto.builder()
                    .id("AUD-" + r.get("log_id")).number(idx++).timestamp(formatDateTime(r.get("created_at")))
                    .initials(initials(name)).userName(name).action(str(r.get("action_type"))).actionTheme("blue")
                    .module(str(r.get("module_name"))).details(strOr(r.get("description"), "-"))
                    .ipAddress(strOr(r.get("ip_address"), "-")).status(st).statusTheme(statusTheme(st))
                    .build());
        }

        List<Map<String, Object>> loginRows = db.queryList(
                "SELECT ala.attempt_id, ala.attempted_at, ala.success, COALESCE(CAST(ala.ip_address AS TEXT), '-') AS ip_addr, " +
                        "COALESCE(aa.admin_name, aa.email, 'Admin Account') AS admin_name " +
                        "FROM admin_login_attempts ala LEFT JOIN admin_accounts aa ON aa.admin_id = ala.admin_id " +
                        "ORDER BY ala.attempted_at DESC LIMIT 100"
        );
        for (Map<String, Object> r : loginRows) {
            String name = str(r.get("admin_name"));
            boolean ok = Boolean.TRUE.equals(r.get("success"));
            list.add(AuditActivityLogsPageDto.AuditLogItemDto.builder()
                    .id("LGN-" + r.get("attempt_id")).number(idx++).timestamp(formatDateTime(r.get("attempted_at")))
                    .initials(initials(name)).userName(name)
                    .action(ok ? "ADMIN_LOGIN_SUCCESS" : "ADMIN_LOGIN_FAILED").actionTheme(ok ? "green" : "red")
                    .module("Authentication")
                    .details(ok ? "Admin authenticated successfully" : "Failed admin authentication attempt")
                    .ipAddress(str(r.get("ip_addr")))
                    .status(ok ? "Success" : "Failed").statusTheme(ok ? "green" : "red")
                    .build());
        }
        return list;
    }

    public AuditActivityLogsPageDto getAuditLogsPage(String company, String tab, String query,
                                                     String module, String action, String user, String fromDate, String toDate) {
        List<AuditActivityLogsPageDto.AuditLogItemDto> all = buildAuditLogsFromDb();
        long successCnt = all.stream().filter(l -> "Success".equalsIgnoreCase(l.getStatus())).count();
        long failCnt = all.size() - successCnt;

        List<KpiCardDto> kpis = List.of(
                KpiCardDto.builder().title("Total Audit Logs").value(formatNumber(all.size())).change("Live DB").trend("up").comparisonText("admin_audit_logs & logins").build(),
                KpiCardDto.builder().title("Successful Actions").value(formatNumber(successCnt)).change("Verified").trend("up").comparisonText("Success status").build(),
                KpiCardDto.builder().title("Failed / Security Alerts").value(formatNumber(failCnt)).change("Auth failures").trend(failCnt > 0 ? "down" : "neutral").comparisonText("Failed attempts").build(),
                KpiCardDto.builder().title("Admin Login Logs").value(formatNumber(db.queryLong("SELECT COUNT(*) FROM admin_login_attempts"))).change("admin_login_attempts").trend("up").comparisonText("Tracked sessions").build()
        );

        String activeTab = (tab == null || tab.isBlank()) ? "All Logs" : tab;
        List<AuditActivityLogsPageDto.AuditLogItemDto> filtered = all.stream()
                .filter(l -> {
                    if ("Success".equalsIgnoreCase(activeTab) && !"Success".equalsIgnoreCase(l.getStatus())) return false;
                    if ("Failed".equalsIgnoreCase(activeTab) && !"Failed".equalsIgnoreCase(l.getStatus())) return false;
                    if (!matchesFilter(l.getModule(), module, "All Modules")) return false;
                    if (!matchesFilter(l.getAction(), action, "All Actions")) return false;
                    if (!matchesFilter(l.getUserName(), user, "All Users")) return false;
                    if (query != null && !query.isBlank()) {
                        String q = query.toLowerCase();
                        return l.getUserName().toLowerCase().contains(q)
                                || l.getAction().toLowerCase().contains(q)
                                || l.getDetails().toLowerCase().contains(q)
                                || l.getIpAddress().toLowerCase().contains(q);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        AuditLogDetailDto first = filtered.isEmpty() ? null : getAuditLogDetail(filtered.get(0).getId());
        return AuditActivityLogsPageDto.builder()
                .adminUser(header())
                .pageTitle("Audit & Activity Logs")
                .pageSubtitle("Admin actions and authentication audit trail from PostgreSQL")
                .selectedCompany(company != null ? company : "Atirath Holdings")
                .kpis(kpis)
                .tabs(List.of("All Logs", "Success", "Failed"))
                .activeTab(activeTab)
                .modules(List.of("All Modules", "Authentication", "Trading", "Compliance", "System"))
                .actions(List.of("All Actions", "ADMIN_LOGIN_SUCCESS", "ADMIN_LOGIN_FAILED"))
                .users(List.of("All Users"))
                .logs(filtered)
                .totalLogs(filtered.size())
                .currentPage(1).totalPages(Math.max(1, (int) Math.ceil(filtered.size() / 25.0))).pageSize(filtered.size())
                .logsByModule(AuditActivityLogsPageDto.LogsByModuleDonutDto.builder()
                        .totalLogs(formatNumber(all.size()))
                        .slices(List.of(new AuditActivityLogsPageDto.ModuleSliceDto("Authentication", 100.0, all.size(), "#3b82f6")))
                        .build())
                .logsByActionType(List.of(
                        new AuditActivityLogsPageDto.ActionTypeBarDto("Success", (int) successCnt, all.isEmpty() ? 0.0 : Math.round(successCnt * 1000000.0 / all.size()) / 10000.0, "#22c55e"),
                        new AuditActivityLogsPageDto.ActionTypeBarDto("Failed", (int) failCnt, all.isEmpty() ? 0.0 : Math.round(failCnt * 1000000.0 / all.size()) / 10000.0, "#ef4444")
                ))
                .activityTrend(List.of())
                .selectedLogDetail(first)
                .build();
    }

    public AuditLogDetailDto getAuditLogDetail(String id) {
        return buildAuditLogsFromDb().stream().filter(l -> l.getId().equals(id)).findFirst()
                .map(l -> AuditLogDetailDto.builder()
                        .id(l.getId()).status(l.getStatus()).statusTheme(l.getStatusTheme())
                        .timestamp(l.getTimestamp()).initials(l.getInitials()).userName(l.getUserName())
                        .role("SUPER_ADMIN").email("-").action(l.getAction()).module(l.getModule())
                        .description(l.getDetails()).ipAddress(l.getIpAddress()).device("Web Browser")
                        .location("-").sessionId(l.getId()).userAgent("-").loginMethod("Password / JWT")
                        .mfaUsed("No").duration("-").relatedLogs(List.of())
                        .build())
                .orElse(null);
    }
}
