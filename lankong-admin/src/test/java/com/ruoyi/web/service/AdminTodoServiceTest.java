package com.ruoyi.web.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.*;

class AdminTodoServiceTest {
    private static final String PAYMENT = "system:app_pay_log:";
    private static final String AFTER = "system:app_goods_order_after:";
    private static final String CONSULTANT = "system:app_consultant:";
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private EmbeddedDatabase db;
    private JdbcTemplate jdbc;
    private AdminTodoService service;
    private Set<String> permissions;
    private Map<Long, Set<String>> reads;

    @BeforeEach void setUp() {
        db = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
        jdbc = new JdbcTemplate(db);
        jdbc.execute("create table app_pay_log(log_id bigint primary key, order_type varchar(2), pay_money decimal(12,2), status varchar(2), pay_method varchar(12), create_time timestamp, update_time timestamp)");
        jdbc.execute("create table app_goods_order_after(after_id bigint primary key, status varchar(2), app_refund_money decimal(12,2), booking_adjustment_id bigint)");
        jdbc.execute("create table app_booking_adjustment(adjustment_id bigint primary key, create_time timestamp)");
        jdbc.execute("create table app_consultant(consultant_id bigint primary key, status varchar(2), create_time timestamp, update_time timestamp)");
        reads = new HashMap<>();
        permissions = new HashSet<>();
        for (String base : Arrays.asList(PAYMENT, AFTER, CONSULTANT)) {
            for (String perm : Arrays.asList("list", "query", "edit")) permissions.add(base + perm);
        }
        Clock clock = Clock.fixed(Instant.parse("2026-12-02T08:00:00Z"), SHANGHAI);
        service = new AdminTodoService(jdbc, new AdminTodoService.Reads() {
            public Set<String> keys(long user) { return reads.getOrDefault(user, Collections.emptySet()); }
            public void add(long user, String... keys) { reads.computeIfAbsent(user, u -> new HashSet<>()).addAll(Arrays.asList(keys)); }
        }, clock);
    }

    @AfterEach void tearDown() { db.shutdown(); }

    @Test void countsSettledWechatReceiptsAndUsesSuccessTime() {
        jdbc.execute("insert into app_pay_log values (7,'3',100000,'1','wxpay','2026-10-10 10:00:00','2026-12-02 10:00:00'),"
            + "(8,'2',50000,'0','wxpay','2026-12-02 10:00:00',null),"
            + "(9,'2',0,'1','wxpay','2026-12-02 10:00:00',null),"
            + "(10,'2',50000,'1','balance','2026-12-02 10:00:00',null),"
            + "(11,'2',50000,'1','wxpay','2026-10-10 10:00:00',null)");
        AdminTodoService.Snapshot result = snapshot(1, "payment");
        assertEquals(1, result.unreadTotal);
        assertEquals("7", result.items.get(0).id);
        assertEquals(0, result.items.get(0).amount.compareTo(new java.math.BigDecimal("1000")));
    }

    @Test void afterSaleAndApprovalAreOneUnreadAndReadingOnlyAffectsTheViewer() {
        jdbc.execute("insert into app_booking_adjustment values (4,'2026-10-10 10:00:00')");
        jdbc.execute("insert into app_goods_order_after values (7,'0',500,4)");
        jdbc.execute("insert into app_consultant values (7,'00','2026-12-02 10:00:00',null)");
        assertEquals(2, snapshot(1, "all").unreadTotal);
        assertEquals(2, snapshot(1, "approval").total);
        service.markSeen(1, permissions::contains, "afterSale", 7);
        assertEquals(1, snapshot(1, "all").unreadTotal);
        assertEquals(2, snapshot(1, "approval").total);
        assertEquals(2, snapshot(2, "all").unreadTotal);
        jdbc.update("update app_goods_order_after set status='2' where after_id=7");
        assertEquals(1, snapshot(1, "approval").total);
        assertEquals(0, snapshot(1, "afterSale").total);
    }

