package com.ruoyi.framework.web.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.ruoyi.common.constant.CacheConstants;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.core.redis.RedisCache;
import com.ruoyi.common.utils.StringUtils;

/**
 * 后台管理员 O(1) 秒级会话强踢器：
 * 1) 基于 login_user_tokens:{userId} 索引集合精准删除全部 login_tokens:{uuid}（零 KEYS * 扫描风险）；
 * 2) 同步写入 user_revoked_before:{userId} 时间戳，覆盖上线前已签发的老 Token。
 */
@Component
public class AdminSessionRevoker
{
    public static final String USER_TOKENS_KEY_PREFIX = "login_user_tokens:";
    public static final String USER_REVOKED_BEFORE_KEY_PREFIX = "user_revoked_before:";
    private static final Logger log = LoggerFactory.getLogger(AdminSessionRevoker.class);

    @Value("${token.expireTime:30}")
    private int expireTime = 30;

    @Autowired
    private RedisCache redisCache;

    protected long nowMillis()
    {
        return System.currentTimeMillis();
    }

    public static String userTokensKey(Long userId)
    {
        return USER_TOKENS_KEY_PREFIX + userId;
    }

    public static String revokedBeforeKey(Long userId)
    {
        return USER_REVOKED_BEFORE_KEY_PREFIX + userId;
    }

    /**
     * 签发或刷新令牌时登记 userId -> tokenUuid 索引
     */
    public void trackUserToken(Long userId, String tokenUuid)
    {
        if (userId == null || StringUtils.isEmpty(tokenUuid) || redisCache == null)
        {
            return;
        }
        int ttlMinutes = Math.max(expireTime, 30) + 5;
        redisCache.addCacheSetValue(userTokensKey(userId), tokenUuid, ttlMinutes, TimeUnit.MINUTES);
    }

    /**
     * 登出/删除单条令牌时从索引移除
     */
    public void untrackUserToken(Long userId, String tokenUuid)
    {
        if (userId == null || StringUtils.isEmpty(tokenUuid) || redisCache == null)
        {
            return;
        }
        redisCache.removeCacheSetValue(userTokensKey(userId), tokenUuid);
    }

    /**
     * 判断该 LoginUser 是否已被 revoked_before 强踢
     */
    public boolean isRevoked(LoginUser loginUser)
    {
        if (loginUser == null || loginUser.getUserId() == null || redisCache == null)
        {
            return false;
        }
        Object raw = redisCache.getCacheObject(revokedBeforeKey(loginUser.getUserId()));
        if (raw == null)
        {
            return false;
        }
        long revokedBefore;
        if (raw instanceof Number)
        {
            revokedBefore = ((Number) raw).longValue();
        }
        else
        {
            try
            {
                revokedBefore = Long.parseLong(String.valueOf(raw));
            }
            catch (NumberFormatException e)
            {
                return false;
            }
        }
        Long loginTime = loginUser.getLoginTime();
        return loginTime == null || loginTime.longValue() < revokedBefore;
    }

    /**
     * 秒级吊销指定用户的全部在线 JWT 会话
     *
     * @param userId 目标 sys_user.user_id
     * @return 本次精准清理的在线 token 数量
     */
    public int revokeUserSessions(Long userId)
    {
        if (userId == null || userId <= 0L || redisCache == null)
        {
            return 0;
        }
        long cutoff = nowMillis();
        int ttlMinutes = Math.max(expireTime, 30) + 5;
        redisCache.setCacheObject(revokedBeforeKey(userId), Long.valueOf(cutoff), Integer.valueOf(ttlMinutes), TimeUnit.MINUTES);

        String indexKey = userTokensKey(userId);
        Set<Object> tokenUuids = redisCache.getCacheSet(indexKey);
        int deleted = 0;
        if (tokenUuids != null && !tokenUuids.isEmpty())
        {
            List<String> keysToDelete = new ArrayList<String>(tokenUuids.size());
            for (Object item : tokenUuids)
            {
                if (item != null)
                {
                    String uuid = String.valueOf(item).trim();
                    if (!uuid.isEmpty())
                    {
                        keysToDelete.add(CacheConstants.LOGIN_TOKEN_KEY + uuid);
                    }
                }
            }
            if (!keysToDelete.isEmpty())
            {
                redisCache.deleteObject(keysToDelete);
                deleted = keysToDelete.size();
            }
        }
        redisCache.deleteObject(indexKey);
        log.info("Revoked admin sessions: userId={} deletedTokens={} cutoff={}", userId, deleted, cutoff);
        return deleted;
    }
}
