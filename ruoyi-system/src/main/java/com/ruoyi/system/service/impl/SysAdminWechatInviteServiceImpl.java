package com.ruoyi.system.service.impl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.constant.Constants;
import com.ruoyi.common.constant.UserConstants;
import com.ruoyi.common.core.domain.entity.SysDept;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.system.domain.SysAdminWechatBinding;
import com.ruoyi.system.domain.SysAdminWechatInvite;
import com.ruoyi.system.mapper.SysAdminWechatInviteMapper;
import com.ruoyi.system.service.ISysAdminWechatInviteService;
import com.ruoyi.system.service.ISysDeptService;
import com.ruoyi.system.service.ISysMenuService;
import com.ruoyi.system.service.ISysRoleService;
import com.ruoyi.system.service.ISysUserService;

/**
 * 后台管理员一次性微信邀请及原生微信绑定服务实现
 */
@Service
public class SysAdminWechatInviteServiceImpl implements ISysAdminWechatInviteService
{
    public static final int DEFAULT_TTL_HOURS = 24;
    public static final int MIN_TTL_HOURS = 1;
    public static final int MAX_TTL_HOURS = 72;
    public static final Long DEFAULT_DEPT_ID = 100L;
    public static final Long MINI_PROGRAM_DEFAULT_ROLE_ID = 102L;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern HEX64_PATTERN = Pattern.compile("^[a-f0-9]{64}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9_.-]{2,29}$");
    private static final Pattern LETTER_PATTERN = Pattern.compile(".*[a-zA-Z].*");
    private static final Pattern DIGIT_PATTERN = Pattern.compile(".*\\d.*");
    private static final Pattern ILLEGAL_PASSWORD_CHARS = Pattern.compile("[<>\"'|\\\\]");

    private static final Set<String> RESERVED_USERNAMES;
    private static final Set<String> MNP_ONLY_ROLE_KEYS;
    private static final Set<String> MNP_ONLY_PERMS;

    static
    {
        Set<String> reserved = new HashSet<String>();
        reserved.add("admin");
        reserved.add("administrator");
        reserved.add("root");
        reserved.add("superadmin");
        reserved.add("system");
        RESERVED_USERNAMES = Collections.unmodifiableSet(reserved);

        Set<String> mnpKeys = new HashSet<String>();
        mnpKeys.add("mnp_user");
        mnpKeys.add("wx_mnp");
        mnpKeys.add("miniprogram");
        mnpKeys.add("mini_program");
        MNP_ONLY_ROLE_KEYS = Collections.unmodifiableSet(mnpKeys);

        Set<String> mnpPerms = new HashSet<String>();
        mnpPerms.add("system:mnp:user");
        MNP_ONLY_PERMS = Collections.unmodifiableSet(mnpPerms);
    }

    @Autowired
    private SysAdminWechatInviteMapper inviteMapper;

    @Autowired
    private ISysUserService userService;

    @Autowired
    private ISysRoleService roleService;

    @Autowired
    private ISysDeptService deptService;

    @Autowired
    private ISysMenuService menuService;

    @Override
    public Date currentTime()
    {
        return new Date();
    }

