package com.ruoyi.web.controller.app;

import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInterceptor;
import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.mapper.AppGoodsMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Run on an empty database on an isolated, loopback MySQL 8 instance. */
@EnabledIfEnvironmentVariable(named = "CATALOG_MYSQL_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/yxh_catalog_test_[a-z0-9_]+")
class AppGoodsKeywordMapperTest {
    private SqlSession session;
    private AppGoodsMapper mapper;
    private boolean overviewTableCreated;

    @BeforeEach
    void createCatalog() throws Exception {
        Configuration config = new Configuration();
        config.getTypeAliasRegistry().registerAlias("AppGoods", AppGoods.class);
        PageInterceptor pages = new PageInterceptor();
        Properties properties = new Properties();
        properties.setProperty("helperDialect", "mysql");
        pages.setProperties(properties);
        config.addInterceptor(pages);
        try (InputStream xml = getClass().getResourceAsStream("/mapper/system/AppGoodsMapper.xml")) {
            new XMLMapperBuilder(xml, config, "mapper/system/AppGoodsMapper.xml", config.getSqlFragments()).parse();
        }
        Connection db = DriverManager.getConnection(System.getenv("CATALOG_MYSQL_URL"), "root", "");
        session = new SqlSessionFactoryBuilder().build(config).openSession(db);
        mapper = session.getMapper(AppGoodsMapper.class);
        try (Statement sql = db.createStatement()) {
            sql.execute("create temporary table app_goods(goods_id bigint primary key, category_id bigint,"
                    + " category_ids varchar(80), dept_id bigint, goods_name varchar(100), goods_cover text,"
                    + " goods_images text, description text, tags varchar(255), price decimal(10,2),"
                    + " vip_price decimal(10,2), unit varchar(20), specifications text, stock int,"
                    + " goods_type varchar(20), is_top int, is_hot int, attr_ids varchar(100),"
                    + " attr_values varchar(2000), is_sku int, award_type varchar(10),"
                    + " award_parent_ratio decimal(10,2), award_grand_parent_ratio decimal(10,2),"
                    + " award_golden decimal(10,2), content text, express_fee decimal(10,2),"
                    + " weight bigint, view_count bigint, sale_count bigint, create_time datetime,"
                    + " update_time datetime, status varchar(1)) default charset utf8mb4");
            sql.execute("create temporary table sys_dept(dept_id bigint, dept_name varchar(100))");
            sql.execute("create temporary table app_goods_order(goods_id bigint, goods_count bigint,"
                    + " pay_status varchar(1), status varchar(1))");
            // MySQL cannot reopen one TEMPORARY table as the projection join and its subquery.
            sql.execute("create table app_goods_related(id bigint primary key, goods_id bigint,"
                    + " section_id varchar(40), section_name varchar(100), content text, sort_order int)"
                    + " default charset utf8mb4");
            overviewTableCreated = true;
        }
        try (Statement sql = db.createStatement()) {
            sql.execute("insert into app_goods(goods_id,category_id,goods_type,goods_name,tags,price,status) values"
                    + " (53,38,'hotel','昆明一号基地（合成）','旅居',200,'1'),"
                    + " (54,38,'hotel','合成松林基地','山景|茶室',100,'1'),"
                    + " (55,38,'hotel','合成隐藏基地','茶室',300,'0'),"
                    + " (56,38,'online','合成特产','山景',150,'1'),"
                    + " (57,38,'hotel','合成字符串标签',null,160,'1'),"
                    + " (58,39,'hotel','合成错误版本','茶室',50,'1')");
            sql.execute("update app_goods set attr_values="
                    + " '{\"travelBase\":{\"v\":1,\"year\":\"2019 年装修\",\"altitude\":\"2345\"},"
                    + "\"internal\":\"不应检索私有键\"}' where goods_id=54");
            sql.execute("update app_goods set attr_values='not json' where goods_id=53");
            sql.execute("update app_goods set attr_values="
                    + " '{\"travelBase\":{\"v\":\"1\",\"year\":\"1777年开业\"}}' where goods_id=58");
        }
        try (PreparedStatement sql = db.prepareStatement("update app_goods set tags=? where goods_id=57")) {
            sql.setString(1, "\"商家\\\"甄选|特价\\\\路径\"");
            sql.executeUpdate();
        }
        addSection(db, 1, 53, "基地概况", 0,
                "<table><tr><th><span>标签：</span></th><td title='非可见属性'>"
                + "<p>城区地段 / 避暑胜地<br>100%_优惠&amp;直订</p></td></tr>"
                + "<tr><td>开业 / 装修</td><td><span>2024 年开业</span></td></tr>"
                + "<tr><td>海拔高度</td><td>1891 米</td></tr>"
                + "<tr><td>交通说明</td><td>非标签字段</td></tr></table>");
        addSection(db, 2, 53, "基地概况", 1, "<tr><td>标签</td><td>未投影标签</td></tr>");
        addSection(db, 3, 53, "其它栏目", 0, "<tr><td>标签</td><td>其它栏目标签</td></tr>");
        addSection(db, 4, 55, "基地概况", 0, "<tr><td>标签</td><td>城区地段</td></tr>");
        addSection(db, 5, 56, "基地概况", 0, "<tr><td>标签</td><td>城区地段</td></tr>");
    }

