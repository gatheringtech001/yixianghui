package com.ruoyi.web.internal.guanjia;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.system.domain.SysGuanjiaSyncOutbox;
import com.ruoyi.system.mapper.GuanjiaAccountSyncMapper;

/**
 * 老后台 → 聚英管家 反向安全吊销 Outbox 派发器（30s 定时补偿 + 即时触发，指数退避）
 *
 * <p>路径契约说明：线上 gatheringtech Nginx 配置 {@code location ^~ /guanjia/ { proxy_pass http://127.0.0.1:4318/; }}
 * 会剥离 {@code /guanjia} 前缀，因此公开请求 URL 必须包含 {@code /guanjia} 前缀，而 HMAC canonical path
 * 必须使用 Node 实际接收的内部路径 {@code /api/internal/native-sync/revoke}。
 */
@Component
public class GuanjiaReverseRevokeDispatcher
{
    public static final String PROXY_PREFIX = "/guanjia";
    public static final String CANONICAL_REVOKE_PATH = "/api/internal/native-sync/revoke";
    public static final String REVOKE_PATH = PROXY_PREFIX + CANONICAL_REVOKE_PATH;
    private static final Logger log = LoggerFactory.getLogger(GuanjiaReverseRevokeDispatcher.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int[] BACKOFF_SECONDS = new int[] { 10, 30, 120, 600, 1800, 3600 };

    @Value("${guanjia.sync.guanjia-origin:https://gatheringtech.com/guanjia}")
    private String guanjiaOrigin = "https://gatheringtech.com/guanjia";

    @Value("${guanjia.sync.revoke-path:${guanjia.sync.guanjia-revoke-path:/api/internal/native-sync/revoke}}")
    private String guanjiaRevokePath = CANONICAL_REVOKE_PATH;

    @Value("${guanjia.sync.outbound-secret:${NATIVE_SYNC_TO_GUANJIA_SECRET:}}")
    private String outboundSecret = "";

    @Autowired
    private GuanjiaAccountSyncMapper syncMapper;

    protected Date now()
    {
        return new Date();
    }

    protected HttpURLConnection openConnection(String url) throws IOException
    {
        return (HttpURLConnection) new URL(url).openConnection();
    }

    public boolean isConfigured()
    {
        return StringUtils.isNotEmpty(outboundSecret) && outboundSecret.trim().length() >= 32
                && StringUtils.isNotEmpty(guanjiaOrigin)
                && guanjiaOrigin.trim().startsWith("https://");
    }

    /**
     * 规范化 HMAC 签名使用的服务端内部 Canonical Path（剥离 /guanjia 代理前缀与 query）
     */
    static String resolveCanonicalPath(String configuredPath)
    {
        String path = configuredPath == null ? "" : configuredPath.trim();
        if (path.isEmpty())
        {
            return CANONICAL_REVOKE_PATH;
        }
        int queryIdx = path.indexOf('?');
        if (queryIdx >= 0)
        {
            path = path.substring(0, queryIdx);
        }
        if (!path.startsWith("/"))
        {
            path = "/" + path;
        }
        while (path.startsWith(PROXY_PREFIX + "/"))
        {
            path = path.substring(PROXY_PREFIX.length());
        }
        return path.isEmpty() || "/".equals(path) ? CANONICAL_REVOKE_PATH : path;
    }

    /**
     * 规范化发往聚英管家的公开 HTTPS 请求 URL，自动防 /guanjia/guanjia 重复拼接：
     * 无论 origin 配为 https://gatheringtech.com 还是 https://gatheringtech.com/guanjia，
     * 且无论 path 配为 /api/internal/native-sync/revoke 还是 /guanjia/api/internal/native-sync/revoke，
     * 均精确输出 https://gatheringtech.com/guanjia/api/internal/native-sync/revoke。
     */
    static String resolvePublicUrl(String configuredOrigin, String configuredPath)
    {
        String origin = trimTrailingSlash(configuredOrigin == null ? "" : configuredOrigin.trim());
        String canonicalPath = resolveCanonicalPath(configuredPath);

        while (origin.endsWith(PROXY_PREFIX + PROXY_PREFIX))
        {
            origin = origin.substring(0, origin.length() - PROXY_PREFIX.length());
        }
        if (origin.endsWith(PROXY_PREFIX))
        {
            return origin + canonicalPath;
        }
        String originPath = extractOriginPath(origin);
        if (originPath.isEmpty() || "/".equals(originPath))
        {
            return origin + PROXY_PREFIX + canonicalPath;
        }
        return origin + canonicalPath;
    }

    private static String extractOriginPath(String origin)
    {
        try
        {
            String path = URI.create(origin).getPath();
            return path == null ? "" : path;
        }
        catch (IllegalArgumentException e)
        {
            return "";
        }
    }

    @Scheduled(fixedDelay = 30000L)
    public int dispatchPending()
    {
        if (!isConfigured() || syncMapper == null)
        {
            return 0;
        }
        Date now = now();
        List<SysGuanjiaSyncOutbox> due = syncMapper.selectDueOutbox(now, 20);
        if (due == null || due.isEmpty())
        {
            return 0;
        }
        int sent = 0;
        for (SysGuanjiaSyncOutbox item : due)
        {
            if (sendOne(item))
            {
                sent++;
            }
        }
        return sent;
    }

    public void triggerAsyncDispatch()
    {
        if (!isConfigured())
        {
            return;
        }
        try
        {
            dispatchPending();
        }
        catch (RuntimeException e)
        {
            log.warn("Immediate reverse revoke dispatch deferred to scheduler: {}", e.getClass().getSimpleName());
        }
    }

    boolean sendOne(SysGuanjiaSyncOutbox item)
    {
        Date now = now();
        String fullUrl = resolvePublicUrl(guanjiaOrigin, guanjiaRevokePath);
        String canonicalPath = resolveCanonicalPath(guanjiaRevokePath);

        byte[] rawBody = item.getPayloadJson().getBytes(StandardCharsets.UTF_8);
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = randomNonce();
        String signature = GuanjiaSyncHmacVerifier.signHex(
                outboundSecret.trim(), "POST", canonicalPath, timestamp, nonce,
                GuanjiaSyncHmacVerifier.OUTBOUND_SERVICE_NAME, item.getEventId(), rawBody);

        HttpURLConnection conn = null;
        try
        {
            conn = openConnection(fullUrl);
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(10000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
            conn.setRequestProperty(GuanjiaSyncHmacVerifier.HEADER_SERVICE, GuanjiaSyncHmacVerifier.OUTBOUND_SERVICE_NAME);
            conn.setRequestProperty(GuanjiaSyncHmacVerifier.HEADER_TIMESTAMP, timestamp);
            conn.setRequestProperty(GuanjiaSyncHmacVerifier.HEADER_NONCE, nonce);
            conn.setRequestProperty(GuanjiaSyncHmacVerifier.HEADER_IDEMPOTENCY_KEY, item.getEventId());
            conn.setRequestProperty(GuanjiaSyncHmacVerifier.HEADER_SIGNATURE, signature);

            try (OutputStream out = conn.getOutputStream())
            {
                out.write(rawBody);
                out.flush();
            }

            int code = conn.getResponseCode();
            if (code >= 200 && code < 300)
            {
                syncMapper.markOutboxSent(item.getId(), now);
                log.info("Reverse revoke sent to Guanjia: eventId={} action={} guanjiaAccountId={}",
                        item.getEventId(), item.getAction(), item.getGuanjiaAccountId());
                return true;
            }
            scheduleRetry(item, "HTTP " + code, now);
            return false;
        }
        catch (Exception e)
        {
            scheduleRetry(item, e.getClass().getSimpleName(), now);
            return false;
        }
        finally
        {
            if (conn != null)
            {
                conn.disconnect();
            }
        }
    }

    private void scheduleRetry(SysGuanjiaSyncOutbox item, String errorSummary, Date now)
    {
        int nextAttempts = (item.getAttempts() == null ? 0 : item.getAttempts().intValue()) + 1;
        int delayIdx = Math.min(nextAttempts - 1, BACKOFF_SECONDS.length - 1);
        Date nextTime = new Date(now.getTime() + BACKOFF_SECONDS[delayIdx] * 1000L);
        String nextStatus = nextAttempts >= 10 ? SysGuanjiaSyncOutbox.STATUS_FAILED : SysGuanjiaSyncOutbox.STATUS_PENDING;
        String safeError = errorSummary == null ? "unknown" : errorSummary;
        if (safeError.length() > 240)
        {
            safeError = safeError.substring(0, 240);
        }
        syncMapper.markOutboxRetry(item.getId(), nextStatus, nextAttempts, nextTime, safeError, now);
        log.warn("Reverse revoke delivery failed: eventId={} attempts={} status={} err={}",
                item.getEventId(), nextAttempts, nextStatus, safeError);
    }

    private static String randomNonce()
    {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return GuanjiaSyncHmacVerifier.encodeHex(bytes);
    }

    private static String trimTrailingSlash(String s)
    {
        String v = s;
        while (v.endsWith("/"))
        {
            v = v.substring(0, v.length() - 1);
        }
        return v;
    }
}
