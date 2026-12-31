package com.ruoyi.web.internal.guanjia;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.constant.UserConstants;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.framework.web.service.AdminSessionRevoker;
import com.ruoyi.system.domain.SysAdminWechatBinding;
import com.ruoyi.system.domain.SysGuanjiaAccountLink;
import com.ruoyi.system.domain.SysGuanjiaSyncOutbox;
import com.ruoyi.system.mapper.GuanjiaAccountSyncMapper;
import com.ruoyi.system.mapper.SysAdminWechatInviteMapper;
import com.ruoyi.system.service.ISysAdminWechatInviteService;
import com.ruoyi.system.service.ISysMenuService;
import com.ruoyi.system.service.ISysRoleService;
import com.ruoyi.system.service.ISysUserService;

/**
 * 聚英管家 ↔ 逸享荟老后台管理员账号同步核心服务：
 * - 单调版本号防乱序
 * - 存量 subject_hash 平滑接管（支持 sys_admin_wechat_binding 与旧 native.wechat.members）
 * - 4 条防提权硬底线（禁 user_id=1 / 禁 role_id=1 / 禁 role_id=102 及无后台权限角色 / 降权停用解绑立即强踢会话）
 * - 反向安全回推 Outbox 入队（仅收敛 DISABLE_USER / UNBIND_WECHAT）
 */
