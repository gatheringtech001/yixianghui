package com.ruoyi.system.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInterceptor;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.domain.AppGoodsRelated;
import com.ruoyi.system.domain.AppGoodsEducationExt;
import com.ruoyi.system.domain.AppGoodsSku;
import com.ruoyi.system.domain.AppGoodsSkuOption;
import com.ruoyi.system.mapper.AppGoodsMapper;
import com.ruoyi.system.mapper.AppGoodsEducationExtMapper;
import com.ruoyi.system.mapper.AppGoodsRelatedMapper;
import com.ruoyi.system.mapper.AppGoodsSkuMapper;
import com.ruoyi.system.mapper.AppGoodsSkuOptionMapper;
import com.ruoyi.system.mapper.ContentStatusMapper;
import com.ruoyi.system.mapper.TalentCenterResourceMapper;
import com.ruoyi.system.service.ContentStatusService;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;

class TravelSkuEditorDatabaseTest {
    private JdbcTemplate jdbc;
    private AppGoodsServiceImpl service;
    private SqlSessionTemplate session;

    @BeforeEach void syntheticDatabase() throws Exception {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("create table app_goods(goods_id bigint auto_increment primary key, category_id bigint,"
                + "category_ids varchar, dept_id bigint, goods_name varchar, goods_cover varchar, goods_images varchar,"
                + "description varchar, tags varchar, price decimal(10,2), vip_price decimal(10,2), unit varchar,"
                + "specifications varchar, stock bigint, goods_type varchar, is_top int, is_hot int, attr_ids varchar,"
                + "attr_values varchar, is_sku int, award_type varchar, award_parent_ratio double,"
                + "award_grand_parent_ratio double, award_golden double, content varchar, express_fee double,"
                + "weight double, view_count bigint, sale_count bigint, create_time timestamp, update_time timestamp, status varchar)");
        jdbc.execute("create table app_goods_related(id bigint auto_increment primary key, goods_id bigint, section_id varchar,"
                + "section_name varchar, content varchar, sort_order int, min_content_length int, create_time timestamp)");
        jdbc.execute("create table app_goods_sku(sku_id bigint auto_increment primary key, goods_id bigint, sku_name varchar,"
                + "sku_type varchar, sku_code varchar, par_sku_id bigint default 0, sort_order int, status varchar,"
                + "valid_time timestamp, invalid_time timestamp, create_time timestamp, stock int, stock_unit varchar,"
                + "sale_num int, price double)");
        jdbc.execute("create table app_goods_sku_option(option_id bigint auto_increment primary key, goods_id bigint,"
                + "sku_id bigint, option_name varchar, option_param varchar, create_time timestamp, status varchar,"
                + "option_type varchar, option_value varchar, option_value_unit varchar, option_sort int, sku_seq_no int)");
        jdbc.execute("create table app_goods_education_ext(ext_id bigint auto_increment primary key, goods_id bigint unique,"
                + "course_time varchar, course_place varchar, teacher_name varchar, lesson_count int, class_size_max int,"
                + "class_size_min int, start_date date, signup_start date, signup_end date, signup_closed boolean default false,"
                + "material_note varchar, consult_phone varchar, create_time timestamp, update_time timestamp)");
        jdbc.execute("create table app_goods_order_detail(sku_id bigint, self_sku_id bigint)");
        jdbc.execute("create table app_goods_order(goods_id bigint, goods_count bigint, pay_status varchar, status varchar)");
        jdbc.execute("create table sys_dept(dept_id bigint primary key, dept_name varchar)");
        jdbc.update("insert into app_goods(goods_id, goods_type, goods_name, price)"
                + " values(7,'hotel','测试基地',70),(8,'online','测试商品',30),(9,'hotel','未配置概况',90)");

        Configuration config = new Configuration();
        config.addInterceptor(new PageInterceptor());
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(ds);
        factory.setConfiguration(config);
        factory.setTypeAliasesPackage("com.ruoyi.system.domain");
        factory.setMapperLocations(Arrays.stream(new String[]{"AppGoods", "AppGoodsSku", "AppGoodsSkuOption",
                        "AppGoodsRelated", "AppGoodsEducationExt", "ContentStatus", "TalentCenterResource"})
                .map(name -> new ClassPathResource("mapper/system/" + name + "Mapper.xml")).toArray(ClassPathResource[]::new));
        session = new SqlSessionTemplate(factory.getObject());
        service = new AppGoodsServiceImpl();
        ReflectionTestUtils.setField(service, "appGoodsMapper", session.getMapper(AppGoodsMapper.class));
        ReflectionTestUtils.setField(service, "appGoodsSkuMapper", session.getMapper(AppGoodsSkuMapper.class));
        ReflectionTestUtils.setField(service, "appGoodsRelatedMapper", session.getMapper(AppGoodsRelatedMapper.class));
        ReflectionTestUtils.setField(service, "appGoodsSkuOptionMapper", session.getMapper(AppGoodsSkuOptionMapper.class));
        ReflectionTestUtils.setField(service, "appGoodsEducationExtMapper", session.getMapper(AppGoodsEducationExtMapper.class));
    }

