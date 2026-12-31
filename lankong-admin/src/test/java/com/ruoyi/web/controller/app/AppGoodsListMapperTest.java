package com.ruoyi.web.controller.app;

import com.ruoyi.system.domain.AppGoods;
import java.io.InputStream;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AppGoodsListMapperTest
{
    private String sql(String direction) throws Exception {
        Configuration config = new Configuration();
        config.getTypeAliasRegistry().registerAlias("AppGoods", AppGoods.class);
        try (InputStream xml = getClass().getResourceAsStream("/mapper/system/AppGoodsMapper.xml")) {
            assertNotNull(xml);
            new XMLMapperBuilder(xml, config, "goods-list-sort-test", config.getSqlFragments()).parse();
        }
        AppGoods goods = new AppGoods();
        if (direction != null) goods.getParams().put("catalogPriceDirection", direction);
        return config.getMappedStatement("com.ruoyi.system.mapper.AppGoodsMapper.selectAppGoodsList")
                .getBoundSql(goods).getSql().replaceAll("\\s+", " ").trim().toLowerCase();
    }

    @Test void mapperOwnsAllowlistedPriceSorting() throws Exception {
        assertTrue(sql("asc").endsWith("order by g.price asc, g.goods_id desc"));
        assertTrue(sql("desc").endsWith("order by g.price desc, g.goods_id desc"));
    }

    @Test void unknownOrMissingDirectionRetainsExistingCatalogOrdering() throws Exception {
        String defaultSql = sql(null);
        assertTrue(defaultSql.contains("over () = 0"));
        assertTrue(defaultSql.contains("using gbk"));
        assertTrue(defaultSql.endsWith("g.goods_id desc"));
        assertEquals(defaultSql, sql("asc; drop table app_goods"));
    }

    @Test void keywordSearchPreservesDisplayedTravelLabelMatchingAlongsideCatalogOrder() throws Exception {
        Configuration config = new Configuration();
        config.getTypeAliasRegistry().registerAlias("AppGoods", AppGoods.class);
        try (InputStream xml = getClass().getResourceAsStream("/mapper/system/AppGoodsMapper.xml")) {
            assertNotNull(xml);
            new XMLMapperBuilder(xml, config, "goods-list-keyword-test", config.getSqlFragments()).parse();
        }
        AppGoods goods = new AppGoods();
        goods.setGoodsName("避暑");
        String querySql = config.getMappedStatement("com.ruoyi.system.mapper.AppGoodsMapper.selectAppGoodsList")
                .getBoundSql(goods).getSql().replaceAll("\\s+", " ").trim().toLowerCase();
        assertTrue(querySql.contains("$.travelbase.v"));
        assertTrue(querySql.contains("as paid_signup_count"));
        assertTrue(querySql.contains("over () = 0"));
    }
}