    @AfterEach
    void closeCatalog() throws Exception {
        if (session != null) {
            try (Statement sql = session.getConnection().createStatement()) {
                if (overviewTableCreated) sql.execute("drop table app_goods_related");
            } finally {
                session.close();
            }
        }
    }

    private void addSection(Connection db, long id, long goodsId, String name, int sort, String html)
            throws Exception {
        try (PreparedStatement sql = db.prepareStatement("insert into app_goods_related values(?,?,?,?,?,?)")) {
            sql.setLong(1, id);
            sql.setLong(2, goodsId);
            sql.setString(3, "web_" + id);
            sql.setString(4, name);
            sql.setString(5, html);
            sql.setInt(6, sort);
            sql.executeUpdate();
        }
    }

    @Test
    void matchesOnlyTheProjectedPublishedHotelOverview() {
        List<AppGoods> results = mapper.selectAppGoodsList(query("城区地段"));
        assertEquals(List.of(53L), ids(results));
        assertEquals(1, results.get(0).getFeatures().size());
        assertEquals("web_1", results.get(0).getFeatures().get(0).getSectionId());
        assertEquals(List.of(53L), ids(mapper.selectAppGoodsList(query("避暑胜地"))));
        for (String text : List.of("未投影标签", "其它栏目标签", "非可见属性", "非标签字段")) {
            assertTrue(mapper.selectAppGoodsList(query(text)).isEmpty(), text);
        }
    }

    @Test
    void matchesWireTagsAndVersionedStructuredFactsWithoutSearchingPrivateJson() {
        assertEquals(List.of(54L), ids(mapper.selectAppGoodsList(query("茶室"))));
        assertEquals(List.of(57L), ids(mapper.selectAppGoodsList(query("商家\"甄选"))));
        assertEquals(List.of(57L), ids(mapper.selectAppGoodsList(query("特价\\路径"))));
        assertEquals(List.of(54L), ids(mapper.selectAppGoodsList(query("2019年装修"))));
        assertEquals(List.of(54L), ids(mapper.selectAppGoodsList(query("海拔2345米"))));
        assertTrue(mapper.selectAppGoodsList(query("不应检索私有键")).isEmpty());
        assertTrue(mapper.selectAppGoodsList(query("1777年开业")).isEmpty());
    }

    @Test
    void matchesCompactLegacyFactsAndPreservesTitleAndEmptyResults() {
        assertEquals(List.of(53L), ids(mapper.selectAppGoodsList(query("2024年开业"))));
        assertEquals(List.of(53L), ids(mapper.selectAppGoodsList(query("海拔1891米"))));
        assertEquals(List.of(53L), ids(mapper.selectAppGoodsList(query("昆明一号基地"))));
        assertTrue(mapper.selectAppGoodsList(query("不存在_安全回归 token")).isEmpty());
    }

    @Test
    void treatsWildcardAndBackslashLiterally() {
        for (String text : List.of("%", "_", "100%_优惠&直订")) {
            assertEquals(List.of(53L), ids(mapper.selectAppGoodsList(query(text))), text);
        }
        assertTrue(mapper.selectAppGoodsList(query("不存在\\片段")).isEmpty());
    }

    @Test
    void preservesPricePagesAndDoesNotChangeTheBlankKeywordPath() {
        AppGoods query = query("");
        query.getParams().put("catalogPriceDirection", "asc");
        assertEquals(List.of(54L, 56L, 57L, 53L), ids(mapper.selectAppGoodsList(query)));
        query.setGoodsName("山景");
        PageHelper.startPage(1, 1);
        assertEquals(List.of(54L), ids(mapper.selectAppGoodsList(query)));
        PageHelper.startPage(2, 1);
        assertEquals(List.of(56L), ids(mapper.selectAppGoodsList(query)));
    }

    private AppGoods query(String text) {
        AppGoods query = new AppGoods();
        query.setGoodsName(text);
        query.setCategoryId(38L);
        query.setStatus("1");
        return query;
    }

    private List<Long> ids(List<AppGoods> goods) {
        return goods.stream().map(AppGoods::getGoodsId).collect(Collectors.toList());
    }
}
