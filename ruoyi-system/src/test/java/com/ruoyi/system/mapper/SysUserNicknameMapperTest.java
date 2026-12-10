package com.ruoyi.system.mapper;

import com.ruoyi.common.core.domain.entity.SysDept;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.system.domain.SysAuthUser;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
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

class SysUserNicknameMapperTest {
    @Test
    void readsOnlyRequestedLiveUserIdsEvenWhenPhoneMatchesAnotherUser() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL");
        try (Connection conn = source.getConnection(); Statement ddl = conn.createStatement()) {
            ddl.execute("create table sys_user (user_id bigint primary key, nick_name varchar(30),"
                    + " del_flag char(1), phonenumber varchar(11))");
            ddl.execute("insert into sys_user values (8, '阿海', '0', '13800000000'),"
                    + " (9, '不能按电话匹配', '0', '13800000000'),"
                    + " (10, '已删除', '2', '13800000000')");
            Configuration config = new Configuration(new Environment("test", new JdbcTransactionFactory(), source));
            for (Class<?> alias : Arrays.asList(SysUser.class, SysDept.class, SysRole.class, SysAuthUser.class)) {
                config.getTypeAliasRegistry().registerAlias(alias);
            }
            String path = "/mapper/system/SysUserMapper.xml";
            try (InputStream xml = getClass().getResourceAsStream(path)) {
                new XMLMapperBuilder(xml, config, path, config.getSqlFragments()).parse();
            }

            try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession()) {
                List<SysUser> profiles = session.getMapper(SysUserMapper.class)
                        .selectNicknamesByUserIds(new LinkedHashSet<>(Arrays.asList(8L, 10L, 99L)));
                assertEquals(1, profiles.size());
                assertEquals(8L, profiles.get(0).getUserId());
                assertEquals("阿海", profiles.get(0).getNickName());
                assertNull(profiles.get(0).getPhonenumber());
                assertNull(profiles.get(0).getPassword());
            }
        }
    }
}
