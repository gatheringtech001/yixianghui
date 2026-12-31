package com.ruoyi.web.controller.system;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.framework.web.service.AdminSessionRevoker;
import com.ruoyi.system.domain.SysAdminWechatInvite;
import com.ruoyi.system.domain.SysGuanjiaSyncOutbox;
import com.ruoyi.system.service.ISysAdminWechatInviteService;
import com.ruoyi.web.internal.guanjia.GuanjiaAccountSyncService;
import com.ruoyi.web.internal.guanjia.GuanjiaReverseRevokeDispatcher;

/**
 * 后台管理员一次性微信邀请管理端接口（必须经 JWT 认证，绝不放行匿名访问）
 */
@RestController
@RequestMapping("/system/admin-invites")
public class SysAdminWechatInviteController extends BaseController
{
    @Value("${native.wechat.origin:https://shzxj.lk01.cn}")
    private String publicOrigin;

    @Autowired
    private ISysAdminWechatInviteService inviteService;

    @Autowired(required = false)
    private AdminSessionRevoker sessionRevoker;

    @Autowired(required = false)
    private GuanjiaAccountSyncService guanjiaSyncService;

    @Autowired(required = false)
    private GuanjiaReverseRevokeDispatcher reverseRevokeDispatcher;

    /**
     * 创建一次性管理员微信邀请链接
     */
    @PreAuthorize("@ss.hasPermi('system:user:add')")
    @Log(title = "管理员微信邀请", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult create(@RequestBody Map<String, Object> body)
    {
        Long presetRoleId = parseLong(body.get("presetRoleId"));
        if (presetRoleId == null)
        {
            presetRoleId = parseLong(body.get("roleId"));
        }
        Long presetDeptId = parseLong(body.get("presetDeptId"));
        if (presetDeptId == null)
        {
            presetDeptId = parseLong(body.get("deptId"));
        }
        String inviteeLabel = body.get("inviteeLabel") == null ? "" : String.valueOf(body.get("inviteeLabel"));
        Integer ttlHours = parseInteger(body.get("ttlHours"));

        LoginUser loginUser = SecurityUtils.getLoginUser();
        Set<String> inviterPerms = loginUser.getPermissions();
        ISysAdminWechatInviteService.CreatedInvite created = inviteService.createInvite(
                loginUser.getUserId(), inviterPerms, presetRoleId, presetDeptId, inviteeLabel, ttlHours);

        SysAdminWechatInvite invite = created.getInvite();
        String origin = normalizeOrigin(publicOrigin);
        String inviteUrl = origin + "/admin-invite?token=" + created.getRawToken();

        Map<String, Object> data = new HashMap<String, Object>();
        data.put("inviteId", invite.getInviteId());
        data.put("tokenPrefix", invite.getTokenPrefix());
        data.put("presetRoleId", invite.getPresetRoleId());
        data.put("presetRoleName", invite.getPresetRoleName());
        data.put("presetDeptId", invite.getPresetDeptId());
        data.put("presetDeptName", invite.getPresetDeptName());
        data.put("inviteeLabel", invite.getInviteeLabel());
        data.put("expiresAt", invite.getExpiresAt());
        data.put("status", invite.getStatus());
        data.put("inviteUrl", inviteUrl);
        return AjaxResult.success(data);
    }

    /**
     * 分页查询历史邀请列表（不含明文 token）
     */
    @PreAuthorize("@ss.hasPermi('system:user:list')")
    @GetMapping("/list")
    public TableDataInfo list(@RequestParam(value = "inviteeLabel", required = false) String inviteeLabel)
    {
        startPage();
        List<SysAdminWechatInvite> list = inviteService.selectInviteList(getUserId(), inviteeLabel);
        return getDataTable(list);
    }

    /**
     * 撤销/作废未使用邀请
     */
    @PreAuthorize("@ss.hasPermi('system:user:edit')")
    @Log(title = "管理员微信邀请", businessType = BusinessType.UPDATE)
    @PutMapping("/{inviteId}/revoke")
    public AjaxResult revoke(@PathVariable("inviteId") Long inviteId)
    {
        inviteService.revokeInvite(inviteId, getUserId());
        return success();
    }

    /**
     * 获取当前操作者有权授予的后台角色候选列表
     */
    @PreAuthorize("@ss.hasPermi('system:user:add')")
    @GetMapping("/roles")
    public AjaxResult roles()
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        List<SysRole> list = inviteService.listAssignableRoles(loginUser.getUserId(), loginUser.getPermissions());
        return success(list);
    }

    /**
     * 查询所有已绑定后台原生微信的 userId 集合，供用户管理页展示绑定状态
     */
    @PreAuthorize("@ss.hasPermi('system:user:list')")
    @GetMapping("/bindings")
    public AjaxResult bindings()
    {
        return success(inviteService.selectActiveBoundUserIds());
    }

    /**
     * 解绑指定管理员的后台原生微信绑定（同时秒级强踢会话，并对聚英管家托管账号反向安全回推）
     */
    @PreAuthorize("@ss.hasPermi('system:user:edit')")
    @Log(title = "管理员微信绑定", businessType = BusinessType.DELETE)
    @DeleteMapping("/bindings/{userId}")
    public AjaxResult unbind(@PathVariable("userId") Long userId)
    {
        int rows = inviteService.unbindUserWechat(userId, getUserId());
        if (rows > 0)
        {
            if (sessionRevoker != null)
            {
                sessionRevoker.revokeUserSessions(userId);
            }
            if (guanjiaSyncService != null)
            {
                try
                {
                    SysGuanjiaSyncOutbox outbox = guanjiaSyncService.enqueueReverseRevokeIfManaged(
                            userId, SysGuanjiaSyncOutbox.ACTION_UNBIND_WECHAT, getUsername(), "native_unbind_wechat");
                    if (outbox != null && reverseRevokeDispatcher != null)
                    {
                        reverseRevokeDispatcher.triggerAsyncDispatch();
                    }
                }
                catch (RuntimeException ignored)
                {
                }
            }
        }
        return toAjax(rows);
    }

    /**
     * 查询由聚英管家托管的管理员 userId 列表，供用户管理页展示托管徽章
     */
    @PreAuthorize("@ss.hasPermi('system:user:list')")
    @GetMapping("/managed")
    public AjaxResult managed()
    {
        if (guanjiaSyncService == null)
        {
            return success(java.util.Collections.emptyList());
        }
        return success(guanjiaSyncService.selectManagedNativeUserIds());
    }

    private static String normalizeOrigin(String origin)
    {
        if (StringUtils.isEmpty(origin))
        {
            return GuanjiaLoginController.ORIGIN;
        }
        String trimmed = origin.trim();
        while (trimmed.endsWith("/"))
        {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.isEmpty() ? GuanjiaLoginController.ORIGIN : trimmed;
    }

    private static Long parseLong(Object value)
    {
        if (value == null)
        {
            return null;
        }
        if (value instanceof Number)
        {
            return ((Number) value).longValue();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty())
        {
            return null;
        }
        try
        {
            return Long.valueOf(text);
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }

    private static Integer parseInteger(Object value)
    {
        if (value == null)
        {
            return null;
        }
        if (value instanceof Number)
        {
            return ((Number) value).intValue();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty())
        {
            return null;
        }
        try
        {
            return Integer.valueOf(text);
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }
}
