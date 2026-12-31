package com.ruoyi.web.controller.system;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.servlet.http.*;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.constant.Constants;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.core.redis.RedisCache;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.framework.manager.AsyncManager;
import com.ruoyi.framework.manager.factory.AsyncFactory;
import com.ruoyi.framework.web.service.*;
import com.ruoyi.system.domain.SysAdminWechatBinding;
import com.ruoyi.system.domain.SysAdminWechatInvite;
import com.ruoyi.system.service.ISysAdminWechatInviteService;
import com.ruoyi.system.service.ISysUserService;
import org.springframework.beans.factory.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Native QR login and one-time WeChat admin onboarding. All state, OAuth and administrator checks stay on this server. */
@RestController
@RequestMapping("/system/auth/guanjia")
public class GuanjiaLoginController {
    static final String ORIGIN = "https://shzxj.lk01.cn";
    static final String PATH = "/api/system/auth/guanjia";
    static final String DESKTOP = "jy_native_qr", MOBILE = "jy_native_mobile";
    static final String INVITE_MOBILE = "jy_native_invite_mobile", ONBOARDING = "jy_native_onboarding";
    static final String FLOW_LOGIN = "login", FLOW_INVITE = "invite";
    private static final long INVITE_ATTEMPT_TTL_MS = 10L * 60L * 1000L;
    private static final long ONBOARDING_TTL_MS = 15L * 60L * 1000L;
    private static final Logger LOG = LoggerFactory.getLogger(GuanjiaLoginController.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    @Value("${native.wechat.origin:https://shzxj.lk01.cn}") private String configuredOrigin = ORIGIN;
    @Value("${native.wechat.app-id:}") private String appId;
    @Value("${native.wechat.app-secret:}") private String appSecret;
    // Existing bindings use SHA256(JSON.stringify(AppID + NUL + OpenID)).
    @Value("${native.wechat.members:}") private String members;
    @Autowired private RedisCache cache;
    @Autowired private ISysUserService users;
    @Autowired private SysPermissionService permissions;
    @Autowired private SysLoginService login;
    @Autowired private TokenService tokens;
    @Autowired private NativeWechatClient wechat;
    @Autowired(required = false) private ISysAdminWechatInviteService invites;

    protected long now() { return System.currentTimeMillis(); }
    private String allowedOrigin() {
        if (configuredOrigin == null || configuredOrigin.trim().isEmpty()) return ORIGIN;
        String value = configuredOrigin.trim();
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value.isEmpty() ? ORIGIN : value;
    }
    private static String random() {
        byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes); StringBuilder result = new StringBuilder();
        for (byte b : bytes) result.append(String.format("%02x", b & 255)); return result.toString();
    }
    private static boolean valid(String value) { return value != null && value.matches("[a-f0-9]{64}"); }
    private static String key(String kind, String id) { return "nativewx:" + kind + ":" + NativeWechatClient.hash(id); }
    private static String cookie(HttpServletRequest request, String name) {
        if (request.getCookies() != null) for (Cookie c : request.getCookies()) if (name.equals(c.getName())) return c.getValue();
        return "";
    }
    private void cookie(HttpServletResponse response, String name, String value, int age) {
        response.addHeader("Set-Cookie", name + "=" + value + "; Path=" + PATH + "; Max-Age=" + age + "; Secure; HttpOnly; SameSite=Lax");
    }
    private void headers(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'");
    }
    private void configured() {
        if (appId == null || !appId.matches("wx[A-Za-z0-9]{8,40}") || appSecret == null || appSecret.isEmpty()) {
            throw new IllegalStateException("微信登录尚未配置");
        }
    }
    private void origin(HttpServletRequest request) {
        if (!allowedOrigin().equals(request.getHeader("Origin"))) throw new IllegalArgumentException("请求来源无效");
    }
    private boolean allowRate(String scope, HttpServletRequest request, int seconds) {
        String addr = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        return cache.setCacheObjectIfAbsent(key("rate:" + scope, addr), true, seconds, TimeUnit.SECONDS);
    }
    private JSONObject read(String kind, String id) {
        if (!valid(id)) throw new IllegalArgumentException("登录已失效，请重新扫码");
        JSONObject value = cache.getCacheObject(key(kind, id));
        if (value == null || value.getLongValue("expires") <= now()) throw new IllegalArgumentException("登录已失效，请重新扫码");
        return value;
    }
    private void save(String kind, String id, JSONObject value) {
        long remaining = value.getLongValue("expires") - now();
        if (remaining <= 0) throw new IllegalArgumentException("登录已失效，请重新扫码");
        cache.setCacheObject(key(kind, id), value, (int) Math.max(1, (remaining + 999) / 1000), TimeUnit.SECONDS);
    }
    private void once(String kind, String id) {
        if (!cache.setCacheObjectIfAbsent(key(kind, id), true, 6, TimeUnit.MINUTES)) throw new IllegalArgumentException("登录凭证已使用");
    }
    private String resolveLegacyMemberUsername(String subject) {
        if (members == null || members.trim().isEmpty()) return null;
        String username = null;
        for (String entry : members.split(",")) {
            String[] parts = entry.trim().split("=", -1);
            if (parts.length == 2 && subject.equals(parts[0]) && parts[1].matches("jywx_[a-z0-9_]{3,48}")) {
                if (username != null) throw new IllegalArgumentException("微信绑定配置重复");
                username = parts[1];
            }
        }
        return username;
    }
    private boolean hasLegacyBinding(String subject) {
        try {
            return resolveLegacyMemberUsername(subject) != null;
        } catch (IllegalArgumentException duplicate) {
            return true;
        }
    }
    private SysUser account(String subject) {
        if (!valid(subject)) throw new IllegalArgumentException("此微信未开通后台权限");
        // 1) Prefer persisted DB binding (sys_admin_wechat_binding)
        if (invites != null) {
            SysAdminWechatBinding binding = invites.selectActiveBindingBySubject(appId, subject);
            if (binding != null && binding.getUserId() != null) {
                SysUser user = users.selectUserById(binding.getUserId());
                if (user == null) throw new IllegalArgumentException("此账号已停用或没有管理员权限");
                Set<String> perms = permissions.getMenuPermission(user);
                if (!invites.hasEligibleBackendAdminRole(user, perms)) {
                    throw new IllegalArgumentException("此账号已停用或没有管理员权限");
                }
                return user;
            }
        }
        // 2) Fallback to legacy static native.wechat.members whitelist
        String username = resolveLegacyMemberUsername(subject);
        if (username == null) throw new IllegalArgumentException("此微信未开通后台权限");
        SysUser user = users.selectUserByUserName(username);
        if (user == null || user.isAdmin() || !username.equals(user.getUserName())
                || !"0".equals(user.getStatus()) || !"0".equals(user.getDelFlag())
                || !permissions.getMenuPermission(user).contains("*:*:*")) {
            throw new IllegalArgumentException("此账号已停用或没有管理员权限");
        }
        return user;
    }
    private JSONObject desktop(String id, HttpServletRequest request) {
        JSONObject ticket = read("ticket", id);
        String[] proof = cookie(request, DESKTOP).split("\\.", -1);
        if (proof.length != 2 || !id.equals(proof[0]) || !valid(proof[1])
                || !NativeWechatClient.hash(proof[1]).equals(ticket.getString("browser"))) throw new IllegalArgumentException("请在发起扫码的浏览器中继续");
        return ticket;
    }
    private JSONObject mobile(String state, HttpServletRequest request) {
        JSONObject attempt = read("attempt", state);
        String flow = attempt.getString("flow");
        String cookieName = FLOW_INVITE.equals(flow) ? INVITE_MOBILE : MOBILE;
        String proof = cookie(request, cookieName);
        if (!valid(proof) || !NativeWechatClient.hash(proof).equals(attempt.getString("browser"))) {
            throw new IllegalArgumentException(FLOW_INVITE.equals(flow) ? "请在微信中重新打开邀请链接" : "请重新使用微信扫码");
        }
        return attempt;
    }
    private JSONObject onboarding(String ot, HttpServletRequest request) {
        JSONObject data = read("onboarding", ot);
        String[] proof = cookie(request, ONBOARDING).split("\\.", -1);
        if (proof.length != 2 || !ot.equals(proof[0]) || !valid(proof[1])
                || !NativeWechatClient.hash(proof[1]).equals(data.getString("browser"))) {
            throw new IllegalArgumentException("授权会话已失效，请在微信中重新打开邀请链接");
        }
        return data;
    }
    protected void auditLogin(String username) {
        AsyncManager.me().execute(AsyncFactory.recordLogininfor(username, Constants.LOGIN_SUCCESS, "原生后台微信登录"));
    }
    protected void auditInviteOnboarding(String username) {
        AsyncManager.me().execute(AsyncFactory.recordLogininfor(username, Constants.LOGIN_SUCCESS, "微信邀请自助开通管理员并登录"));
    }
    @GetMapping("/start")
    public void start(HttpServletResponse response) throws IOException {
        headers(response); response.sendRedirect(allowedOrigin() + "/guanjia-login");
    }
    @PostMapping("/qr")
    public AjaxResult qr(HttpServletRequest request, HttpServletResponse response) {
        headers(response);
        try {
            origin(request); configured();
            if (!cache.setCacheObjectIfAbsent(key("rate", String.valueOf(request.getRemoteAddr())), true, 2, TimeUnit.SECONDS)) {
                response.setStatus(429); return AjaxResult.error("操作较快，请稍后刷新二维码");
            }
            // Invalidate only the previous ticket owned by this browser.
            String previous = cookie(request, DESKTOP).split("\\.", -1)[0];
            if (valid(previous)) try { desktop(previous, request); cache.deleteObject(key("ticket", previous)); } catch (RuntimeException ignored) { }
            String id = random(), proof = random(); JSONObject ticket = new JSONObject();
            ticket.put("browser", NativeWechatClient.hash(proof)); ticket.put("expires", now() + 300000); ticket.put("status", "waiting");
            save("ticket", id, ticket); cookie(response, DESKTOP, id + "." + proof, 300);
            return AjaxResult.success().put("ticket", id).put("expires", ticket.getLongValue("expires"))
                    .put("url", allowedOrigin() + PATH + "/scan?ticket=" + id);
        } catch (RuntimeException e) {
            response.setStatus(403); return AjaxResult.error("微信登录暂不可用，请使用账号密码登录");
        }
    }
    @GetMapping("/scan")
    public void scan(@RequestParam(name="ticket") String id, HttpServletRequest request, HttpServletResponse response) throws IOException {
        headers(response);
        try {
            configured(); JSONObject ticket = read("ticket", id);
            if (!"waiting".equals(ticket.getString("status"))) throw new IllegalArgumentException("二维码已使用，请刷新");
            if (!String.valueOf(request.getHeader("User-Agent")).contains("MicroMessenger")) {
                page(response, "请使用微信扫码", "<p>请用手机微信扫描电脑上的二维码。</p>"); return;
            }
            // One in-flight OAuth attempt per QR; repeated scans cannot allocate unlimited Redis state.
            once("scanned", id);
            String state = random(), proof = random(); JSONObject attempt = new JSONObject();
            attempt.put("flow", FLOW_LOGIN);
            attempt.put("ticket", id); attempt.put("browser", NativeWechatClient.hash(proof));
            attempt.put("expires", ticket.getLongValue("expires")); attempt.put("phase", "oauth");
            save("attempt", state, attempt); cookie(response, MOBILE, proof, 300);
            response.setHeader("Referrer-Policy", "no-referrer");
            response.sendRedirect(buildWechatAuthorizeUrl(state));
        } catch (RuntimeException e) { page(response, "二维码已失效", "<p>请在电脑上刷新二维码后重新扫码。</p>"); }
    }
    @PostMapping("/invite/inspect")
    public AjaxResult inspectInvite(@RequestBody(required = false) Map<String, String> input,
            HttpServletRequest request, HttpServletResponse response) {
        headers(response);
        try {
            origin(request);
            configured();
            if (invites == null) throw new IllegalStateException("管理员邀请服务暂不可用");
            if (!allowRate("invite_inspect", request, 1)) {
                response.setStatus(429);
                return AjaxResult.error("请求过于频繁，请稍后重试");
            }
            String token = input == null ? null : input.get("token");
            SysAdminWechatInvite invite = invites.inspectValidInvite(token);
            boolean inWechat = String.valueOf(request.getHeader("User-Agent")).contains("MicroMessenger");
            return AjaxResult.success()
                    .put("inviteeLabel", invite.getInviteeLabel())
                    .put("roleName", invite.getPresetRoleName())
                    .put("deptName", invite.getPresetDeptName())
                    .put("expiresAt", invite.getExpiresAt())
                    .put("inWechat", inWechat);
        } catch (ServiceException e) {
            response.setStatus(400);
            return AjaxResult.error(e.getMessage());
        } catch (RuntimeException e) {
            response.setStatus(403);
            return AjaxResult.error("邀请链接无效或暂不可用");
        }
    }
    @PostMapping("/invite/start")
    public AjaxResult startInvite(@RequestBody(required = false) Map<String, String> input,
            HttpServletRequest request, HttpServletResponse response) {
        headers(response);
        try {
            origin(request);
            configured();
            if (invites == null) throw new IllegalStateException("管理员邀请服务暂不可用");
            if (!allowRate("invite_start", request, 2)) {
                response.setStatus(429);
                return AjaxResult.error("操作较快，请稍后再试");
            }
            String token = input == null ? null : input.get("token");
            SysAdminWechatInvite invite = invites.inspectValidInvite(token);
            String state = random();
            String proof = random();
            long attemptExpires = Math.min(now() + INVITE_ATTEMPT_TTL_MS,
                    invite.getExpiresAt() == null ? now() + INVITE_ATTEMPT_TTL_MS : invite.getExpiresAt().getTime());
            if (attemptExpires <= now()) {
                throw new ServiceException("此邀请链接已过期，请联系管理员重新生成");
            }
            JSONObject attempt = new JSONObject();
            attempt.put("flow", FLOW_INVITE);
            attempt.put("inviteId", invite.getInviteId());
            attempt.put("tokenHash", invites.sha256Hex(token));
            attempt.put("browser", NativeWechatClient.hash(proof));
            attempt.put("expires", attemptExpires);
            attempt.put("phase", "oauth");
            save("attempt", state, attempt);
            cookie(response, INVITE_MOBILE, proof, (int) Math.max(60, (attemptExpires - now()) / 1000));
            return AjaxResult.success().put("authorizeUrl", buildWechatAuthorizeUrl(state));
        } catch (ServiceException e) {
            response.setStatus(400);
            return AjaxResult.error(e.getMessage());
        } catch (RuntimeException e) {
            response.setStatus(403);
            return AjaxResult.error("无法发起微信授权，请重新打开邀请链接");
        }
    }
    @GetMapping("/callback")
    public void callback(@RequestParam(name="state", required=false) String state, @RequestParam(name="code", required=false) String code,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        headers(response);
        String stage = "session";
        JSONObject ownedTicket = null;
        String ownedTicketId = null;
        boolean inviteFlow = false;
        try {
            configured(); JSONObject attempt = mobile(state, request);
            inviteFlow = FLOW_INVITE.equals(attempt.getString("flow"));
            if (inviteFlow) {
                handleInviteCallback(state, code, attempt, response);
                return;
            }
            ownedTicketId = attempt.getString("ticket"); JSONObject ticket = read("ticket", ownedTicketId);
            ownedTicket = ticket;
            if (!"oauth".equals(attempt.getString("phase")) || !"waiting".equals(ticket.getString("status"))
                    || code == null || !code.matches("[A-Za-z0-9_-]{1,512}")) throw new IllegalArgumentException();
            once("callback", state);
            stage = "oauth";
            String subject = wechat.exchange(appId, appSecret, code);
            stage = "binding"; account(subject);
            stage = "confirmation";
            String confirm = random(); attempt.put("subject", subject); attempt.put("phase", "confirm");
            attempt.put("confirm", NativeWechatClient.hash(confirm)); save("attempt", state, attempt);
            page(response, "确认登录管理后台", "<p>仅在你本人发起登录时确认。</p><form method=\"post\" action=\"" + PATH + "/confirm\">"
                    + "<input type=\"hidden\" name=\"state\" value=\"" + state + "\"><input type=\"hidden\" name=\"confirm\" value=\"" + confirm
                    + "\"><button type=\"submit\">确认登录</button></form>");
        } catch (ServiceException e) {
            LOG.warn("Native WeChat invite callback rejected: type={}", e.getClass().getSimpleName());
            page(response, "邀请授权未完成", "<p>" + escapeHtml(e.getMessage()) + "</p>");
        } catch (Exception e) {
            // Log only allowlisted stages and numeric OAuth errors, never exception text or identifiers.
            String reason = failureReason(stage, e);
            String message = failureMessage(reason);
            LOG.warn("Native WeChat login failed: reason={} type={}", reason, e.getClass().getSimpleName());
            if (!inviteFlow && !"session".equals(stage) && ownedTicket != null && "waiting".equals(ownedTicket.getString("status"))) {
                try {
                    ownedTicket.put("status", "failed"); ownedTicket.put("failure", reason);
                    save("ticket", ownedTicketId, ownedTicket);
                } catch (RuntimeException ignored) { }
            }
            page(response, inviteFlow ? "邀请授权未完成" : "微信登录未完成",
                    "<p>" + message + "</p><p>诊断码：" + reason + "</p>");
        }
    }
    private void handleInviteCallback(String state, String code, JSONObject attempt,
            HttpServletResponse response) throws IOException {
        if (invites == null) {
            throw new ServiceException("管理员邀请服务暂不可用");
        }
        if (!"oauth".equals(attempt.getString("phase")) || code == null || !code.matches("[A-Za-z0-9_-]{1,512}")) {
            throw new ServiceException("微信授权已失效，请在微信中重新打开邀请链接");
        }
        Long inviteId = attempt.getLong("inviteId");
        String tokenHash = attempt.getString("tokenHash");
        if (inviteId == null || !valid(tokenHash)) {
            throw new ServiceException("邀请会话已失效，请重新打开邀请链接");
        }
        once("callback", state);
        NativeWechatClient.WechatOAuthIdentity identity = wechat.exchangeIdentity(appId, appSecret, code);
        String subject = identity.getSubject();
        if (!valid(subject)) {
            throw new ServiceException("微信身份校验失败，请重试");
        }
        if (invites.selectActiveBindingBySubject(appId, subject) != null || hasLegacyBinding(subject)) {
            cache.deleteObject(key("attempt", state));
            cookie(response, INVITE_MOBILE, "", 0);
            throw new ServiceException("该微信已绑定后台管理员账号，请直接使用微信登录，或联系管理员解绑后再试");
        }
        String unionIdHash = StringUtils.isEmpty(identity.getUnionId()) ? null : NativeWechatClient.hash(identity.getUnionId());
        String ot = random();
        String browserProof = random();
        JSONObject onboarding = new JSONObject();
        onboarding.put("inviteId", inviteId);
        onboarding.put("tokenHash", tokenHash);
        onboarding.put("appId", appId);
        onboarding.put("subjectHash", subject);
        if (unionIdHash != null) {
            onboarding.put("unionIdHash", unionIdHash);
        }
        onboarding.put("browser", NativeWechatClient.hash(browserProof));
        onboarding.put("expires", now() + ONBOARDING_TTL_MS);

        save("onboarding", ot, onboarding);
        cache.deleteObject(key("attempt", state));
        cookie(response, INVITE_MOBILE, "", 0);
        cookie(response, ONBOARDING, ot + "." + browserProof, (int) (ONBOARDING_TTL_MS / 1000));
        response.sendRedirect(allowedOrigin() + "/admin-invite/complete?ot=" + ot);
    }
    @PostMapping("/invite/complete")
    public AjaxResult completeInvite(@RequestBody(required = false) Map<String, String> input,
            HttpServletRequest request, HttpServletResponse response) {
        headers(response);
        String lockKey = null;
        try {
            origin(request);
            configured();
            if (invites == null) throw new IllegalStateException("管理员邀请服务暂不可用");
            if (!allowRate("invite_complete", request, 1)) {
                response.setStatus(429);
                return AjaxResult.error("提交过于频繁，请稍后重试");
            }
            if (input == null) {
                response.setStatus(400);
                return AjaxResult.error("请完整填写管理员资料");
            }
            String ot = input.get("onboardingTicket");
            JSONObject data = onboarding(ot, request);
            if (!appId.equals(data.getString("appId"))) {
                throw new IllegalArgumentException("授权会话已失效");
            }
            String subjectHash = data.getString("subjectHash");
            if (hasLegacyBinding(subjectHash)) {
                throw new ServiceException("该微信已绑定后台管理员账号，请直接使用微信登录");
            }

            // Distributed idempotency lock against double-submit / concurrent replay on the same ticket
            lockKey = key("onboarding_lock", ot);
            if (!cache.setCacheObjectIfAbsent(lockKey, true, 30, TimeUnit.SECONDS)) {
                response.setStatus(409);
                return AjaxResult.error("正在提交中，请勿重复点击");
            }

            SysUser createdUser = invites.completeInviteOnboarding(
                    data.getLong("inviteId"),
                    data.getString("tokenHash"),
                    appId,
                    subjectHash,
                    data.getString("unionIdHash"),
                    input.get("nickName"),
                    input.get("phonenumber"),
                    input.get("userName"),
                    input.get("password"));

            // Onboarding succeeded: burn ticket, clear cookie, issue RuoYi JWT & audit login
            cache.deleteObject(key("onboarding", ot));
            cookie(response, ONBOARDING, "", 0);
            Set<String> userPerms = permissions.getMenuPermission(createdUser);
            String jwt = tokens.createToken(new LoginUser(createdUser.getUserId(), createdUser.getDeptId(), createdUser, userPerms));
            login.recordLoginInfo(createdUser.getUserId());
            auditInviteOnboarding(createdUser.getUserName());
            return AjaxResult.success().put(Constants.TOKEN, jwt).put("userName", createdUser.getUserName());
        } catch (ServiceException e) {
            response.setStatus(400);
            return AjaxResult.error(e.getMessage());
        } catch (IllegalArgumentException e) {
            response.setStatus(403);
            return AjaxResult.error(e.getMessage());
        } catch (RuntimeException e) {
            LOG.warn("Native WeChat invite completion failed: type={}", e.getClass().getSimpleName());
            response.setStatus(403);
            return AjaxResult.error("开通失败或授权已过期，请在微信中重新打开邀请链接");
        } finally {
            if (lockKey != null) {
                try { cache.deleteObject(lockKey); } catch (RuntimeException ignored) { }
            }
        }
    }
    @PostMapping("/confirm")
    public void confirm(@RequestParam(name="state") String state, @RequestParam(name="confirm") String confirm,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        headers(response);
        try {
            origin(request); configured(); JSONObject attempt = mobile(state, request);
            if (FLOW_INVITE.equals(attempt.getString("flow"))) throw new IllegalArgumentException();
            String id = attempt.getString("ticket"); JSONObject ticket = read("ticket", id);
            if (!"confirm".equals(attempt.getString("phase")) || !"waiting".equals(ticket.getString("status"))
                    || !valid(confirm) || !NativeWechatClient.hash(confirm).equals(attempt.getString("confirm"))) throw new IllegalArgumentException();
            SysUser user = account(attempt.getString("subject"));
            once("confirmed", id); ticket.put("subject", attempt.getString("subject")); ticket.put("userId", user.getUserId());
            ticket.put("status", "confirmed"); save("ticket", id, ticket); cache.deleteObject(key("attempt", state));
            cookie(response, MOBILE, "", 0);
            boolean sameDevice = false;
            try { desktop(id, request); sameDevice = true; } catch (RuntimeException ignored) { }
            page(response, "已确认登录", sameDevice ? "<p><a href=\"/guanjia-login?ticket=" + id + "\">进入管理后台</a></p>" : "<p>请返回电脑继续操作。</p>");
        } catch (RuntimeException e) { response.setStatus(403); page(response, "确认已失效", "<p>请在电脑上刷新二维码后重试。</p>"); }
    }
    @PostMapping("/poll")
    public AjaxResult poll(@RequestBody Map<String,String> input, HttpServletRequest request, HttpServletResponse response) {
        headers(response);
        try {
            origin(request); configured(); String id = input.get("ticket"); JSONObject ticket = desktop(id, request);
            if ("failed".equals(ticket.getString("status"))) {
                response.setStatus(403);
                String reason = ticket.getString("failure");
                return AjaxResult.error(failureMessage(reason) + "（" + reason + "）");
            }
            if (!"confirmed".equals(ticket.getString("status"))) return AjaxResult.success().put("status", "waiting");
            SysUser user = account(ticket.getString("subject"));
            if (!user.getUserId().equals(ticket.getLong("userId"))) throw new IllegalArgumentException();
            login.loginPreCheck(user.getUserName(), "wechat-login");
            once("used", id); cache.deleteObject(key("ticket", id));
            String token = tokens.createToken(new LoginUser(user.getUserId(), user.getDeptId(), user, permissions.getMenuPermission(user)));
            login.recordLoginInfo(user.getUserId()); auditLogin(user.getUserName()); cookie(response, DESKTOP, "", 0);
            return AjaxResult.success().put("status", "signed-in").put(Constants.TOKEN, token);
        } catch (RuntimeException e) { response.setStatus(403); return AjaxResult.error("登录已失效或权限已变更，请刷新二维码"); }
    }
    @PostMapping("/cancel")
    public AjaxResult cancel(@RequestBody Map<String,String> input, HttpServletRequest request, HttpServletResponse response) {
        headers(response);
        try {
            origin(request); String id = input.get("ticket"); desktop(id, request); cache.deleteObject(key("ticket", id));
            cookie(response, DESKTOP, "", 0); return AjaxResult.success();
        } catch (RuntimeException e) { response.setStatus(403); return AjaxResult.error("登录已失效"); }
    }
    private String buildWechatAuthorizeUrl(String state) {
        return "https://open.weixin.qq.com/connect/oauth2/authorize?appid=" + NativeWechatClient.encode(appId)
                + "&redirect_uri=" + NativeWechatClient.encode(allowedOrigin() + PATH + "/callback")
                + "&response_type=code&scope=snsapi_base&state=" + state + "#wechat_redirect";
    }
    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
    static String failureReason(String stage, Exception failure) {
        if ("oauth".equals(stage)) {
            if (failure instanceof NativeWechatClient.AuthorizationException) {
                return "WX-OAUTH-" + ((NativeWechatClient.AuthorizationException) failure).getErrorCode();
            }
            return "WX-OAUTH-NETWORK";
        }
        if ("binding".equals(stage)) return "WX-BINDING";
        if ("confirmation".equals(stage)) return "WX-CONFIRM";
        return "WX-SESSION";
    }
    static String failureMessage(String reason) {
        if ("WX-BINDING".equals(reason)) return "微信身份已获取，但未匹配到有效的后台管理员绑定，请联系管理员检查绑定。";
        if ("WX-OAUTH-40029".equals(reason) || "WX-OAUTH-40163".equals(reason)) return "微信授权凭证已失效，请刷新二维码后重新扫码。";
        if ("WX-OAUTH-40125".equals(reason) || "WX-OAUTH-40013".equals(reason)) return "微信登录配置异常，请联系管理员检查公众号凭据。";
        if (reason != null && reason.startsWith("WX-OAUTH-")) return "服务器未能完成微信身份验证，请联系管理员检查授权服务。";
        if ("WX-CONFIRM".equals(reason)) return "登录确认暂不可用，请稍后刷新二维码重试。";
        return "本次登录会话已失效，请刷新二维码后重新扫码。";
    }
    private void page(HttpServletResponse response, String title, String body) throws IOException {
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>"
                + title + "</title><style>body{font:16px -apple-system,sans-serif;margin:0;padding:64px 24px;color:#232735;text-align:center}main{max-width:360px;margin:auto}h1{font-size:24px}p{line-height:1.8;color:#626b7b}button{background:#07a960;color:#fff;border:0;border-radius:10px;width:100%;padding:15px;font-size:16px}</style></head><body><main><h1>"
                + title + "</h1>" + body + "</main></body></html>");
    }
}
