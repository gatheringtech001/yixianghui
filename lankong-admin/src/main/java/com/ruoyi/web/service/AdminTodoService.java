package com.ruoyi.web.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Native admin inbox. It reads business state without altering orders, payments, or approvals. */
@Service
public class AdminTodoService {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int PAGE_SIZE = 8;
    private static final String PAYMENT = "payment";
    private static final String AFTER_SALE = "afterSale";
    private static final String CONSULTANT = "consultant";

    private final JdbcTemplate db;
    private final Reads reads;
    private final Clock clock;

    @Autowired
    public AdminTodoService(JdbcTemplate db, StringRedisTemplate redis) {
        this(db, new RedisReads(redis), Clock.system(SHANGHAI));
    }

    AdminTodoService(JdbcTemplate db, Reads reads, Clock clock) {
        this.db = db;
        this.reads = reads;
        this.clock = clock;
    }

    public Snapshot snapshot(long user, Predicate<String> has, String scope, int page) {
        List<String> scopes = new ArrayList<>();
        List<Item> rows = available(has, scopes);
        Set<String> seen = rows.isEmpty() ? Collections.emptySet() : reads.keys(user);
        Map<String, Integer> totals = new LinkedHashMap<>();
        for (String key : Arrays.asList("all", PAYMENT, AFTER_SALE, "approval")) totals.put(key, 0);
        List<Item> filtered = new ArrayList<>();
        int unread = 0;
        for (Item row : rows) {
            row.unread = !seen.contains(row.key());
            if (!row.unread && !row.pending) continue;
            if (row.unread) unread++;
            increment(totals, "all");
            if (row.unread && !CONSULTANT.equals(row.kind)) increment(totals, row.kind);
            if (row.pending) increment(totals, "approval");
            if ("all".equals(scope) || ("approval".equals(scope) && row.pending)
                    || (scope.equals(row.kind) && row.unread)) {
                filtered.add(row);
            }
        }
        filtered.sort(Comparator.comparing((Item item) -> !item.unread)
                .thenComparing(item -> item.eventTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(item -> Long.parseLong(item.id), Comparator.reverseOrder())
                .thenComparing(item -> item.kind));
        int size = filtered.size();
        int lastPage = size == 0 ? 1 : (size - 1) / PAGE_SIZE + 1;
        int validPage = Math.max(1, Math.min(page, lastPage));
        int start = (validPage - 1) * PAGE_SIZE;
        return new Snapshot(scopes, totals, unread, totals.get("approval"), size, validPage,
                new ArrayList<>(filtered.subList(start, Math.min(size, start + PAGE_SIZE))));
    }

    /** Idempotent. Actor identity comes from the signed-in session, not a request parameter. */
    public void markSeen(long user, Predicate<String> has, String kind, long id) {
        if (id <= 0 || !canRead(has, kind)) return;
        List<Item> items = query(kind, canEdit(has, kind), id);
        if (!items.isEmpty()) reads.add(user, items.get(0).key());
    }

    /** Affect all current reminders for this administrator, regardless of filter or page. */
    public void markAllSeen(long user, Predicate<String> has) {
        List<Item> rows = available(has, new ArrayList<>());
        if (!rows.isEmpty()) reads.add(user, rows.stream().map(Item::key).toArray(String[]::new));
    }

    private List<Item> available(Predicate<String> has, List<String> scopes) {
        List<Item> rows = new ArrayList<>();
        boolean canReviewAfterSale = canRead(has, AFTER_SALE) && canEdit(has, AFTER_SALE);
        if (canRead(has, PAYMENT)) {
            scopes.add(PAYMENT);
            rows.addAll(query(PAYMENT, false, null));
        }
        if (canRead(has, AFTER_SALE)) {
            scopes.add(AFTER_SALE);
            rows.addAll(query(AFTER_SALE, canReviewAfterSale, null));
        }
        if (canReviewAfterSale || canRead(has, CONSULTANT)) scopes.add("approval");
        if (canRead(has, CONSULTANT)) rows.addAll(query(CONSULTANT, true, null));
        return rows;
    }

    private List<Item> query(String kind, boolean canReview, Long id) {
        // Keep ordinary activity to 30 days; actionable approvals never age out.
        Timestamp cutoff = Timestamp.valueOf(LocalDateTime.now(clock).minusDays(30));
        switch (kind) {
            case PAYMENT:
                return db.query("SELECT log_id, order_type, pay_money, COALESCE(update_time,create_time) event_time "
                        + "FROM app_pay_log WHERE status='1' AND pay_method='wxpay' AND pay_money>0 "
                        + "AND (update_time>=? OR (update_time IS NULL AND create_time>=?))"
                        + (id == null ? "" : " AND log_id=?"),
                        (rs, i) -> {
                            long logId = rs.getLong("log_id");
                            return new Item(kind, logId, paymentTitle(rs.getString("order_type")) + " #" + logId,
                                    rs.getTimestamp("event_time"), rs.getBigDecimal("pay_money").movePointLeft(2), false);
                        }, id == null ? new Object[]{cutoff, cutoff} : new Object[]{cutoff, cutoff, id});
            case AFTER_SALE:
                // Legacy goods after-sales do not store a creation time. Keep them discoverable
                // until read and do not substitute the original order's date for the application.
                return db.query("SELECT a.after_id, a.status, a.app_refund_money, b.create_time "
                        + "FROM app_goods_order_after a LEFT JOIN app_booking_adjustment b "
                        + "ON b.adjustment_id=a.booking_adjustment_id "
                        + "WHERE (b.create_time IS NULL OR b.create_time>=?" + (canReview ? " OR a.status='0'" : "") + ")"
                        + (id == null ? "" : " AND a.after_id=?"),
                        (rs, i) -> {
                            long afterId = rs.getLong("after_id");
                            return new Item(kind, afterId, "售后申请 #" + afterId, rs.getTimestamp("create_time"),
                                    rs.getBigDecimal("app_refund_money"), canReview && "0".equals(rs.getString("status")));
                        }, id == null ? new Object[]{cutoff} : new Object[]{cutoff, id});
            case CONSULTANT:
                return db.query("SELECT consultant_id, COALESCE(update_time,create_time) event_time "
                        + "FROM app_consultant WHERE status='00'" + (id == null ? "" : " AND consultant_id=?"),
                        (rs, i) -> {
                            long consultantId = rs.getLong("consultant_id");
                            return new Item(kind, consultantId, "康养顾问申请 #" + consultantId,
                                    rs.getTimestamp("event_time"), null, true);
                        }, id == null ? new Object[0] : new Object[]{id});
            default: return Collections.emptyList();
        }
    }

    private static String paymentTitle(String type) {
        if ("1".equals(type)) return "会员卡收款";
        if ("2".equals(type)) return "商品订单收款";
        if ("3".equals(type)) return "活动报名收款";
        if ("4".equals(type)) return "活动补差收款";
        return "微信收款";
    }

    private static String permissionPrefix(String kind) {
        switch (kind) {
            case PAYMENT: return "system:app_pay_log:";
            case AFTER_SALE: return "system:app_goods_order_after:";
            case CONSULTANT: return "system:app_consultant:";
            default: return null;
        }
    }

    private static boolean canRead(Predicate<String> has, String kind) {
        String prefix = permissionPrefix(kind);
        return prefix != null && has.test(prefix + "list") && has.test(prefix + "query")
                && (!CONSULTANT.equals(kind) || has.test(prefix + "edit"));
    }

    private static boolean canEdit(Predicate<String> has, String kind) {
        String prefix = permissionPrefix(kind);
        return prefix != null && has.test(prefix + "edit");
    }

    private static void increment(Map<String, Integer> totals, String key) {
        totals.put(key, totals.get(key) + 1);
    }

    interface Reads {
        Set<String> keys(long user);
        void add(long user, String... keys);
    }

    static class RedisReads implements Reads {
        private final StringRedisTemplate redis;
        RedisReads(StringRedisTemplate redis) { this.redis = redis; }
        private String key(long user) { return "admin_todo_read:v1:" + user; }
        @Override public Set<String> keys(long user) {
            Set<String> values = redis.opsForSet().members(key(user));
            return values == null ? Collections.emptySet() : values;
        }
        @Override public void add(long user, String... items) { redis.opsForSet().add(key(user), items); }
    }

    public static class Item {
        public final String kind;
        public final String id;
        public final String title;
        public final String time;
        public final BigDecimal amount;
        public final boolean pending;
        public boolean unread;
        private final LocalDateTime eventTime;

        Item(String kind, long id, String title, Timestamp when, BigDecimal amount, boolean pending) {
            this.kind = kind;
            this.id = Long.toString(id);
            this.title = title;
            this.eventTime = when == null ? null : when.toLocalDateTime();
            this.time = eventTime == null ? null : eventTime.format(DATE);
            this.amount = amount;
            this.pending = pending;
        }

        String key() { return kind + ":" + id; }
    }

    public static class Snapshot {
        public final List<String> scopes;
        public final Map<String, Integer> totals;
        public final int unreadTotal;
        public final int approvalPending;
        public final int total;
        public final int page;
        public final int pageSize = PAGE_SIZE;
        public final List<Item> items;

        Snapshot(List<String> scopes, Map<String, Integer> totals, int unread, int approvals, int total,
                 int page, List<Item> items) {
            this.scopes = scopes;
            this.totals = totals;
            this.unreadTotal = unread;
            this.approvalPending = approvals;
            this.total = total;
            this.page = page;
            this.items = items;
        }
    }
}