    @Test void listWithoutDetailDoesNotExposeCountsAndViewOnlyCannotApprove() {
        permissions.clear();
        permissions.add(AFTER + "list");
        permissions.add(CONSULTANT + "query");
        jdbc.execute("insert into app_goods_order_after values (1,'0',500,null)");
        service.markSeen(1, permissions::contains, "afterSale", 1);
        assertTrue(reads.isEmpty());
        assertEquals(0, snapshot(1, "all").unreadTotal);
        permissions.add(AFTER + "query");
        assertEquals(1, snapshot(1, "afterSale").unreadTotal);
        assertEquals(0, snapshot(1, "approval").total);
    }

    @Test void legacyAfterSalesWithoutATimeRemainDiscoverableWithoutInventingADate() {
        jdbc.execute("insert into app_goods_order_after values (1,'2',500,null)");
        AdminTodoService.Snapshot result = snapshot(1, "afterSale");
        assertEquals(1, result.unreadTotal);
        assertNull(result.items.get(0).time);
        service.markSeen(1, permissions::contains, "afterSale", 1);
        assertEquals(0, snapshot(1, "afterSale").total);
    }

    @Test void paginatesPendingAndAdvancesWhenAReceiptIsRead() {
        for (int i = 1; i <= 10; i++) jdbc.update("insert into app_pay_log values (?, '2',500,'1','wxpay','2026-12-02 10:00:00',null)", i);
        assertEquals("10", snapshot(1, "all").items.get(0).id);
        AdminTodoService.Snapshot next = service.snapshot(1, permissions::contains, "all", 2);
        assertEquals("2", next.items.get(0).id);
        service.markSeen(1, permissions::contains, "payment", 10);
        assertEquals(9, snapshot(1, "all").total);
        assertEquals("9", snapshot(1, "all").items.get(0).id);
    }

    @Test void markAllCoversEveryPageAndCategoryButPreservesPendingApprovalsAndFutureEvents() {
        for (int i = 1; i <= 12; i++) jdbc.update("insert into app_pay_log values (?, '3',500,'1','wxpay','2026-12-02 10:00:00',null)", i);
        jdbc.execute("insert into app_goods_order_after values (7,'0',500,null),(8,'2',500,null)");
        jdbc.execute("insert into app_consultant values (7,'00','2026-12-02 10:00:00',null)");
        assertEquals(15, snapshot(10, "all").unreadTotal);

        service.markAllSeen(10, permissions::contains);
        AdminTodoService.Snapshot inbox = service.snapshot(10, permissions::contains, "all", 2);
        assertEquals(0, inbox.unreadTotal);
        assertEquals(1, inbox.page);
        assertEquals(2, inbox.approvalPending);
        assertEquals(2, inbox.total);
        assertTrue(inbox.items.stream().allMatch(row -> row.pending && !row.unread));
        assertEquals(15, snapshot(11, "all").unreadTotal);

        jdbc.execute("insert into app_pay_log values (13,'3',500,'1','wxpay','2026-12-02 10:00:00',null)");
        assertEquals(1, snapshot(10, "all").unreadTotal);
        assertEquals("13", snapshot(10, "payment").items.get(0).id);
    }

    @Test void markAllOnlyWritesForCurrentlyAuthorizedCategories() {
        jdbc.execute("insert into app_pay_log values (1,'3',500,'1','wxpay','2026-12-02 10:00:00',null)");
        jdbc.execute("insert into app_goods_order_after values (1,'0',500,null)");
        jdbc.execute("insert into app_consultant values (1,'00','2026-12-02 10:00:00',null)");
        service.markAllSeen(1, permission -> false);
        assertTrue(reads.isEmpty());
        service.markAllSeen(1, permission -> permission.startsWith(AFTER) && !permission.endsWith("edit"));
        assertEquals(Collections.singleton("afterSale:1"), reads.get(1L));
        assertEquals(2, snapshot(1, "all").unreadTotal);
        assertEquals(2, snapshot(1, "approval").total);
    }

    private AdminTodoService.Snapshot snapshot(long user, String scope) {
        return service.snapshot(user, permissions::contains, scope, 1);
    }
}
