package com.ruoyi.system.domain;

import java.io.Serializable;
import java.util.Date;
import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 后台管理员原生微信身份绑定 sys_admin_wechat_binding
 */
public class SysAdminWechatBinding implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String STATUS_ACTIVE = "0";
    public static final String STATUS_REVOKED = "1";

    private Long bindingId;
    private Long userId;
    private String appId;
    private String subjectHash;
    private String unionIdHash;
    private String activeSubjectHash;
    private Long activeUserId;
    private Long inviteId;
    private String status;
    private String createdBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date revokedAt;

    public Long getBindingId()
    {
        return bindingId;
    }

    public void setBindingId(Long bindingId)
    {
        this.bindingId = bindingId;
    }

    public Long getUserId()
    {
        return userId;
    }

    public void setUserId(Long userId)
    {
        this.userId = userId;
    }

    public String getAppId()
    {
        return appId;
    }

    public void setAppId(String appId)
    {
        this.appId = appId;
    }

    public String getSubjectHash()
    {
        return subjectHash;
    }

    public void setSubjectHash(String subjectHash)
    {
        this.subjectHash = subjectHash;
    }

    public String getUnionIdHash()
    {
        return unionIdHash;
    }

    public void setUnionIdHash(String unionIdHash)
    {
        this.unionIdHash = unionIdHash;
    }

    public String getActiveSubjectHash()
    {
        return activeSubjectHash;
    }

    public void setActiveSubjectHash(String activeSubjectHash)
    {
        this.activeSubjectHash = activeSubjectHash;
    }

    public Long getActiveUserId()
    {
        return activeUserId;
    }

    public void setActiveUserId(Long activeUserId)
    {
        this.activeUserId = activeUserId;
    }

    public Long getInviteId()
    {
        return inviteId;
    }

    public void setInviteId(Long inviteId)
    {
        this.inviteId = inviteId;
    }

    public String getStatus()
    {
        return status;
    }

    public void setStatus(String status)
    {
        this.status = status;
    }

    public String getCreatedBy()
    {
        return createdBy;
    }

    public void setCreatedBy(String createdBy)
    {
        this.createdBy = createdBy;
    }

    public Date getCreatedAt()
    {
        return createdAt;
    }

    public void setCreatedAt(Date createdAt)
    {
        this.createdAt = createdAt;
    }

    public Date getRevokedAt()
    {
        return revokedAt;
    }

    public void setRevokedAt(Date revokedAt)
    {
        this.revokedAt = revokedAt;
    }
}
