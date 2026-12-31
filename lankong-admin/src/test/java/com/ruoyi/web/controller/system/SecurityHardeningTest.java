package com.ruoyi.web.controller.system;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.ruoyi.common.utils.file.MimeTypeUtils;

import static org.junit.jupiter.api.Assertions.*;

class SecurityHardeningTest
{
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
    void securityConfigDoesNotPermitDruidSwaggerOrH5AdminAnonymously() throws Exception
    {
        String config = new String(Files.readAllBytes(Paths.get(
                "../ruoyi-framework/src/main/java/com/ruoyi/framework/config/SecurityConfig.java")),
                StandardCharsets.UTF_8);
        assertTrue(config.contains("\"/system/auth/unlock/**\").authenticated()"));
        assertTrue(config.contains("\"/internal/guanjia-sync/**\""));
        assertFalse(config.contains("\"/druid/**\""));
        assertFalse(config.contains("\"/swagger-ui.html\""));
        assertFalse(config.contains("\"/h5-admin/**\""));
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
