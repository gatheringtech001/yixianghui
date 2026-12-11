package com.ruoyi.web.controller.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.ruoyi.framework.web.service.PermissionService;
import com.ruoyi.system.domain.AppGoodsOrderAfter;
import com.ruoyi.system.service.IAppGoodsOrderAfterService;
import com.ruoyi.system.service.IAppGoodsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefundReviewListContactsTest {
    private static final String QUERY = "system:app_goods_order_after:query";
    private final SingleConnectionDataSource data = new SingleConnectionDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL", "sa", "", true);
    private final ObjectMapper json = new ObjectMapper();
    private final JdbcTemplate db = new JdbcTemplate(data);
    private final AppGoodsOrderAfterController controller = new AppGoodsOrderAfterController();
    private final IAppGoodsOrderAfterService afters = mock(IAppGoodsOrderAfterService.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final RefundReviewListContacts contacts = spy(new RefundReviewListContacts(db));

    @BeforeEach void setUp() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        ReflectionTestUtils.setField(controller, "appGoodsOrderAfterService", afters);
        ReflectionTestUtils.setField(controller, "appGoodsService", mock(IAppGoodsService.class));
        ReflectionTestUtils.setField(controller, "permissions", permissions);
        ReflectionTestUtils.setField(controller, "listContacts", contacts);
        db.execute("create table app_goods_order_after(after_id bigint primary key, user_id bigint, order_id bigint, business_type varchar(1))");
        db.execute("create table sys_user(user_id bigint primary key, nick_name varchar(80), phonenumber varchar(20), del_flag varchar(1))");
        db.execute("create table app_goods_order(order_id bigint primary key, user_id bigint, address_id bigint, contact_name varchar(80), contact_phone varchar(20))");
        db.execute("create table app_activity_order(order_id bigint primary key, user_id bigint, sign_name varchar(80), sign_mobile varchar(20))");
        db.execute("create table app_user_address(address_id bigint primary key, user_id bigint, link_person varchar(80), link_mobile varchar(20))");
        db.execute("create table app_supplier_order(order_id bigint primary key, user_id bigint, address_snapshot text)");
        db.update("insert into sys_user values (8,'  小蓝  ','13800000000','0'),(9,'用户1234','13800000009','2')");
        db.update("insert into app_goods_order values (7,8,5,'商品联系人','13900000001'),(8,9,6,'他人联系人','13900000002'),(9,8,6,null,null),(10,8,5,null,'139****0000'),(11,8,5,null,null)");
        db.update("insert into app_activity_order values (7,8,'活动报名人','13900000003'),(8,9,'他人报名人','13900000004')");
        db.update("insert into app_user_address values (5,8,'旧地址联系人','13900000005'),(6,9,'他人地址','13900000006')");
        db.update("insert into app_supplier_order values (10,8,?),(11,9,?)",
                "{\"userId\":8,\"linkPerson\":\"下单联系人\",\"linkMobile\":\"13900000007\",\"addressDetail\":\"do-not-return\"}",
                "{\"userId\":9,\"linkPerson\":\"他人快照\",\"linkMobile\":\"13900000008\"}");
        db.update("insert into app_goods_order_after values (19,8,7,'2'),(20,8,7,'3'),(21,8,7,'1'),(22,8,8,'2'),(23,8,8,'3'),(24,8,9,'2'),(25,8,10,'2'),(26,9,7,'1'),(27,8,11,null),(28,8,7,'9'),(99,8,7,'2')");
    }

    @AfterEach void close() {
        PageHelper.clearPage();
        RequestContextHolder.resetRequestAttributes();
        data.destroy();
    }

    @Test void contactsAreFromTheCorrectOrderAndAccountAndDoNotChangeThePage() {
        when(permissions.hasPermi(QUERY)).thenReturn(true);
        Page<AppGoodsOrderAfter> page = page();
        JsonNode response = json.valueToTree(controller.list(new AppGoodsOrderAfter(), true));
        assertEquals(42, response.path("total").asLong());
        JsonNode rows = response.path("rows");
        assertEquals(10, rows.size());
        for (int i = 0; i < rows.size(); i++) assertEquals(19 + i, rows.get(i).path("afterId").asInt());
        assertContact(rows.get(0), "商品联系人", "13900000001");
        assertEquals("小蓝", rows.get(0).path("contact").path("miniProgramNickname").asText());
        assertEquals("13800000000", rows.get(0).path("contact").path("buyerPhone").asText());
        assertContact(rows.get(1), "活动报名人", "13900000003");
        for (int i : new int[]{2, 3, 4, 5, 9}) assertContact(rows.get(i), "", "");
        assertContact(rows.get(6), "下单联系人", "13900000007");
        assertContact(rows.get(7), "", "");
        assertFalse(rows.get(7).path("contact").hasNonNull("buyerPhone"));
        assertContact(rows.get(8), "旧地址联系人", "13900000005");
        assertFalse(response.toString().contains("do-not-return"));
        verify(contacts, times(1)).rows(page);
    }

    @Test void listOnlyPermissionOrLegacyRequestDoesNotLookUpContacts() {
        page();
        assertFalse(json.valueToTree(controller.list(new AppGoodsOrderAfter(), true)).path("rows").get(0).has("contact"));
        when(permissions.hasPermi(QUERY)).thenReturn(true);
        assertFalse(json.valueToTree(controller.list(new AppGoodsOrderAfter(), false)).path("rows").get(0).has("contact"));
        verifyNoInteractions(contacts);
    }

    @Test void contactsAreNotAttachedIfTheApplicantChangedBetweenReads() {
        when(permissions.hasPermi(QUERY)).thenReturn(true);
        page().get(0).setUserId(99L);
        JsonNode rows = json.valueToTree(controller.list(new AppGoodsOrderAfter(), true)).path("rows");
        assertTrue(rows.get(0).path("contact").isEmpty());
        assertContact(rows.get(1), "活动报名人", "13900000003");
    }

    private Page<AppGoodsOrderAfter> page() {
        Page<AppGoodsOrderAfter> page = new Page<>(1, 10);
        page.setTotal(42);
        Long[] orderIds = {7L, 7L, 7L, 8L, 8L, 9L, 10L, 7L, 11L, 7L};
        String[] businessTypes = {"2", "3", "1", "2", "3", "2", "2", "1", null, "9"};
        for (long id = 19; id <= 28; id++) {
            AppGoodsOrderAfter row = new AppGoodsOrderAfter();
            row.setAfterId(id);
            row.setUserId(id == 26 ? 9L : 8L);
            row.setOrderId(orderIds[(int) id - 19]);
            row.setBusinessType(businessTypes[(int) id - 19]);
            page.add(row);
        }
        when(afters.selectAppGoodsOrderAfterList(any())).thenReturn(page);
        return page;
    }

    private void assertContact(JsonNode row, String name, String phone) {
        assertEquals(name, row.path("contact").path("contactName").asText(""));
        assertEquals(phone, row.path("contact").path("contactPhone").asText(""));
    }
}
