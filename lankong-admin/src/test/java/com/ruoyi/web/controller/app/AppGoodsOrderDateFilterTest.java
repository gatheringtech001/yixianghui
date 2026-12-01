package com.ruoyi.web.controller.app;

import com.ruoyi.system.domain.AppGoodsOrder;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.web.bind.WebDataBinder;
import static org.junit.jupiter.api.Assertions.*;

class AppGoodsOrderDateFilterTest {
    private BoundSql sql(AppGoodsOrder query) throws Exception {
        Configuration config = new Configuration();
        config.getTypeAliasRegistry().registerAlias("AppGoodsOrder", AppGoodsOrder.class);
        try (InputStream xml = getClass().getResourceAsStream("/mapper/system/AppGoodsOrderMapper.xml")) {
            assertNotNull(xml);
            new XMLMapperBuilder(xml, config, "order-date-test", config.getSqlFragments()).parse();
        }
        return config.getMappedStatement("com.ruoyi.system.mapper.AppGoodsOrderMapper.selectAppGoodsOrderList")
                .getBoundSql(query);
    }

    @Test void filtersByCreationTimeThroughTheEndOfTheSelectedDayUsingBoundParameters() throws Exception {
        AppGoodsOrder query = new AppGoodsOrder();
        query.setPayStatus("0");
        WebDataBinder binder = new WebDataBinder(query);
        binder.bind(new MutablePropertyValues()
                .add("params[createdFrom]", "2026-11-27")
                .add("params[createdThrough]", "2026-11-27"));
        assertFalse(binder.getBindingResult().hasErrors());
        assertEquals("2026-11-27", query.getParams().get("createdFrom"));
        assertEquals("2026-11-27", query.getParams().get("createdThrough"));
        BoundSql result = sql(query);
        String statement = result.getSql().replaceAll("\\s+", " ");
        assertTrue(statement.contains("appgoods.create_time >= ?"));
        assertTrue(statement.contains("appgoods.create_time < DATE_ADD(?, INTERVAL 1 DAY)"));
        List<String> parameters = result.getParameterMappings().stream()
                .map(ParameterMapping::getProperty).collect(Collectors.toList());
        assertEquals(Arrays.asList("payStatus", "params.createdFrom", "params.createdThrough"), parameters);
        assertFalse(sql(new AppGoodsOrder()).getSql().contains("DATE_ADD"));
    }
    @Test void searchesLiteralProductOrTravelNameAlongsideTheSelectedDates() throws Exception {
        AppGoodsOrder query = new AppGoodsOrder();
        WebDataBinder binder = new WebDataBinder(query);
        binder.bind(new MutablePropertyValues()
                .add("goodsName", "舞蹈%_")
                .add("params[createdFrom]", "2026-11-27")
                .add("params[createdThrough]", "2026-11-27"));
        assertFalse(binder.getBindingResult().hasErrors());
        assertEquals("舞蹈%_", query.getGoodsName());
        BoundSql result = sql(query);
        String statement = result.getSql().replaceAll("\\s+", " ");
        assertTrue(statement.contains("(LOCATE(?, goods.goods_name) > 0 OR LOCATE(?, appgoods.travel_base_name) > 0)"));
        assertFalse(statement.contains("舞蹈%_"));
        assertTrue(statement.contains("appgoods.create_time >= ?"));
        assertEquals(Arrays.asList("goodsName", "goodsName", "params.createdFrom", "params.createdThrough"),
                result.getParameterMappings().stream().map(ParameterMapping::getProperty).collect(Collectors.toList()));
        assertFalse(sql(new AppGoodsOrder()).getSql().contains("LOCATE"));
    }

}
