package com.ruoyi.system.domain;

import java.io.Serializable;
import java.util.Date;
import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 聚英管家 ↔ 逸享荟老后台管理员映射 sys_guanjia_account_link
 */
public class SysGuanjiaAccountLink implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String STATUS_SYNCED = "SYNCED";
    public static final String STATUS_DISABLED = "DISABLED";

    private Long linkId;
    private String guanjiaAccountId;
    private Long nativeUserId;
    private String guanjiaRole;
    private Long lastAppliedVersion;
    private String lastEventId;
    private String syncStatus;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updatedAt;

    public Long getLinkId()
    {
        return linkId;
    }

    public void setLinkId(Long linkId)
    {
        this.linkId = linkId;
    }

    public String getGuanjiaAccountId()
    {
        return guanjiaAccountId;
    }

    public void setGuanjiaAccountId(String guanjiaAccountId)
    {
        this.guanjiaAccountId = guanjiaAccountId;
    }

    public Long getNativeUserId()
    {
        return nativeUserId;
    }

    public void setNativeUserId(Long nativeUserId)
    {
        this.nativeUserId = nativeUserId;
    }

    public String getGuanjiaRole()
    {
        return guanjiaRole;
    }

    public void setGuanjiaRole(String guanjiaRole)
    {
        this.guanjiaRole = guanjiaRole;
    }

    public Long getLastAppliedVersion()
    {
        return lastAppliedVersion;
    }

    public void setLastAppliedVersion(Long lastAppliedVersion)
    {
        this.lastAppliedVersion = lastAppliedVersion;
    }

    public String getLastEventId()
    {
        return lastEventId;
    }

    public void setLastEventId(String lastEventId)
    {
        this.lastEventId = lastEventId;
    }

    public String getSyncStatus()
    {
        return syncStatus;
    }

    public void setSyncStatus(String syncStatus)
    {
        this.syncStatus = syncStatus;
    }

    public Date getCreatedAt()
    {
        return createdAt;
    }

    public void setCreatedAt(Date createdAt)
    {
        this.createdAt = createdAt;
    }

    public Date getUpdatedAt()
    {
        return updatedAt;
    }

    public void setUpdatedAt(Date updatedAt)
    {
        this.updatedAt = updatedAt;
    }
}
