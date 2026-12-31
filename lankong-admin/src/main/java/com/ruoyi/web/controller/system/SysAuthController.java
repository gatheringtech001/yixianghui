package com.ruoyi.web.controller.system;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.PostConstruct;
import javax.servlet.http.HttpServletRequest;

import com.ruoyi.system.service.IAppConsultantMnpService;
import io.swagger.annotations.ApiOperation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.constant.Constants;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.enums.UserStatus;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.AuthUtils;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.framework.web.service.SysPermissionService;
import com.ruoyi.framework.web.service.TokenService;
import com.ruoyi.system.domain.SysAuthUser;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.service.ISysUserService;
import me.zhyd.oauth.cache.AuthDefaultStateCache;
import me.zhyd.oauth.cache.AuthStateCache;
import me.zhyd.oauth.model.AuthCallback;
import me.zhyd.oauth.model.AuthResponse;
import me.zhyd.oauth.model.AuthUser;
import me.zhyd.oauth.request.AuthRequest;
import me.zhyd.oauth.utils.AuthStateUtils;

/**
 * 第三方认证授权处理
 * 
 * @author ruoyi
 */
@RestController
@RequestMapping("/system/auth")
public class SysAuthController extends BaseController
{
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private AuthStateCache authStateCache;

    @Autowired
    private ISysUserService userService;

    @Autowired
    private SysPermissionService permissionService;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private SysUserMapper userMapper;

    @Autowired
    private IAppConsultantMnpService consultantMnpService;

    @Value("${wx.mnp.appId:${wx.pay.appId:}}")
    private String wechatMiniProgramAppId;

    @Value("${wx.mnp.appSecret:}")
    private String wechatMiniProgramAppSecret;

    private final Map<String, String> auths = new HashMap<String, String>();

    @PostConstruct
    private void initAuths()
    {
        // P0-5：仅保留现役 wechat_mnp 授权源，移除废弃 gitee/github 路径
        auths.put("wechat_mnp", buildAuthConfig(wechatMiniProgramAppId, wechatMiniProgramAppSecret, null));
        authStateCache = AuthDefaultStateCache.INSTANCE;
    }

    private String buildAuthConfig(String clientId, String clientSecret, String redirectUri)
    {
        if (StringUtils.isEmpty(clientId) || StringUtils.isEmpty(clientSecret))
        {
            return null;
        }
        JSONObject config = new JSONObject();
        config.put("clientId", clientId);
        config.put("clientSecret", clientSecret);
        if (StringUtils.isNotEmpty(redirectUri))
        {
            config.put("redirectUri", redirectUri);
        }
        return config.toJSONString();
    }

    /**
     * 认证授权
     * 
     * @param source
     * @throws IOException
     */
    @GetMapping("/binding/{source}")
    @ResponseBody
    public AjaxResult authBinding(@PathVariable("source") String source, HttpServletRequest request) throws IOException
    {
        LoginUser tokenUser = tokenService.getLoginUser(request);
        if (StringUtils.isNotNull(tokenUser) && userMapper.checkAuthUser(tokenUser.getUserId(), source) > 0)
        {
            return error(source + "平台账号已经绑定");
        }

        String obj = auths.get(source);
        if (StringUtils.isEmpty(obj))
        {
            return error(source + "平台账号暂不支持");
        }
        JSONObject json = JSONObject.parseObject(obj);
        AuthRequest authRequest = AuthUtils.getAuthRequest(source, json.getString("clientId"), json.getString("clientSecret"), json.getString("redirectUri"), authStateCache);
        String authorizeUrl = authRequest.authorize(AuthStateUtils.createState());
        return success(authorizeUrl);
    }

