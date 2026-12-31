package com.ruoyi.web.internal.guanjia;

/**
 * 聚英管家 ↔ 老后台内部同步通道显式 HTTP 状态异常
 */
public class GuanjiaSyncApiException extends RuntimeException
{
    private static final long serialVersionUID = 1L;
    private final int httpStatus;

    public GuanjiaSyncApiException(int httpStatus, String message)
    {
        super(message);
        this.httpStatus = httpStatus;
    }

    public int getHttpStatus()
    {
        return httpStatus;
    }
}
