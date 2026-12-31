package com.ruoyi.system.mapper;

import java.util.Date;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.system.domain.SysAdminWechatBinding;
import com.ruoyi.system.domain.SysAdminWechatInvite;

/**
 * 后台管理员一次性微信邀请及微信绑定 Mapper
 */
public interface SysAdminWechatInviteMapper
{
    int insertInvite(SysAdminWechatInvite invite);

    SysAdminWechatInvite selectInviteById(@Param("inviteId") Long inviteId);

    SysAdminWechatInvite selectInviteByTokenHash(@Param("tokenHash") String tokenHash);

    List<SysAdminWechatInvite> selectInviteList(@Param("inviterUserId") Long inviterUserId,
            @Param("inviteeLabel") String inviteeLabel);

    int revokeInvite(@Param("inviteId") Long inviteId, @Param("revokedBy") Long revokedBy,
            @Param("now") Date now);

    int consumeInvite(@Param("inviteId") Long inviteId, @Param("tokenHash") String tokenHash,
            @Param("consumedUserId") Long consumedUserId, @Param("now") Date now);

    int insertBinding(SysAdminWechatBinding binding);

    SysAdminWechatBinding selectActiveBindingBySubject(@Param("appId") String appId,
            @Param("subjectHash") String subjectHash);

    SysAdminWechatBinding selectActiveBindingByUserId(@Param("userId") Long userId);

    List<Long> selectActiveBoundUserIds();

    int revokeBindingByUserId(@Param("userId") Long userId, @Param("now") Date now);
}
