package com.ruoyi.web.controller.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.pagehelper.Page;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.system.domain.AppActivityOrder;
import com.ruoyi.system.domain.AppCustomer;
import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.service.IAppActivityOrderService;
import com.ruoyi.system.service.IAppCustomerService;
import com.ruoyi.system.service.IAppGoodsOrderAfterService;
import com.ruoyi.system.service.IAppGoodsOrderDetailService;
import com.ruoyi.system.service.IAppGoodsOrderService;
import com.ruoyi.system.service.IAppUserAddressService;
import com.ruoyi.system.service.ISysDeptService;
import com.ruoyi.system.service.impl.RetailOrderStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminMiniProgramNicknameTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void customerListAndDetailAddNicknameWithoutReplacingCustomerNameOrLosingPageTotal() {
        AppCustomer customer = new AppCustomer();
        customer.setCustomerId(100L);
        customer.setUserId(8L);
        customer.setCustomerName("客户档案姓名");
        Page<AppCustomer> page = new Page<>(1, 10);
        page.add(customer);
        page.setTotal(42);
        IAppCustomerService customers = mock(IAppCustomerService.class);
        when(customers.selectAppCustomerList(any())).thenReturn(page);
        when(customers.selectAppCustomerByCustomerId(100L)).thenReturn(customer);

        AppCustomerController controller = new AppCustomerController() {
            @Override protected void startPage() {}
        };
        setNicknameLookup(controller);
        ReflectionTestUtils.setField(controller, "appCustomerService", customers);
        ReflectionTestUtils.setField(controller, "deptService", mock(ISysDeptService.class));

        TableDataInfo response = controller.list(new AppCustomer());
        assertEquals(42, response.getTotal());
        assertRecord(json.valueToTree(response.getRows().get(0)), "customerName", "客户档案姓名");
        assertRecord(json.valueToTree(controller.getInfo(100L)).path("data"), "customerName", "客户档案姓名");
        assertFalse(json.valueToTree(customer).has("miniProgramNickname"));
    }

    @Test
    void goodsOrderListAndDetailKeepTheOrderContactSeparate() {
        AppGoodsOrder order = new AppGoodsOrder();
        order.setOrderId(101L);
        order.setUserId(8L);
        order.setContactName("商品订单联系人");
        order.setContactPhone("13900000000");
        IAppGoodsOrderService orders = mock(IAppGoodsOrderService.class);
        when(orders.selectAppGoodsOrderList(any())).thenReturn(Collections.singletonList(order));
        when(orders.selectAppGoodsOrderByOrderId(101L)).thenReturn(order);

        AppGoodsOrderController controller = new AppGoodsOrderController() {
            @Override protected void startPage() {}
        };
        setNicknameLookup(controller);
        ReflectionTestUtils.setField(controller, "appGoodsOrderService", orders);
        ReflectionTestUtils.setField(controller, "userAddressService", mock(IAppUserAddressService.class));
        ReflectionTestUtils.setField(controller, "orderDetailService", mock(IAppGoodsOrderDetailService.class));
        ReflectionTestUtils.setField(controller, "orderAfterService", mock(IAppGoodsOrderAfterService.class));
        ReflectionTestUtils.setField(controller, "retailOrderStore", mock(RetailOrderStore.class));

        JsonNode list = json.valueToTree(controller.list(new AppGoodsOrder()).getRows().get(0));
        JsonNode detail = json.valueToTree(controller.getInfo(101L)).path("data");
        assertRecord(list, "contactName", "商品订单联系人");
        assertFalse(list.has("buyerPhone"), "linked account phone must not be added to listing");
        assertRecord(detail, "contactName", "商品订单联系人");
        assertEquals("13900000000", detail.path("contactPhone").asText());
        assertEquals("13800000000", detail.path("buyerPhone").asText());
        assertFalse(json.valueToTree(order).has("miniProgramNickname"));
    }

    @Test
    void activityOrderListAndDetailKeepTheRegistrantSeparate() {
        AppActivityOrder order = new AppActivityOrder();
        order.setOrderId(102L);
        order.setUserId(8L);
        order.setSignName("活动报名人");
        IAppActivityOrderService orders = mock(IAppActivityOrderService.class);
        when(orders.selectAppActivityOrderList(any())).thenReturn(Collections.singletonList(order));
        when(orders.selectAppActivityOrderByOrderId(102L)).thenReturn(order);

        AppActivityOrderController controller = new AppActivityOrderController() {
            @Override protected void startPage() {}
        };
        setNicknameLookup(controller);
        ReflectionTestUtils.setField(controller, "appActivityOrderService", orders);

        assertRecord(json.valueToTree(controller.list(new AppActivityOrder()).getRows().get(0)), "signName", "活动报名人");
        assertRecord(json.valueToTree(controller.getInfo(102L)).path("data"), "signName", "活动报名人");
        assertFalse(json.valueToTree(order).has("miniProgramNickname"));
    }

    @Test
    void nicknameLookupBatchesUniqueUserIdsAndSuppressesOnlyTheKnownDefaults() {
        SysUserMapper users = mock(SysUserMapper.class);
        LinkedHashSet<Long> ids = new LinkedHashSet<>(Arrays.asList(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L));
        when(users.selectNicknamesByUserIds(ids)).thenReturn(Arrays.asList(
                profile(1L, null), profile(2L, "\t　\u00a0 "), profile(3L, " 微信小程序用户 "),
                profile(4L, "微信用户"), profile(5L, "用户1234"), profile(6L, "用户12345"),
                profile(7L, "用户１２３４"), profile(8L, "　阿海　"), profile(9L, "微信用户甲")));
        AdminMiniProgramNicknames lookup = new AdminMiniProgramNicknames(users);

        List<AppCustomer> records = new ArrayList<>();
        for (Long id : Arrays.asList(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 8L, 0L, -1L, null)) {
            AppCustomer customer = new AppCustomer();
            customer.setUserId(id);
            records.add(customer);
        }
        JsonNode rows = json.valueToTree(lookup.rows(records, AppCustomer::getUserId));

        for (int i : new int[]{0, 1, 2, 3, 4, 9, 11, 12, 13}) {
            assertTrue(rows.get(i).path("miniProgramNickname").isNull(), "row " + i);
        }
        assertEquals("用户12345", rows.get(5).path("miniProgramNickname").asText());
        assertEquals("用户１２３４", rows.get(6).path("miniProgramNickname").asText());
        assertEquals("阿海", rows.get(7).path("miniProgramNickname").asText());
        assertEquals("微信用户甲", rows.get(8).path("miniProgramNickname").asText());
        assertEquals("阿海", rows.get(10).path("miniProgramNickname").asText());
        verify(users).selectNicknamesByUserIds(ids);
        verifyNoMoreInteractions(users);
    }

    @Test
    void noLinkedUserOrMissingRecordDoesNotQueryProfiles() {
        SysUserMapper users = mock(SysUserMapper.class);
        AdminMiniProgramNicknames lookup = new AdminMiniProgramNicknames(users);

        assertNull(lookup.detail(null, AppCustomer::getUserId));
        assertNull(lookup.detail(new AppCustomer(), AppCustomer::getUserId).getMiniProgramNickname());
        assertTrue(lookup.rows(Collections.emptyList(), AppCustomer::getUserId).isEmpty());
        verifyNoInteractions(users);
    }

    @Test
    void listAndDetailStillUseTheirExistingAdminPermissions() throws Exception {
        assertPermissions(AppCustomerController.class, AppCustomer.class, "app_customer");
        assertPermissions(AppGoodsOrderController.class, AppGoodsOrder.class, "app_goods_order");
        assertPermissions(AppActivityOrderController.class, AppActivityOrder.class, "app_activity_order");
    }

    private void setNicknameLookup(Object controller) {
        SysUserMapper users = mock(SysUserMapper.class);
        when(users.selectNicknamesByUserIds(Collections.singleton(8L)))
                .thenReturn(Collections.singletonList(profile(8L, "阿海")));
        SysUser account = profile(8L, "阿海");
        account.setDelFlag("0");
        account.setPhonenumber("13800000000");
        account.setPassword("never serialized");
        when(users.selectUserById(8L)).thenReturn(account);
        ReflectionTestUtils.setField(controller, "miniProgramNicknames", new AdminMiniProgramNicknames(users));
    }

    private SysUser profile(Long id, String nickname) {
        SysUser profile = new SysUser(id);
        profile.setNickName(nickname);
        return profile;
    }

    private void assertRecord(JsonNode data, String nameField, String name) {
        assertEquals("阿海", data.path("miniProgramNickname").asText());
        assertEquals(name, data.path(nameField).asText());
        assertEquals(8L, data.path("userId").asLong());
        assertFalse(data.has("record"));
        assertFalse(data.has("phonenumber"));
        assertFalse(data.has("password"));
    }

    private void assertPermissions(Class<?> controller, Class<?> query, String entity) throws Exception {
        assertEquals("@ss.hasPermi('system:" + entity + ":list')",
                controller.getMethod("list", query).getAnnotation(PreAuthorize.class).value());
        assertEquals("@ss.hasPermi('system:" + entity + ":query')",
                controller.getMethod("getInfo", Long.class).getAnnotation(PreAuthorize.class).value());
    }
}