    @Test void newCourseWritesFallbackVipPriceAndPreservesExplicitVipPrice() {
        AppGoods goods = course();
        goods.setPrice(new BigDecimal("300.00"));
        service.insertAppGoods(goods);
        assertEquals(goods.getPrice(), service.selectAppGoodsByGoodsId(goods.getGoodsId()).getVipPrice());

        AppGoods explicit = course();
        explicit.setPrice(new BigDecimal("300.00"));
        explicit.setVipPrice(new BigDecimal("280.00"));
        service.insertAppGoods(explicit);
        assertEquals(explicit.getVipPrice(), service.selectAppGoodsByGoodsId(explicit.getGoodsId()).getVipPrice());
    }

    @Test void updatingCourseResolvesLegacyVipPriceAndUsesPersistedValuesForPartialUpdates() {
        jdbc.update("insert into app_goods(goods_id, goods_type, is_sku, status, price)"
                + " values(30,'education',0,'1',300)");
        AppGoods partial = new AppGoods();
        partial.setGoodsId(30L);
        partial.setGoodsName("课程新名称");
        service.updateAppGoods(partial);
        assertEquals(new BigDecimal("300.00"), service.selectAppGoodsByGoodsId(30L).getVipPrice());

        partial.setPrice(new BigDecimal("320.00"));
        partial.setVipPrice(BigDecimal.ZERO);
        service.updateAppGoods(partial);
        assertEquals(new BigDecimal("320.00"), service.selectAppGoodsByGoodsId(30L).getVipPrice());

        partial.setVipPrice(new BigDecimal("270.00"));
        service.updateAppGoods(partial);
        partial.setPrice(new BigDecimal("340.00"));
        partial.setVipPrice(null); // update omitted VIP; do not overwrite a stored custom price
        service.updateAppGoods(partial);
        assertEquals(new BigDecimal("270.00"), service.selectAppGoodsByGoodsId(30L).getVipPrice());
    }

    @Test void emptyPriceCannotPublishOnInsertOrPartialUpdate() {
        AppGoods goods = course();
        goods.setStatus("1");
        assertEquals("上架前请填写大于 0 的价格", assertThrows(ServiceException.class,
                () -> service.insertAppGoods(goods)).getMessage());
        assertNull(goods.getGoodsId());

        goods.setStatus("0");
        service.insertAppGoods(goods);
        AppGoods publish = new AppGoods();
        publish.setGoodsId(goods.getGoodsId());
        publish.setStatus("1");
        assertEquals("上架前请填写大于 0 的价格", assertThrows(ServiceException.class,
                () -> service.updateAppGoods(publish)).getMessage());
        assertEquals("0", service.selectAppGoodsByGoodsId(goods.getGoodsId()).getStatus());
    }

    private AppGoods course() {
        AppGoods goods = new AppGoods();
        goods.setGoodsType("education");
        goods.setGoodsName("合成课程");
        goods.setIsSku(0);
        goods.setStatus("0");
        goods.setEducationExt(new AppGoodsEducationExt());
        return goods;
    }

