package com.ruoyi.web.controller.app;

import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.domain.AppUserAddress;
import com.ruoyi.system.service.IAppGoodsOrderService;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Cell;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GoodsOrderExportWorkbookTest {
    @Test void rosterContainsEveryFieldShownInTheOrderDetails() throws Exception {
        AppGoodsOrder query = new AppGoodsOrder();
        IAppGoodsOrderService orders = orders(query);
        AppOrderRosterExportController controller = new AppOrderRosterExportController();
        ReflectionTestUtils.setField(controller, "goodsOrders", orders);
        ReflectionTestUtils.setField(controller, "goodsOrderExport", exportWithSavedProfile());
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.goods(response, query);
        try (Workbook wb = workbook(response)) {
            Map<String, String> cells = cells(wb);
            assertEquals("合成课程", cells.get("报名项目"));
            assertEquals("合成联系人", cells.get("订单联系人"));
            assertEquals("013800000001", cells.get("联系电话"));
            assertEquals("合成昵称", cells.get("小程序昵称"));
            assertEquals("13900000001", cells.get("账号手机号"));
            assertEquals("已支付", cells.get("订单状态"));
            assertEquals("合成备注", cells.get("备注"));
            assertTrue(cells.get("下单时间").contains(":"));
            assertTrue(cells.get("付款时间").contains(":"));
        }
        verify(orders).selectAppGoodsOrderList(query);
    }

    @Test void fullExportKeepsExistingColumnsAndAddsDetailFields() throws Exception {
        AppGoodsOrder query = new AppGoodsOrder();
        AppGoodsOrderController controller = new AppGoodsOrderController();
        ReflectionTestUtils.setField(controller, "appGoodsOrderService", orders(query));
        ReflectionTestUtils.setField(controller, "goodsOrderExport", exportWithSavedProfile());
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.export(response, query);
        try (Workbook wb = workbook(response)) {
            Map<String, String> cells = cells(wb);
            assertTrue(cells.containsKey("商品ID"));
            assertEquals("合成课程", cells.get("商品名称"));
            assertEquals("合成联系人", cells.get("联系人姓名"));
            assertEquals("013800000001", cells.get("联系人电话"));
            assertEquals("合成昵称", cells.get("小程序昵称"));
            assertEquals("13900000001", cells.get("账号手机号"));
            assertEquals("合成备注", cells.get("备注"));
            assertTrue(cells.get("下单时间").contains(":"));
            assertTrue(cells.get("支付时间").contains(":"));
        }
    }

    private static IAppGoodsOrderService orders(AppGoodsOrder query) {
        AppGoodsOrder order = new AppGoodsOrder();
        order.setOrderId(42L);
        order.setGoodsId(4L);
        order.setGoodsName("合成课程");
        order.setOrderNo("SYNTHETIC-E2E");
        order.setRemark("合成备注");
        order.setStatus("1");
        order.setPayStatus("1");
        order.setMoneyPayable(new BigDecimal("300.00"));
        order.setCreateTime(new Date(1796085042000L));
        order.setPayTime(new Date(1796085123000L));
        AppUserAddress address = new AppUserAddress();
        address.setLinkPerson("合成联系人");
        address.setLinkMobile("013800000001");
        order.setAddressInfo(address);
        IAppGoodsOrderService orders = mock(IAppGoodsOrderService.class);
        when(orders.selectAppGoodsOrderList(query)).thenReturn(Collections.singletonList(order));
        return orders;
    }

    @Test void accountOnlyOrdersExportTheSavedNicknameAndCompletePhone() {
        AppGoodsOrder order = new AppGoodsOrder();
        order.setContactPhone("138****0000");
        GoodsOrderExport.RosterRow row = AppOrderRosterExportController.goodsRow(order,
                new GoodsOrderExport.Contact("合成昵称", "13900000001", null, null));
        assertEquals("合成昵称", row.nickname);
        assertEquals("13900000001", row.buyerPhone);
        assertNull(row.orderContact);
        assertNull(row.phone);
    }

    private static GoodsOrderExport exportWithSavedProfile() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("order_id")).thenReturn(42L);
        when(rs.getString("nick_name")).thenReturn("　合成昵称 ");
        when(rs.getString("phonenumber")).thenReturn("13900000001");
        when(rs.getString("address_name")).thenReturn("合成联系人");
        when(rs.getString("address_phone")).thenReturn("013800000001");
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doAnswer(call -> {
            RowCallbackHandler handler = call.getArgument(1);
            handler.processRow(rs);
            return null;
        }).when(jdbc).query(any(PreparedStatementCreator.class), any(RowCallbackHandler.class));
        return new GoodsOrderExport(jdbc);
    }

    private static Workbook workbook(MockHttpServletResponse response) throws Exception {
        return WorkbookFactory.create(new ByteArrayInputStream(response.getContentAsByteArray()));
    }

    private static Map<String, String> cells(Workbook wb) {
        Row headers = wb.getSheetAt(0).getRow(0);
        Row data = wb.getSheetAt(0).getRow(1);
        Map<String, String> values = new LinkedHashMap<>();
        for (Cell header : headers) {
            Cell cell = data.getCell(header.getColumnIndex());
            assertEquals(null, values.put(header.getStringCellValue(), cell == null ? "" : cell.toString()),
                    "duplicate header");
        }
        return values;
    }
}
