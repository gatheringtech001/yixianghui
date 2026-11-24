package com.ruoyi.system.domain;

import com.ruoyi.system.mapper.AppGoodsEducationExtMapper;
import com.ruoyi.system.mapper.AppGoodsMapper;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EducationSignupMapperTest {
    @Test void existingDeadlineCanBeClearedAndManualStateRoundTrips() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (Connection conn = source.getConnection(); Statement ddl = conn.createStatement()) {
            ddl.execute("create table app_goods (goods_id bigint primary key, goods_type varchar(20))");
            ddl.execute("insert into app_goods values (19, 'education'), (20, 'education'), (21, 'hotel')");
            ddl.execute("create table app_goods_education_ext (ext_id bigint auto_increment primary key, goods_id bigint unique,"
                    + " course_time varchar(100), course_place varchar(255), teacher_name varchar(100),"
                    + " lesson_count int, class_size_max int, class_size_min int, start_date date, signup_start date,"
                    + " signup_end date, signup_closed tinyint default 0 not null, material_note varchar(255),"
                    + " consult_phone varchar(30), create_time timestamp, update_time timestamp)");
        }

        Configuration config = new Configuration(new Environment("test", new JdbcTransactionFactory(), source));
        config.getTypeAliasRegistry().registerAlias("AppGoodsEducationExt", AppGoodsEducationExt.class);
        config.getTypeAliasRegistry().registerAlias("AppGoods", AppGoods.class);
        for (String resource : new String[] {"mapper/system/AppGoodsEducationExtMapper.xml", "mapper/system/AppGoodsMapper.xml"}) {
            try (InputStream xml = getClass().getResourceAsStream("/" + resource)) {
                new XMLMapperBuilder(xml, config, resource, config.getSqlFragments()).parse();
            }
        }

        try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession()) {
            AppGoodsMapper goodsMapper = session.getMapper(AppGoodsMapper.class);
            assertEquals(Long.valueOf(20L), goodsMapper.selectEducationGoodsIdForUpdate(20L));
            assertNull(goodsMapper.selectEducationGoodsIdForUpdate(21L));
            AppGoodsEducationExtMapper mapper = session.getMapper(AppGoodsEducationExtMapper.class);
            AppGoodsEducationExt course = new AppGoodsEducationExt();
            course.setGoodsId(19L);
            course.setCourseTime("周一");
            course.setSignupEnd("2000-01-01");
            assertEquals(1, mapper.insertAppGoodsEducationExt(course));
            AppGoodsEducationExt saved = mapper.selectAppGoodsEducationExtByGoodsId(19L);
            assertEquals("2000-01-01", saved.getSignupEnd());
            assertEquals(Boolean.FALSE, saved.getSignupClosed());
            assertEquals("closed", saved.getSignupPhase());

            AppGoodsEducationExt changes = new AppGoodsEducationExt();
            changes.setGoodsId(19L);
            changes.setSignupEnd("");
            mapper.changeUndatedCourseSignup(19L, true);
            assertEquals(Boolean.FALSE, mapper.selectAppGoodsEducationExtByGoodsId(19L).getSignupClosed());
            assertEquals(1, mapper.updateAppGoodsEducationExt(changes));
            mapper.changeUndatedCourseSignup(19L, true);
            saved = mapper.selectAppGoodsEducationExtByGoodsId(19L);
            assertNull(saved.getSignupEnd());
            assertEquals(Boolean.TRUE, saved.getSignupClosed());
            assertEquals("closed", saved.getSignupPhase());
            assertEquals("周一", saved.getCourseTime());

            mapper.changeUndatedCourseSignup(19L, false);
            assertEquals("open", mapper.selectAppGoodsEducationExtByGoodsId(19L).getSignupPhase());

            // A later ordinary edit must not reactivate manually ended signups.
            mapper.changeUndatedCourseSignup(19L, true);
            changes.setSignupClosed(false);
            mapper.updateAppGoodsEducationExt(changes);
            assertEquals("closed", mapper.selectAppGoodsEducationExtByGoodsId(19L).getSignupPhase());
            changes.setSignupEnd("9999-01-01");
            mapper.updateAppGoodsEducationExt(changes);
            assertEquals(Boolean.FALSE, mapper.selectAppGoodsEducationExtByGoodsId(19L).getSignupClosed());

            // Older courses may not have extension rows; non-courses must never get one.
            mapper.changeUndatedCourseSignup(20L, true);
            assertEquals("closed", mapper.selectAppGoodsEducationExtByGoodsId(20L).getSignupPhase());
            mapper.changeUndatedCourseSignup(21L, true);
            assertNull(mapper.selectAppGoodsEducationExtByGoodsId(21L));
        }
    }
}