    @Test void statusMappersWriteDefaultVipPriceWithoutBreakingCompareAndSet() {
        jdbc.update("insert into app_goods(goods_id, goods_type, is_sku, status, price)"
                + " values(30,'education',0,'0',300)");
        ContentStatusService content = new ContentStatusService(session.getMapper(ContentStatusMapper.class),
                session.getMapper(AppGoodsMapper.class));
        assertEquals(1, content.updateGoods(30L, "1"));
        assertEquals(new BigDecimal("300.00"), service.selectAppGoodsByGoodsId(30L).getVipPrice());

        TalentCenterResourceMapper talent = session.getMapper(TalentCenterResourceMapper.class);
        assertEquals(0, talent.updateGoodsStatus(30L, "0", "1", new BigDecimal("200.00")));
        assertEquals(1, talent.updateGoodsStatus(30L, "1", "0", null));
        assertEquals(new BigDecimal("300.00"), service.selectAppGoodsByGoodsId(30L).getVipPrice());
        jdbc.update("update app_goods set vip_price=null where goods_id=30");
        assertEquals(1, talent.updateGoodsStatus(30L, "0", "1", new BigDecimal("300.00")));
        assertEquals(new BigDecimal("300.00"), service.selectAppGoodsByGoodsId(30L).getVipPrice());
    }

    @Test void updatePersistsExplicitRanksAndZeroInventory() {
        jdbc.update("insert into app_goods_sku(sku_id,goods_id,sku_name,sku_type,par_sku_id,stock,sort_order)"
                + " values(11,7,'旧房型','200',0,0,1)");
        AppGoods draft = hotel();
        AppGoodsSku existing = sku("改名房型", "200", 4, 0);
        existing.setSkuId(11L);
        existing.setPrice(188.5);
        existing.setStockUnit("间");
        existing.setStatus("0");
        AppGoodsSku meal = sku("供餐", "201", 2, 999);
        AppGoodsSku room = sku("新房型", "200", 3, 999);
        room.setTmpSkuId("temp_room");
        AppGoodsSku pkg = sku("套餐", "202", 5, 999);
        pkg.setTmpParSkuId("temp_room");
        AppGoodsSkuOption price = new AppGoodsSkuOption();
        price.setOptionName("套餐价");
        price.setOptionType("302");
        price.setOptionValue("123");
        pkg.setOptions(Collections.singletonList(price));
        // A temporary child may be submitted before its parent; persistence order isn't display order.
        draft.setOptionList(Arrays.asList(pkg, meal, room, existing));
        service.updateAppGoods(draft);
        List<AppGoodsSku> reopened = service.selectAppGoodsByGoodsId(7L).getOptionList();
        assertEquals(Arrays.asList("供餐", "新房型", "改名房型", "套餐"), names(reopened));
        assertEquals(0, reopened.get(2).getStock());
        assertEquals(188.5, reopened.get(2).getPrice());
        assertEquals("间", reopened.get(2).getStockUnit());
        assertEquals("0", reopened.get(2).getStatus());
        assertEquals(999, reopened.get(0).getStock());
        assertEquals(reopened.get(1).getSkuId().toString(), reopened.get(3).getParSkuId());
        assertEquals("123", reopened.get(3).getOptions().get(0).getOptionValue());
    }

    @Test void insertUsesSubmittedRankAndOnlyFillsMissingRank() {
        AppGoods draft = hotel();
        draft.setGoodsId(null);
        draft.setOptionList(Arrays.asList(sku("供餐", "201", null, 999), sku("房型", "200", 9, 999)));
        service.insertAppGoods(draft);
        List<AppGoodsSku> reopened = service.selectAppGoodsByGoodsId(draft.getGoodsId()).getOptionList();
        assertEquals(Arrays.asList("供餐", "房型"), names(reopened));
        assertEquals(Arrays.asList(1, 9), reopened.stream().map(AppGoodsSku::getSortOrder).collect(Collectors.toList()));
    }

    @Test void validityCanBeClearedExplicitlyWithoutTouchingTheOtherDate() {
        jdbc.update("insert into app_goods_sku(sku_id,goods_id,sku_name,sku_type,sort_order,valid_time,invalid_time)"
                + " values(11,7,'房型','200',1,'2026-03-01 10:00:00','2027-03-09 11:00:00')");
        AppGoods draft = hotel();
        AppGoodsSku room = new AppGoodsSku();
        room.setSkuId(11L);
        room.getParams().put("clearValidTime", true);
        draft.setOptionList(Collections.singletonList(room));
        service.updateAppGoods(draft);
        AppGoodsSku reopened = service.selectAppGoodsByGoodsId(7L).getOptionList().get(0);
        assertNull(reopened.getValidTime());
        assertNotNull(reopened.getInvalidTime());
    }

