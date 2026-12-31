package com.ruoyi.system.service;

import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.domain.GoodsSalePrice;
import com.ruoyi.system.mapper.AppGoodsMapper;
import com.ruoyi.system.mapper.ContentStatusMapper;

/**
 * Minimal mutation surface for content service accounts.
 */
@Service
public class ContentStatusService
{
    private final ContentStatusMapper mapper;
    private final AppGoodsMapper goodsMapper;

    public ContentStatusService(ContentStatusMapper mapper, AppGoodsMapper goodsMapper)
    {
        this.mapper = mapper;
        this.goodsMapper = goodsMapper;
    }

    @Transactional
    public int updateGoods(Long id, String status)
    {
        validate(id, status);
        BigDecimal vipPriceToBackfill = null;
        if ("1".equals(status)) {
            AppGoods goods = goodsMapper.selectRetailGoodsForUpdate(id);
            if (goods == null) return 0;
            if (!Integer.valueOf(1).equals(goods.getIsSku())) {
                vipPriceToBackfill = GoodsSalePrice.vipPriceToBackfillOnPublication(goods.getPrice(), goods.getVipPrice());
            }
        }
        return mapper.updateGoodsStatus(id, status, vipPriceToBackfill);
    }

    public int updateActivity(Long id, String status)
    {
        validate(id, status);
        return mapper.updateActivityStatus(id, status);
    }

    public int updateArticle(Long id, String status)
    {
        validate(id, status);
        return mapper.updateArticleStatus(id, status);
    }

    public int updateAdPosition(Long id, String status)
    {
        validate(id, status);
        return mapper.updateAdPositionStatus(id, status);
    }

    public int updateAdContent(Long id, String status)
    {
        validate(id, status);
        return mapper.updateAdContentStatus(id, status);
    }

    private void validate(Long id, String status)
    {
        if (id == null || id <= 0)
        {
            throw new IllegalArgumentException("资源ID必须为正整数");
        }
        if (!StringUtils.equalsAny(status, "0", "1"))
        {
            throw new IllegalArgumentException("状态只允许为0或1");
        }
    }
}
