package com.ruoyi.system.domain;

import java.io.Serializable;
import java.util.Date;
import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 后台管理员一次性微信邀请链接 sys_admin_wechat_invite
 */
public class SysAdminWechatInvite implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_CONSUMED = "CONSUMED";
    public static final String STATUS_REVOKED = "REVOKED";
    public static final String STATUS_EXPIRED = "EXPIRED";

    private Long inviteId;
    private String tokenHash;
    private String tokenPrefix;
    private Long presetRoleId;
    private Long presetDeptId;
    private Long inviterUserId;
    private String inviteeLabel;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date expiresAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date consumedAt;

    private Long consumedUserId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date revokedAt;

    private Long revokedBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createdAt;

    /** 关联展示字段 */
    private String presetRoleName;
    private String presetDeptName;
    private String inviterUserName;
    private String inviterNickName;
    private String consumedUserName;
    private String consumedNickName;
    private String status;

    public Long getInviteId()
    {
        return inviteId;
    }

    public void setInviteId(Long inviteId)
    {
        this.inviteId = inviteId;
    }

    public String getTokenHash()
    {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash)
    {
        this.tokenHash = tokenHash;
    }

    public String getTokenPrefix()
    {
        return tokenPrefix;
    }

    public void setTokenPrefix(String tokenPrefix)
    {
        this.tokenPrefix = tokenPrefix;
    }

    public Long getPresetRoleId()
    {
        return presetRoleId;
    }

    public void setPresetRoleId(Long presetRoleId)
    {
        this.presetRoleId = presetRoleId;
    }

    public Long getPresetDeptId()
    {
        return presetDeptId;
    }

    public void setPresetDeptId(Long presetDeptId)
    {
        this.presetDeptId = presetDeptId;
    }

    public Long getInviterUserId()
    {
        return inviterUserId;
    }

    public void setInviterUserId(Long inviterUserId)
    {
        this.inviterUserId = inviterUserId;
    }

    public String getInviteeLabel()
    {
        return inviteeLabel;
    }

    public void setInviteeLabel(String inviteeLabel)
    {
        this.inviteeLabel = inviteeLabel;
    }

    public Date getExpiresAt()
    {
        return expiresAt;
    }

    public void setExpiresAt(Date expiresAt)
    {
        this.expiresAt = expiresAt;
    }

    public Date getConsumedAt()
    {
        return consumedAt;
    }

    public void setConsumedAt(Date consumedAt)
    {
        this.consumedAt = consumedAt;
    }

    public Long getConsumedUserId()
    {
        return consumedUserId;
    }

    public void setConsumedUserId(Long consumedUserId)
    {
        this.consumedUserId = consumedUserId;
    }

    public Date getRevokedAt()
    {
        return revokedAt;
    }

    public void setRevokedAt(Date revokedAt)
    {
        this.revokedAt = revokedAt;
    }

    public Long getRevokedBy()
    {
        return revokedBy;
    }

    public void setRevokedBy(Long revokedBy)
    {
        this.revokedBy = revokedBy;
    }

    public Date getCreatedAt()
    {
        return createdAt;
    }

    public void setCreatedAt(Date createdAt)
    {
        this.createdAt = createdAt;
    }

    public String getPresetRoleName()
    {
        return presetRoleName;
    }

    public void setPresetRoleName(String presetRoleName)
    {
        this.presetRoleName = presetRoleName;
    }

    public String getPresetDeptName()
    {
        return presetDeptName;
    }

    public void setPresetDeptName(String presetDeptName)
    {
        this.presetDeptName = presetDeptName;
    }

    public String getInviterUserName()
    {
        return inviterUserName;
    }

    public void setInviterUserName(String inviterUserName)
    {
        this.inviterUserName = inviterUserName;
    }

    public String getInviterNickName()
    {
        return inviterNickName;
    }

    public void setInviterNickName(String inviterNickName)
    {
        this.inviterNickName = inviterNickName;
    }

    public String getConsumedUserName()
    {
        return consumedUserName;
    }

    public void setConsumedUserName(String consumedUserName)
    {
        this.consumedUserName = consumedUserName;
    }

    public String getConsumedNickName()
    {
        return consumedNickName;
    }

    public void setConsumedNickName(String consumedNickName)
    {
        this.consumedNickName = consumedNickName;
    }

    public String getStatus()
    {
        return status;
    }

    public void setStatus(String status)
    {
        this.status = status;
    }

    public String computeStatus(Date now)
    {
        if (consumedAt != null)
        {
            return STATUS_CONSUMED;
        }
        if (revokedAt != null)
        {
            return STATUS_REVOKED;
        }
        Date current = now != null ? now : new Date();
        if (expiresAt != null && !expiresAt.after(current))
        {
            return STATUS_EXPIRED;
        }
        return STATUS_PENDING;
    }
}
