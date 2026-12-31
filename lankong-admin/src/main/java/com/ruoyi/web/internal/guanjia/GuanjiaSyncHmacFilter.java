package com.ruoyi.web.internal.guanjia;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.servlet.FilterChain;
import javax.servlet.ReadListener;
import javax.servlet.ServletException;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;
import javax.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.core.domain.AjaxResult;

/**
 * 拦截 /internal/guanjia-sync/** 的独立服务间 HMAC 鉴权过滤器
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class GuanjiaSyncHmacFilter extends OncePerRequestFilter
{
    public static final String PREFIX = "/internal/guanjia-sync/";
    public static final String SERVICE_ATTRIBUTE = "guanjiaSyncService";
    public static final String IDEMPOTENCY_KEY_ATTRIBUTE = "guanjiaSyncIdempotencyKey";
    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final GuanjiaSyncHmacVerifier verifier;

    public GuanjiaSyncHmacFilter(GuanjiaSyncHmacVerifier verifier)
    {
        this.verifier = verifier;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request)
    {
        String path = resolvePath(request);
        return !path.startsWith(PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException
    {
        try
        {
            byte[] body = readBodyWithLimit(request);
            CachedBodyRequest wrapped = new CachedBodyRequest(request, body);
            String path = resolvePath(request);
            String service = request.getHeader(GuanjiaSyncHmacVerifier.HEADER_SERVICE);
            String timestamp = request.getHeader(GuanjiaSyncHmacVerifier.HEADER_TIMESTAMP);
            String nonce = request.getHeader(GuanjiaSyncHmacVerifier.HEADER_NONCE);
            String idempotencyKey = request.getHeader(GuanjiaSyncHmacVerifier.HEADER_IDEMPOTENCY_KEY);
            String signature = request.getHeader(GuanjiaSyncHmacVerifier.HEADER_SIGNATURE);

            verifier.verify(service, timestamp, nonce, idempotencyKey, signature, request.getMethod(), path, body);
            wrapped.setAttribute(SERVICE_ATTRIBUTE, service);
            wrapped.setAttribute(IDEMPOTENCY_KEY_ATTRIBUTE, idempotencyKey);
            chain.doFilter(wrapped, response);
        }
        catch (GuanjiaSyncApiException e)
        {
            response.setStatus(e.getHttpStatus());
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType("application/json;charset=UTF-8");
            response.setHeader("Cache-Control", "no-store");
            response.getWriter().write(JSON.toJSONString(AjaxResult.error(e.getHttpStatus(), e.getMessage())));
        }
    }

    private static String resolvePath(HttpServletRequest request)
    {
        String uri = request.getRequestURI();
        String ctx = request.getContextPath();
        if (ctx != null && !ctx.isEmpty() && uri.startsWith(ctx))
        {
            return uri.substring(ctx.length());
        }
        return uri;
    }

    private static byte[] readBodyWithLimit(HttpServletRequest request) throws IOException
    {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        int n;
        ServletInputStream input = request.getInputStream();
        while ((n = input.read(buffer)) != -1)
        {
            total += n;
            if (total > MAX_BODY_BYTES)
            {
                throw new GuanjiaSyncApiException(413, "同步请求体超过 64KB 限制");
            }
            output.write(buffer, 0, n);
        }
        return output.toByteArray();
    }

    private static class CachedBodyRequest extends HttpServletRequestWrapper
    {
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] body)
        {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream()
        {
            final ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream()
            {
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { }
                @Override public int read() { return input.read(); }
            };
        }

        @Override
        public BufferedReader getReader()
        {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
