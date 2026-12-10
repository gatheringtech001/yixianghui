package com.ruoyi.web.controller.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.system.domain.AppActivityOrder;
import com.ruoyi.system.domain.AppAttachments;
import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.domain.AppGoodsOrderAfter;
import com.ruoyi.system.domain.AppUserAddress;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.service.IAppActivityOrderService;
import com.ruoyi.system.service.IAppAttachmentsService;
import com.ruoyi.system.service.IAppGoodsOrderAfterService;
import com.ruoyi.system.service.IAppGoodsOrderService;
import com.ruoyi.system.service.IAppUserAddressService;
import com.ruoyi.system.service.impl.RetailOrderStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefundReviewDetailTest {
    private final AppGoodsOrderAfterController controller = new AppGoodsOrderAfterController();
    private final IAppGoodsOrderAfterService afters = mock(IAppGoodsOrderAfterService.class);
    private final IAppGoodsOrderService goodsOrders = mock(IAppGoodsOrderService.class);
    private final IAppActivityOrderService activityOrders = mock(IAppActivityOrderService.class);
    private final IAppUserAddressService addresses = mock(IAppUserAddressService.class);
    private final IAppAttachmentsService attachments = mock(IAppAttachmentsService.class);
    private final RetailOrderStore retail = mock(RetailOrderStore.class);
    private final SysUserMapper users = mock(SysUserMapper.class);
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach void configure() {
        ReflectionTestUtils.setField(controller, "appGoodsOrderAfterService", afters);
        ReflectionTestUtils.setField(controller, "appGoodsOrderService", goodsOrders);
        SysUser customer = new SysUser(8L);
        customer.setDelFlag("0");
        customer.setNickName("小蓝");
        customer.setPhonenumber("13800000000");
        customer.setPassword("never-return-account-object");
        when(users.selectUserById(8L)).thenReturn(customer);
        ReflectionTestUtils.setField(controller, "reviewDetails",
                new RefundReviewDetails(new AdminMiniProgramNicknames(users), goodsOrders, activityOrders, addresses, retail, attachments));
    }

    @Test void goodsRefundContainsApplicantAndOriginalOrderContactWithoutReturningTheAccount() {
        refund("2");
        AppGoodsOrder order = goodsOrder(8L);
        order.setContactName("订单联系人甲");
        order.setContactPhone("13900000001");
        JsonNode detail = detail();
        assertEquals(19L, detail.path("afterId").asLong());
        assertEquals("0", detail.path("status").asText());
        assertEquals("RF-001", detail.path("outOrderNo").asText());
        assertEquals("小蓝", detail.path("miniProgramNickname").asText());
        assertEquals("13800000000", detail.path("buyerPhone").asText());
        assertEquals("订单联系人甲", detail.path("contactName").asText());
        assertEquals("13900000001", detail.path("contactPhone").asText());
        assertEquals("GOODS-001", detail.path("originalOrderNo").asText());
        assertEquals(0, new BigDecimal("30.00").compareTo(detail.path("originalPaidAmount").decimalValue()));
        assertFalse(detail.toString().contains("never-return-account-object"));
    }

    @Test void olderGoodsOrderUsesItsOwnAddressContactAndPrefersRetailSnapshot() {
        refund("2");
        AppGoodsOrder order = goodsOrder(8L);
        order.setAddressId(5L);
        AppUserAddress current = address(8L, "收件人", "13900000002");
        when(addresses.selectAppUserAddressByAddressId(5L)).thenReturn(current);
        assertEquals("收件人", detail().path("contactName").asText());
        assertEquals("13900000002", detail().path("contactPhone").asText());

        AppUserAddress snapshot = address(8L, "下单时联系人", "13900000003");
        doAnswer(call -> { order.setAddressInfo(snapshot); return true; }).when(retail).enrich(order);
        assertEquals("下单时联系人", detail().path("contactName").asText());
        assertEquals("13900000003", detail().path("contactPhone").asText());
    }

    @Test void activityRefundUsesRegistrationContactNotSameIdGoodsOrder() {
        refund("3");
        goodsOrder(8L).setContactName("不相关商品联系人");
        AppActivityOrder order = new AppActivityOrder();
        order.setOrderId(7L); order.setUserId(8L);
        order.setSignName("报名人"); order.setSignMobile("13900000004"); order.setOrderNo("ACT-001");
        when(activityOrders.selectAppActivityOrderByOrderId(7L)).thenReturn(order);
        JsonNode detail = detail();
        assertEquals("报名人", detail.path("contactName").asText());
        assertEquals("13900000004", detail.path("contactPhone").asText());
        assertEquals("ACT-001", detail.path("originalOrderNo").asText());
        verifyNoInteractions(goodsOrders);
    }

    @Test void cardRefundOnlyUsesApplicantProfileAndNeverReadsSameIdOrders() {
        refund("1");
        JsonNode detail = detail();
        assertEquals("小蓝", detail.path("miniProgramNickname").asText());
        assertEquals("13800000000", detail.path("buyerPhone").asText());
        assertFalse(detail.hasNonNull("contactPhone"));
        verifyNoInteractions(goodsOrders, activityOrders);
    }

    @Test void mismatchedOrderOrAddressNeverLeaksAnotherCustomersContactInformation() {
        refund("2");
        AppGoodsOrder order = goodsOrder(50L);
        order.setContactPhone("13900000005");
        assertFalse(detail().hasNonNull("contactPhone"));
        assertFalse(detail().hasNonNull("originalOrderNo"));
        order.setUserId(8L);
        order.setContactPhone(null);
        order.setAddressId(5L);
        when(addresses.selectAppUserAddressByAddressId(5L)).thenReturn(address(50L, "其他人", "13900000006"));
        assertFalse(detail().hasNonNull("contactPhone"));
    }

    @Test void onlyDisplaysActiveSameApplicationProofUploadedToThisSite() {
        refund("2");
        when(attachments.selectAppAttachmentsList(argThat(query -> Long.valueOf(19).equals(query.getBussId())
                && "001".equals(query.getBussType()) && "1".equals(query.getAttStatus())))).thenReturn(Arrays.asList(
                    proof("/profile/upload/2026/12/refund-proof.png"),
                    proof("https://elsewhere.invalid/refund-proof.png"),
                    proof("/profile/upload/../elsewhere.png")));
        JsonNode proof = detail().path("proofImages");
        assertEquals(1, proof.size());
        assertEquals("/profile/upload/2026/12/refund-proof.png", proof.get(0).asText());
    }

    private AppAttachments proof(String path) {
        AppAttachments attachment = new AppAttachments();
        attachment.setFilePath(path);
        return attachment;
    }

    private void refund(String type) {
        AppGoodsOrderAfter after = new AppGoodsOrderAfter();
        after.setAfterId(19L); after.setUserId(8L); after.setOrderId(7L);
        after.setBusinessType(type); after.setStatus("0"); after.setOutOrderNo("RF-001");
        when(afters.selectAppGoodsOrderAfterByAfterId(19L)).thenReturn(after);
    }

    private AppGoodsOrder goodsOrder(long userId) {
        AppGoodsOrder order = new AppGoodsOrder();
        order.setOrderId(7L); order.setUserId(userId); order.setOrderNo("GOODS-001");
        order.setPayMoney(new BigDecimal("30.00"));
        when(goodsOrders.selectAppGoodsOrderByOrderId(7L)).thenReturn(order);
        return order;
    }

    private AppUserAddress address(long userId, String name, String phone) {
        AppUserAddress address = new AppUserAddress();
        address.setUserId(userId); address.setLinkPerson(name); address.setLinkMobile(phone);
        return address;
    }

    private JsonNode detail() {
        return json.valueToTree(controller.getInfo(19L).get("data"));
    }
}