@Service
public class GuanjiaAccountSyncService
{
    private static final Logger log = LoggerFactory.getLogger(GuanjiaAccountSyncService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern HEX64_PATTERN = Pattern.compile("^[a-f0-9]{64}$");
    private static final Pattern SAFE_ACCOUNT_ID = Pattern.compile("^[A-Za-z0-9._:-]{4,64}$");
    private static final Pattern SAFE_EVENT_ID = Pattern.compile("^[A-Za-z0-9._:-]{4,64}$");

    @Value("${native.wechat.app-id:}")
    private String localAppId;

    @Value("${native.wechat.members:}")
    private String legacyMembers;

    @Value("${guanjia.sync.default-dept-id:100}")
    private Long defaultDeptId = 100L;

    @Value("${guanjia.sync.role-map.admin:}")
    private String adminRoleIdConfig;

    @Value("${guanjia.sync.role-map.operator:}")
    private String operatorRoleIdConfig;

    @Value("${guanjia.sync.role-map.viewer:}")
    private String viewerRoleIdConfig;

    @Autowired
    private GuanjiaAccountSyncMapper syncMapper;

    @Autowired
    private SysAdminWechatInviteMapper inviteMapper;

    @Autowired
    private ISysAdminWechatInviteService inviteService;

    @Autowired
    private ISysUserService userService;

    @Autowired
    private ISysRoleService roleService;

    @Autowired
    private ISysMenuService menuService;

    @Autowired
    private AdminSessionRevoker sessionRevoker;

    protected Date now()
    {
        return new Date();
    }

    public Map<String, Object> health()
    {
        Map<String, Object> mappedRoles = new LinkedHashMap<String, Object>();
        mappedRoles.put("admin", parseConfiguredRoleId(adminRoleIdConfig));
        mappedRoles.put("operator", parseConfiguredRoleId(operatorRoleIdConfig));
        mappedRoles.put("viewer", parseConfiguredRoleId(viewerRoleIdConfig));

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("ok", Boolean.TRUE);
        result.put("appIdHash", StringUtils.isEmpty(localAppId) ? ""
                : GuanjiaSyncHmacVerifier.sha256Hex(localAppId.trim().getBytes(StandardCharsets.UTF_8)));
        result.put("mappedRoles", mappedRoles);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> upsertMember(Map<String, Object> body)
    {
        if (body == null)
        {
            throw new GuanjiaSyncApiException(400, "请求体不能为空");
        }
        String eventId = requireMatch(asString(body.get("eventId")), SAFE_EVENT_ID, "eventId 无效");
        String guanjiaAccountId = requireMatch(asString(body.get("guanjiaAccountId")), SAFE_ACCOUNT_ID, "guanjiaAccountId 无效");
        Long guanjiaVersion = asLong(body.get("guanjiaVersion"));
        if (guanjiaVersion == null || guanjiaVersion.longValue() < 0L)
        {
            throw new GuanjiaSyncApiException(400, "guanjiaVersion 无效");
        }
        String role = normalizeRole(asString(body.get("role")));
        boolean active = asBoolean(body.get("active"), true);
        String appId = asString(body.get("appId"));
        String subjectHash = asString(body.get("subjectHash"));
        boolean adoptExisting = asBoolean(body.get("adoptExisting"), true);
        String displayName = normalizeDisplayName(asString(body.get("name")), guanjiaAccountId);

        if (StringUtils.isEmpty(localAppId))
        {
            throw new GuanjiaSyncApiException(503, "老后台 native.wechat.app-id 未配置");
        }
        if (StringUtils.isNotEmpty(appId) && !localAppId.trim().equals(appId.trim()))
        {
            throw new GuanjiaSyncApiException(400, "微信服务号 appId 与老后台配置不一致");
        }
        if (StringUtils.isNotEmpty(subjectHash) && !HEX64_PATTERN.matcher(subjectHash).matches())
        {
            throw new GuanjiaSyncApiException(400, "subjectHash 格式无效");
        }

        SysGuanjiaAccountLink existingLink = syncMapper.selectLinkByGuanjiaAccountId(guanjiaAccountId);
        if (existingLink != null)
        {
            if (eventId.equals(existingLink.getLastEventId()))
            {
                return buildMemberResponse("applied", existingLink, 0);
            }
            long appliedVer = existingLink.getLastAppliedVersion() == null ? 0L : existingLink.getLastAppliedVersion().longValue();
            if (guanjiaVersion.longValue() < appliedVer)
            {
                return buildMemberResponse("stale_ignored", existingLink, 0);
            }
        }

        Long mappedRoleId = resolveMappedRoleId(role);
        boolean effectiveActive = active && mappedRoleId != null;
        if (effectiveActive)
        {
            validateAssignableBackendRole(mappedRoleId);
        }

        Date now = now();
        SysUser nativeUser = null;
        boolean newlyCreated = false;
        boolean shouldRevokeSessions = false;

        if (existingLink != null)
        {
            nativeUser = userService.selectUserById(existingLink.getNativeUserId());
            if (nativeUser != null && nativeUser.isAdmin())
            {
                throw new GuanjiaSyncApiException(403, "禁止同步操作超级管理员账号");
            }
        }
        else if (adoptExisting && StringUtils.isNotEmpty(subjectHash))
        {
            nativeUser = findExistingUserBySubject(localAppId.trim(), subjectHash);
            if (nativeUser != null)
            {
                if (nativeUser.isAdmin())
                {
                    throw new GuanjiaSyncApiException(403, "禁止将超级管理员纳管至同步映射");
                }
                SysGuanjiaAccountLink occupied = syncMapper.selectLinkByNativeUserId(nativeUser.getUserId());
                if (occupied != null && !guanjiaAccountId.equals(occupied.getGuanjiaAccountId()))
                {
                    throw new GuanjiaSyncApiException(409, "该微信已关联其他聚英管家账号");
                }
            }
        }

        if (nativeUser == null)
        {
            if (!effectiveActive && existingLink == null)
            {
                // 未建过号且入参就是停用或无映射角色（如 viewer 无只读角色）：不创建冗余僵尸账号
                Map<String, Object> skipped = new LinkedHashMap<String, Object>();
                skipped.put("status", "applied");
                skipped.put("nativeUserId", null);
                skipped.put("nativeUserName", null);
                skipped.put("roleIds", Collections.emptyList());
                skipped.put("active", Boolean.FALSE);
                skipped.put("wechatBound", Boolean.FALSE);
                skipped.put("appliedVersion", guanjiaVersion);
                return skipped;
            }
            nativeUser = createNativeUser(guanjiaAccountId, displayName, mappedRoleId, effectiveActive);
            newlyCreated = true;
        }
        else
        {
            String previousStatus = nativeUser.getStatus();
            List<Long> previousRoles = extractRoleIds(nativeUser);
            String targetStatus = effectiveActive ? UserConstants.NORMAL : UserConstants.USER_DISABLE;

            if (!targetStatus.equals(previousStatus))
            {
                SysUser statusUpdate = new SysUser();
                statusUpdate.setUserId(nativeUser.getUserId());
                statusUpdate.setStatus(targetStatus);
                statusUpdate.setUpdateBy("guanjia-sync");
                userService.updateUserStatus(statusUpdate);
                if (UserConstants.USER_DISABLE.equals(targetStatus))
                {
                    shouldRevokeSessions = true;
                }
            }

            if (mappedRoleId != null)
            {
                if (previousRoles.size() != 1 || !mappedRoleId.equals(previousRoles.get(0)))
                {
                    userService.insertUserAuth(nativeUser.getUserId(), new Long[] { mappedRoleId });
                    // 角色变更（含降权）必须立即强踢在线会话，避免 Redis LoginUser 保留旧权限
                    shouldRevokeSessions = true;
                }
            }

            if (StringUtils.isNotEmpty(displayName) && !displayName.equals(nativeUser.getNickName()))
            {
                SysUser nickUpdate = new SysUser();
                nickUpdate.setUserId(nativeUser.getUserId());
                nickUpdate.setNickName(displayName);
                nickUpdate.setUpdateBy("guanjia-sync");
                userService.updateUserProfile(nickUpdate);
            }
        }

        // 同步微信绑定
        if (StringUtils.isNotEmpty(subjectHash))
        {
            syncWechatBinding(nativeUser.getUserId(), localAppId.trim(), subjectHash, now);
        }

        // 写入或更新映射表
        SysGuanjiaAccountLink link;
        if (existingLink == null)
        {
            link = new SysGuanjiaAccountLink();
            link.setGuanjiaAccountId(guanjiaAccountId);
            link.setNativeUserId(nativeUser.getUserId());
            link.setGuanjiaRole(role);
            link.setLastAppliedVersion(guanjiaVersion);
            link.setLastEventId(eventId);
            link.setSyncStatus(effectiveActive ? SysGuanjiaAccountLink.STATUS_SYNCED : SysGuanjiaAccountLink.STATUS_DISABLED);
            link.setCreatedAt(now);
            link.setUpdatedAt(now);
            syncMapper.insertLink(link);
        }
        else
        {
            existingLink.setGuanjiaRole(role);
            existingLink.setLastAppliedVersion(guanjiaVersion);
            existingLink.setLastEventId(eventId);
            existingLink.setSyncStatus(effectiveActive ? SysGuanjiaAccountLink.STATUS_SYNCED : SysGuanjiaAccountLink.STATUS_DISABLED);
            existingLink.setUpdatedAt(now);
            syncMapper.updateLink(existingLink);
            link = existingLink;
        }

        int revokedSessions = 0;
        if (!newlyCreated && shouldRevokeSessions && sessionRevoker != null)
        {
            revokedSessions = sessionRevoker.revokeUserSessions(nativeUser.getUserId());
        }

        log.info("Guanjia member upsert applied: eventId={} guanjiaAccountId={} nativeUserId={} active={} newlyCreated={} sessionsRevoked={}",
                eventId, guanjiaAccountId, nativeUser.getUserId(), effectiveActive, newlyCreated, revokedSessions);
        return buildMemberResponse("applied", link, revokedSessions);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> unbindWechat(Map<String, Object> body)
    {
        if (body == null)
        {
            throw new GuanjiaSyncApiException(400, "请求体不能为空");
        }
        String eventId = requireMatch(asString(body.get("eventId")), SAFE_EVENT_ID, "eventId 无效");
        String guanjiaAccountId = requireMatch(asString(body.get("guanjiaAccountId")), SAFE_ACCOUNT_ID, "guanjiaAccountId 无效");
        Long guanjiaVersion = asLong(body.get("guanjiaVersion"));
        if (guanjiaVersion == null || guanjiaVersion.longValue() < 0L)
        {
            throw new GuanjiaSyncApiException(400, "guanjiaVersion 无效");
        }
        String appId = asString(body.get("appId"));
        if (StringUtils.isNotEmpty(localAppId) && StringUtils.isNotEmpty(appId) && !localAppId.trim().equals(appId.trim()))
        {
            throw new GuanjiaSyncApiException(400, "微信服务号 appId 与老后台配置不一致");
        }

        SysGuanjiaAccountLink link = syncMapper.selectLinkByGuanjiaAccountId(guanjiaAccountId);
        if (link == null)
        {
            Map<String, Object> notLinked = new LinkedHashMap<String, Object>();
            notLinked.put("status", "applied");
            notLinked.put("nativeUserId", null);
            notLinked.put("wechatBound", Boolean.FALSE);
            notLinked.put("sessionsRevoked", Integer.valueOf(0));
            return notLinked;
        }
        if (SysUser.isAdmin(link.getNativeUserId()))
        {
            throw new GuanjiaSyncApiException(403, "禁止同步操作超级管理员账号");
        }
        long appliedVer = link.getLastAppliedVersion() == null ? 0L : link.getLastAppliedVersion().longValue();
        if (!eventId.equals(link.getLastEventId()) && guanjiaVersion.longValue() < appliedVer)
        {
            Map<String, Object> stale = new LinkedHashMap<String, Object>();
            stale.put("status", "stale_ignored");
            stale.put("nativeUserId", link.getNativeUserId());
            stale.put("wechatBound", Boolean.valueOf(inviteMapper.selectActiveBindingByUserId(link.getNativeUserId()) != null));
            stale.put("sessionsRevoked", Integer.valueOf(0));
            return stale;
        }

        Date now = now();
        inviteMapper.revokeBindingByUserId(link.getNativeUserId(), now);
        link.setLastAppliedVersion(guanjiaVersion);
        link.setLastEventId(eventId);
        link.setUpdatedAt(now);
        syncMapper.updateLink(link);

        int revoked = sessionRevoker == null ? 0 : sessionRevoker.revokeUserSessions(link.getNativeUserId());
        log.info("Guanjia unbind-wechat applied: eventId={} guanjiaAccountId={} nativeUserId={} sessionsRevoked={}",
                eventId, guanjiaAccountId, link.getNativeUserId(), revoked);

        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("status", "applied");
        res.put("nativeUserId", link.getNativeUserId());
        res.put("wechatBound", Boolean.FALSE);
        res.put("sessionsRevoked", Integer.valueOf(revoked));
        return res;
    }

    public Map<String, Object> getMemberStatus(String guanjiaAccountId)
    {
        requireMatch(guanjiaAccountId, SAFE_ACCOUNT_ID, "guanjiaAccountId 无效");
        SysGuanjiaAccountLink link = syncMapper.selectLinkByGuanjiaAccountId(guanjiaAccountId);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        if (link == null)
        {
            res.put("linked", Boolean.FALSE);
            return res;
        }
        SysUser user = userService.selectUserById(link.getNativeUserId());
        SysAdminWechatBinding binding = inviteMapper.selectActiveBindingByUserId(link.getNativeUserId());
        res.put("linked", Boolean.TRUE);
        res.put("nativeUserId", link.getNativeUserId());
        res.put("nativeUserName", user == null ? null : user.getUserName());
        res.put("status", user == null ? "2" : user.getStatus());
        res.put("roleIds", extractRoleIds(user));
        res.put("wechatBound", Boolean.valueOf(binding != null));
        res.put("lastAppliedVersion", link.getLastAppliedVersion());
        res.put("updatedAt", link.getUpdatedAt());
        return res;
    }

    /**
     * 老后台人工停用/删除/解绑托管管理员时，将反向安全收敛事件写入 Outbox（同事务落库，绝不创建/提权）。
     */
    public SysGuanjiaSyncOutbox enqueueReverseRevokeIfManaged(Long nativeUserId, String action,
            String actorName, String reason)
    {
        if (nativeUserId == null || SysUser.isAdmin(nativeUserId))
        {
            return null;
        }
        if (!SysGuanjiaSyncOutbox.ACTION_DISABLE_USER.equals(action)
                && !SysGuanjiaSyncOutbox.ACTION_UNBIND_WECHAT.equals(action))
        {
            throw new IllegalArgumentException("Unsupported reverse sync action: " + action);
        }
        SysGuanjiaAccountLink link = syncMapper.selectLinkByNativeUserId(nativeUserId);
        if (link == null)
        {
            return null;
        }
        Date now = now();
        String eventId = UUID.randomUUID().toString();
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("eventId", eventId);
        payload.put("action", action);
        payload.put("guanjiaAccountId", link.getGuanjiaAccountId());
        payload.put("nativeUserId", nativeUserId);
        payload.put("appId", localAppId == null ? "" : localAppId.trim());
        payload.put("actorName", actorName == null ? "native-admin" : actorName);
        payload.put("reason", reason == null ? "" : reason);

        SysGuanjiaSyncOutbox outbox = new SysGuanjiaSyncOutbox();
        outbox.setEventId(eventId);
        outbox.setAction(action);
        outbox.setGuanjiaAccountId(link.getGuanjiaAccountId());
        outbox.setNativeUserId(nativeUserId);
        outbox.setPayloadJson(JSON.toJSONString(payload));
        outbox.setStatus(SysGuanjiaSyncOutbox.STATUS_PENDING);
        outbox.setAttempts(Integer.valueOf(0));
        outbox.setNextAttemptAt(now);
        outbox.setLastError("");
        outbox.setCreatedAt(now);
        outbox.setUpdatedAt(now);
        syncMapper.insertOutbox(outbox);
        log.info("Enqueued reverse revoke outbox: eventId={} action={} guanjiaAccountId={} nativeUserId={}",
                eventId, action, link.getGuanjiaAccountId(), nativeUserId);
        return outbox;
    }

    public List<Long> selectManagedNativeUserIds()
    {
        List<Long> ids = syncMapper.selectManagedNativeUserIds();
        return ids == null ? Collections.<Long>emptyList() : ids;
    }

    private Map<String, Object> buildMemberResponse(String status, SysGuanjiaAccountLink link, int sessionsRevoked)
    {
        SysUser user = userService.selectUserById(link.getNativeUserId());
        SysAdminWechatBinding binding = inviteMapper.selectActiveBindingByUserId(link.getNativeUserId());
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("status", status);
        res.put("nativeUserId", link.getNativeUserId());
        res.put("nativeUserName", user == null ? null : user.getUserName());
        res.put("roleIds", extractRoleIds(user));
        res.put("active", Boolean.valueOf(user != null && UserConstants.NORMAL.equals(user.getStatus()) && "0".equals(user.getDelFlag())));
        res.put("wechatBound", Boolean.valueOf(binding != null));
        res.put("appliedVersion", link.getLastAppliedVersion());
        res.put("sessionsRevoked", Integer.valueOf(sessionsRevoked));
        return res;
    }

    private SysUser createNativeUser(String guanjiaAccountId, String displayName, Long mappedRoleId, boolean active)
    {
        String userName = generateUniqueUserName(guanjiaAccountId);
        SysUser user = new SysUser();
        user.setDeptId(defaultDeptId == null || defaultDeptId <= 0L ? Long.valueOf(100L) : defaultDeptId);
        user.setUserName(userName);
        user.setNickName(displayName);
        user.setPassword(SecurityUtils.encryptPassword(generateRandomPassword()));
        user.setStatus(active ? UserConstants.NORMAL : UserConstants.USER_DISABLE);
        user.setDelFlag("0");
        user.setCreateBy("guanjia-sync");
        user.setRemark("聚英管家托管开通");
        if (mappedRoleId != null)
        {
            user.setRoleIds(new Long[] { mappedRoleId });
        }
        userService.insertUser(user);
        if (user.getUserId() == null || user.isAdmin())
        {
            throw new GuanjiaSyncApiException(500, "托管管理员账号创建异常");
        }
        SysUser reloaded = userService.selectUserById(user.getUserId());
        return reloaded != null ? reloaded : user;
    }

    private void syncWechatBinding(Long nativeUserId, String appId, String subjectHash, Date now)
    {
        SysAdminWechatBinding bySubject = inviteMapper.selectActiveBindingBySubject(appId, subjectHash);
        if (bySubject != null)
        {
            if (nativeUserId.equals(bySubject.getUserId()))
            {
                return;
            }
            throw new GuanjiaSyncApiException(409, "该微信已绑定老后台其他管理员账号");
        }

        SysAdminWechatBinding byUser = inviteMapper.selectActiveBindingByUserId(nativeUserId);
        if (byUser != null)
        {
            if (subjectHash.equals(byUser.getSubjectHash()) && appId.equals(byUser.getAppId()))
            {
                return;
            }
            inviteMapper.revokeBindingByUserId(nativeUserId, now);
        }

        SysAdminWechatBinding binding = new SysAdminWechatBinding();
        binding.setUserId(nativeUserId);
        binding.setAppId(appId);
        binding.setSubjectHash(subjectHash);
        binding.setActiveSubjectHash(subjectHash);
        binding.setActiveUserId(nativeUserId);
        binding.setStatus(SysAdminWechatBinding.STATUS_ACTIVE);
        binding.setCreatedBy("guanjia-sync");
        binding.setCreatedAt(now);
        inviteMapper.insertBinding(binding);
    }

    private SysUser findExistingUserBySubject(String appId, String subjectHash)
    {
        SysAdminWechatBinding dbBinding = inviteMapper.selectActiveBindingBySubject(appId, subjectHash);
        if (dbBinding != null && dbBinding.getUserId() != null)
        {
            return userService.selectUserById(dbBinding.getUserId());
        }
        if (StringUtils.isNotEmpty(legacyMembers))
        {
            for (String entry : legacyMembers.split(","))
            {
                String[] parts = entry.trim().split("=", -1);
                if (parts.length == 2 && subjectHash.equals(parts[0]) && parts[1].matches("jywx_[a-z0-9_]{3,48}"))
                {
                    return userService.selectUserByUserName(parts[1]);
                }
            }
        }
        return null;
    }

    private Long resolveMappedRoleId(String role)
    {
        if ("admin".equals(role) || "platform".equals(role))
        {
            Long id = parseConfiguredRoleId(adminRoleIdConfig);
            if (id == null)
            {
                throw new GuanjiaSyncApiException(503, "老后台尚未配置 guanjia.sync.role-map.admin 角色映射");
            }
            return id;
        }
        if ("operator".equals(role))
        {
            Long id = parseConfiguredRoleId(operatorRoleIdConfig);
            if (id == null)
            {
                throw new GuanjiaSyncApiException(503, "老后台尚未配置 guanjia.sync.role-map.operator 角色映射");
            }
            return id;
        }
        if ("viewer".equals(role))
        {
            // viewer 未配置专用只读角色时按设计 fail-closed（不授予老后台登录权）
            return parseConfiguredRoleId(viewerRoleIdConfig);
        }
        throw new GuanjiaSyncApiException(400, "不支持的聚英管家角色: " + role);
    }

    private void validateAssignableBackendRole(Long roleId)
    {
        if (roleId == null || roleId <= 0L || SysRole.isAdmin(roleId))
        {
            throw new GuanjiaSyncApiException(403, "防提权拦截：禁止通过同步通道授予超级管理员角色");
        }
        SysRole role = roleService.selectRoleById(roleId);
        Set<String> perms = role == null ? Collections.<String>emptySet()
                : menuService.selectMenuPermsByRoleId(roleId);
        if (!inviteService.isEligibleBackendAdminRole(role, perms))
        {
            throw new GuanjiaSyncApiException(403, "防提权拦截：映射角色不可用或属于纯小程序角色");
        }
    }

    private String generateUniqueUserName(String guanjiaAccountId)
    {
        String cleaned = guanjiaAccountId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (cleaned.length() > 10)
        {
            cleaned = cleaned.substring(0, 10);
        }
        if (cleaned.length() < 4)
        {
            cleaned = cleaned + randomHex(4);
        }
        String candidate = "gj_" + cleaned;
        SysUser check = new SysUser();
        check.setUserName(candidate);
        if (userService.checkUserNameUnique(check))
        {
            return candidate;
        }
        for (int i = 0; i < 10; i++)
        {
            String withSuffix = "gj_" + cleaned + "_" + randomHex(2);
            check.setUserName(withSuffix);
            if (userService.checkUserNameUnique(check))
            {
                return withSuffix;
            }
        }
        throw new GuanjiaSyncApiException(409, "无法为托管管理员生成唯一登录名");
    }

    private static List<Long> extractRoleIds(SysUser user)
    {
        if (user == null || user.getRoles() == null || user.getRoles().isEmpty())
        {
            return Collections.emptyList();
        }
        List<Long> ids = new ArrayList<Long>();
        for (SysRole r : user.getRoles())
        {
            if (r != null && r.getRoleId() != null)
            {
                ids.add(r.getRoleId());
            }
        }
        return ids;
    }

    private static Long parseConfiguredRoleId(String raw)
    {
        if (raw == null || raw.trim().isEmpty())
        {
            return null;
        }
        try
        {
            Long id = Long.valueOf(raw.trim());
            if (id <= 0L || SysRole.isAdmin(id))
            {
                throw new GuanjiaSyncApiException(403, "非法角色映射配置（禁止 role_id=1）");
            }
            return id;
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }

    private static String normalizeRole(String raw)
    {
        String r = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("admin".equals(r) || "operator".equals(r) || "viewer".equals(r) || "platform".equals(r))
        {
            return r;
        }
        throw new GuanjiaSyncApiException(400, "无效的角色类型");
    }

    private static String normalizeDisplayName(String name, String fallbackId)
    {
        String clean = name == null ? "" : name.trim().replaceAll("[<>\"'|\\\\]", "");
        if (clean.isEmpty())
        {
            clean = "管家成员_" + fallbackId.substring(0, Math.min(6, fallbackId.length()));
        }
        return clean.length() > 30 ? clean.substring(0, 30) : clean;
    }

    private static String generateRandomPassword()
    {
        return "Gj" + randomHex(14) + "9a";
    }

    private static String randomHex(int bytesLen)
    {
        byte[] bytes = new byte[bytesLen];
        RANDOM.nextBytes(bytes);
        return GuanjiaSyncHmacVerifier.encodeHex(bytes);
    }

    private static String requireMatch(String value, Pattern pattern, String errorMsg)
    {
        if (value == null || !pattern.matcher(value).matches())
        {
            throw new GuanjiaSyncApiException(400, errorMsg);
        }
        return value;
    }

    private static String asString(Object v)
    {
        return v == null ? null : String.valueOf(v).trim();
    }

    private static Long asLong(Object v)
    {
        if (v == null) return null;
        if (v instanceof Number) return Long.valueOf(((Number) v).longValue());
        try
        {
            return Long.valueOf(String.valueOf(v).trim());
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }

    private static boolean asBoolean(Object v, boolean defaultValue)
    {
        if (v == null) return defaultValue;
        if (v instanceof Boolean) return ((Boolean) v).booleanValue();
        String s = String.valueOf(v).trim().toLowerCase(Locale.ROOT);
        if ("true".equals(s) || "1".equals(s)) return true;
        if ("false".equals(s) || "0".equals(s)) return false;
        return defaultValue;
    }
}