    @Test void deletionIsExplicitAndKeepsBothKindsOfHistoricalReference() throws Exception {
        jdbc.update("insert into app_goods_sku(sku_id,goods_id,sku_name,sku_type,stock,sort_order,status)"
                + " values(11,7,'房型','200',0,1,'1'),(12,7,'供餐','201',3,2,'1'),"
                + "(13,7,'无订单','200',1,3,'1'),(14,8,'其他商品规格','200',1,4,'1')");
        jdbc.update("insert into app_goods_order_detail(sku_id,self_sku_id) values(11,12)");
        jdbc.update("insert into app_goods_sku_option(goods_id,sku_id,option_name)"
                + " values(7,11,'历史套餐选项'),(7,13,'待删除选项')");
        ObjectMapper json = new ObjectMapper();
        service.updateAppGoods(json.readValue("{\"goodsId\":7,\"goodsName\":\"更新名称\"}", AppGoods.class));
        service.updateAppGoods(json.readValue("{\"goodsId\":7,\"goodsType\":\"hotel\",\"optionList\":[]}", AppGoods.class));
        assertEquals(3, service.selectAppGoodsByGoodsId(7L).getOptionList().size());

        service.updateAppGoods(json.readValue(
                "{\"goodsId\":7,\"goodsType\":\"hotel\",\"optionList\":[],\"removedSkuIds\":[11,12,13,14]}", AppGoods.class));
        List<AppGoodsSku> reopened = service.selectAppGoodsByGoodsId(7L).getOptionList();
        assertEquals(Arrays.asList("房型", "供餐"), names(reopened));
        assertTrue(reopened.stream().allMatch(sku -> "0".equals(sku.getStatus())));
        assertEquals(0, reopened.get(0).getStock());
        assertEquals("历史套餐选项", reopened.get(0).getOptions().get(0).getOptionName());
        assertEquals(0, jdbc.queryForObject("select count(*) from app_goods_sku_option where sku_id=13", Integer.class));
        assertEquals(1, service.selectAppGoodsByGoodsId(8L).getOptionList().size());
    }

    @Test void listProjectionKeepsOneRowPerGoodsAndDoesNotChangePricePagination() {
        jdbc.update("insert into app_goods_related(id,goods_id,section_id,section_name,content,sort_order)"
                + " values(12,7,'overview','基地概况','后插入同序段',1),(11,7,'overview','基地概况','所选概况',1),"
                + "(10,7,'policy','入住政策','非概况',0),(13,8,'overview','基地概况','非旅居',1)");
        AppGoods query = new AppGoods();
        query.getParams().put("catalogPriceDirection", "asc");
        PageHelper.startPage(1, 2);
        List<AppGoods> page = service.selectAppGoodsList(query);
        assertEquals(3L, ((Page<?>) page).getTotal());
        assertEquals(Arrays.asList(8L, 7L), page.stream().map(AppGoods::getGoodsId).collect(Collectors.toList()));
        assertTrue(page.get(0).getFeatures().isEmpty());
        assertEquals(1, page.get(1).getFeatures().size());
        assertEquals("所选概况", page.get(1).getFeatures().get(0).getContent());
        AppGoods descQuery = new AppGoods();
        descQuery.getParams().put("catalogPriceDirection", "desc");
        List<AppGoods> descPage = service.selectAppGoodsList(descQuery);
        assertEquals(3, descPage.size());
        assertTrue(descPage.stream().filter(g -> g.getGoodsId() == 8L).findFirst().get().getFeatures().isEmpty());
        assertEquals(3, service.selectAppGoodsByGoodsId(7L).getFeatures().size());
    }