    @Override
    public String sha256Hex(String value)
    {
        if (value == null)
        {
            throw new IllegalArgumentException("哈希内容不能为空");
        }
        try
        {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest)
            {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        }
        catch (Exception e)
        {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CreatedInvite createInvite(Long inviterUserId, Set<String> inviterPerms, Long presetRoleId,
            Long presetDeptId, String inviteeLabel, Integer ttlHours)
    {
        if (inviterUserId == null || inviterUserId <= 0L)
        {
            throw new ServiceException("当前登录管理员无效");
        }
        if (presetRoleId == null || presetRoleId <= 0L)
        {
            throw new ServiceException("请选择要授予的后台角色");
        }
        if (SysRole.isAdmin(presetRoleId))
        {
            throw new ServiceException("禁止通过邀请链接授予超级管理员角色");
        }

        int effectiveTtl = ttlHours == null ? DEFAULT_TTL_HOURS : ttlHours.intValue();
        if (effectiveTtl < MIN_TTL_HOURS || effectiveTtl > MAX_TTL_HOURS)
        {
            throw new ServiceException("邀请有效期需在 1 至 72 小时之间");
        }

        Long effectiveDeptId = (presetDeptId == null || presetDeptId <= 0L) ? DEFAULT_DEPT_ID : presetDeptId;
        String cleanLabel = inviteeLabel == null ? "" : inviteeLabel.trim();
        if (cleanLabel.length() > 64)
        {
            throw new ServiceException("邀请备注不能超过 64 个字符");
        }

        // 数据范围校验
        roleService.checkRoleDataScope(presetRoleId);
        deptService.checkDeptDataScope(effectiveDeptId);

        SysDept dept = deptService.selectDeptById(effectiveDeptId);
        if (dept == null || !UserConstants.DEPT_NORMAL.equals(dept.getStatus())
                || (dept.getDelFlag() != null && !"0".equals(dept.getDelFlag())))
        {
            throw new ServiceException("预设部门不存在或已停用");
        }

        SysRole role = roleService.selectRoleById(presetRoleId);
        Set<String> targetPerms = role == null ? Collections.<String>emptySet()
                : safePerms(menuService.selectMenuPermsByRoleId(presetRoleId));
        if (!isEligibleBackendAdminRole(role, targetPerms))
        {
            throw new ServiceException("所选角色不可用于邀请后台管理员（需为启用中的后台管理角色）");
        }

        // 防提权：非超级管理员只能授予权限完全包含于自身权限集合的角色
        if (!SysUser.isAdmin(inviterUserId))
        {
            Set<String> owned = safePerms(inviterPerms);
            if (!owned.contains(Constants.ALL_PERMISSION) && !owned.containsAll(targetPerms))
            {
                throw new ServiceException("无法授予高于当前账号权限的角色");
            }
        }

        String rawToken = generateRandomTokenHex();
        String tokenHash = sha256Hex(rawToken);
        String tokenPrefix = "inv_" + rawToken.substring(0, 8);
        Date now = currentTime();
        Date expiresAt = new Date(now.getTime() + effectiveTtl * 3600L * 1000L);

        SysAdminWechatInvite invite = new SysAdminWechatInvite();
        invite.setTokenHash(tokenHash);
        invite.setTokenPrefix(tokenPrefix);
        invite.setPresetRoleId(presetRoleId);
        invite.setPresetDeptId(effectiveDeptId);
        invite.setInviterUserId(inviterUserId);
        invite.setInviteeLabel(cleanLabel);
        invite.setExpiresAt(expiresAt);
        invite.setCreatedAt(now);
        invite.setPresetRoleName(role.getRoleName());
        invite.setPresetDeptName(dept.getDeptName());
        invite.setStatus(SysAdminWechatInvite.STATUS_PENDING);

        inviteMapper.insertInvite(invite);
        invite.setTokenHash(null);
        return new CreatedInvite(invite, rawToken);
    }

    @Override
    public List<SysAdminWechatInvite> selectInviteList(Long operatorUserId, String inviteeLabel)
    {
        if (operatorUserId == null || operatorUserId <= 0L)
        {
            throw new ServiceException("当前登录管理员无效");
        }
        Long filterInviter = SysUser.isAdmin(operatorUserId) ? null : operatorUserId;
        String cleanLabel = inviteeLabel == null ? null : inviteeLabel.trim();
        List<SysAdminWechatInvite> rows = inviteMapper.selectInviteList(filterInviter, cleanLabel);
        Date now = currentTime();
        List<SysAdminWechatInvite> result = new ArrayList<SysAdminWechatInvite>(rows.size());
        for (SysAdminWechatInvite row : rows)
        {
            row.setTokenHash(null);
            row.setStatus(row.computeStatus(now));
            result.add(row);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revokeInvite(Long inviteId, Long operatorUserId)
    {
        if (inviteId == null || inviteId <= 0L)
        {
            throw new ServiceException("邀请编号无效");
        }
        if (operatorUserId == null || operatorUserId <= 0L)
        {
            throw new ServiceException("当前登录管理员无效");
        }
        SysAdminWechatInvite invite = inviteMapper.selectInviteById(inviteId);
        if (invite == null)
        {
            throw new ServiceException("邀请记录不存在");
        }
        if (!SysUser.isAdmin(operatorUserId) && !operatorUserId.equals(invite.getInviterUserId()))
        {
            throw new ServiceException("仅超管或邀请发起人可作废此邀请");
        }
        if (invite.getConsumedAt() != null)
        {
            throw new ServiceException("该邀请已被使用，无法作废");
        }
        if (invite.getRevokedAt() != null)
        {
            throw new ServiceException("该邀请已作废");
        }
        int affected = inviteMapper.revokeInvite(inviteId, operatorUserId, currentTime());
        if (affected != 1)
        {
            throw new ServiceException("邀请状态已变化，请刷新后重试");
        }
    }

    @Override
    public List<SysRole> listAssignableRoles(Long inviterUserId, Set<String> inviterPerms)
    {
        if (inviterUserId == null || inviterUserId <= 0L)
        {
            return Collections.emptyList();
        }
        List<SysRole> allRoles = roleService.selectRoleAll();
        if (allRoles == null || allRoles.isEmpty())
        {
            return Collections.emptyList();
        }
        boolean isSuperAdmin = SysUser.isAdmin(inviterUserId);
        Set<String> owned = safePerms(inviterPerms);
        boolean hasAllPerm = isSuperAdmin || owned.contains(Constants.ALL_PERMISSION);

        List<SysRole> result = new ArrayList<SysRole>();
        for (SysRole role : allRoles)
        {
            if (role == null || role.getRoleId() == null)
            {
                continue;
            }
            Set<String> targetPerms = safePerms(menuService.selectMenuPermsByRoleId(role.getRoleId()));
            if (!isEligibleBackendAdminRole(role, targetPerms))
            {
                continue;
            }
            if (hasAllPerm || owned.containsAll(targetPerms))
            {
                result.add(role);
            }
        }
        return result;
    }

    @Override
    public SysAdminWechatInvite inspectValidInvite(String rawToken)
    {
        if (rawToken == null || !HEX64_PATTERN.matcher(rawToken).matches())
        {
            throw new ServiceException("邀请链接无效或已损坏");
        }
        String tokenHash = sha256Hex(rawToken);
        SysAdminWechatInvite invite = inviteMapper.selectInviteByTokenHash(tokenHash);
        if (invite == null)
        {
            throw new ServiceException("邀请链接不存在或已失效");
        }
        Date now = currentTime();
        String status = invite.computeStatus(now);
        if (SysAdminWechatInvite.STATUS_CONSUMED.equals(status))
        {
            throw new ServiceException("此邀请链接已被使用，请直接前往登录页微信登录");
        }
        if (SysAdminWechatInvite.STATUS_REVOKED.equals(status))
        {
            throw new ServiceException("此邀请链接已被管理员作废，请联系管理员重新生成");
        }
        if (SysAdminWechatInvite.STATUS_EXPIRED.equals(status))
        {
            throw new ServiceException("此邀请链接已过期，请联系管理员重新生成");
        }
        SysRole role = roleService.selectRoleById(invite.getPresetRoleId());
        Set<String> rolePerms = role == null ? Collections.<String>emptySet()
                : safePerms(menuService.selectMenuPermsByRoleId(invite.getPresetRoleId()));
        if (!isEligibleBackendAdminRole(role, rolePerms))
        {
            throw new ServiceException("邀请预设角色已停用或无后台权限，请联系管理员重新邀请");
        }
        invite.setPresetRoleName(role.getRoleName());
        invite.setStatus(status);
        return invite;
    }

    @Override
    public SysAdminWechatBinding selectActiveBindingBySubject(String appId, String subjectHash)
    {
        if (StringUtils.isEmpty(appId) || subjectHash == null || !HEX64_PATTERN.matcher(subjectHash).matches())
        {
            return null;
        }
        return inviteMapper.selectActiveBindingBySubject(appId, subjectHash);
    }

    @Override
    public List<Long> selectActiveBoundUserIds()
    {
        List<Long> ids = inviteMapper.selectActiveBoundUserIds();
        return ids == null ? Collections.<Long>emptyList() : ids;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int unbindUserWechat(Long userId, Long operatorUserId)
    {
        if (userId == null || userId <= 0L)
        {
            throw new ServiceException("用户编号无效");
        }
        if (SysUser.isAdmin(userId))
        {
            throw new ServiceException("不允许操作超级管理员");
        }
        userService.checkUserDataScope(userId);
        int rows = inviteMapper.revokeBindingByUserId(userId, currentTime());
        if (rows <= 0)
        {
            throw new ServiceException("该用户尚未绑定后台微信或已解绑");
        }
        return rows;
    }

    @Override
    public boolean isEligibleBackendAdminRole(SysRole role, Set<String> rolePerms)
    {
        if (role == null || role.getRoleId() == null || role.isAdmin())
        {
            return false;
        }
        if (!UserConstants.ROLE_NORMAL.equals(role.getStatus()))
        {
            return false;
        }
        if (role.getDelFlag() != null && !"0".equals(role.getDelFlag()))
        {
            return false;
        }
        if (MINI_PROGRAM_DEFAULT_ROLE_ID.equals(role.getRoleId()))
        {
            return false;
        }
        String roleKey = role.getRoleKey() == null ? "" : role.getRoleKey().trim().toLowerCase(Locale.ROOT);
        if (MNP_ONLY_ROLE_KEYS.contains(roleKey))
        {
            return false;
        }
        return hasBackendMenuPermission(rolePerms);
    }

    @Override
    public boolean hasEligibleBackendAdminRole(SysUser user, Set<String> menuPermissions)
    {
        if (user == null || user.getUserId() == null || user.isAdmin())
        {
            return false;
        }
        if (!UserConstants.NORMAL.equals(user.getStatus()) || !"0".equals(user.getDelFlag()))
        {
            return false;
        }
        Set<String> perms = safePerms(menuPermissions);
        if (perms.contains(Constants.ALL_PERMISSION))
        {
            return true;
        }
        if (!hasBackendMenuPermission(perms))
        {
            return false;
        }
        List<SysRole> roles = user.getRoles();
        if (roles == null || roles.isEmpty())
        {
            return true;
        }
        for (SysRole role : roles)
        {
            if (role == null || role.getRoleId() == null || role.isAdmin())
            {
                continue;
            }
            if (!UserConstants.ROLE_NORMAL.equals(role.getStatus()))
            {
                continue;
            }
            if (MINI_PROGRAM_DEFAULT_ROLE_ID.equals(role.getRoleId()))
            {
                continue;
            }
            String roleKey = role.getRoleKey() == null ? "" : role.getRoleKey().trim().toLowerCase(Locale.ROOT);
            if (!MNP_ONLY_ROLE_KEYS.contains(roleKey))
            {
                return true;
            }
        }
        return false;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SysUser completeInviteOnboarding(Long inviteId, String tokenHash, String appId,
            String subjectHash, String unionIdHash, String nickName, String phonenumber,
            String userName, String rawPassword)
    {
        if (inviteId == null || tokenHash == null || !HEX64_PATTERN.matcher(tokenHash).matches())
        {
            throw new ServiceException("邀请凭证无效，请重新打开邀请链接");
        }
        if (StringUtils.isEmpty(appId) || subjectHash == null || !HEX64_PATTERN.matcher(subjectHash).matches())
        {
            throw new ServiceException("微信身份校验失败，请重新授权");
        }
        if (unionIdHash != null && !unionIdHash.isEmpty() && !HEX64_PATTERN.matcher(unionIdHash).matches())
        {
            throw new ServiceException("微信开放平台标识格式异常");
        }

        String cleanNick = validateAndNormalizeNickName(nickName);
        String cleanPhone = validateAndNormalizePhone(phonenumber);
        String cleanUserName = validateAndNormalizeUserName(userName);
        validatePassword(rawPassword);

        SysAdminWechatInvite invite = inviteMapper.selectInviteById(inviteId);
        if (invite == null || !tokenHash.equals(invite.getTokenHash()))
        {
            throw new ServiceException("邀请链接不存在或已失效");
        }
        Date now = currentTime();
        String status = invite.computeStatus(now);
        if (SysAdminWechatInvite.STATUS_CONSUMED.equals(status))
        {
            throw new ServiceException("此邀请链接已被使用，请直接前往登录页微信登录");
        }
        if (SysAdminWechatInvite.STATUS_REVOKED.equals(status))
        {
            throw new ServiceException("此邀请链接已被管理员作废");
        }
        if (SysAdminWechatInvite.STATUS_EXPIRED.equals(status))
        {
            throw new ServiceException("此邀请链接已过期，请联系管理员重新生成");
        }

        SysRole role = roleService.selectRoleById(invite.getPresetRoleId());
        Set<String> rolePerms = role == null ? Collections.<String>emptySet()
                : safePerms(menuService.selectMenuPermsByRoleId(invite.getPresetRoleId()));
        if (!isEligibleBackendAdminRole(role, rolePerms))
        {
            throw new ServiceException("邀请预设角色已停用或不可授予，请联系管理员");
        }

        // 1. 微信唯一绑定冲突保护
        if (inviteMapper.selectActiveBindingBySubject(appId, subjectHash) != null)
        {
            throw new ServiceException("该微信已绑定后台管理员账号，请直接使用微信登录，或联系管理员解绑后再试");
        }

        // 2. 登录名与手机号唯一性保护
        SysUser checkUser = new SysUser();
        checkUser.setUserName(cleanUserName);
        checkUser.setPhonenumber(cleanPhone);
        if (!userService.checkUserNameUnique(checkUser))
        {
            throw new ServiceException("登录账号「" + cleanUserName + "」已被占用，请更换后重试");
        }
        if (!userService.checkPhoneUnique(checkUser))
        {
            throw new ServiceException("手机号码已被其他账号使用，请更换或联系管理员核实");
        }

        // 3. 创建后台管理员账号与预设角色关联
        SysUser newUser = new SysUser();
        newUser.setDeptId(invite.getPresetDeptId() == null ? DEFAULT_DEPT_ID : invite.getPresetDeptId());
        newUser.setUserName(cleanUserName);
        newUser.setNickName(cleanNick);
        newUser.setPhonenumber(cleanPhone);
        newUser.setPassword(SecurityUtils.encryptPassword(rawPassword));
        newUser.setStatus(UserConstants.NORMAL);
        newUser.setDelFlag("0");
        newUser.setCreateBy("wechat_invite:" + invite.getInviterUserId());
        if (StringUtils.isNotEmpty(invite.getInviteeLabel()))
        {
            newUser.setRemark("微信邀请开通：" + invite.getInviteeLabel());
        }
        else
        {
            newUser.setRemark("微信邀请开通");
        }
        newUser.setRoleIds(new Long[] { invite.getPresetRoleId() });

        try
        {
            userService.insertUser(newUser);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("登录账号或手机号码已被占用，请修改后重试");
        }

        Long createdUserId = newUser.getUserId();
        if (createdUserId == null || createdUserId <= 0L || SysUser.isAdmin(createdUserId))
        {
            throw new ServiceException("管理员账号创建失败");
        }

        // 4. 写入独立原生微信绑定表（唯一索引防止并发双绑）
        SysAdminWechatBinding binding = new SysAdminWechatBinding();
        binding.setUserId(createdUserId);
        binding.setAppId(appId);
        binding.setSubjectHash(subjectHash);
        binding.setUnionIdHash(StringUtils.isEmpty(unionIdHash) ? null : unionIdHash);
        binding.setActiveSubjectHash(subjectHash);
        binding.setActiveUserId(createdUserId);
        binding.setInviteId(invite.getInviteId());
        binding.setStatus(SysAdminWechatBinding.STATUS_ACTIVE);
        binding.setCreatedBy("wechat_invite:" + invite.getInviterUserId());
        binding.setCreatedAt(now);
        try
        {
            inviteMapper.insertBinding(binding);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("该微信已绑定后台管理员账号，请直接使用微信登录");
        }

        // 5. 原子 CAS 消费邀请：若并发被他人消费/刚被撤销/刚过期，则 affected != 1，抛异常触发全事务回滚
        int consumedRows = inviteMapper.consumeInvite(invite.getInviteId(), tokenHash, createdUserId, now);
        if (consumedRows != 1)
        {
            throw new ServiceException("此邀请链接已使用或已失效，请勿重复提交");
        }

        SysUser persisted = userService.selectUserById(createdUserId);
        return persisted != null ? persisted : newUser;
    }

    private static boolean hasBackendMenuPermission(Set<String> perms)
    {
        if (perms == null || perms.isEmpty())
        {
            return false;
        }
        if (perms.contains(Constants.ALL_PERMISSION))
        {
            return true;
        }
        for (String perm : perms)
        {
            if (perm == null)
            {
                continue;
            }
            String trimmed = perm.trim();
            if (!trimmed.isEmpty() && !MNP_ONLY_PERMS.contains(trimmed))
            {
                return true;
            }
        }
        return false;
    }

    private static Set<String> safePerms(Set<String> perms)
    {
        return perms == null ? Collections.<String>emptySet() : perms;
    }

    private static String validateAndNormalizeNickName(String nickName)
    {
        String value = nickName == null ? "" : nickName.trim();
        if (value.length() < 2 || value.length() > 30)
        {
            throw new ServiceException("请输入 2 至 30 位姓名或昵称");
        }
        if (ILLEGAL_PASSWORD_CHARS.matcher(value).find())
        {
            throw new ServiceException("姓名或昵称包含非法字符");
        }
        return value;
    }

    private static String validateAndNormalizePhone(String phonenumber)
    {
        String value = phonenumber == null ? "" : phonenumber.trim();
        if (!PHONE_PATTERN.matcher(value).matches())
        {
            throw new ServiceException("请输入正确的 11 位中国大陆手机号码");
        }
        return value;
    }

    private static String validateAndNormalizeUserName(String userName)
    {
        String value = userName == null ? "" : userName.trim();
        if (!USERNAME_PATTERN.matcher(value).matches())
        {
            throw new ServiceException("登录名需以字母开头，3 至 30 位，仅支持字母、数字及 _ . -");
        }
        if (RESERVED_USERNAMES.contains(value.toLowerCase(Locale.ROOT)))
        {
            throw new ServiceException("该登录名为系统保留字，请更换");
        }
        return value;
    }

    private static void validatePassword(String rawPassword)
    {
        if (rawPassword == null || rawPassword.length() < 8 || rawPassword.length() > UserConstants.PASSWORD_MAX_LENGTH)
        {
            throw new ServiceException("密码长度需为 8 至 20 位");
        }
        if (ILLEGAL_PASSWORD_CHARS.matcher(rawPassword).find())
        {
            throw new ServiceException("密码不能包含非法字符 < > \" ' | \\");
        }
        if (!LETTER_PATTERN.matcher(rawPassword).matches() || !DIGIT_PATTERN.matcher(rawPassword).matches())
        {
            throw new ServiceException("密码必须同时包含字母和数字");
        }
    }

    private static String generateRandomTokenHex()
    {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : bytes)
        {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
