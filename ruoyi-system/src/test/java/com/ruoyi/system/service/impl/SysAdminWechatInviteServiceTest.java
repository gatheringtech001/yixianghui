package com.ruoyi.system.service.impl;

import java.io.InputStream;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import com.ruoyi.common.constant.Constants;
import com.ruoyi.common.core.domain.entity.SysDept;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.SysAdminWechatBinding;
import com.ruoyi.system.domain.SysAdminWechatInvite;
import com.ruoyi.system.domain.SysUserRole;
import com.ruoyi.system.mapper.SysAdminWechatInviteMapper;
import com.ruoyi.system.mapper.SysRoleMapper;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.mapper.SysUserRoleMapper;
import com.ruoyi.system.service.ISysAdminWechatInviteService;
import com.ruoyi.system.service.ISysDeptService;
import com.ruoyi.system.service.ISysMenuService;
import com.ruoyi.system.service.ISysRoleService;
import com.ruoyi.system.service.ISysUserService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class SysAdminWechatInviteServiceTest
{
    private static final String APP_ID = "wx1234567890abcdef";
    private static final String SUBJECT_A = "31ecf49407cd34e9cabc9a62eb85d08fe27cd7e20eb64eb50799ff6d411461df";
    private static final String SUBJECT_B = "525713249f24c2c18c06ea740357fbdd5f711bb23e147d10f8dab52a128f7502";

    static class Env
    {
        final JdbcDataSource ds;
        final JdbcTemplate jdbc;
        final TransactionTemplate tx;
        final SqlSessionTemplate sqlSession;
        final SysAdminWechatInviteMapper inviteMapper;
        final SysUserMapper userMapper;
        final SysUserRoleMapper userRoleMapper;
        final SysAdminWechatInviteServiceImpl service;
        final Map<Long, SysRole> roles = new HashMap<Long, SysRole>();
        final Map<Long, Set<String>> rolePerms = new HashMap<Long, Set<String>>();
        final Map<Long, SysDept> depts = new HashMap<Long, SysDept>();
        final AtomicLong clock = new AtomicLong(System.currentTimeMillis());

        Env() throws Exception
        {
            ds = new JdbcDataSource();
            ds.setURL("jdbc:h2:mem:invite_" + UUID.randomUUID().toString().replace("-", "")
                    + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
            jdbc = new JdbcTemplate(ds);
            tx = new TransactionTemplate(new DataSourceTransactionManager(ds));

            try (Connection conn = ds.getConnection(); Statement st = conn.createStatement())
            {
                st.execute("CREATE TABLE sys_dept ("
                        + "dept_id BIGINT PRIMARY KEY, parent_id BIGINT DEFAULT 0, ancestors VARCHAR(50) DEFAULT '',"
                        + "dept_name VARCHAR(64), order_num INT DEFAULT 0, leader VARCHAR(32) DEFAULT '',"
                        + "status CHAR(1) DEFAULT '0', del_flag CHAR(1) DEFAULT '0')");
                st.execute("CREATE TABLE sys_role ("
                        + "role_id BIGINT PRIMARY KEY, role_name VARCHAR(64), role_key VARCHAR(64),"
                        + "role_sort INT DEFAULT 1, data_scope CHAR(1) DEFAULT '1', status CHAR(1) DEFAULT '0',"
                        + "del_flag CHAR(1) DEFAULT '0')");
                st.execute("CREATE TABLE sys_user ("
                        + "user_id BIGINT AUTO_INCREMENT PRIMARY KEY, dept_id BIGINT DEFAULT 100,"
                        + "user_name VARCHAR(30) NOT NULL, nick_name VARCHAR(30) NOT NULL,"
                        + "email VARCHAR(50) DEFAULT '', phonenumber VARCHAR(11) DEFAULT '',"
                        + "sex CHAR(1) DEFAULT '0', avatar VARCHAR(100) DEFAULT '',"
                        + "password VARCHAR(100) DEFAULT '', status CHAR(1) DEFAULT '0', del_flag CHAR(1) DEFAULT '0',"
                        + "login_ip VARCHAR(128) DEFAULT '', login_date TIMESTAMP NULL,"
                        + "create_by VARCHAR(64) DEFAULT '', create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,"
                        + "update_by VARCHAR(64) DEFAULT '', update_time TIMESTAMP NULL, remark VARCHAR(500) DEFAULT '')");
                st.execute("CREATE TABLE app_customer (user_id BIGINT PRIMARY KEY, live_address VARCHAR(255))");
                st.execute("CREATE TABLE sys_user_role (user_id BIGINT NOT NULL, role_id BIGINT NOT NULL, PRIMARY KEY (user_id, role_id))");
                st.execute("CREATE TABLE sys_admin_wechat_invite ("
                        + "invite_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                        + "token_hash CHAR(64) NOT NULL,"
                        + "token_prefix VARCHAR(16) NOT NULL,"
                        + "preset_role_id BIGINT NOT NULL,"
                        + "preset_dept_id BIGINT NOT NULL DEFAULT 100,"
                        + "inviter_user_id BIGINT NOT NULL,"
                        + "invitee_label VARCHAR(64) NOT NULL DEFAULT '',"
                        + "expires_at TIMESTAMP NOT NULL,"
                        + "consumed_at TIMESTAMP NULL,"
                        + "consumed_user_id BIGINT NULL,"
                        + "revoked_at TIMESTAMP NULL,"
                        + "revoked_by BIGINT NULL,"
                        + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                        + "CONSTRAINT uk_admin_invite_token_hash UNIQUE (token_hash))");
                st.execute("CREATE TABLE sys_admin_wechat_binding ("
                        + "binding_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                        + "user_id BIGINT NOT NULL,"
                        + "app_id VARCHAR(64) NOT NULL,"
                        + "subject_hash CHAR(64) NOT NULL,"
                        + "union_id_hash CHAR(64) NULL,"
                        + "active_subject_hash CHAR(64) NULL,"
                        + "active_user_id BIGINT NULL,"
                        + "invite_id BIGINT NULL,"
                        + "status CHAR(1) NOT NULL DEFAULT '0',"
                        + "created_by VARCHAR(64) NOT NULL DEFAULT '',"
                        + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                        + "revoked_at TIMESTAMP NULL,"
                        + "CONSTRAINT uk_admin_wx_active_subject UNIQUE (app_id, active_subject_hash),"
                        + "CONSTRAINT uk_admin_wx_active_user UNIQUE (active_user_id))");
            }

            jdbc.update("INSERT INTO sys_dept(dept_id, dept_name, status, del_flag) VALUES (100, '总部', '0', '0')");
            jdbc.update("INSERT INTO sys_role(role_id, role_name, role_key, status, del_flag) VALUES "
                    + "(1, '超级管理员', 'admin', '0', '0'),"
                    + "(2, '运营管理员', 'ops_admin', '0', '0'),"
                    + "(3, '内容编辑', 'content_editor', '0', '0'),"
                    + "(102, '小程序用户', 'mnp_user', '0', '0')");
            jdbc.update("INSERT INTO sys_user(user_id, dept_id, user_name, nick_name, phonenumber, status, del_flag) VALUES "
                    + "(1, 100, 'admin', '超管', '13800000001', '0', '0'),"
                    + "(20, 100, 'ops_lead', '运营主管', '13800000020', '0', '0')");
            jdbc.update("ALTER TABLE sys_user ALTER COLUMN user_id RESTART WITH 100");

            SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
            factoryBean.setDataSource(ds);
            factoryBean.setTypeAliasesPackage("com.ruoyi.system.domain;com.ruoyi.common.core.domain.entity");
            factoryBean.setMapperLocations(new Resource[] {
                new ClassPathResource("mapper/system/SysAdminWechatInviteMapper.xml"),
                new ClassPathResource("mapper/system/SysUserMapper.xml"),
                new ClassPathResource("mapper/system/SysUserRoleMapper.xml")
            });
            SqlSessionFactory factory = factoryBean.getObject();
            sqlSession = new SqlSessionTemplate(factory);
            inviteMapper = sqlSession.getMapper(SysAdminWechatInviteMapper.class);
            userMapper = sqlSession.getMapper(SysUserMapper.class);
            userRoleMapper = sqlSession.getMapper(SysUserRoleMapper.class);

            addRole(1L, "超级管理员", "admin", "0", Collections.singleton(Constants.ALL_PERMISSION));
            addRole(2L, "运营管理员", "ops_admin", "0", new HashSet<String>(Arrays.asList("system:user:list", "system:user:add", "system:goods:list")));
            addRole(3L, "内容编辑", "content_editor", "0", new HashSet<String>(Arrays.asList("system:goods:list")));
            addRole(102L, "小程序用户", "mnp_user", "0", new HashSet<String>(Arrays.asList("system:mnp:user")));

            SysDept root = new SysDept();
            root.setDeptId(100L);
            root.setDeptName("总部");
            root.setStatus("0");
            root.setDelFlag("0");
            depts.put(100L, root);

            ISysRoleService roleService = mock(ISysRoleService.class);
            when(roleService.selectRoleById(anyLong())).thenAnswer(inv -> roles.get(inv.getArgument(0)));
            when(roleService.selectRoleAll()).thenAnswer(inv -> new ArrayList<SysRole>(roles.values()));

            ISysDeptService deptService = mock(ISysDeptService.class);
            when(deptService.selectDeptById(anyLong())).thenAnswer(inv -> depts.get(inv.getArgument(0)));

            ISysMenuService menuService = mock(ISysMenuService.class);
            when(menuService.selectMenuPermsByRoleId(anyLong())).thenAnswer(inv -> {
                Set<String> perms = rolePerms.get(inv.getArgument(0));
                return perms == null ? Collections.<String>emptySet() : perms;
            });

            SysUserServiceImpl realUserService = new SysUserServiceImpl();
            setField(realUserService, "userMapper", userMapper);
            setField(realUserService, "userRoleMapper", userRoleMapper);

            ISysUserService userServiceProxy = spy(realUserService);
            doNothing().when(userServiceProxy).checkUserDataScope(anyLong());

            service = new SysAdminWechatInviteServiceImpl()
            {
                @Override
                public Date currentTime()
                {
                    return new Date(clock.get());
                }
            };
            setField(service, "inviteMapper", inviteMapper);
            setField(service, "userService", userServiceProxy);
            setField(service, "roleService", roleService);
            setField(service, "deptService", deptService);
            setField(service, "menuService", menuService);
        }

        void addRole(Long id, String name, String key, String status, Set<String> perms)
        {
            SysRole r = new SysRole();
            r.setRoleId(id);
            r.setRoleName(name);
            r.setRoleKey(key);
            r.setStatus(status);
            r.setDelFlag("0");
            roles.put(id, r);
            rolePerms.put(id, perms);
        }

        SysUser runOnboardingTx(final Long inviteId, final String tokenHash, final String subject,
                final String nick, final String phone, final String userName, final String password)
        {
            return tx.execute(new TransactionCallback<SysUser>()
            {
                @Override
                public SysUser doInTransaction(TransactionStatus status)
                {
                    return service.completeInviteOnboarding(inviteId, tokenHash, APP_ID, subject,
                            null, nick, phone, userName, password);
                }
            });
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
    void createAndCompleteInviteConsumesOnceAndPreventsReplay() throws Exception
    {
        Env env = new Env();
        ISysAdminWechatInviteService.CreatedInvite created = env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 2L, 100L, "张三-运营", 24);
        assertEquals(64, created.getRawToken().length());
        assertNull(created.getInvite().getTokenHash());
        assertEquals(SysAdminWechatInvite.STATUS_PENDING, created.getInvite().getStatus());

        SysAdminWechatInvite inspected = env.service.inspectValidInvite(created.getRawToken());
        assertEquals("运营管理员", inspected.getPresetRoleName());
        assertEquals("张三-运营", inspected.getInviteeLabel());

        String tokenHash = env.service.sha256Hex(created.getRawToken());
        SysUser onboarded = env.runOnboardingTx(created.getInvite().getInviteId(), tokenHash,
                SUBJECT_A, "张三", "13911112222", "zhangsan_ops", "Pass12345");
        assertNotNull(onboarded);
        assertEquals("zhangsan_ops", onboarded.getUserName());
        assertEquals(1, env.jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_user_role WHERE user_id = ? AND role_id = 2",
                Integer.class, onboarded.getUserId()).intValue());
        assertNotNull(env.service.selectActiveBindingBySubject(APP_ID, SUBJECT_A));

        // 重放同一邀请链接必须失败
        assertThrows(ServiceException.class, () -> env.service.inspectValidInvite(created.getRawToken()));
        assertThrows(ServiceException.class, () -> env.runOnboardingTx(
                created.getInvite().getInviteId(), tokenHash, SUBJECT_B,
                "李四", "13911113333", "lisi_ops", "Pass12345"));
        assertEquals(0, env.jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_user WHERE user_name = 'lisi_ops'", Integer.class).intValue());
    }

    @Test
    void concurrentOnboardingOnSameInviteAllowsOnlyOneWinner() throws Exception
    {
        Env env = new Env();
        ISysAdminWechatInviteService.CreatedInvite created = env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 3L, 100L, "并发测试", 24);
        String tokenHash = env.service.sha256Hex(created.getRawToken());
        Long inviteId = created.getInvite().getInviteId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try
        {
            Callable<Boolean> taskA = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try
                {
                    env.runOnboardingTx(inviteId, tokenHash, SUBJECT_A, "用户甲", "13922220001", "user_alpha", "Pass12345");
                    return true;
                }
                catch (RuntimeException e)
                {
                    return false;
                }
            };
            Callable<Boolean> taskB = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try
                {
                    env.runOnboardingTx(inviteId, tokenHash, SUBJECT_B, "用户乙", "13922220002", "user_beta", "Pass12345");
                    return true;
                }
                catch (RuntimeException e)
                {
                    return false;
                }
            };
            Future<Boolean> fa = pool.submit(taskA);
            Future<Boolean> fb = pool.submit(taskB);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            int wins = (fa.get(10, TimeUnit.SECONDS) ? 1 : 0) + (fb.get(10, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, wins);
            assertEquals(1, env.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_user WHERE user_name IN ('user_alpha', 'user_beta')",
                    Integer.class).intValue());
            assertEquals(1, env.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_admin_wechat_binding WHERE status = '0'",
                    Integer.class).intValue());
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    @Test
    void conflictOnUsernamePhoneOrWechatRollsBackAndLeavesInvitePending() throws Exception
    {
        Env env = new Env();
        ISysAdminWechatInviteService.CreatedInvite first = env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 2L, 100L, "首人", 24);
        env.runOnboardingTx(first.getInvite().getInviteId(), env.service.sha256Hex(first.getRawToken()),
                SUBJECT_A, "王一", "13933330001", "wangyi", "Pass12345");

        ISysAdminWechatInviteService.CreatedInvite second = env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 2L, 100L, "次人", 24);
        String secondHash = env.service.sha256Hex(second.getRawToken());
        Long secondId = second.getInvite().getInviteId();

        // 1) 登录名冲突
        assertThrows(ServiceException.class, () -> env.runOnboardingTx(
                secondId, secondHash, SUBJECT_B, "王二", "13933330002", "wangyi", "Pass12345"));
        // 2) 手机号冲突
        assertThrows(ServiceException.class, () -> env.runOnboardingTx(
                secondId, secondHash, SUBJECT_B, "王二", "13933330001", "wanger", "Pass12345"));
        // 3) 微信已绑定冲突
        assertThrows(ServiceException.class, () -> env.runOnboardingTx(
                secondId, secondHash, SUBJECT_A, "王二", "13933330002", "wanger", "Pass12345"));

        // 以上失败均不能消费 second 邀请，修改为无冲突信息后可正常开通
        assertNotNull(env.service.inspectValidInvite(second.getRawToken()));
        SysUser ok = env.runOnboardingTx(secondId, secondHash, SUBJECT_B, "王二", "13933330002", "wanger", "Pass12345");
        assertEquals("wanger", ok.getUserName());
    }

    @Test
    void blocksSuperAdminMnpOnlyAndPrivilegeEscalationRoles() throws Exception
    {
        Env env = new Env();
        // 禁止 roleId=1 超管角色
        assertThrows(ServiceException.class, () -> env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 1L, 100L, "越权超管", 24));
        // 禁止纯小程序角色 roleId=102
        assertThrows(ServiceException.class, () -> env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 102L, 100L, "小程序角色", 24));
        // 非超管仅拥有 system:goods:list，不得授予包含 system:user:add 的 roleId=2
        Set<String> editorPerms = Collections.singleton("system:goods:list");
        assertThrows(ServiceException.class, () -> env.service.createInvite(
                20L, editorPerms, 2L, 100L, "越权运营", 24));
        // 同权限子集角色 roleId=3 允许创建
        ISysAdminWechatInviteService.CreatedInvite allowed = env.service.createInvite(
                20L, editorPerms, 3L, 100L, "平权编辑", 24);
        assertNotNull(allowed.getInvite().getInviteId());
        // listAssignableRoles 仅返回 roleId=3
        List<SysRole> assignable = env.service.listAssignableRoles(20L, editorPerms);
        assertEquals(1, assignable.size());
        assertEquals(3L, assignable.get(0).getRoleId().longValue());
    }

    @Test
    void revokeExpiryAndUnbindRebindLifecycleWorks() throws Exception
    {
        Env env = new Env();
        // 撤销测试
        ISysAdminWechatInviteService.CreatedInvite revokable = env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 3L, 100L, "待作废", 24);
        env.service.revokeInvite(revokable.getInvite().getInviteId(), 1L);
        assertThrows(ServiceException.class, () -> env.service.inspectValidInvite(revokable.getRawToken()));

        // 过期测试
        ISysAdminWechatInviteService.CreatedInvite expirable = env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 3L, 100L, "待过期", 1);
        env.clock.addAndGet(3600L * 1000L + 1000L);
        assertThrows(ServiceException.class, () -> env.service.inspectValidInvite(expirable.getRawToken()));

        // 解绑后同一微信号可被新邀请重新绑定（验证 active_subject_hash NULL 唯一索引语义）
        ISysAdminWechatInviteService.CreatedInvite inv1 = env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 3L, 100L, "首次绑定", 24);
        SysUser u1 = env.runOnboardingTx(inv1.getInvite().getInviteId(), env.service.sha256Hex(inv1.getRawToken()),
                SUBJECT_A, "赵一", "13944440001", "zhaoyi", "Pass12345");
        assertTrue(env.service.selectActiveBoundUserIds().contains(u1.getUserId()));

        assertEquals(1, env.service.unbindUserWechat(u1.getUserId(), 1L));
        assertNull(env.service.selectActiveBindingBySubject(APP_ID, SUBJECT_A));

        ISysAdminWechatInviteService.CreatedInvite inv2 = env.service.createInvite(
                1L, Collections.singleton(Constants.ALL_PERMISSION), 3L, 100L, "重新绑定", 24);
        SysUser u2 = env.runOnboardingTx(inv2.getInvite().getInviteId(), env.service.sha256Hex(inv2.getRawToken()),
                SUBJECT_A, "赵二", "13944440002", "zhaoer", "Pass12345");
        SysAdminWechatBinding active = env.service.selectActiveBindingBySubject(APP_ID, SUBJECT_A);
        assertNotNull(active);
        assertEquals(u2.getUserId(), active.getUserId());
    }
}
