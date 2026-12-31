package com.ruoyi.web.controller.system;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.core.redis.RedisCache;
import com.ruoyi.common.utils.file.MimeTypeUtils;
import com.ruoyi.framework.config.SecurityConfig;
import com.ruoyi.framework.config.properties.PermitAllUrlProperties;
import com.ruoyi.framework.security.filter.JwtAuthenticationTokenFilter;
import com.ruoyi.framework.security.handle.AuthenticationEntryPointImpl;
import com.ruoyi.framework.security.handle.LogoutSuccessHandlerImpl;
import com.ruoyi.framework.web.service.TokenService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringJUnitWebConfig(SecurityHardeningTest.SecurityChainTestConfig.class)
@TestPropertySource(properties = {
    "token.header=Authorization",
    "token.secret=test-secret-key-for-security-filter-chain",
    "token.expireTime=30"
})
class SecurityHardeningTest
{
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({
        SecurityConfig.class,
        AuthenticationEntryPointImpl.class,
        LogoutSuccessHandlerImpl.class,
        JwtAuthenticationTokenFilter.class,
        ProbeController.class
    })
    static class SecurityChainTestConfig
    {
        @Bean
        UserDetailsService userDetailsService()
        {
            return mock(UserDetailsService.class);
        }

        @Bean
        @SuppressWarnings("rawtypes")
        RedisTemplate redisTemplate()
        {
            return mock(RedisTemplate.class);
        }

        @Bean
        RedisCache redisCache()
        {
            return mock(RedisCache.class);
        }

        @Bean
        TokenService tokenService()
        {
            TokenService mockTokens = mock(TokenService.class);
            when(mockTokens.getLoginUser(any())).thenReturn(null);
            return mockTokens;
        }

        @Bean
        PermitAllUrlProperties permitAllUrlProperties()
        {
            PermitAllUrlProperties props = new PermitAllUrlProperties()
            {
                @Override
                public void afterPropertiesSet()
                {
                    setUrls(Collections.<String>emptyList());
                }
            };
            return props;
        }

        @Bean
        CorsFilter corsFilter()
        {
            UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
            source.registerCorsConfiguration("/**", new CorsConfiguration());
            return new CorsFilter(source);
        }
    }

    @RestController
    static class ProbeController
    {
        final AtomicInteger blockedResourceHits = new AtomicInteger();
        final AtomicInteger unlockHits = new AtomicInteger();
        final AtomicInteger publicHtmlHits = new AtomicInteger();

        @GetMapping("/druid/index.html")
        public String druidIndex()
        {
            blockedResourceHits.incrementAndGet();
            return "DRUID_EXPOSED";
        }

        @GetMapping("/h5-admin/index.html")
        public String h5AdminIndex()
        {
            blockedResourceHits.incrementAndGet();
            return "H5_ADMIN_EXPOSED";
        }

        @GetMapping("/swagger-ui.html")
        public String swaggerUi()
        {
            blockedResourceHits.incrementAndGet();
            return "SWAGGER_EXPOSED";
        }

        @GetMapping("/v3/api-docs")
        public String v3ApiDocs()
        {
            blockedResourceHits.incrementAndGet();
            return "APIDOCS_EXPOSED";
        }

        @DeleteMapping("/system/auth/unlock/{authId}")
        public String unlockAuth(@PathVariable("authId") Long authId)
        {
            unlockHits.incrementAndGet();
            return "UNLOCKED_" + authId;
        }

        @GetMapping("/index.html")
        public String publicIndex()
        {
            publicHtmlHits.incrementAndGet();
            return "PUBLIC_INDEX";
        }
    }

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private FilterChainProxy springSecurityFilterChain;

    @Autowired
    private ProbeController probeController;

