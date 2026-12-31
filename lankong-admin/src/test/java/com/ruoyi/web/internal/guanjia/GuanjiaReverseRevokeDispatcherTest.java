package com.ruoyi.web.internal.guanjia;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import com.ruoyi.system.domain.SysGuanjiaSyncOutbox;
import com.ruoyi.system.mapper.GuanjiaAccountSyncMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class GuanjiaReverseRevokeDispatcherTest
{
    private static final String SECRET = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";
    private static final String EXPECTED_PUBLIC_URL = "https://gatheringtech.com/guanjia/api/internal/native-sync/revoke";
    private static final String EXPECTED_CANONICAL_PATH = "/api/internal/native-sync/revoke";

    static class CapturingConnection extends HttpURLConnection
    {
        final String capturedUrl;
        final Map<String, String> headers = new HashMap<String, String>();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        int statusCode = 200;
        boolean disconnected = false;

        CapturingConnection(String url) throws Exception
        {
            super(new URL(url));
            this.capturedUrl = url;
        }

        @Override
        public void setRequestProperty(String key, String value)
        {
            headers.put(key, value);
        }

        @Override
        public OutputStream getOutputStream()
        {
            return body;
        }

        @Override
        public int getResponseCode()
        {
            return statusCode;
        }

        @Override
        public void disconnect()
        {
            disconnected = true;
        }

        @Override
        public boolean usingProxy()
        {
            return false;
        }

        @Override
        public void connect()
        {
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception
    {
        Field f = GuanjiaReverseRevokeDispatcher.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    @Test
    void normalizesPublicUrlAndCanonicalPathAcrossOriginAndPathVariants()
    {
        assertEquals(EXPECTED_PUBLIC_URL,
                GuanjiaReverseRevokeDispatcher.resolvePublicUrl("https://gatheringtech.com/guanjia", "/api/internal/native-sync/revoke"));
        assertEquals(EXPECTED_PUBLIC_URL,
                GuanjiaReverseRevokeDispatcher.resolvePublicUrl("https://gatheringtech.com/guanjia/", "/guanjia/api/internal/native-sync/revoke"));
        assertEquals(EXPECTED_PUBLIC_URL,
                GuanjiaReverseRevokeDispatcher.resolvePublicUrl("https://gatheringtech.com", "/api/internal/native-sync/revoke"));
        assertEquals(EXPECTED_PUBLIC_URL,
                GuanjiaReverseRevokeDispatcher.resolvePublicUrl("https://gatheringtech.com/", "/guanjia/api/internal/native-sync/revoke"));

        assertEquals(EXPECTED_CANONICAL_PATH,
                GuanjiaReverseRevokeDispatcher.resolveCanonicalPath("/api/internal/native-sync/revoke"));
        assertEquals(EXPECTED_CANONICAL_PATH,
                GuanjiaReverseRevokeDispatcher.resolveCanonicalPath("/guanjia/api/internal/native-sync/revoke"));
        assertEquals(EXPECTED_CANONICAL_PATH,
                GuanjiaReverseRevokeDispatcher.resolveCanonicalPath("/guanjia/api/internal/native-sync/revoke?foo=bar"));
    }

    @Test
    void sendOneUsesPublicGuanjiaUrlAndSignsStrippedNodeCanonicalPathForBothOriginStyles() throws Exception
    {
        String[] origins = new String[] {
            "https://gatheringtech.com/guanjia",
            "https://gatheringtech.com"
        };
        String[] paths = new String[] {
            "/api/internal/native-sync/revoke",
            "/guanjia/api/internal/native-sync/revoke"
        };

        for (String origin : origins)
        {
            for (String path : paths)
            {
                final CapturingConnection[] box = new CapturingConnection[1];
                GuanjiaAccountSyncMapper mapper = mock(GuanjiaAccountSyncMapper.class);
                GuanjiaReverseRevokeDispatcher dispatcher = new GuanjiaReverseRevokeDispatcher()
                {
                    @Override
                    protected HttpURLConnection openConnection(String url) throws IOException
                    {
                        try
                        {
                            box[0] = new CapturingConnection(url);
                            return box[0];
                        }
                        catch (Exception e)
                        {
                            throw new IOException(e);
                        }
                    }
                };
                setField(dispatcher, "guanjiaOrigin", origin);
                setField(dispatcher, "guanjiaRevokePath", path);
                setField(dispatcher, "outboundSecret", SECRET);
                setField(dispatcher, "syncMapper", mapper);

                SysGuanjiaSyncOutbox item = new SysGuanjiaSyncOutbox();
                item.setId(7L);
                item.setEventId("evt-revoke-001");
                item.setAction(SysGuanjiaSyncOutbox.ACTION_DISABLE_USER);
                item.setGuanjiaAccountId("gj-acc-1");
                item.setPayloadJson("{\"eventId\":\"evt-revoke-001\",\"action\":\"DISABLE_USER\",\"guanjiaAccountId\":\"gj-acc-1\"}");

                assertTrue(dispatcher.sendOne(item));
                CapturingConnection conn = box[0];
                assertNotNull(conn);
                assertTrue(conn.disconnected);
                // 1) 公开请求 URL 精确为 https://gatheringtech.com/guanjia/api/internal/native-sync/revoke，绝无双 /guanjia
                assertEquals(EXPECTED_PUBLIC_URL, conn.capturedUrl);
                assertFalse(conn.capturedUrl.contains("/guanjia/guanjia"));

                // 2) HMAC 签名严格使用 Node 侧剥离 /guanjia 后的内部路径 /api/internal/native-sync/revoke
                String expectedSig = GuanjiaSyncHmacVerifier.signHex(
                        SECRET,
                        "POST",
                        EXPECTED_CANONICAL_PATH,
                        conn.headers.get(GuanjiaSyncHmacVerifier.HEADER_TIMESTAMP),
                        conn.headers.get(GuanjiaSyncHmacVerifier.HEADER_NONCE),
                        GuanjiaSyncHmacVerifier.OUTBOUND_SERVICE_NAME,
                        "evt-revoke-001",
                        item.getPayloadJson().getBytes(StandardCharsets.UTF_8));
                assertEquals(expectedSig, conn.headers.get(GuanjiaSyncHmacVerifier.HEADER_SIGNATURE));

                // 确认不是用带 /guanjia 前缀的公开路径签的名
                String wrongPublicPathSig = GuanjiaSyncHmacVerifier.signHex(
                        SECRET,
                        "POST",
                        "/guanjia/api/internal/native-sync/revoke",
                        conn.headers.get(GuanjiaSyncHmacVerifier.HEADER_TIMESTAMP),
                        conn.headers.get(GuanjiaSyncHmacVerifier.HEADER_NONCE),
                        GuanjiaSyncHmacVerifier.OUTBOUND_SERVICE_NAME,
                        "evt-revoke-001",
                        item.getPayloadJson().getBytes(StandardCharsets.UTF_8));
                assertNotEquals(wrongPublicPathSig, conn.headers.get(GuanjiaSyncHmacVerifier.HEADER_SIGNATURE));

                verify(mapper, times(1)).markOutboxSent(eq(7L), any(Date.class));
            }
        }
    }
}
