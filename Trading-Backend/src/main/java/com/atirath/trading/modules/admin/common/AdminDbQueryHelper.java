package com.atirath.trading.modules.admin.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Component
public class AdminDbQueryHelper {

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    private static final String[] PALETTE = {
            "#3b82f6", "#22c55e", "#f59e0b", "#a855f7",
            "#ef4444", "#06b6d4", "#ec4899", "#6366f1", "#14b8a6", "#f97316"
    };

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter D_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    public boolean isReady() {
        return jdbcTemplate != null;
    }

    public List<Map<String, Object>> queryList(String sql, Object... args) {
        if (jdbcTemplate == null) return List.of();
        try {
            return jdbcTemplate.queryForList(sql, args);
        } catch (Exception e) {
            log.warn("[AdminDbQueryHelper] Query failed ({}): {}", e.getMessage(), sql);
            return List.of();
        }
    }

    public long queryLong(String sql, Object... args) {
        if (jdbcTemplate == null) return 0L;
        try {
            Long val = jdbcTemplate.queryForObject(sql, Long.class, args);
            return val != null ? val : 0L;
        } catch (Exception e) {
            log.warn("[AdminDbQueryHelper] queryLong failed: {}", e.getMessage());
            return 0L;
        }
    }

    public BigDecimal queryBigDecimal(String sql, Object... args) {
        if (jdbcTemplate == null) return BigDecimal.ZERO;
        try {
            BigDecimal val = jdbcTemplate.queryForObject(sql, BigDecimal.class, args);
            return val != null ? val : BigDecimal.ZERO;
        } catch (Exception e) {
            log.warn("[AdminDbQueryHelper] queryBigDecimal failed: {}", e.getMessage());
            return BigDecimal.ZERO;
        }
    }

    public int executeUpdate(String sql, Object... args) {
        if (jdbcTemplate == null) return 0;
        try {
            return jdbcTemplate.update(sql, args);
        } catch (Exception e) {
            log.warn("[AdminDbQueryHelper] executeUpdate failed: {}", e.getMessage());
            return 0;
        }
    }

    public static String colorAt(int idx) {
        return PALETTE[Math.abs(idx) % PALETTE.length];
    }

    public static String str(Object o) {
        return o != null ? String.valueOf(o).trim() : "";
    }

    public static String strOr(Object o, String fallback) {
        String s = str(o);
        return s.isEmpty() ? fallback : s;
    }

    public static long toLong(Object o) {
        if (o == null) return 0L;
        if (o instanceof Number n) return n.longValue();
        try { return Long.parseLong(String.valueOf(o)); } catch (Exception e) { return 0L; }
    }

    public static double toDouble(Object o) {
        if (o == null) return 0.0;
        if (o instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0.0; }
    }

