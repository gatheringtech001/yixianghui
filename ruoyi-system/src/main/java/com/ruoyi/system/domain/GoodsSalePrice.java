package com.ruoyi.system.domain;

import com.ruoyi.common.exception.ServiceException;
import java.math.BigDecimal;

/** Single-SKU sale prices. Retail (云南好物) keeps its regular-price checkout contract. */
public final class GoodsSalePrice {
    private static final BigDecimal MIN_PRICE = new BigDecimal("0.01");

    private GoodsSalePrice() {
    }

    public static boolean isPositive(BigDecimal price) {
        // app_goods stores currency to the cent. Never publish a sub-cent sale price.
        return price != null && price.compareTo(MIN_PRICE) >= 0;
    }

    public static BigDecimal defaultVipPrice(BigDecimal price, BigDecimal vipPrice) {
        return !isPositive(vipPrice) && isPositive(price) ? price : vipPrice;
    }

    public static void requirePublishedPrice(BigDecimal price) {
        if (!isPositive(price)) throw new ServiceException("上架前请填写大于 0 的价格");
    }

    /** A status-only publish writes the default in the same statement as the status. */
    public static BigDecimal vipPriceToBackfillOnPublication(BigDecimal price, BigDecimal vipPrice) {
        requirePublishedPrice(price);
        return isPositive(vipPrice) ? null : price;
    }

    private static BigDecimal resolve(AppGoods goods) {
        BigDecimal price = "online".equals(goods.getGoodsType())
                ? goods.getPrice() : defaultVipPrice(goods.getPrice(), goods.getVipPrice());
        return isPositive(price) ? price : null;
    }

    public static BigDecimal requireOrderUnitPrice(AppGoods goods) {
        BigDecimal price = resolve(goods);
        if (price == null) throw new ServiceException("商品价格未配置");
        return price;
    }

    /** Public response only: older course details use truthiness, so don't return negative legacy prices. */
    public static void prepareMiniProgramDetail(AppGoods goods) {
        if (goods == null || Integer.valueOf(1).equals(goods.getIsSku()) || "online".equals(goods.getGoodsType())) {
            return;
        }
        BigDecimal effective = resolve(goods);
        goods.setVipPrice(effective);
        if (!"education".equals(goods.getGoodsType())) {
            // Legacy single-SKU detail and confirmation read price, not vipPrice.
            goods.setPrice(effective);
        } else if (!isPositive(goods.getPrice())) {
            goods.setPrice(null);
        }
    }
}
