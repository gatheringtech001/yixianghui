package com.ruoyi.web.controller.app;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.ruoyi.system.domain.AppGoods;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import static org.junit.jupiter.api.Assertions.*;

class AppGoodsListPaginationTest
{
    @AfterEach void cleanup() {
        PageHelper.clearPage();
        RequestContextHolder.resetRequestAttributes();
    }

    private AppGoods start(String column, String direction) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("pageNum", "2");
        request.setParameter("pageSize", "10");
        if (column != null) request.setParameter("orderByColumn", column);
        if (direction != null) request.setParameter("isAsc", direction);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        AppGoods goods = new AppGoods();
        goods.getParams().put("catalogPriceDirection", "desc");
        AppGoodsListPagination.startPage(goods);
        Page<?> page = PageHelper.getLocalPage();
        assertEquals(2, page.getPageNum());
        assertEquals(10, page.getPageSize());
        assertTrue(page.getOrderBy() == null || page.getOrderBy().isEmpty());
        return goods;
    }

    @Test void controllerUsesMapperOwnedPagination() throws Exception {
        start("price", "ascending");
        PageHelper.clearPage();
        AppGoods query = new AppGoods();
        AppGoodsController controller = new AppGoodsController();
        java.util.concurrent.atomic.AtomicBoolean called = new java.util.concurrent.atomic.AtomicBoolean();
        Object service = java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { com.ruoyi.system.service.IAppGoodsService.class }, (proxy, method, args) -> {
                    assertEquals("selectAppGoodsList", method.getName());
                    assertEquals("asc", ((AppGoods) args[0]).getParams().get("catalogPriceDirection"));
                    Page<?> page = PageHelper.getLocalPage();
                    assertNotNull(page);
                    assertTrue(page.getOrderBy() == null || page.getOrderBy().isEmpty());
                    called.set(true);
                    return new Page<AppGoods>(2, 10);
                });
        java.lang.reflect.Field field = AppGoodsController.class.getDeclaredField("appGoodsService");
        field.setAccessible(true);
        field.set(controller, service);
        assertNotNull(controller.list(query));
        assertTrue(called.get());
    }

    @Test void defaultAndClearedSortKeepMapperOrder() {
        assertFalse(start("goodsId", "descending").getParams().containsKey("catalogPriceDirection"));
        assertFalse(start(null, null).getParams().containsKey("catalogPriceDirection"));
    }

    @Test void priceSupportsBothElementUiAndApiDirections() {
        assertEquals("asc", start("price", "ascending").getParams().get("catalogPriceDirection"));
        assertEquals("desc", start("price", "descending").getParams().get("catalogPriceDirection"));
        assertEquals("asc", start("price", "asc").getParams().get("catalogPriceDirection"));
        assertEquals("desc", start("price", "desc").getParams().get("catalogPriceDirection"));
    }

    @Test void rejectsUnrecognizedSortsAndClearsUntrustedParams() {
        assertFalse(start("price desc; drop table app_goods", "asc").getParams().containsKey("catalogPriceDirection"));
        assertFalse(start("price", "asc; select 1").getParams().containsKey("catalogPriceDirection"));
    }
}
