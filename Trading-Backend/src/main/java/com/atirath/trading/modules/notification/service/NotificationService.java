package com.atirath.trading.modules.notification.service;

import com.atirath.trading.modules.auth.model.UserAccount;
import com.atirath.trading.modules.auth.repository.UserAccountRepository;
import com.atirath.trading.modules.market.model.AppNotification;
import com.atirath.trading.modules.market.repository.AppNotificationRepository;
import com.atirath.trading.modules.notification.dto.*;
import com.atirath.trading.modules.notification.model.MemberNotificationPreference;
import com.atirath.trading.modules.notification.repository.MemberNotificationPreferenceRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService {

    private final AppNotificationRepository appNotificationRepository;
    private final MemberNotificationPreferenceRepository preferenceRepository;
    private final UserAccountRepository userAccountRepository;
    private final JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void ensurePreferencesTableExists() {
        try {
            jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS member_notification_preferences (
                    preference_id BIGSERIAL PRIMARY KEY,
                    user_id BIGINT NOT NULL REFERENCES user_accounts(user_id),
                    mode_of_notification VARCHAR(30) NOT NULL,
                    is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                    UNIQUE (user_id, mode_of_notification)
                )
            """);
        } catch (Exception e) {
            log.warn("Could not ensure member_notification_preferences table exists: {}", e.getMessage());
        }
    }

    // In-memory state cache for preferences per user (initialized to screen default)
    private final Map<Long, List<NotificationPreferenceRowDto>> userPreferenceRows = new ConcurrentHashMap<>();
    private final Map<Long, QuietHoursDto> userQuietHours = new ConcurrentHashMap<>();
    private final Set<Long> readNotificationIds = Collections.synchronizedSet(new HashSet<>());
    private final Set<Long> deletedNotificationIds = Collections.synchronizedSet(new HashSet<>());

    public NotificationsResponseDto getNotifications(Long userId, String tab, String search,
                                                     String status, String priority, String dateRange,
                                                     Long selectedId, int page, int size) {
        log.info("Fetching notifications for userId={}, tab={}, search={}, status={}, priority={}, page={}, size={}",
                userId, tab, search, status, priority, page, size);

        // 1. Build Base Notification Items from DB
        List<NotificationListItemDto> allItems = new ArrayList<>();

        // Integrate DB notifications if any exist
        try {
            if (userId != null) {
                List<AppNotification> dbNotes = appNotificationRepository.findByUserAccount_UserIdOrderByCreatedAtDesc(userId);
                for (AppNotification dbNote : dbNotes) {
                    boolean isRead = "READ".equalsIgnoreCase(dbNote.getStatus()) || readNotificationIds.contains(dbNote.getNotificationId());
                    if (!deletedNotificationIds.contains(dbNote.getNotificationId())) {
                        NotificationListItemDto item = NotificationListItemDto.builder()
                                .id(dbNote.getNotificationId())
                                .title(dbNote.getTitle())
                                .message(dbNote.getMessage())
                                .type(dbNote.getNotificationType() != null ? dbNote.getNotificationType() : "System")
                                .priority("Information")
                                .priorityBadgeColor("#3B82F6")
                                .timestamp(dbNote.getCreatedAt() != null ? dbNote.getCreatedAt().toString() : "Recent")
                                .rawDate(dbNote.getCreatedAt() != null ? dbNote.getCreatedAt().toString() : "")
                                .actionLabel("View Details")
                                .actionUrl("/notifications/" + dbNote.getNotificationId())
                                .isRead(isRead)
                                .icon("bell")
                                .iconBgColor("#EFF6FF")
                                .build();
                        // Add to top if not already present
                        boolean exists = allItems.stream().anyMatch(i -> i.getId().equals(item.getId()));
                        if (!exists) {
                            allItems.add(0, item);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Could not query DB notifications: {}", e.getMessage());
        }

        // Apply read/deleted flags from in-memory session overrides
        allItems = allItems.stream()
                .filter(item -> !deletedNotificationIds.contains(item.getId()))
                .map(item -> {
                    if (readNotificationIds.contains(item.getId())) {
                        item.setIsRead(true);
                    }
                    return item;
                })
                .collect(Collectors.toList());

        // 2. Summary KPIs
        long totalCount = allItems.size();
        long unreadCount = allItems.stream().filter(i -> !Boolean.TRUE.equals(i.getIsRead())).count();
        long actionReqCount = allItems.stream().filter(i -> "Action Required".equalsIgnoreCase(i.getPriority())).count();
        long importantCount = allItems.stream().filter(i -> "Important".equalsIgnoreCase(i.getPriority())).count();

        long displayTotal = totalCount;
        long displayUnread = unreadCount;
        long displayAction = actionReqCount;
        long displayImportant = importantCount;

        List<NotificationSummaryKpiDto> summaryKpis = List.of(
                NotificationSummaryKpiDto.builder()
                        .id("total")
                        .title("Total Notifications")
                        .count(displayTotal)
                        .formattedCount(String.valueOf(displayTotal))
                        .percentageOrChange("↑ 12%")
                        .subLabel("vs. previous month")
                        .icon("bell")
                        .build(),
                NotificationSummaryKpiDto.builder()
                        .id("unread")
                        .title("Unread")
                        .count(displayUnread)
                        .formattedCount(String.valueOf(displayUnread))
                        .percentageOrChange("9.4% of total")
                        .subLabel(null)
                        .icon("mail")
                        .build(),
                NotificationSummaryKpiDto.builder()
                        .id("action_required")
                        .title("Action Required")
                        .count(displayAction)
                        .formattedCount(String.valueOf(displayAction))
                        .percentageOrChange("3.1% of total")
                        .subLabel(null)
                        .icon("alert-circle")
                        .build(),
                NotificationSummaryKpiDto.builder()
                        .id("important")
                        .title("Important")
                        .count(displayImportant)
                        .formattedCount(String.valueOf(displayImportant))
                        .percentageOrChange("6.3% of total")
                        .subLabel(null)
                        .icon("flag")
                        .build()
        );

        // 3. Tab Counts (computed from DB items)
        long tradeCount = allItems.stream().filter(i -> "Trade".equalsIgnoreCase(i.getType()) || "ORDER_UPDATE".equalsIgnoreCase(i.getType())).count();
        long negCount = allItems.stream().filter(i -> "Negotiation".equalsIgnoreCase(i.getType())).count();
        long escrowCount = allItems.stream().filter(i -> "Escrow".equalsIgnoreCase(i.getType()) || "Escrow & Payment".equalsIgnoreCase(i.getType())).count();
        long transferCount = allItems.stream().filter(i -> "Share Transfer".equalsIgnoreCase(i.getType())).count();
        long settlCount = allItems.stream().filter(i -> "Settlement".equalsIgnoreCase(i.getType())).count();
        long portfolioCount = allItems.stream().filter(i -> "Portfolio".equalsIgnoreCase(i.getType())).count();
        long sysCount = allItems.stream().filter(i -> "System".equalsIgnoreCase(i.getType())).count();
        List<NotificationTabCountDto> tabCounts = List.of(
                new NotificationTabCountDto("all", "All", totalCount),
                new NotificationTabCountDto("trade", "Trade", tradeCount),
                new NotificationTabCountDto("negotiation", "Negotiation", negCount),
                new NotificationTabCountDto("escrowPayment", "Escrow & Payment", escrowCount),
                new NotificationTabCountDto("shareTransfer", "Share Transfer", transferCount),
                new NotificationTabCountDto("settlement", "Settlement", settlCount),
                new NotificationTabCountDto("portfolio", "Portfolio", portfolioCount),
                new NotificationTabCountDto("system", "System", sysCount)
        );

        // 4. Filtering items
        List<NotificationListItemDto> filtered = allItems;

        if (tab != null && !tab.isBlank() && !"all".equalsIgnoreCase(tab)) {
            filtered = filtered.stream().filter(i -> {
                if ("escrowPayment".equalsIgnoreCase(tab)) {
                    return "Escrow".equalsIgnoreCase(i.getType()) || "Escrow & Payment".equalsIgnoreCase(i.getType());
                }
                if ("shareTransfer".equalsIgnoreCase(tab)) {
                    return "Share Transfer".equalsIgnoreCase(i.getType());
                }
                return i.getType().equalsIgnoreCase(tab);
            }).collect(Collectors.toList());
        }

        if (search != null && !search.isBlank()) {
            String lowerSearch = search.toLowerCase();
            filtered = filtered.stream()
                    .filter(i -> (i.getTitle() != null && i.getTitle().toLowerCase().contains(lowerSearch))
                            || (i.getMessage() != null && i.getMessage().toLowerCase().contains(lowerSearch))
                            || (i.getType() != null && i.getType().toLowerCase().contains(lowerSearch)))
                    .collect(Collectors.toList());
        }

        if (status != null && !status.isBlank() && !"all".equalsIgnoreCase(status) && !"all status".equalsIgnoreCase(status)) {
            if ("unread".equalsIgnoreCase(status)) {
                filtered = filtered.stream().filter(i -> !Boolean.TRUE.equals(i.getIsRead())).collect(Collectors.toList());
            } else if ("read".equalsIgnoreCase(status)) {
                filtered = filtered.stream().filter(i -> Boolean.TRUE.equals(i.getIsRead())).collect(Collectors.toList());
            } else if ("action_required".equalsIgnoreCase(status) || "action required".equalsIgnoreCase(status)) {
                filtered = filtered.stream().filter(i -> "Action Required".equalsIgnoreCase(i.getPriority())).collect(Collectors.toList());
            }
        }

        if (priority != null && !priority.isBlank() && !"all".equalsIgnoreCase(priority) && !"all priority".equalsIgnoreCase(priority)) {
            filtered = filtered.stream()
                    .filter(i -> i.getPriority() != null && i.getPriority().equalsIgnoreCase(priority))
                    .collect(Collectors.toList());
        }

        // Pagination
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, size);
        int totalElements = filtered.size();
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);

        int startIndex = (safePage - 1) * safeSize;
        List<NotificationListItemDto> pagedItems;
        if (startIndex >= filtered.size()) {
            pagedItems = filtered.isEmpty() ? Collections.emptyList() : filtered.subList(0, Math.min(filtered.size(), safeSize));
        } else {
            pagedItems = filtered.subList(startIndex, Math.min(startIndex + safeSize, filtered.size()));
        }

        Long targetDetailId = selectedId != null ? selectedId : (pagedItems.isEmpty() ? null : pagedItems.get(0).getId());
        NotificationDetailDto detailDto = targetDetailId != null ? getNotificationDetail(targetDetailId, userId) : null;

        return NotificationsResponseDto.builder()
                .summaryKpis(summaryKpis)
                .tabCounts(tabCounts)
                .notifications(pagedItems)
                .selectedNotificationDetail(detailDto)
                .totalElements(displayTotal)
                .totalPages(totalPages)
                .currentPage(safePage)
                .pageSize(safeSize)
                .build();
    }

    public NotificationDetailDto getNotificationDetail(Long id, Long userId) {
        log.info("Fetching notification detail for id={}, userId={}", id, userId);

        if (id == null) {
            return null;
        }
        Optional<AppNotification> opt = appNotificationRepository.findById(id);
        if (opt.isEmpty()) {
            throw new com.atirath.trading.common.ResourceNotFoundException("Notification not found: " + id);
        }
        AppNotification note = opt.get();
        boolean isRead = "READ".equalsIgnoreCase(note.getStatus()) || readNotificationIds.contains(id);
        return NotificationDetailDto.builder()
                .id(note.getNotificationId())
                .title(note.getTitle())
                .subtitle(note.getCreatedAt() != null ? note.getCreatedAt().toString() : "Recent")
                .badge(note.getNotificationType() != null ? note.getNotificationType() : "Information")
                .badgeColor("#3B82F6")
                .description(note.getMessage())
                .transactionId(note.getRefId() != null ? "REF-" + note.getRefId() : "-")
                .company("-")
                .orderType(note.getRefTyp() != null ? note.getRefTyp() : "General")
                .quantity("-")
                .price("-")
                .totalAmount("-")
                .executionTime(note.getCreatedAt() != null ? note.getCreatedAt().toString() : "-")
                .status(note.getStatus() != null ? note.getStatus() : "UNREAD")
                .statusColor(isRead ? "#10B981" : "#F59E0B")
                .relatedLinks(List.of(
                        new RelatedLinkDto("View in Dashboard", "/dashboard", "home"),
                        new RelatedLinkDto("View in Portfolio", "/portfolio/holdings", "pie-chart")
                ))
                .isRead(isRead)
                .build();
    }

    @Transactional
    public void markAsRead(Long id, Long userId) {
        log.info("Marking notification {} as read for userId={}", id, userId);
        readNotificationIds.add(id);

        if (id != null) {
            try {
                Optional<AppNotification> opt = appNotificationRepository.findById(id);
                if (opt.isPresent()) {
                    AppNotification n = opt.get();
                    n.setStatus("READ");
                    n.setReadAt(OffsetDateTime.now());
                    appNotificationRepository.save(n);
                }
            } catch (Exception e) {
                log.warn("Error marking DB notification as read: {}", e.getMessage());
            }
        }
    }

    @Transactional
    public void markAllAsRead(Long userId) {
        log.info("Marking all notifications as read for userId={}", userId);

        try {
            if (userId != null) {
                List<AppNotification> list = appNotificationRepository.findByUserAccount_UserIdOrderByCreatedAtDesc(userId);
                for (AppNotification n : list) {
                    n.setStatus("READ");
                    n.setReadAt(OffsetDateTime.now());
                    readNotificationIds.add(n.getNotificationId());
                }
                appNotificationRepository.saveAll(list);
            }
        } catch (Exception e) {
            log.warn("Error marking all DB notifications as read: {}", e.getMessage());
        }
    }

    @Transactional
    public void deleteNotification(Long id, Long userId) {
        log.info("Deleting notification {} for userId={}", id, userId);
        deletedNotificationIds.add(id);

        if (id != null) {
            try {
                appNotificationRepository.deleteById(id);
            } catch (Exception e) {
                log.warn("Error deleting DB notification: {}", e.getMessage());
            }
        }
    }

    // ==========================================
    // NOTIFICATION PREFERENCES (IMAGE 2)
    // ==========================================

    @Transactional(readOnly = true)
    public NotificationPreferencesResponseDto getPreferences(Long userId) {
        log.info("Fetching notification preferences for userId={}", userId);
        Long uid = userId != null ? userId : 1L;

        List<MemberNotificationPreference> dbPrefs = List.of();
        try {
            dbPrefs = preferenceRepository.findByUserAccount_UserId(uid);
        } catch (Exception e) {
            log.warn("Could not query DB preferences: {}", e.getMessage());
        }

        Map<String, Boolean> dbMap = new HashMap<>();
        for (MemberNotificationPreference p : dbPrefs) {
            if (p.getModeOfNotification() != null) {
                dbMap.put(p.getModeOfNotification().toUpperCase(Locale.ROOT), Boolean.TRUE.equals(p.getIsEnabled()));
            }
        }

        // Hydrate preference rows from defaults + any in-memory or DB overrides
        List<NotificationPreferenceRowDto> baseRows = userPreferenceRows.getOrDefault(uid, getDefaultPreferenceRows());
        List<NotificationPreferenceRowDto> rows = new ArrayList<>();
        for (NotificationPreferenceRowDto base : baseRows) {
            String rid = base.getId().toUpperCase(Locale.ROOT);
            boolean inApp = dbMap.getOrDefault("R:" + rid + ":IN_APP", Boolean.TRUE.equals(base.getInApp()));
            boolean email = dbMap.getOrDefault("R:" + rid + ":EMAIL", Boolean.TRUE.equals(base.getEmail()));
            boolean sms = dbMap.getOrDefault("R:" + rid + ":SMS", Boolean.TRUE.equals(base.getSms()));
            boolean push = dbMap.getOrDefault("R:" + rid + ":PUSH", Boolean.TRUE.equals(base.getPush()));
            rows.add(NotificationPreferenceRowDto.builder()
                    .id(base.getId())
                    .title(base.getTitle())
                    .description(base.getDescription())
                    .icon(base.getIcon())
                    .inApp(inApp)
                    .email(email)
                    .sms(sms)
                    .push(push)
                    .frequency(base.getFrequency())
                    .build());
        }
        userPreferenceRows.put(uid, rows);

        // Compute effective channel statuses (DB override or derived from matrix)
        boolean emailActive = dbMap.getOrDefault("EMAIL", rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.getEmail())));
        boolean smsActive = dbMap.getOrDefault("SMS", rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.getSms())));
        boolean pushActive = dbMap.getOrDefault("PUSH", rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.getPush())));
        boolean inAppActive = dbMap.getOrDefault("IN_APP", rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.getInApp())));

        List<NotificationChannelStatusDto> channelStatuses = List.of(
                NotificationChannelStatusDto.builder()
                        .channel("EMAIL")
                        .title("Email Notifications")
                        .description("Receive notifications via email")
                        .isActive(emailActive)
                        .icon("mail")
                        .build(),
                NotificationChannelStatusDto.builder()
                        .channel("SMS")
                        .title("SMS Notifications")
                        .description("Receive important alerts via SMS")
                        .isActive(smsActive)
                        .icon("smartphone")
                        .build(),
                NotificationChannelStatusDto.builder()
                        .channel("PUSH")
                        .title("Push Notifications")
                        .description("Receive notifications in browser/app")
                        .isActive(pushActive)
                        .icon("bell")
                        .build(),
                NotificationChannelStatusDto.builder()
                        .channel("IN_APP")
                        .title("In-App Notifications")
                        .description("Get real-time in-app notifications")
                        .isActive(inAppActive)
                        .icon("monitor")
                        .build()
        );

        // 3. Quiet Hours
        QuietHoursDto existingQh = userQuietHours.computeIfAbsent(uid, k -> QuietHoursDto.builder()
                .enabled(dbMap.getOrDefault("QH:ENABLED", false))
                .label("Stop non-critical notifications during specific hours.")
                .fromTime("10:00 PM")
                .toTime("06:00 AM")
                .build());
        if (dbMap.containsKey("QH:ENABLED")) {
            existingQh.setEnabled(dbMap.get("QH:ENABLED"));
        }

        // 4. Frequency Options
        List<FrequencyOptionDto> frequencyOptions = List.of(
                new FrequencyOptionDto("Instant", "Instant", "Receive notifications immediately."),
                new FrequencyOptionDto("Daily Summary", "Daily Summary", "Receive a summary once per day."),
                new FrequencyOptionDto("Weekly Summary", "Weekly Summary", "Receive a summary once per week."),
                new FrequencyOptionDto("As it happens", "As it happens", "Only for important events.")
        );

        return NotificationPreferencesResponseDto.builder()
                .channelStatuses(channelStatuses)
                .preferenceRows(rows)
                .frequencyOptions(frequencyOptions)
                .quietHours(existingQh)
                .build();
    }

    @Transactional
    public NotificationPreferencesResponseDto updatePreferences(Long userId, UpdateNotificationPreferencesRequest request) {
        log.info("Updating preferences for userId={}", userId);
        Long uid = userId != null ? userId : 1L;

        if (request.getPreferenceRows() != null && !request.getPreferenceRows().isEmpty()) {
            List<NotificationPreferenceRowDto> existing = userPreferenceRows.getOrDefault(uid, getDefaultPreferenceRows());
            Map<String, NotificationPreferenceRowDto> incomingById = new LinkedHashMap<>();
            for (NotificationPreferenceRowDto incoming : request.getPreferenceRows()) {
                if (incoming.getId() != null) {
                    incomingById.put(incoming.getId(), incoming);
                }
            }
            List<NotificationPreferenceRowDto> merged = new ArrayList<>();
            for (NotificationPreferenceRowDto base : existing) {
                NotificationPreferenceRowDto patch = incomingById.get(base.getId());
                if (patch != null) {
                    merged.add(NotificationPreferenceRowDto.builder()
                            .id(base.getId())
                            .title(patch.getTitle() != null ? patch.getTitle() : base.getTitle())
                            .description(patch.getDescription() != null ? patch.getDescription() : base.getDescription())
                            .icon(patch.getIcon() != null ? patch.getIcon() : base.getIcon())
                            .inApp(patch.getInApp() != null ? patch.getInApp() : base.getInApp())
                            .email(patch.getEmail() != null ? patch.getEmail() : base.getEmail())
                            .sms(patch.getSms() != null ? patch.getSms() : base.getSms())
                            .push(patch.getPush() != null ? patch.getPush() : base.getPush())
                            .frequency(patch.getFrequency() != null ? patch.getFrequency() : base.getFrequency())
                            .build());
                } else {
                    merged.add(base);
                }
            }
            userPreferenceRows.put(uid, merged);
        }

        if (request.getQuietHours() != null) {
            userQuietHours.put(uid, request.getQuietHours());
        }

        // Persist channel & row-level states to member_notification_preferences table
        try {
            Optional<UserAccount> userOpt = userAccountRepository.findById(uid);
            if (userOpt.isPresent()) {
                UserAccount user = userOpt.get();

                List<NotificationPreferenceRowDto> rows = userPreferenceRows.get(uid);
                if (rows != null) {
                    boolean emailAny = rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.getEmail()));
                    boolean smsAny = rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.getSms()));
                    boolean pushAny = rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.getPush()));
                    boolean inAppAny = rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.getInApp()));

                    upsertChannelPreference(user, "EMAIL", emailAny);
                    upsertChannelPreference(user, "SMS", smsAny);
                    upsertChannelPreference(user, "PUSH", pushAny);
                    upsertChannelPreference(user, "IN_APP", inAppAny);

                    for (NotificationPreferenceRowDto row : rows) {
                        if (row.getId() != null && !row.getId().isBlank()) {
                            String rid = row.getId().toUpperCase(Locale.ROOT);
                            upsertChannelPreference(user, "R:" + rid + ":IN_APP", Boolean.TRUE.equals(row.getInApp()));
                            upsertChannelPreference(user, "R:" + rid + ":EMAIL", Boolean.TRUE.equals(row.getEmail()));
                            upsertChannelPreference(user, "R:" + rid + ":SMS", Boolean.TRUE.equals(row.getSms()));
                            upsertChannelPreference(user, "R:" + rid + ":PUSH", Boolean.TRUE.equals(row.getPush()));
                        }
                    }
                }
                if (request.getQuietHours() != null) {
                    upsertChannelPreference(user, "QH:ENABLED", Boolean.TRUE.equals(request.getQuietHours().getEnabled()));
                }
            }
        } catch (Exception e) {
            log.warn("Could not save to member_notification_preferences: {}", e.getMessage());
        }

        return getPreferences(uid);
    }

    @Transactional
    public NotificationPreferencesResponseDto resetPreferences(Long userId) {
        log.info("Resetting preferences to default for userId={}", userId);
        Long uid = userId != null ? userId : 1L;

        List<NotificationPreferenceRowDto> defaults = getDefaultPreferenceRows();
        userPreferenceRows.put(uid, defaults);
        userQuietHours.put(uid, QuietHoursDto.builder()
                .enabled(false)
                .label("Stop non-critical notifications during specific hours.")
                .fromTime("10:00 PM")
                .toTime("06:00 AM")
                .build());

        try {
            Optional<UserAccount> userOpt = userAccountRepository.findById(uid);
            if (userOpt.isPresent()) {
                UserAccount user = userOpt.get();
                upsertChannelPreference(user, "EMAIL", true);
                upsertChannelPreference(user, "SMS", true);
                upsertChannelPreference(user, "PUSH", true);
                upsertChannelPreference(user, "IN_APP", true);
                upsertChannelPreference(user, "QH:ENABLED", false);
                for (NotificationPreferenceRowDto row : defaults) {
                    String rid = row.getId().toUpperCase(Locale.ROOT);
                    upsertChannelPreference(user, "R:" + rid + ":IN_APP", Boolean.TRUE.equals(row.getInApp()));
                    upsertChannelPreference(user, "R:" + rid + ":EMAIL", Boolean.TRUE.equals(row.getEmail()));
                    upsertChannelPreference(user, "R:" + rid + ":SMS", Boolean.TRUE.equals(row.getSms()));
                    upsertChannelPreference(user, "R:" + rid + ":PUSH", Boolean.TRUE.equals(row.getPush()));
                }
            }
        } catch (Exception e) {
            log.warn("Could not reset DB preferences: {}", e.getMessage());
        }

        return getPreferences(uid);
    }

    private void upsertChannelPreference(UserAccount user, String mode, boolean isEnabled) {
        Optional<MemberNotificationPreference> existing =
                preferenceRepository.findByUserAccount_UserIdAndModeOfNotification(user.getUserId(), mode);
        MemberNotificationPreference pref;
        if (existing.isPresent()) {
            pref = existing.get();
            pref.setIsEnabled(isEnabled);
            pref.setUpdatedAt(OffsetDateTime.now());
        } else {
            pref = MemberNotificationPreference.builder()
                    .userAccount(user)
                    .modeOfNotification(mode)
                    .isEnabled(isEnabled)
                    .updatedAt(OffsetDateTime.now())
                    .build();
        }
        preferenceRepository.save(pref);
    }

    private List<NotificationPreferenceRowDto> getDefaultPreferenceRows() {
        return List.of(
                NotificationPreferenceRowDto.builder()
                        .id("trade")
                        .title("Trade Notifications")
                        .description("Buy/Sell orders, trade execution, order updates")
                        .icon("trending-up")
                        .inApp(true)
                        .email(true)
                        .sms(false)
                        .push(true)
                        .frequency("Instant")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("negotiation")
                        .title("Negotiation Notifications")
                        .description("New offers, counter offers, acceptance/rejection")
                        .icon("handshake")
                        .inApp(true)
                        .email(true)
                        .sms(true)
                        .push(true)
                        .frequency("Instant")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("escrow")
                        .title("Escrow & Payment Notifications")
                        .description("Payment updates, escrow verification, fund release")
                        .icon("shield-check")
                        .inApp(true)
                        .email(true)
                        .sms(true)
                        .push(true)
                        .frequency("Instant")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("shareTransfer")
                        .title("Share Transfer Notifications")
                        .description("Share lock, transfer initiation, transfer completion")
                        .icon("repeat")
                        .inApp(true)
                        .email(true)
                        .sms(false)
                        .push(true)
                        .frequency("Instant")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("settlement")
                        .title("Settlement Notifications")
                        .description("Trade settlement, settlement status, reconciliation")
                        .icon("check-circle")
                        .inApp(true)
                        .email(true)
                        .sms(true)
                        .push(true)
                        .frequency("Instant")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("portfolio")
                        .title("Portfolio Notifications")
                        .description("Holdings updates, P&L alerts, portfolio reports")
                        .icon("pie-chart")
                        .inApp(true)
                        .email(true)
                        .sms(false)
                        .push(true)
                        .frequency("Daily Summary")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("priceAlerts")
                        .title("Price Alerts")
                        .description("Share price movement alerts, price thresholds")
                        .icon("activity")
                        .inApp(true)
                        .email(false)
                        .sms(false)
                        .push(true)
                        .frequency("As it happens")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("corporateActions")
                        .title("Corporate Actions")
                        .description("Dividends, bonus shares, splits, rights issues")
                        .icon("gift")
                        .inApp(true)
                        .email(true)
                        .sms(false)
                        .push(true)
                        .frequency("As it happens")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("kyc")
                        .title("KYC & Compliance")
                        .description("KYC status, document expiry, compliance alerts")
                        .icon("shield")
                        .inApp(true)
                        .email(true)
                        .sms(true)
                        .push(true)
                        .frequency("Instant")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("accountSecurity")
                        .title("Account & Security")
                        .description("Login alerts, password changes, security updates")
                        .icon("lock")
                        .inApp(true)
                        .email(true)
                        .sms(true)
                        .push(true)
                        .frequency("Instant")
                        .build(),
                NotificationPreferenceRowDto.builder()
                        .id("system")
                        .title("System Notifications")
                        .description("Maintenance updates, new features, system alerts")
                        .icon("settings")
                        .inApp(true)
                        .email(true)
                        .sms(false)
                        .push(true)
                        .frequency("Daily Summary")
                        .build()
        );
    }
}
