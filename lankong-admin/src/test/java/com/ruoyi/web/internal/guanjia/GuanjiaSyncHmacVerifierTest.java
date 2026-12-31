package com.ruoyi.web.internal.guanjia;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import com.ruoyi.common.core.redis.RedisCache;

import static org.junit.jupiter.api.Assertions.*;

class GuanjiaSyncHmacVerifierTest
{
    private static final String GOLDEN_SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String PREVIOUS_SECRET = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";

    static class MemoryCache extends RedisCache
    {
        final Map<String, Object> data = new ConcurrentHashMap<String, Object>();

        @Override
        public <T> boolean setCacheObjectIfAbsent(String key, T value, long timeout, TimeUnit unit)
        {
            return data.putIfAbsent(key, value) == null;
        }
    }

    static class FixedClockVerifier extends GuanjiaSyncHmacVerifier
    {
        long nowSeconds = 1767196800L;

        FixedClockVerifier(RedisCache cache, String primary, String previous)
        {
            super(cache, EXPECTED_INBOUND_SERVICE, primary, previous);
        }

        @Override
        protected long currentEpochSeconds()
        {
            return nowSeconds;
        }
    }

    @Test
    void goldenVectorMatchesCrossRepoCanonicalFormatAndAllowsPreviousSecretRotation()
    {
        byte[] body = "{\"eventId\":\"evt-001\",\"guanjiaAccountId\":\"acc-123\"}".getBytes(StandardCharsets.UTF_8);
        String canonical = GuanjiaSyncHmacVerifier.buildCanonicalPayload(
                "POST", "/internal/guanjia-sync/members/upsert?ignored=1",
                "1767196800", "nonce_0123456789abcdef",
                "gathering-guanjia", "evt-001", body);
        assertEquals("POST\n/internal/guanjia-sync/members/upsert\n1767196800\nnonce_0123456789abcdef\ngathering-guanjia\nevt-001\n"
                + GuanjiaSyncHmacVerifier.sha256Hex(body), canonical);

        MemoryCache cache = new MemoryCache();
        FixedClockVerifier verifier = new FixedClockVerifier(cache, GOLDEN_SECRET, PREVIOUS_SECRET);

        String primarySig = GuanjiaSyncHmacVerifier.signHex(
                GOLDEN_SECRET, "POST", "/internal/guanjia-sync/members/upsert",
                "1767196800", "nonce_0123456789abcdef",
                "gathering-guanjia", "evt-001", body);
        assertEquals(64, primarySig.length());
        verifier.verify("gathering-guanjia", "1767196800", "nonce_0123456789abcdef",
                "evt-001", primarySig, "POST", "/internal/guanjia-sync/members/upsert", body);

        // 重放同一 nonce 必须返回 409
        GuanjiaSyncApiException replay = assertThrows(GuanjiaSyncApiException.class, () ->
                verifier.verify("gathering-guanjia", "1767196800", "nonce_0123456789abcdef",
                        "evt-001", primarySig, "POST", "/internal/guanjia-sync/members/upsert", body));
        assertEquals(409, replay.getHttpStatus());

        // 双秘钥轮换：previousSecret 签名同样可通过
        String prevSig = GuanjiaSyncHmacVerifier.signHex(
                PREVIOUS_SECRET, "POST", "/internal/guanjia-sync/members/upsert",
                "1767196800", "nonce_fedcba9876543210",
                "gathering-guanjia", "evt-002", body);
        verifier.verify("gathering-guanjia", "1767196800", "nonce_fedcba9876543210",
                "evt-002", prevSig, "POST", "/internal/guanjia-sync/members/upsert", body);
    }

    @Test
    void unconfiguredSecretFailsClosedWith503AndExpiredTimestampFailsWith401()
    {
        MemoryCache cache = new MemoryCache();
        FixedClockVerifier unconfigured = new FixedClockVerifier(cache, "", "");
        String fakeSig = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        GuanjiaSyncApiException e503 = assertThrows(GuanjiaSyncApiException.class, () ->
                unconfigured.verify("gathering-guanjia", "1767196800", "nonce_0123456789abcdef",
                        "evt-1", fakeSig, "GET", "/internal/guanjia-sync/health", new byte[0]));
        assertEquals(503, e503.getHttpStatus());

        FixedClockVerifier verifier = new FixedClockVerifier(cache, GOLDEN_SECRET, "");
        String staleTs = String.valueOf(verifier.nowSeconds - 301L);
        String sig = GuanjiaSyncHmacVerifier.signHex(
                GOLDEN_SECRET, "GET", "/internal/guanjia-sync/health",
                staleTs, "nonce_0123456789abcd", "gathering-guanjia", "evt-2", new byte[0]);
        GuanjiaSyncApiException e401 = assertThrows(GuanjiaSyncApiException.class, () ->
                verifier.verify("gathering-guanjia", staleTs, "nonce_0123456789abcd",
                        "evt-2", sig, "GET", "/internal/guanjia-sync/health", new byte[0]));
        assertEquals(401, e401.getHttpStatus());
    }

    @Test
    void filterRejectsBodyExceeding64KBWith413() throws Exception
    {
        MemoryCache cache = new MemoryCache();
        FixedClockVerifier verifier = new FixedClockVerifier(cache, GOLDEN_SECRET, "");
        GuanjiaSyncHmacFilter filter = new GuanjiaSyncHmacFilter(verifier);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/internal/guanjia-sync/members/upsert");
        req.setContent(new byte[65 * 1024]);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        assertEquals(413, res.getStatus());
    }
}
