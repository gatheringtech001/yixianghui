-- 聚英管家 ↔ 逸享荟老后台管理员账号映射与反向安全吊销队列（全 InnoDB、utf8mb4、幂等）

CREATE TABLE IF NOT EXISTS sys_guanjia_account_link (
    link_id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    guanjia_account_id   VARCHAR(64)  NOT NULL                COMMENT '聚英管家 accounts.id (UUID)',
    native_user_id       BIGINT       NOT NULL                COMMENT '老后台 sys_user.user_id (禁止=1)',
    guanjia_role         VARCHAR(32)  NOT NULL                COMMENT '最近同步的管家角色',
    last_applied_version BIGINT       NOT NULL DEFAULT 0      COMMENT '已应用的管家 accounts.version (防乱序)',
    last_event_id        VARCHAR(64)  NOT NULL DEFAULT ''     COMMENT '最近一次应用的幂等事件ID',
    sync_status          VARCHAR(16)  NOT NULL DEFAULT 'SYNCED' COMMENT 'SYNCED / DISABLED',
    created_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (link_id),
    UNIQUE KEY uk_guanjia_link_account (guanjia_account_id),
    UNIQUE KEY uk_guanjia_link_native_user (native_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='聚英管家与老后台管理员映射';

CREATE TABLE IF NOT EXISTS sys_guanjia_sync_outbox (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    event_id             VARCHAR(64)  NOT NULL,
    action               VARCHAR(32)  NOT NULL COMMENT 'DISABLE_USER / UNBIND_WECHAT',
    guanjia_account_id   VARCHAR(64)  NOT NULL,
    native_user_id       BIGINT       NOT NULL,
    payload_json         TEXT         NOT NULL,
    status               VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SENT / FAILED',
    attempts             INT          NOT NULL DEFAULT 0,
    next_attempt_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error           VARCHAR(255) NOT NULL DEFAULT '',
    created_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_guanjia_outbox_event (event_id),
    KEY idx_guanjia_outbox_poll (status, next_attempt_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='老后台向聚英管家反向安全吊销队列';
