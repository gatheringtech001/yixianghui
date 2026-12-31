package com.ruoyi.system.service;

import java.math.BigDecimal;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.mapper.AppGoodsMapper;
import com.ruoyi.system.mapper.ContentStatusMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ContentStatusServiceTest
{
    private ContentStatusMapper mapper;
    private AppGoodsMapper goodsMapper;
    private ContentStatusService service;

    @BeforeEach
    void setUp()
    {
        mapper = mock(ContentStatusMapper.class);
        goodsMapper = mock(AppGoodsMapper.class);
        service = new ContentStatusService(mapper, goodsMapper);
    }

    @Test
    void onlyUpdatesStatusWhenTakingDownAnUnpricedProduct()
    {
        when(mapper.updateGoodsStatus(38L, "0", null)).thenReturn(1);

        assertEquals(1, service.updateGoods(38L, "0"));

        verify(mapper).updateGoodsStatus(38L, "0", null);
        verifyNoInteractions(goodsMapper);
    }

    @Test
    void publishesLegacyProductWithDefaultVipPrice()
    {
        AppGoods goods = new AppGoods();
        goods.setPrice(new BigDecimal("300.00"));
        when(goodsMapper.selectRetailGoodsForUpdate(38L)).thenReturn(goods);
        when(mapper.updateGoodsStatus(38L, "1", goods.getPrice())).thenReturn(1);

        assertEquals(1, service.updateGoods(38L, "1"));
        verify(mapper).updateGoodsStatus(38L, "1", goods.getPrice());
    }

    @Test
    void rejectsPublishingAnUnpricedGoodsBeforeUpdating()
    {
        when(goodsMapper.selectRetailGoodsForUpdate(38L)).thenReturn(new AppGoods());
        assertEquals("上架前请填写大于 0 的价格", assertThrows(ServiceException.class,
                () -> service.updateGoods(38L, "1")).getMessage());
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsUnsupportedStatus()
    {
        assertThrows(IllegalArgumentException.class, () -> service.updateArticle(12L, "2"));

        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsInvalidResourceId()
    {
        assertThrows(IllegalArgumentException.class, () -> service.updateAdContent(0L, "1"));

        verifyNoInteractions(mapper);
    }
}