    private MockMvc mockMvc()
    {
        return MockMvcBuilders.webAppContextSetup(wac)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void realSecurityFilterChainBlocksDruidH5AdminSwaggerBeforeHtmlWildcard() throws Exception
    {
        probeController.blockedResourceHits.set(0);
        probeController.publicHtmlHits.set(0);
        MockMvc mvc = mockMvc();

        String[] deniedPaths = new String[] {
            "/druid/index.html",
            "/h5-admin/index.html",
            "/swagger-ui.html",
            "/v3/api-docs"
        };
        for (String path : deniedPaths)
        {
            MvcResult res = mvc.perform(get(path)).andReturn();
            String body = res.getResponse().getContentAsString();
            JSONObject json = JSONObject.parseObject(body);
            assertNotNull(json, "Expected JSON error response for " + path + ", got: " + body);
            assertEquals(401, json.getIntValue("code"), "Expected RuoYi code=401 for " + path);
            assertFalse(body.contains("EXPOSED"), "Controller should never execute for " + path);
        }
        assertEquals(0, probeController.blockedResourceHits.get(),
                "Blocked Druid/H5-admin/Swagger endpoints must never reach controllers or static handlers");

        // 正常静态首页 /index.html 依然可匿名访问（未破坏正常静态资源路由）
        MvcResult publicRes = mvc.perform(get("/index.html")).andReturn();
        assertEquals(200, publicRes.getResponse().getStatus());
        assertEquals("PUBLIC_INDEX", publicRes.getResponse().getContentAsString());
        assertEquals(1, probeController.publicHtmlHits.get());
    }

    @Test
    void realSecurityFilterChainBlocksAnonymousUnlockAuthBeforeController() throws Exception
    {
        probeController.unlockHits.set(0);
        MockMvc mvc = mockMvc();

        MvcResult res = mvc.perform(delete("/system/auth/unlock/999999")).andReturn();
        String body = res.getResponse().getContentAsString();
        JSONObject json = JSONObject.parseObject(body);
        assertNotNull(json, "Expected JSON error response, got: " + body);
        assertEquals(401, json.getIntValue("code"));
        assertEquals(0, probeController.unlockHits.get(),
                "Anonymous DELETE /system/auth/unlock/{id} must be blocked by SecurityFilterChain before reaching controller");
    }

    @Test
    void uploadWhitelistBlocksHtmlHtmAndSwfToPreventStoredXss()
    {
        List<String> allowed = Arrays.asList(MimeTypeUtils.DEFAULT_ALLOWED_EXTENSION);
        assertFalse(allowed.contains("html"));
        assertFalse(allowed.contains("htm"));
        assertFalse(allowed.contains("swf"));
        assertTrue(allowed.contains("png"));
        assertTrue(allowed.contains("pdf"));
        assertTrue(allowed.contains("xlsx"));
    }

    @Test
    void testControllerAndH5AdminLegacyBundleAreRemoved()
    {
        assertFalse(Files.exists(Paths.get("src/main/java/com/ruoyi/web/controller/tool/TestController.java")));
        assertFalse(Files.exists(Paths.get("src/main/resources/h5-admin/index.html")));
        assertFalse(Files.exists(Paths.get("src/main/java/com/ruoyi/web/controller/system/Test.java")));
        assertFalse(Files.exists(Paths.get("../ruoyi-ui/src/utils/jsencrypt.js")));
    }

    @Test
    void mnpRandomPasswordIsHighEntropyAndAdminPasswordPolicyRequiresAlphaNumeric8Plus()
    {
        String p1 = SysAuthController.generateRandomMnpPassword();
        String p2 = SysAuthController.generateRandomMnpPassword();
        assertEquals(64, p1.length());
        assertNotEquals(p1, p2);
        assertNotEquals("123456", p1);

        assertNotNull(SysUserController.validateAdminPasswordStrength("123456"));
        assertNotNull(SysUserController.validateAdminPasswordStrength("12345678"));
        assertNotNull(SysUserController.validateAdminPasswordStrength("abcdefgh"));
        assertNull(SysUserController.validateAdminPasswordStrength("Admin2026"));
    }
}
