package com.ruoyi.web.internal.guanjia;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import com.ruoyi.common.constant.CacheConstants;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.core.redis.RedisCache;
import com.ruoyi.framework.web.service.AdminSessionRevoker;

import static org.junit.jupiter.api.Assertions.*;

class AdminSessionRevokerTest
{
    static class InMemoryRedis extends RedisCache
    {
        final Map<String, Object> kv = new ConcurrentHashMap<String, Object>();
        final Map<String, Set<Object>> sets = new ConcurrentHashMap<String, Set<Object>>();

        @Override
        public <T> void setCacheObject(String key, T value, Integer timeout, TimeUnit unit)
        {
            kv.put(key, value);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T getCacheObject(String key)
        {
            return (T) kv.get(key);
        }

        @Override
        public boolean deleteObject(String key)
        {
            boolean a = kv.remove(key) != null;
            boolean b = sets.remove(key) != null;
            return a || b;
        }

        @Override
        public boolean deleteObject(Collection collection)
        {
            boolean any = false;
            for (Object k : collection)
            {
                if (deleteObject(String.valueOf(k))) any = true;
            }
            return any;
        }

        @Override
        public <T> long addCacheSetValue(String key, T value, long timeout, TimeUnit unit)
        {
            sets.computeIfAbsent(key, k -> Collections.synchronizedSet(new HashSet<Object>())).add(value);
            return 1L;
        }

        @Override
        public <T> long removeCacheSetValue(String key, T value)
        {
            Set<Object> s = sets.get(key);
            return (s != null && s.remove(value)) ? 1L : 0L;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> Set<T> getCacheSet(String key)
        {
            Set<Object> s = sets.get(key);
            return s == null ? Collections.<T>emptySet() : (Set<T>) new HashSet<Object>(s);
        }
    }

    @Test
    void revokesTrackedTokensImmediatelyAndMarksLegacyPreCutoffTokensRevoked() throws Exception
    {
        InMemoryRedis redis = new InMemoryRedis();
        final long[] clock = new long[] { 10_000L };
        AdminSessionRevoker revoker = new AdminSessionRevoker()
        {
            @Override
            protected long nowMillis()
            {
                return clock[0];
            }
        };
        Field f = AdminSessionRevoker.class.getDeclaredField("redisCache");
        f.setAccessible(true);
        f.set(revoker, redis);

        // 模拟用户 88 有两个在线 token 以及一个未登记索引的存量老 token
        redis.setCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "uuid-1", "session1", 30, TimeUnit.MINUTES);
        redis.setCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "uuid-2", "session2", 30, TimeUnit.MINUTES);
        revoker.trackUserToken(88L, "uuid-1");
        revoker.trackUserToken(88L, "uuid-2");

        LoginUser legacySession = new LoginUser(88L, 100L, new SysUser(88L), Collections.singleton("system:user:list"));
        legacySession.setLoginTime(9_000L);
        assertFalse(revoker.isRevoked(legacySession));

        // 停用触发强踢
        int deleted = revoker.revokeUserSessions(88L);
        assertEquals(2, deleted);
        assertNull(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "uuid-1"));
        assertNull(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "uuid-2"));
        assertTrue(revoker.isRevoked(legacySession));

        // 强踢之后重新登录的新会话不受影响
        LoginUser freshSession = new LoginUser(88L, 100L, new SysUser(88L), Collections.singleton("system:user:list"));
        freshSession.setLoginTime(10_500L);
        assertFalse(revoker.isRevoked(freshSession));
    }
}
