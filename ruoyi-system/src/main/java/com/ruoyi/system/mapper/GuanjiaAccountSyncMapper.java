package com.ruoyi.system.mapper;

import java.util.Date;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.system.domain.SysGuanjiaAccountLink;
import com.ruoyi.system.domain.SysGuanjiaSyncOutbox;

/**
 * 聚英管家管理员账号映射与反向安全吊销队列 Mapper
 */
public interface GuanjiaAccountSyncMapper
{
    SysGuanjiaAccountLink selectLinkByGuanjiaAccountId(@Param("guanjiaAccountId") String guanjiaAccountId);

    SysGuanjiaAccountLink selectLinkByNativeUserId(@Param("nativeUserId") Long nativeUserId);

    List<Long> selectManagedNativeUserIds();

    int insertLink(SysGuanjiaAccountLink link);

    int updateLink(SysGuanjiaAccountLink link);

    int insertOutbox(SysGuanjiaSyncOutbox outbox);

    List<SysGuanjiaSyncOutbox> selectDueOutbox(@Param("now") Date now, @Param("limit") int limit);

    int markOutboxSent(@Param("id") Long id, @Param("now") Date now);

    int markOutboxRetry(@Param("id") Long id, @Param("status") String status,
            @Param("attempts") int attempts, @Param("nextAttemptAt") Date nextAttemptAt,
            @Param("lastError") String lastError, @Param("now") Date now);
}