    @SuppressWarnings("unchecked")
    @ApiOperation("授权登录接口")
    @RequestMapping("/social-login/{source}")
    public AjaxResult socialLogin(@PathVariable("source") String source, AuthCallback callback, HttpServletRequest request)
    {
        String obj = auths.get(source);
        if (StringUtils.isEmpty(obj))
        {
            return AjaxResult.error(10002, "第三方平台系统不支持或未提供来源");
        }
        JSONObject json = JSONObject.parseObject(obj);
        AuthRequest authRequest = AuthUtils.getAuthRequest(source, json.getString("clientId"), json.getString("clientSecret"), json.getString("redirectUri"), authStateCache);
        AuthResponse<AuthUser> response = authRequest.login(callback);
        if (response.ok())
        {
            String uuid = source + response.getData().getUuid();
            String unionId = resolveWechatUnionId(source, response.getData());
            if (StringUtils.isNotEmpty(unionId))
            {
                userMapper.updateWechatIdentityByUuid(uuid, unionId, wechatMiniProgramAppId);
            }
            LoginUser tokenUser = tokenService.getLoginUser(request);
            if (StringUtils.isNotNull(tokenUser))
            {
                SysUser user = userMapper.selectAuthUserByUuid(uuid);
                if (StringUtils.isNotNull(user))
                {
                    String token = tokenService.createToken(SecurityUtils.getLoginUser());
                    return success().put(Constants.TOKEN, token);
                }

                // 已经登录状态，直接绑定系统账号
                SysAuthUser authUser = new SysAuthUser();
                authUser.setAvatar(response.getData().getAvatar());
                authUser.setUuid(uuid);
                authUser.setUserId(SecurityUtils.getUserId());
                authUser.setUserName(response.getData().getUsername());
                authUser.setNickName(response.getData().getNickname());
                authUser.setEmail(response.getData().getEmail());
                authUser.setSource(source);
                applyWechatIdentity(authUser, unionId);
                userMapper.insertAuthUser(authUser);
                String token = tokenService.createToken(SecurityUtils.getLoginUser());
                return success().put(Constants.TOKEN, token);
            }
            SysUser authUser = userMapper.selectAuthUserByUuid(uuid);
            if (StringUtils.isNotNull(authUser))
            {
                SysUser user = userService.selectUserByUserName(authUser.getUserName());
                if (StringUtils.isNull(user))
                {
                    throw new ServiceException("登录用户不存在");
                }
                else if (UserStatus.DELETED.getCode().equals(user.getDelFlag()))
                {
                    throw new ServiceException("对不起，您的账号：" + user.getUserName() + " 已被删除");
                }
                else if (UserStatus.DISABLE.getCode().equals(user.getStatus()))
                {
                    throw new ServiceException("对不起，您的账号：" + user.getUserName() + " 已停用");
                }
                LoginUser loginUser = new LoginUser(user.getUserId(), user.getDeptId(), user, permissionService.getMenuPermission(user));
                Long parentUserId = resolveParentUserId(request);
                if (parentUserId != null)
                {
                    consultantMnpService.bindInviterIfAbsent(user.getUserId(), parentUserId);
                }
                String token = tokenService.createToken(loginUser);
                return success().put(Constants.TOKEN, token);
            }
            else
            {
                // todo 新用户授权登录
                SysUser newUser = new SysUser();
                newUser.setNickName("微信小程序用户");
                newUser.setUserName(source + "_" +response.getData().getUuid());
                if (!userService.checkUserNameUnique(newUser))
                {
                    return error("微信用户创建失败，登录账号已存在");
                }
                else if (StringUtils.isNotEmpty(newUser.getPhonenumber()) && !userService.checkPhoneUnique(newUser))
                {
                    return error("微信用户创建失败，手机号码已存在");
                }
                newUser.setCreateBy(source);
                // P0-4：使用 32 字节 SecureRandom 不可猜测随机密码替代硬编码 123456
                newUser.setPassword(SecurityUtils.encryptPassword(generateRandomMnpPassword()));
                newUser.setRoleIds(new Long[]{102L});  // 小程序用户默认普通角色
                newUser.setDeptId(100L); // 默认归属到根部门
                userService.insertUser(newUser);
                SysUser sessionUser = userService.selectUserByUserName(newUser.getUserName());
                if (StringUtils.isNull(sessionUser))
                {
                    throw new ServiceException("小程序用户创建后读取失败");
                }

                // 绑定第三方系统账号
                SysAuthUser newAuthUser = new SysAuthUser();
                newAuthUser.setAvatar(response.getData().getAvatar());
                newAuthUser.setUuid(uuid);
                newAuthUser.setUserId(sessionUser.getUserId());
                newAuthUser.setUserName(sessionUser.getUserName());
                newAuthUser.setNickName(sessionUser.getNickName());
//                newAuthUser.setEmail(response.getData().getEmail());
                newAuthUser.setSource(source);
                applyWechatIdentity(newAuthUser, unionId);
                userMapper.insertAuthUser(newAuthUser);
                Long parentUserId = resolveParentUserId(request);
                if (parentUserId != null)
                {
                    consultantMnpService.bindInviterIfAbsent(sessionUser.getUserId(), parentUserId);
                }

                LoginUser loginUser = new LoginUser(sessionUser.getUserId(), sessionUser.getDeptId(), sessionUser, permissionService.getMenuPermission(sessionUser));
                String token = tokenService.createToken(loginUser);
                return success().put(Constants.TOKEN, token);
                // return AjaxResult.error(10002, "对不起，您没有绑定注册用户，请先注册后在个人中心绑定第三方授权信息！");
            }
        }
        return AjaxResult.error(10002, "对不起，授权信息验证不通过，请联系管理员");
    }

