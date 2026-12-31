package com.ruoyi.web.internal.guanjia;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.ruoyi.common.core.redis.RedisCache;

/**
 * 聚英管家账号同步服务间 HMAC-SHA256 签名与防重放校验器（§4.1 协议）：
 * Canonical Payload:
 * <HTTP_METHOD>\n
 * <REQUEST_PATH_WITHOUT_QUERY>\n
 * <X-Sync-Timestamp>\n
 * <X-Sync-Nonce>\n
 * <X-Sync-Service>\n
 * <X-Sync-Idempotency-Key>\n
 * <SHA256_HEX(rawBodyBytes)>
 */
@Component
public class GuanjiaSyncHmacVerifier
{
    public static final String EXPECTED_INBOUND_SERVICE = "gathering-guanjia";
    public static final String OUTBOUND_SERVICE_NAME = "yixianghui-native";
    public static final String HEADER_SERVICE = "X-Sync-Service";
    public static final String HEADER_TIMESTAMP = "X-Sync-Timestamp";
    public static final String HEADER_NONCE = "X-Sync-Nonce";
    public static final String HEADER_IDEMPOTENCY_KEY = "X-Sync-Idempotency-Key";
    public static final String HEADER_SIGNATURE = "X-Sync-Signature";

    private static final long ALLOWED_SKEW_SECONDS = 300L;
    private static final long NONCE_TTL_SECONDS = 360L;
    private static final int MIN_SECRET_LENGTH = 32;
    private static final Pattern SAFE_NONCE = Pattern.compile("[A-Za-z0-9._:-]{16,128}");
    private static final Pattern SAFE_IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private static final Pattern HEX_SIGNATURE = Pattern.compile("[a-f0-9]{64}");

    private final RedisCache redisCache;
    private final String expectedService;
    private final String primarySecret;
    private final String previousSecret;

    @Autowired
    public GuanjiaSyncHmacVerifier(
            RedisCache redisCache,
            @Value("${guanjia.sync.expected-service:gathering-guanjia}") String expectedService,
            @Value("${guanjia.sync.inbound-secret:${GUANJIA_SYNC_TO_NATIVE_SECRET:}}") String primarySecret,
            @Value("${guanjia.sync.inbound-secret-previous:${GUANJIA_SYNC_TO_NATIVE_SECRET_PREVIOUS:}}") String previousSecret)
    {
        this.redisCache = redisCache;
        this.expectedService = isBlank(expectedService) ? EXPECTED_INBOUND_SERVICE : expectedService.trim();
        this.primarySecret = primarySecret == null ? "" : primarySecret.trim();
        this.previousSecret = previousSecret == null ? "" : previousSecret.trim();
    }

    protected long currentEpochSeconds()
    {
        return Instant.now().getEpochSecond();
    }

    public boolean isConfigured()
    {
        return primarySecret.length() >= MIN_SECRET_LENGTH;
    }

    public void verify(String service, String timestamp, String nonce, String idempotencyKey,
            String signature, String method, String path, byte[] body)
    {
        if (!isConfigured())
        {
            throw new GuanjiaSyncApiException(503, "聚英管家同步鉴权秘钥未配置");
        }
        if (!expectedService.equals(service))
        {
            throw new GuanjiaSyncApiException(401, "同步服务身份无效");
        }
        long epochSeconds = parseTimestamp(timestamp);
        if (Math.abs(currentEpochSeconds() - epochSeconds) > ALLOWED_SKEW_SECONDS)
        {
            throw new GuanjiaSyncApiException(401, "同步请求时间戳已过期");
        }
        if (nonce == null || !SAFE_NONCE.matcher(nonce).matches())
        {
            throw new GuanjiaSyncApiException(401, "同步请求 nonce 格式不正确");
        }
        String safeIdemKey = idempotencyKey == null ? "" : idempotencyKey;
        if (!safeIdemKey.isEmpty() && !SAFE_IDEMPOTENCY_KEY.matcher(safeIdemKey).matches())
        {
            throw new GuanjiaSyncApiException(401, "同步请求幂等键格式不正确");
        }
        if (signature == null || !HEX_SIGNATURE.matcher(signature).matches())
        {
            throw new GuanjiaSyncApiException(401, "同步请求签名格式无效");
        }

        String canonical = buildCanonicalPayload(method, path, timestamp, nonce, service, safeIdemKey, body);
        byte[] supplied = decodeHex(signature);
        boolean matched = MessageDigest.isEqual(hmacBytes(primarySecret, canonical), supplied);
        if (!matched && previousSecret.length() >= MIN_SECRET_LENGTH)
        {
            matched = MessageDigest.isEqual(hmacBytes(previousSecret, canonical), supplied);
        }
        if (!matched)
        {
            throw new GuanjiaSyncApiException(401, "同步请求签名校验失败");
        }

        String nonceKey = "guanjia:sync:nonce:" + sha256Hex((service + ":" + nonce).getBytes(StandardCharsets.UTF_8));
        if (!redisCache.setCacheObjectIfAbsent(nonceKey, "1", NONCE_TTL_SECONDS, TimeUnit.SECONDS))
        {
            throw new GuanjiaSyncApiException(409, "同步请求 nonce 已重放");
        }
    }

    public static String buildCanonicalPayload(String method, String pathWithoutQuery, String timestamp,
            String nonce, String service, String idempotencyKey, byte[] rawBody)
    {
        String normalizedMethod = method == null ? "" : method.toUpperCase();
        String normalizedPath = pathWithoutQuery == null ? "" : pathWithoutQuery;
        int queryIdx = normalizedPath.indexOf('?');
        if (queryIdx >= 0)
        {
            normalizedPath = normalizedPath.substring(0, queryIdx);
        }
        byte[] safeBody = rawBody == null ? new byte[0] : rawBody;
        return normalizedMethod + "\n"
                + normalizedPath + "\n"
                + (timestamp == null ? "" : timestamp) + "\n"
                + (nonce == null ? "" : nonce) + "\n"
                + (service == null ? "" : service) + "\n"
                + (idempotencyKey == null ? "" : idempotencyKey) + "\n"
                + sha256Hex(safeBody);
    }

    public static String signHex(String secret, String method, String pathWithoutQuery, String timestamp,
            String nonce, String service, String idempotencyKey, byte[] rawBody)
    {
        String canonical = buildCanonicalPayload(method, pathWithoutQuery, timestamp, nonce, service, idempotencyKey, rawBody);
        return encodeHex(hmacBytes(secret, canonical));
    }

    public static byte[] hmacBytes(String secret, String canonicalPayload)
    {
        try
        {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(canonicalPayload.getBytes(StandardCharsets.UTF_8));
        }
        catch (Exception e)
        {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    public static String sha256Hex(byte[] bytes)
    {
        try
        {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return encodeHex(digest);
        }
        catch (Exception e)
        {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String encodeHex(byte[] bytes)
    {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes)
        {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static byte[] decodeHex(String hex)
    {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++)
        {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static long parseTimestamp(String timestamp)
    {
        if (timestamp == null || timestamp.trim().isEmpty())
        {
            throw new GuanjiaSyncApiException(401, "缺少同步请求时间戳");
        }
        try
        {
            return Long.parseLong(timestamp.trim());
        }
        catch (NumberFormatException e)
        {
            throw new GuanjiaSyncApiException(401, "同步请求时间戳格式无效");
        }
    }

    private static boolean isBlank(String value)
    {
        return value == null || value.trim().isEmpty();
    }
}
