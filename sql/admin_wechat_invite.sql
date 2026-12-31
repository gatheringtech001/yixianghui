-- 后台管理员一次性微信邀请链接与独立原生微信绑定表（全 InnoDB、utf8mb4、幂等可重复执行）

CREATE TABLE IF NOT EXISTS sys_admin_wechat_invite (
    invite_id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '邀请主键',
    token_hash         CHAR(64)     NOT NULL                COMMENT '一次性邀请令牌SHA-256十六进制哈希（绝不存明文）',
    token_prefix       VARCHAR(16)  NOT NULL                COMMENT '脱敏展示前缀，如 inv_ab12cd',
    preset_role_id     BIGINT       NOT NULL                COMMENT '预设授予的后台角色ID（禁止超管role_id=1）',
    preset_dept_id     BIGINT       NOT NULL DEFAULT 100    COMMENT '预设归属部门ID',
    inviter_user_id    BIGINT       NOT NULL                COMMENT '发起邀请的管理员sys_user.user_id',
    invitee_label      VARCHAR(64)  NOT NULL DEFAULT ''     COMMENT '邀请备注（如：张三-运营主管）',
    expires_at         DATETIME     NOT NULL                COMMENT '过期时间（默认24小时，可选1-72小时）',
    consumed_at        DATETIME     NULL DEFAULT NULL       COMMENT '消费完成时间',
    consumed_user_id   BIGINT       NULL DEFAULT NULL       COMMENT '消费创建出的sys_user.user_id',
    revoked_at         DATETIME     NULL DEFAULT NULL       COMMENT '人工撤销/作废时间',
    revoked_by         BIGINT       NULL DEFAULT NULL       COMMENT '撤销操作人user_id',
    created_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (invite_id),
    UNIQUE KEY uk_admin_invite_token_hash (token_hash),
    KEY idx_admin_invite_inviter_created (inviter_user_id, created_at),
    KEY idx_admin_invite_status_expires (consumed_at, revoked_at, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='后台管理员一次性微信邀请链接';

-- 独立于小程序 sys_auth_user，规避 uk_sys_auth_user_union_id 全局唯一索引冲突；
-- 通过可空列 active_subject_hash / active_user_id 建唯一键，既在DB层防并发双绑，又支持解绑后重绑/换绑。
CREATE TABLE IF NOT EXISTS sys_admin_wechat_binding (
    binding_id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '绑定主键',
    user_id              BIGINT       NOT NULL                COMMENT '后台管理员sys_user.user_id（禁止user_id=1）',
    app_id               VARCHAR(64)  NOT NULL                COMMENT '服务号AppID',
    subject_hash         CHAR(64)     NOT NULL                COMMENT 'SHA256(JSON.stringify(appId + NUL + openId))',
    union_id_hash        CHAR(64)     NULL DEFAULT NULL       COMMENT '可选：SHA256(unionId)，不存明文',
    active_subject_hash  CHAR(64)     NULL DEFAULT NULL       COMMENT '启用态subject_hash（解绑置NULL以允许重绑）',
    active_user_id       BIGINT       NULL DEFAULT NULL       COMMENT '启用态user_id（解绑置NULL以允许换绑）',
    invite_id            BIGINT       NULL DEFAULT NULL       COMMENT '来源邀请ID（手动迁移或后台绑定可为NULL）',
    status               CHAR(1)      NOT NULL DEFAULT '0'    COMMENT '0启用 1已解绑/停用',
    created_by           VARCHAR(64)  NOT NULL DEFAULT ''     COMMENT '创建来源/操作人',
    created_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
    revoked_at           DATETIME     NULL DEFAULT NULL       COMMENT '解绑时间',
    PRIMARY KEY (binding_id),
    UNIQUE KEY uk_admin_wx_active_subject (app_id, active_subject_hash),
    UNIQUE KEY uk_admin_wx_active_user (active_user_id),
    KEY idx_admin_wx_user_status (user_id, status),
    KEY idx_admin_wx_subject_status (app_id, subject_hash, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='后台管理员原生微信身份绑定';