    @Test void removingAReferencedPackageCannotOrphanItFromItsRoom() throws Exception {
        jdbc.update("insert into app_goods_sku(sku_id,goods_id,sku_name,sku_type,par_sku_id,sort_order,status)"
                + " values(11,7,'旧房型','200',0,1,'1'),(21,7,'历史套餐','202',11,2,'1')");
        jdbc.update("insert into app_goods_order_detail(sku_id) values(21)");
        service.updateAppGoods(new ObjectMapper().readValue(
                "{\"goodsId\":7,\"goodsType\":\"hotel\",\"optionList\":[],\"removedSkuIds\":[21,11]}", AppGoods.class));
        List<AppGoodsSku> reopened = service.selectAppGoodsByGoodsId(7L).getOptionList();
        assertEquals(Arrays.asList("旧房型", "历史套餐"), names(reopened));
        assertEquals("11", reopened.get(1).getParSkuId());
        assertTrue(reopened.stream().allMatch(sku -> "0".equals(sku.getStatus())));
    }

    @Test void copyInsertsNewSkuAndOptionIdsAndDoesNotTouchOriginalOrItsImageReferences() {
        jdbc.update("update app_goods set status='1', goods_cover='/profile/source.jpg', view_count=37 where goods_id=7");
        jdbc.update("insert into app_goods_sku(sku_id,goods_id,sku_name,sku_type,par_sku_id,sort_order)"
                + " values(11,7,'原房型','200',0,1),(12,7,'原套餐','202',11,2)");
        jdbc.update("insert into app_goods_sku_option(option_id,goods_id,sku_id,option_name,option_value)"
                + " values(31,7,12,'原价格','100')");
        jdbc.update("insert into app_goods_related(id,goods_id,section_id,content)"
                + " values(41,7,'basic','原详情')");
        AppGoods draft = hotel();
        draft.setGoodsCover("/profile/source.jpg");
        draft.setGoodsImages("/profile/banner.jpg");
        draft.setIsSku(1);
        draft.setStatus("1");
        draft.setViewCount(0L);
        draft.setDeptId(3L);
        draft.setCategoryId(4L);
        AppGoodsSku room = sku("副本房型", "200", 1, 2);
        room.setSkuId(11L);
        room.setGoodsId(7L);
        room.setTmpSkuId("temp_copy_room");
        AppGoodsSku child = sku("副本套餐", "202", 2, 2);
        child.setSkuId(12L);
        child.setTmpParSkuId("temp_copy_room");
        AppGoodsSkuOption price = new AppGoodsSkuOption();
        price.setOptionId(31L);
        price.setSkuId(12L);
        price.setGoodsId(7L);
        price.setOptionName("副本价格");
        price.setOptionValue("200");
        child.setOptions(Collections.singletonList(price));
        draft.setOptionList(Arrays.asList(child, room));
        AppGoodsRelated feature = new AppGoodsRelated();
        feature.setId(41L);
        feature.setGoodsId(7L);
        feature.setSectionId("basic");
        feature.setContent("副本详情");
        feature.setMinContentLength(73L);
        draft.setFeatures(Collections.singletonList(feature));

        service.insertAppGoods(draft);

        assertNotEquals(7L, draft.getGoodsId());
        AppGoods copy = service.selectAppGoodsByGoodsId(draft.getGoodsId());
        assertEquals(3L, copy.getDeptId());
        assertEquals(4L, copy.getCategoryId());
        assertEquals("1", copy.getStatus());
        assertEquals("/profile/source.jpg", copy.getGoodsCover());
        assertEquals("/profile/banner.jpg", copy.getGoodsImages());
        assertEquals(0L, copy.getViewCount());
        List<AppGoodsSku> skus = copy.getOptionList();
        assertNotEquals(11L, skus.get(0).getSkuId());
        assertNotEquals(12L, skus.get(1).getSkuId());
        assertEquals(skus.get(0).getSkuId().toString(), skus.get(1).getParSkuId());
        AppGoodsSkuOption newOption = skus.get(1).getOptions().get(0);
        assertNotEquals(31L, newOption.getOptionId());
        assertEquals(skus.get(1).getSkuId(), newOption.getSkuId());
        assertEquals(copy.getGoodsId(), newOption.getGoodsId());
        assertEquals("200", newOption.getOptionValue());
        assertNotEquals(41L, copy.getFeatures().get(0).getId());
        assertEquals(73L, copy.getFeatures().get(0).getMinContentLength());

        service.deleteAppGoodsByGoodsId(copy.getGoodsId());
        AppGoods original = service.selectAppGoodsByGoodsId(7L);
        assertEquals("1", original.getStatus());
        assertEquals(37L, original.getViewCount());
        assertEquals("/profile/source.jpg", original.getGoodsCover());
        assertEquals("100", original.getOptionList().get(1).getOptions().get(0).getOptionValue());
        assertEquals("原详情", original.getFeatures().get(0).getContent());
    }

