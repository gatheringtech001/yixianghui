package com.ruoyi.web.internal.guanjia;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.framework.web.service.AdminSessionRevoker;
import com.ruoyi.system.domain.SysAdminWechatBinding;
import com.ruoyi.system.domain.SysGuanjiaSyncOutbox;
import com.ruoyi.system.mapper.GuanjiaAccountSyncMapper;
import com.ruoyi.system.mapper.SysAdminWechatInviteMapper;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.mapper.SysUserRoleMapper;
import com.ruoyi.system.service.ISysMenuService;
import com.ruoyi.system.service.ISysRoleService;
import com.ruoyi.system.service.impl.SysAdminWechatInviteServiceImpl;
import com.ruoyi.system.service.impl.SysUserServiceImpl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class GuanjiaAccountSyncServiceTest
{
    private static final String APP_ID = "wx1234567890abcdef";
    private static final String SUBJECT_A = "31ecf49407cd34e9cabc9a62eb85d08fe27cd7e20eb64eb50799ff6d411461df";
    private static final String SUBJECT_B = "525713249f24c2c18c06ea740357fbdd5f711bb23e147d10f8dab52a128f7502";

    static class Env
    {
        final JdbcDataSource ds;
        final JdbcTemplate jdbc;
        final GuanjiaAccountSyncMapper syncMapper;
        final SysAdminWechatInviteMapper inviteMapper;
        final GuanjiaAccountSyncService service;
        final List<Long> revokedUserIds = new ArrayList<Long>();
        final Map<Long, SysRole> roles = new HashMap<Long, SysRole>();
        final Map<Long, Set<String>> rolePerms = new HashMap<Long, Set<String>>();

        Env() throws Exception
        {
            ds = new JdbcDataSource();
            ds.setURL("jdbc:h2:mem:gjsync_" + UUID.randomUUID().toString().replace("-", "")
                    + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
            jdbc = new JdbcTemplate(ds);

            try (Connection conn = ds.getConnection(); Statement st = conn.createStatement())
            {
                st.execute("CREATE TABLE sys_dept (dept_id BIGINT PRIMARY KEY, parent_id BIGINT DEFAULT 0, ancestors VARCHAR(50) DEFAULT '', dept_name VARCHAR(64), order_num INT DEFAULT 0, leader VARCHAR(32) DEFAULT '', status CHAR(1) DEFAULT '0', del_flag CHAR(1) DEFAULT '0')");
                st.execute("CREATE TABLE sys_role (role_id BIGINT PRIMARY KEY, role_name VARCHAR(64), role_key VARCHAR(64), role_sort INT DEFAULT 1, data_scope CHAR(1) DEFAULT '1', status CHAR(1) DEFAULT '0', del_flag CHAR(1) DEFAULT '0')");
                st.execute("CREATE TABLE sys_user (user_id BIGINT AUTO_INCREMENT PRIMARY KEY, dept_id BIGINT DEFAULT 100, user_name VARCHAR(30) NOT NULL, nick_name VARCHAR(30) NOT NULL, email VARCHAR(50) DEFAULT '', phonenumber VARCHAR(11) DEFAULT '', sex CHAR(1) DEFAULT '0', avatar VARCHAR(100) DEFAULT '', password VARCHAR(100) DEFAULT '', status CHAR(1) DEFAULT '0', del_flag CHAR(1) DEFAULT '0', login_ip VARCHAR(128) DEFAULT '', login_date TIMESTAMP NULL, create_by VARCHAR(64) DEFAULT '', create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_by VARCHAR(64) DEFAULT '', update_time TIMESTAMP NULL, remark VARCHAR(500) DEFAULT '')");
                st.execute("CREATE TABLE app_customer (user_id BIGINT PRIMARY KEY, live_address VARCHAR(255))");
                st.execute("CREATE TABLE sys_user_role (user_id BIGINT NOT NULL, role_id BIGINT NOT NULL, PRIMARY KEY (user_id, role_id))");
                st.execute("CREATE TABLE sys_user_post (user_id BIGINT NOT NULL, post_id BIGINT NOT NULL, PRIMARY KEY (user_id, post_id))");
                st.execute("CREATE TABLE sys_admin_wechat_invite (invite_id BIGINT AUTO_INCREMENT PRIMARY KEY, token_hash CHAR(64) NOT NULL, token_prefix VARCHAR(16) NOT NULL, preset_role_id BIGINT NOT NULL, preset_dept_id BIGINT NOT NULL DEFAULT 100, inviter_user_id BIGINT NOT NULL, invitee_label VARCHAR(64) NOT NULL DEFAULT '', expires_at TIMESTAMP NOT NULL, consumed_at TIMESTAMP NULL, consumed_user_id BIGINT NULL, revoked_at TIMESTAMP NULL, revoked_by BIGINT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
                st.execute("CREATE TABLE sys_admin_wechat_binding (binding_id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT NOT NULL, app_id VARCHAR(64) NOT NULL, subject_hash CHAR(64) NOT NULL, union_id_hash CHAR(64) NULL, active_subject_hash CHAR(64) NULL, active_user_id BIGINT NULL, invite_id BIGINT NULL, status CHAR(1) NOT NULL DEFAULT '0', created_by VARCHAR(64) NOT NULL DEFAULT '', created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, revoked_at TIMESTAMP NULL, CONSTRAINT uk_admin_wx_active_subject UNIQUE (app_id, active_subject_hash), CONSTRAINT uk_admin_wx_active_user UNIQUE (active_user_id))");
                st.execute("CREATE TABLE sys_guanjia_account_link (link_id BIGINT AUTO_INCREMENT PRIMARY KEY, guanjia_account_id VARCHAR(64) NOT NULL, native_user_id BIGINT NOT NULL, guanjia_role VARCHAR(32) NOT NULL, last_applied_version BIGINT NOT NULL DEFAULT 0, last_event_id VARCHAR(64) NOT NULL DEFAULT '', sync_status VARCHAR(16) NOT NULL DEFAULT 'SYNCED', created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, CONSTRAINT uk_guanjia_link_account UNIQUE (guanjia_account_id), CONSTRAINT uk_guanjia_link_native_user UNIQUE (native_user_id))");
                st.execute("CREATE TABLE sys_guanjia_sync_outbox (id BIGINT AUTO_INCREMENT PRIMARY KEY, event_id VARCHAR(64) NOT NULL, action VARCHAR(32) NOT NULL, guanjia_account_id VARCHAR(64) NOT NULL, native_user_id BIGINT NOT NULL, payload_json TEXT NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'PENDING', attempts INT NOT NULL DEFAULT 0, next_attempt_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, last_error VARCHAR(255) NOT NULL DEFAULT '', created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            }

            jdbc.update("INSERT INTO sys_dept(dept_id, dept_name) VALUES (100, '总部')");
            jdbc.update("INSERT INTO sys_role(role_id, role_name, role_key) VALUES (1,'超管','admin'),(2,'业务管理员','biz_admin'),(3,'运营专员','ops_staff'),(102,'小程序用户','mnp_user')");
            jdbc.update("INSERT INTO sys_user(user_id, dept_id, user_name, nick_name) VALUES (1,100,'admin','超管'),(50,100,'jywx_legacy','存量老管理员')");
            jdbc.update("INSERT INTO sys_user_role VALUES (50, 2)");
            jdbc.update("ALTER TABLE sys_user ALTER COLUMN user_id RESTART WITH 200");

            SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
            factoryBean.setDataSource(ds);
            factoryBean.setTypeAliasesPackage("com.ruoyi.system.domain;com.ruoyi.common.core.domain.entity");
            factoryBean.setMapperLocations(new Resource[] {
                new ClassPathResource("mapper/system/GuanjiaAccountSyncMapper.xml"),
                new ClassPathResource("mapper/system/SysAdminWechatInviteMapper.xml"),
                new ClassPathResource("mapper/system/SysUserMapper.xml"),
                new ClassPathResource("mapper/system/SysUserRoleMapper.xml")
            });
            SqlSessionFactory factory = factoryBean.getObject();
            SqlSessionTemplate tpl = new SqlSessionTemplate(factory);
            syncMapper = tpl.getMapper(GuanjiaAccountSyncMapper.class);
            inviteMapper = tpl.getMapper(SysAdminWechatInviteMapper.class);
            SysUserMapper userMapper = tpl.getMapper(SysUserMapper.class);
            SysUserRoleMapper userRoleMapper = tpl.getMapper(SysUserRoleMapper.class);

            addRole(1L, "超管", "admin", Collections.singleton("*:*:*"));
            addRole(2L, "业务管理员", "biz_admin", new HashSet<String>(Arrays.asList("system:user:list", "system:goods:list")));
            addRole(3L, "运营专员", "ops_staff", Collections.singleton("system:goods:list"));
            addRole(102L, "小程序用户", "mnp_user", Collections.singleton("system:mnp:user"));

            ISysRoleService roleService = mock(ISysRoleService.class);
            when(roleService.selectRoleById(anyLong())).thenAnswer(inv -> roles.get(inv.getArgument(0)));
            ISysMenuService menuService = mock(ISysMenuService.class);
            when(menuService.selectMenuPermsByRoleId(anyLong())).thenAnswer(inv -> {
                Set<String> s = rolePerms.get(inv.getArgument(0));
                return s == null ? Collections.<String>emptySet() : s;
            });

            SysUserServiceImpl userService = new SysUserServiceImpl();
            setField(userService, "userMapper", userMapper);
            setField(userService, "userRoleMapper", userRoleMapper);

            AdminSessionRevoker revoker = new AdminSessionRevoker()
            {
                @Override
                public int revokeUserSessions(Long userId)
                {
                    revokedUserIds.add(userId);
                    return 1;
                }
            };

            service = new GuanjiaAccountSyncService();
            setField(service, "localAppId", APP_ID);
            setField(service, "legacyMembers", SUBJECT_B + "=jywx_legacy");
            setField(service, "defaultDeptId", 100L);
            setField(service, "adminRoleIdConfig", "2");
            setField(service, "operatorRoleIdConfig", "3");
            setField(service, "viewerRoleIdConfig", "");
            setField(service, "syncMapper", syncMapper);
            setField(service, "inviteMapper", inviteMapper);
            setField(service, "inviteService", new SysAdminWechatInviteServiceImpl());
            setField(service, "userService", userService);
            setField(service, "roleService", roleService);
            setField(service, "menuService", menuService);
            setField(service, "sessionRevoker", revoker);
        }

        void addRole(Long id, String name, String key, Set<String> perms)
        {
            SysRole r = new SysRole();
            r.setRoleId(id);
            r.setRoleName(name);
            r.setRoleKey(key);
            r.setStatus("0");
            r.setDelFlag("0");
            roles.put(id, r);
            rolePerms.put(id, perms);
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception
    {
        Class<?> type = target.getClass();
        while (type != null)
        {
            try
            {
                Field f = type.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return;
            }
            catch (NoSuchFieldException ignored)
            {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    @Test
    void upsertProvisionsNewMemberEnforcesMonotonicVersionAndRevokesOnDemoteAndDisable() throws Exception
    {
        Env env = new Env();

        // 1) 新开通 admin -> roleId=2 + 绑定微信
        Map<String, Object> req1 = new HashMap<String, Object>();
        req1.put("eventId", "evt-1001");
        req1.put("guanjiaAccountId", "gj-acc-1001");
        req1.put("guanjiaVersion", 2);
        req1.put("name", "王老师");
        req1.put("role", "admin");
        req1.put("active", true);
        req1.put("appId", APP_ID);
        req1.put("subjectHash", SUBJECT_A);

        Map<String, Object> res1 = env.service.upsertMember(req1);
        assertEquals("applied", res1.get("status"));
        Long nativeUserId = (Long) res1.get("nativeUserId");
        assertNotNull(nativeUserId);
        assertEquals(Boolean.TRUE, res1.get("wechatBound"));
        assertEquals(Collections.singletonList(2L), res1.get("roleIds"));

        // 2) 旧版本号重试包必须被丢弃（stale_ignored）
        Map<String, Object> stale = new HashMap<String, Object>(req1);
        stale.put("eventId", "evt-1000-old");
        stale.put("guanjiaVersion", 1);
        stale.put("role", "operator");
        Map<String, Object> resStale = env.service.upsertMember(stale);
        assertEquals("stale_ignored", resStale.get("status"));
        assertEquals(Collections.singletonList(2L), resStale.get("roleIds"));

        // 3) 角色降权 admin -> operator 必须立即踢会话
        Map<String, Object> demote = new HashMap<String, Object>(req1);
        demote.put("eventId", "evt-1002");
        demote.put("guanjiaVersion", 3);
        demote.put("role", "operator");
        Map<String, Object> resDemote = env.service.upsertMember(demote);
        assertEquals(Collections.singletonList(3L), resDemote.get("roleIds"));
        assertTrue(env.revokedUserIds.contains(nativeUserId));

        // 4) 停用（或降为无映射的 viewer）必须停用账号并踢会话
        env.revokedUserIds.clear();
        Map<String, Object> disable = new HashMap<String, Object>(req1);
        disable.put("eventId", "evt-1003");
        disable.put("guanjiaVersion", 4);
        disable.put("active", false);
        Map<String, Object> resDisable = env.service.upsertMember(disable);
        assertEquals(Boolean.FALSE, resDisable.get("active"));
        assertTrue(env.revokedUserIds.contains(nativeUserId));

        // 5) 解绑微信 -> 释放绑定并踢会话
        env.revokedUserIds.clear();
        Map<String, Object> unbind = new HashMap<String, Object>();
        unbind.put("eventId", "evt-1004");
        unbind.put("guanjiaAccountId", "gj-acc-1001");
        unbind.put("guanjiaVersion", 5);
        unbind.put("appId", APP_ID);
        Map<String, Object> resUnbind = env.service.unbindWechat(unbind);
        assertEquals(Boolean.FALSE, resUnbind.get("wechatBound"));
        assertTrue(env.revokedUserIds.contains(nativeUserId));
        assertNull(env.inviteMapper.selectActiveBindingBySubject(APP_ID, SUBJECT_A));

        // 6) 反向安全回推 Outbox 入队验证
        SysGuanjiaSyncOutbox outbox = env.service.enqueueReverseRevokeIfManaged(
                nativeUserId, SysGuanjiaSyncOutbox.ACTION_DISABLE_USER, "admin", "manual_disable");
        assertNotNull(outbox);
        assertEquals(1, env.syncMapper.selectDueOutbox(new Date(), 10).size());
    }

    @Test
    void adoptsExistingLegacyAdminWithoutDuplicatingAndBlocksRole1PrivilegeEscalation() throws Exception
    {
        Env env = new Env();

        // 存量老管理员 SUBJECT_B=jywx_legacy (userId=50) 平滑接管
        Map<String, Object> adopt = new HashMap<String, Object>();
        adopt.put("eventId", "evt-adopt-1");
        adopt.put("guanjiaAccountId", "gj-legacy-50");
        adopt.put("guanjiaVersion", 1);
        adopt.put("name", "存量老管理员");
        adopt.put("role", "admin");
        adopt.put("active", true);
        adopt.put("appId", APP_ID);
        adopt.put("subjectHash", SUBJECT_B);
        adopt.put("adoptExisting", true);

        Map<String, Object> res = env.service.upsertMember(adopt);
        assertEquals(Long.valueOf(50L), res.get("nativeUserId"));
        assertEquals("jywx_legacy", res.get("nativeUserName"));
        SysAdminWechatBinding migrated = env.inviteMapper.selectActiveBindingBySubject(APP_ID, SUBJECT_B);
        assertNotNull(migrated);
        assertEquals(Long.valueOf(50L), migrated.getUserId());

        // 防提权底线：若映射配置误填 role_id=1，必须 403 阻断
        setField(env.service, "adminRoleIdConfig", "1");
        Map<String, Object> escalate = new HashMap<String, Object>(adopt);
        escalate.put("eventId", "evt-escalate");
        escalate.put("guanjiaAccountId", "gj-evil-1");
        GuanjiaSyncApiException ex = assertThrows(GuanjiaSyncApiException.class,
                () -> env.service.upsertMember(escalate));
        assertEquals(403, ex.getHttpStatus());
    }
}
