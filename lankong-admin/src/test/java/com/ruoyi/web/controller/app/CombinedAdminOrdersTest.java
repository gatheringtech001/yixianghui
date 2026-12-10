package com.ruoyi.web.controller.app;

import com.ruoyi.framework.web.service.PermissionService;
import com.ruoyi.system.domain.AdminOrderListRow;
import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.mapper.AppGoodsOrderMapper;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CombinedAdminOrdersTest {
    private Configuration config;

    @BeforeEach void parseMapper() throws Exception {
        config = new Configuration();
        config.getTypeAliasRegistry().registerAlias(AppGoodsOrder.class);
        String resource = "mapper/system/AppGoodsOrderMapper.xml";
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input);
            new XMLMapperBuilder(input, config, resource, config.getSqlFragments()).parse();
        }
    }

    private BoundSql sql(String method, AppGoodsOrder filter) {
        return config.getMappedStatement(AppGoodsOrderMapper.class.getName() + "." + method).getBoundSql(filter);
    }

    @Test void allOrdersAreJoinedBeforeStablePagingWithBothSourcesAndSharedFilters() {
        AppGoodsOrder filter = new AppGoodsOrder();
        filter.setGoodsName("合成");
        filter.setPayStatus("0");
        filter.getParams().put("createdFrom", "2026-11-25");
        filter.getParams().put("createdThrough", "2026-11-27");
        BoundSql result = sql("selectCombinedAdminOrderList", filter);
        String statement = result.getSql().replaceAll("\\s+", " ");
        assertTrue(statement.contains("UNION ALL"));
        assertTrue(statement.contains("from app_goods_order"));
        assertTrue(statement.contains("from app_activity_order"));
        assertTrue(statement.contains("order by create_time desc, order_source, order_id desc"));
        List<String> placeholders = result.getParameterMappings().stream()
                .map(ParameterMapping::getProperty).collect(Collectors.toList());
        for (String shared : Arrays.asList("goodsName", "payStatus", "params.createdFrom", "params.createdThrough")) {
            assertTrue(placeholders.stream().filter(shared::equals).count() >= 2, shared);
        }
    }

    @Test void activityOnlyAndGoodsOnlyNeverReadTheOtherSource() {
        AppGoodsOrder filter = new AppGoodsOrder();
        filter.getParams().put("activityOnly", true);
        String activity = sql("selectCombinedAdminOrderList", filter).getSql();
        assertTrue(activity.contains("from app_activity_order"));
        assertFalse(activity.contains("from app_goods_order"));
        assertFalse(activity.contains("UNION ALL"));
        String goods = sql("selectAppGoodsOrderList", filter).getSql();
        assertTrue(goods.contains("from app_goods_order"));
        assertFalse(goods.contains("from app_activity_order"));
    }

    @Test void goodsOnlyFiltersDoNotLeakUnmatchedActivityOrdersIntoTheResult() {
        AppGoodsOrder filter = new AppGoodsOrder();
        filter.setCategoryId(63L);
        assertTrue(sql("selectCombinedAdminOrderList", filter).getSql().contains("and 1 = 0"));
        filter.setCategoryId(null);
        filter.setIsComment(0);
        assertTrue(sql("selectCombinedAdminOrderList", filter).getSql().contains("and 1 = 0"));
    }

    @Test void bindsOnlySupportedSharedFiltersAndKeepsModeAtTheControllerBoundary() throws Exception {
        AppGoodsOrderMapper orders = mock(AppGoodsOrderMapper.class);
        AdminMiniProgramNicknames nicknames = mock(AdminMiniProgramNicknames.class);
        AtomicReference<AppGoodsOrder> captured = new AtomicReference<>();
        when(orders.selectCombinedAdminOrderList(any())).thenAnswer(call -> {
            captured.set(call.getArgument(0));
            return Collections.emptyList();
        });
        CombinedAdminOrdersController controller = new CombinedAdminOrdersController(orders, nicknames,
                mock(GoodsOrderExport.class), mock(PermissionService.class));
        MockMvcBuilders.standaloneSetup(controller).build().perform(get("/system/app_goods_order/combined/list")
                .param("activityOnly", "true").param("params[activityOnly]", "false")
                .param("params[createdFrom]", "2026-11-25").param("params[createdThrough]", "2026-11-27")
                .param("goodsName", "合成活动").param("businessType", "unused")).andExpect(status().isOk());
        AppGoodsOrder filter = captured.get();
        assertEquals(true, filter.getParams().get("activityOnly"));
        assertEquals("2026-11-25", filter.getParams().get("createdFrom"));
        assertEquals("2026-11-27", filter.getParams().get("createdThrough"));
        assertEquals("合成活动", filter.getGoodsName());
        assertNull(filter.getBusinessType());
    }

    @Test void refusesExportBeforeReadingWhenEitherRequiredExportPermissionIsMissing() {
        AppGoodsOrderMapper orders = mock(AppGoodsOrderMapper.class);
        PermissionService permissions = mock(PermissionService.class);
        CombinedAdminOrdersController controller = new CombinedAdminOrdersController(orders,
                mock(AdminMiniProgramNicknames.class), mock(GoodsOrderExport.class), permissions);
        when(permissions.hasPermi("system:app_goods_order:export")).thenReturn(true);
        assertThrows(AccessDeniedException.class, () -> controller.full(
                new MockHttpServletResponse(), new AppGoodsOrder(), false));
        assertThrows(AccessDeniedException.class, () -> controller.roster(
                new MockHttpServletResponse(), new AppGoodsOrder(), true));
        when(permissions.hasPermi("system:app_activity_order:export")).thenReturn(true);
        when(permissions.hasPermi("system:app_goods_order:export")).thenReturn(false);
        assertThrows(AccessDeniedException.class, () -> controller.roster(
                new MockHttpServletResponse(), new AppGoodsOrder(), false));
        verifyNoInteractions(orders);
    }

    @Test void combinedWorkbookKeepsActivityAndGoodsContactsSeparateEvenWithSameId() throws Exception {
        AppGoodsOrderMapper orders = mock(AppGoodsOrderMapper.class);
        PermissionService permissions = mock(PermissionService.class);
        GoodsOrderExport export = mock(GoodsOrderExport.class);
        CombinedAdminOrdersController controller = new CombinedAdminOrdersController(orders,
                mock(AdminMiniProgramNicknames.class), export, permissions);
        AdminOrderListRow activity = sample("activity", "合成活动", "合成报名人", "013000000001");
        AdminOrderListRow goods = sample("goods", "合成课程", "合成学员", "013000000002");
        List<AdminOrderListRow> mixed = Arrays.asList(activity, goods);
        when(orders.selectCombinedAdminOrderList(any())).thenReturn(mixed);
        when(permissions.hasPermi(anyString())).thenReturn(true);
        when(export.contactsBySource(mixed)).thenReturn(order -> order == activity
                ? new GoodsOrderExport.Contact("活动昵称", "013900000001", null, null)
                : new GoodsOrderExport.Contact("课程昵称", "013900000002", null, null));
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.roster(response, new AppGoodsOrder(), false);
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            Map<String, String> first = row(wb, 1);
            Map<String, String> second = row(wb, 2);
            assertEquals("聚会活动", first.get("业务"));
            assertEquals("合成活动", first.get("报名项目"));
            assertEquals("合成报名人", first.get("订单联系人"));
            assertEquals("013000000001", first.get("联系电话"));
            assertEquals("013900000001", first.get("账号手机号"));
            assertEquals("活动昵称", first.get("小程序昵称"));
            assertEquals("未付款", first.get("付款状态"));
            assertEquals("合成课程", second.get("报名项目"));
            assertEquals("013900000002", second.get("账号手机号"));
        }
    }

    private static AdminOrderListRow sample(String source, String title, String name, String phone) {
        AdminOrderListRow row = new AdminOrderListRow();
        row.setOrderId(7L); // overlapping primary keys are valid across sources
        row.setOrderSource(source);
        row.setGoodsName(title);
        row.setContactName(name);
        row.setContactPhone(phone);
        row.setPayStatus("0");
        row.setStatus("0");
        return row;
    }

    private static Map<String, String> row(Workbook wb, int index) {
        Map<String, String> cells = new HashMap<>();
        Row data = wb.getSheetAt(0).getRow(index);
        for (Cell header : wb.getSheetAt(0).getRow(0)) {
            cells.put(header.getStringCellValue(), data.getCell(header.getColumnIndex()).toString());
        }
        return cells;
    }
}