    @Test void newCourseWritesExtensionForGeneratedGoodsIdAndDoesNotInheritManualClosure() {
        jdbc.update("update app_goods set goods_type='education' where goods_id=7");
        jdbc.update("insert into app_goods_education_ext(ext_id,goods_id,signup_closed,teacher_name) values(50,7,true,'原讲师')");
        AppGoods draft = hotel();
        draft.setGoodsType("education");
        AppGoodsEducationExt ext = new AppGoodsEducationExt();
        ext.setExtId(50L);
        ext.setGoodsId(7L);
        ext.setSignupClosed(true);
        ext.setCourseTime("周一 10:00");
        ext.setTeacherName("副本讲师");
        ext.setClassSizeMax(0);
        ext.setSignupEnd("2027-12-10");
        draft.setEducationExt(ext);
        service.insertAppGoods(draft);

        AppGoodsEducationExt copied = service.selectAppGoodsByGoodsId(draft.getGoodsId()).getEducationExt();
        assertNotEquals(50L, copied.getExtId());
        assertEquals(draft.getGoodsId(), copied.getGoodsId());
        assertEquals("周一 10:00", copied.getCourseTime());
        assertEquals("副本讲师", copied.getTeacherName());
        assertEquals(0, copied.getClassSizeMax());
        assertEquals("2027-12-10", copied.getSignupEnd());
        assertFalse(copied.getSignupClosed());
        AppGoodsEducationExt original = service.selectAppGoodsByGoodsId(7L).getEducationExt();
        assertTrue(original.getSignupClosed());
        assertEquals("原讲师", original.getTeacherName());
    }

    @Test void newGoodsRejectsForeignParentAndUnresolvableTemporaryParentBeforeInsertingAnything() {
        for (String goodsType : Arrays.asList("hotel", "online")) {
            AppGoods draft = hotel();
            draft.setGoodsType(goodsType);
            AppGoodsSku child = sku("孤立规格", "202", 1, 1);
            child.setParSkuId("41");
            draft.setOptionList(Collections.singletonList(child));
            assertThrows(ServiceException.class, () -> service.insertAppGoods(draft));
            child.setParSkuId("0");
            child.setTmpParSkuId("temp_missing");
            assertThrows(ServiceException.class, () -> service.insertAppGoods(draft));
            assertEquals(3, jdbc.queryForObject("select count(*) from app_goods", Integer.class));
        }
    }

    @Test void newNonTravelSkuResolvesAParentEvenWhenChildSortsFirstByType() {
        AppGoods draft = hotel();
        draft.setGoodsType("o2o");
        AppGoodsSku child = sku("子规格", "200", null, 2);
        child.setTmpParSkuId("temp_parent");
        AppGoodsSku parent = sku("父规格", "201", null, 2);
        parent.setTmpSkuId("temp_parent");
        draft.setOptionList(Arrays.asList(child, parent));
        service.insertAppGoods(draft);
        assertEquals(parent.getSkuId().toString(), child.getParSkuId());
    }

    private static AppGoods hotel() {
        AppGoods goods = new AppGoods();
        goods.setGoodsId(7L);
        goods.setGoodsType("hotel");
        goods.setGoodsName("测试基地");
        return goods;
    }

    private static AppGoodsSku sku(String name, String type, Integer rank, Integer stock) {
        AppGoodsSku sku = new AppGoodsSku();
        sku.setSkuName(name);
        sku.setSkuType(type);
        sku.setSortOrder(rank);
        sku.setStock(stock);
        return sku;
    }

    private static List<String> names(List<AppGoodsSku> skus) {
        return skus.stream().map(AppGoodsSku::getSkuName).collect(Collectors.toList());
    }
}