    public static BigDecimal toBigDecimal(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal bd) return bd;
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try { return new BigDecimal(String.valueOf(o)); } catch (Exception e) { return BigDecimal.ZERO; }
    }

    public static double toCrores(BigDecimal val) {
        if (val == null || val.compareTo(BigDecimal.ZERO) == 0) return 0.0;
        return val.divide(new BigDecimal("10000000"), 4, RoundingMode.HALF_UP).doubleValue();
    }

    public static String formatCrores(BigDecimal val) {
        if (val == null || val.compareTo(BigDecimal.ZERO) == 0) return "₹ 0";
        double cr = val.divide(new BigDecimal("10000000"), 4, RoundingMode.HALF_UP).doubleValue();
        if (cr >= 0.0001) {
            return String.format(Locale.ENGLISH, "₹ %.4f Cr", cr);
        }
        return "₹ " + formatInr(val);
    }

    public static String formatInr(BigDecimal amount) {
        if (amount == null) return "0.0000";
        BigDecimal rounded = amount.setScale(4, RoundingMode.HALF_UP);
        String s = rounded.toPlainString();
        String[] parts = s.split("\\.");
        String intPart = parts[0];
        String decPart = parts.length > 1 ? parts[1] : "0000";
        boolean neg = intPart.startsWith("-");
        if (neg) intPart = intPart.substring(1);
        if (intPart.length() <= 3) {
            return (neg ? "-" : "") + intPart + "." + decPart;
        }
        String lastThree = intPart.substring(intPart.length() - 3);
        String remaining = intPart.substring(0, intPart.length() - 3);
        StringBuilder sb = new StringBuilder();
        while (remaining.length() > 2) {
            sb.insert(0, "," + remaining.substring(remaining.length() - 2));
            remaining = remaining.substring(0, remaining.length() - 2);
        }
        sb.insert(0, remaining);
        return (neg ? "-" : "") + sb + "," + lastThree + "." + decPart;
    }

    public static String formatNumber(long n) {
        if (n < 1000 && n > -1000) return String.valueOf(n);
        boolean neg = n < 0;
        String s = String.valueOf(Math.abs(n));
        String lastThree = s.substring(s.length() - 3);
        String remaining = s.substring(0, s.length() - 3);
        StringBuilder sb = new StringBuilder();
        while (remaining.length() > 2) {
            sb.insert(0, "," + remaining.substring(remaining.length() - 2));
            remaining = remaining.substring(0, remaining.length() - 2);
        }
        sb.insert(0, remaining);
        return (neg ? "-" : "") + sb + "," + lastThree;
    }

    public static String formatDateTime(Object ts) {
        if (ts == null) return "-";
        try {
            if (ts instanceof Timestamp t) {
                return t.toInstant().atZone(ZoneId.of("Asia/Kolkata")).format(DT_FMT);
            }
            if (ts instanceof OffsetDateTime odt) {
                return odt.atZoneSameInstant(ZoneId.of("Asia/Kolkata")).format(DT_FMT);
            }
            if (ts instanceof java.time.LocalDate ld) {
                return ld.format(D_FMT);
            }
            if (ts instanceof java.sql.Date d) {
                return d.toLocalDate().format(D_FMT);
            }
            return String.valueOf(ts);
        } catch (Exception e) {
            return String.valueOf(ts);
        }
    }

    public static String formatDate(Object ts) {
        if (ts == null) return "-";
        try {
            if (ts instanceof Timestamp t) {
                return t.toInstant().atZone(ZoneId.of("Asia/Kolkata")).format(D_FMT);
            }
            if (ts instanceof OffsetDateTime odt) {
                return odt.atZoneSameInstant(ZoneId.of("Asia/Kolkata")).format(D_FMT);
            }
            if (ts instanceof java.time.LocalDate ld) {
                return ld.format(D_FMT);
            }
            if (ts instanceof java.sql.Date d) {
                return d.toLocalDate().format(D_FMT);
            }
            return String.valueOf(ts);
        } catch (Exception e) {
            return String.valueOf(ts);
        }
    }

    public static String initials(String name) {
        if (name == null || name.isBlank()) return "AT";
        String[] parts = name.trim().split("\\s+");
        if (parts.length >= 2) {
            return (parts[0].substring(0, 1) + parts[1].substring(0, 1)).toUpperCase();
        }
        return name.trim().substring(0, Math.min(2, name.trim().length())).toUpperCase();
    }

    public static String toDisplayStatus(String raw) {
        if (raw == null || raw.isBlank()) return "Active";
        String upper = raw.trim().toUpperCase();
        return switch (upper) {
            case "ACTIVE" -> "Active";
            case "UNDER_SETUP", "UNDER SETUP" -> "Under Setup";
            case "INACTIVE" -> "Inactive";
            case "EXECUTED" -> "Executed";
            case "COMPLETED", "SETTLED" -> "Completed";
            case "PENDING" -> "Pending";
            case "IN_ESCROW", "FUNDS IN ESCROW", "FUNDS_BLOCKED" -> "Funds in Escrow";
            case "PENDING FUNDING" -> "Pending Funding";
            case "SHARES LOCKED" -> "Shares Locked";
            case "TRANSFER IN PROGRESS" -> "Transfer in Progress";
            case "CREATED" -> "Pending";
            case "RELEASED" -> "Released";
            case "CANCELLED", "REFUNDED" -> "Cancelled";
            case "VERIFIED", "APPROVED" -> "Verified";
            case "REJECTED" -> "Rejected";
            case "LOCKED" -> "Locked";
            default -> raw.trim();
        };
    }

    public static String statusTheme(String status) {
        if (status == null) return "blue";
        String lower = status.toLowerCase();
        if (lower.contains("active") || lower.contains("completed") || lower.contains("settled")
                || lower.contains("executed") || lower.contains("released") || lower.contains("verified")
                || lower.contains("approved") || lower.contains("matched")) return "green";
        if (lower.contains("reject") || lower.contains("fail") || lower.contains("cancel")
                || lower.contains("high") || lower.contains("dispute") || lower.contains("overdue")
                || lower.contains("locked") || lower.contains("suspend")) return "red";
        if (lower.contains("pending") || lower.contains("created") || lower.contains("hold")
                || lower.contains("setup") || lower.contains("medium")) return "orange";
        return "blue";
    }
}
