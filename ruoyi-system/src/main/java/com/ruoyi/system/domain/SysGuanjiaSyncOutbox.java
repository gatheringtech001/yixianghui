package com.ruoyi.system.domain;

import java.io.Serializable;
import java.util.Date;
import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 老后台向聚英管家反向安全吊销 Outbox sys_guanjia_sync_outbox
 */
public class SysGuanjiaSyncOutbox implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String ACTION_DISABLE_USER = "DISABLE_USER";
    public static final String ACTION_UNBIND_WECHAT = "UNBIND_WECHAT";

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_SENT = "SENT";
    public static final String STATUS_FAILED = "FAILED";

    private Long id;
    private String eventId;
    private String action;
    private String guanjiaAccountId;
    private Long nativeUserId;
    private String payloadJson;
    private String status;
    private Integer attempts;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date nextAttemptAt;

    private String lastError;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updatedAt;

    public Long getId()
    {
        return id;
    }

    public void setId(Long id)
    {
        this.id = id;
    }

    public String getEventId()
    {
        return eventId;
    }

    public void setEventId(String eventId)
    {
        this.eventId = eventId;
    }

    public String getAction()
    {
        return action;
    }

    public void setAction(String action)
    {
        this.action = action;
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

    public String getPayloadJson()
    {
        return payloadJson;
    }

    public void setPayloadJson(String payloadJson)
    {
        this.payloadJson = payloadJson;
    }

    public String getStatus()
    {
        return status;
    }

    public void setStatus(String status)
    {
        this.status = status;
    }

    public Integer getAttempts()
    {
        return attempts;
    }

    public void setAttempts(Integer attempts)
    {
        this.attempts = attempts;
    }

    public Date getNextAttemptAt()
    {
        return nextAttemptAt;
    }

    public void setNextAttemptAt(Date nextAttemptAt)
    {
        this.nextAttemptAt = nextAttemptAt;
    }

    public String getLastError()
    {
        return lastError;
    }

    public void setLastError(String lastError)
    {
        this.lastError = lastError;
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