    /**
     * 取消授权（P0-1 安全加固：强制校验当前登录用户，非管理员仅允许解绑归属本人的授权记录）
     */
    @DeleteMapping(value = "/unlock/{authId}")
    public AjaxResult unlockAuth(@PathVariable Long authId, HttpServletRequest request)
    {
        if (authId == null || authId <= 0L)
        {
            return AjaxResult.error(com.ruoyi.common.constant.HttpStatus.BAD_REQUEST, "授权编号无效");
        }
        LoginUser loginUser = tokenService.getLoginUser(request);
        if (StringUtils.isNull(loginUser) || loginUser.getUserId() == null)
        {
            return AjaxResult.error(com.ruoyi.common.constant.HttpStatus.UNAUTHORIZED, "未登录，禁止解绑第三方授权");
        }
        boolean canManageAll = SecurityUtils.isAdmin(loginUser.getUserId())
                || (loginUser.getPermissions() != null
                    && SecurityUtils.hasPermi(loginUser.getPermissions(), "system:user:edit"));
        int rows = canManageAll
                ? userMapper.deleteAuthUser(authId)
                : userMapper.deleteAuthUserByUserId(authId, loginUser.getUserId());
        if (rows <= 0)
        {
            return AjaxResult.error(com.ruoyi.common.constant.HttpStatus.FORBIDDEN, "授权记录不存在或无权解绑他人账号");
        }
        return toAjax(rows);
    }

    static String generateRandomMnpPassword()
    {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : bytes)
        {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private Long resolveParentUserId(HttpServletRequest request)
    {
        if (request == null)
        {
            return null;
        }
        String raw = request.getParameter("parentUserId");
        if (StringUtils.isEmpty(raw))
        {
            raw = request.getParameter("parentId");
        }
        if (StringUtils.isEmpty(raw))
        {
            raw = request.getParameter("parent_id");
        }
        if (StringUtils.isEmpty(raw))
        {
            return null;
        }
        try
        {
            return Long.parseLong(raw.trim());
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }

    private String resolveWechatUnionId(String source, AuthUser authUser)
    {
        if (!"wechat_mnp".equals(source) || authUser == null || authUser.getToken() == null)
        {
            return null;
        }
        return authUser.getToken().getUnionId();
    }

    private void applyWechatIdentity(SysAuthUser authUser, String unionId)
    {
        if (StringUtils.isNotEmpty(unionId))
        {
            authUser.setUnionId(unionId);
            authUser.setAppId(wechatMiniProgramAppId);
        }
    }
}
