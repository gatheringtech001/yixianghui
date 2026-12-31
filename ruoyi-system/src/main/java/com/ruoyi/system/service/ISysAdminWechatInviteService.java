package com.ruoyi.system.service;

import java.util.Date;
import java.util.List;
import java.util.Set;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.system.domain.SysAdminWechatBinding;
import com.ruoyi.system.domain.SysAdminWechatInvite;

/**
 * 后台管理员一次性微信邀请及微信绑定服务
 */
public interface ISysAdminWechatInviteService
{
    /**
     * 创建一次性邀请链接返回结果（rawToken 仅在创建瞬间返回一次，数据库不保存明文）
     */
    class CreatedInvite
    {
        private final SysAdminWechatInvite invite;
        private final String rawToken;

        public CreatedInvite(SysAdminWechatInvite invite, String rawToken)
        {
            this.invite = invite;
            this.rawToken = rawToken;
        }

        public SysAdminWechatInvite getInvite()
        {
            return invite;
        }

        public String getRawToken()
        {
            return rawToken;
        }
    }

    /**
     * 创建一次性管理员微信邀请
     */
    CreatedInvite createInvite(Long inviterUserId, Set<String> inviterPerms, Long presetRoleId,
            Long presetDeptId, String inviteeLabel, Integer ttlHours);

    /**
     * 查询邀请记录列表（不含明文 token，自动填充计算状态）
     */
    List<SysAdminWechatInvite> selectInviteList(Long operatorUserId, String inviteeLabel);

    /**
     * 撤销未使用的邀请（CAS）
     */
    void revokeInvite(Long inviteId, Long operatorUserId);

    /**
     * 查询当前操作者有权授予的后台管理角色候选列表
     */
    List<SysRole> listAssignableRoles(Long inviterUserId, Set<String> inviterPerms);

    /**
     * 校验邀请令牌有效性并返回脱敏的邀请记录
     */
    SysAdminWechatInvite inspectValidInvite(String rawToken);

    /**
     * 按服务号 AppID + subjectHash 查询启用中的管理员微信绑定
     */
    SysAdminWechatBinding selectActiveBindingBySubject(String appId, String subjectHash);

    /**
     * 查询所有已绑定原生微信的活跃管理员 userId 列表
     */
    List<Long> selectActiveBoundUserIds();

    /**
     * 解绑指定管理员的微信绑定
     */
    int unbindUserWechat(Long userId, Long operatorUserId);

    /**
     * 校验用户是否具备至少一个启用的后台管理角色（禁止超管、排除纯小程序角色）
     */
    boolean hasEligibleBackendAdminRole(SysUser user, Set<String> menuPermissions);

    /**
     * 校验某个角色是否为可授予的后台管理角色（非超管、启用、未删、非纯小程序角色）
     */
    boolean isEligibleBackendAdminRole(SysRole role, Set<String> rolePerms);

    /**
     * 在单事务内原子完成邀请消费、管理员建号、角色分配与微信绑定
     */
    SysUser completeInviteOnboarding(Long inviteId, String tokenHash, String appId,
            String subjectHash, String unionIdHash, String nickName, String phonenumber,
            String userName, String rawPassword);

    /**
     * 工具：对令牌或敏感标识计算小写 64 位 SHA-256 哈希
     */
    String sha256Hex(String value);

    /**
     * 工具：获取当前时间（测试可覆写）
     */
    Date currentTime();
}
