package com.ruoyi.web.controller.app;

import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.service.IAppGoodsCategoryService;
import com.ruoyi.system.service.IAppGoodsService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AppIndexControllerPaginationTest
{
    @Test
    void miniProgramCourseDetailsUseTheSameFallbackAsCheckout() {
        IAppGoodsService goodsService = mock(IAppGoodsService.class);
        AppIndexController controller = new AppIndexController();
        ReflectionTestUtils.setField(controller, "goodsService", goodsService);
        AppGoods course = new AppGoods();
        course.setGoodsId(77L);
        course.setGoodsType("education");
        course.setIsSku(0);
        course.setPrice(new BigDecimal("300.00"));
        course.setVipPrice(new BigDecimal("-1.00"));
        when(goodsService.selectAppGoodsByGoodsId(77L)).thenReturn(course);

        AppGoods response = (AppGoods) controller.goodsInfo(77L).get("data");
        assertEquals(new BigDecimal("300.00"), response.getVipPrice());
        assertEquals(new BigDecimal("300.00"), response.getPrice());
    }

    @Test
    void miniProgramLegacySingleSkuProjectsThePriceReadByItsSharedCheckout() {
        IAppGoodsService goodsService = mock(IAppGoodsService.class);
        AppIndexController controller = new AppIndexController();
        ReflectionTestUtils.setField(controller, "goodsService", goodsService);
        AppGoods goods = new AppGoods();
        goods.setGoodsType("offline");
        goods.setIsSku(0);
        goods.setPrice(new BigDecimal("300.00"));
        goods.setVipPrice(new BigDecimal("280.00"));
        when(goodsService.selectAppGoodsByGoodsId(77L)).thenReturn(goods);
        assertEquals(new BigDecimal("280.00"), ((AppGoods) controller.goodsInfo(77L).get("data")).getPrice());

        goods.setGoodsType("online");
        goods.setPrice(new BigDecimal("300.00"));
        assertEquals(new BigDecimal("300.00"), ((AppGoods) controller.goodsInfo(77L).get("data")).getPrice());
    }

    @Test
    void returnsTheCompleteCategoryTreeWithoutConsumingPagination()
    {
        IAppGoodsCategoryService categoryService = mock(IAppGoodsCategoryService.class);
        IAppGoodsService goodsService = mock(IAppGoodsService.class);
        AppIndexController controller = new AppIndexController()
        {
            @Override
            protected void startPage()
            {
                throw new AssertionError("完整商品栏目不应启动分页");
            }
        };
        ReflectionTestUtils.setField(controller, "goodsCategoryService", categoryService);
        ReflectionTestUtils.setField(controller, "goodsService", goodsService);
        when(categoryService.selectAppGoodsCategoryAllIdsById(33L)).thenAnswer(invocation -> {
            return "33,66,67";
        });
        when(goodsService.selectAppGoodsList(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
            return Collections.emptyList();
        });
        AppGoods query = new AppGoods();
        query.setCategoryId(33L);

        controller.queryGoodsList(query);
    }
}
