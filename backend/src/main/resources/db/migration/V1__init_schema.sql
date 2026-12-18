-- ==============================================================================
-- V1: 乡墅智影 AI 短视频批量生成平台 · 16 张核心表结构（全雪花 ASSIGN_ID）
-- 严格对齐 specs/02-data-model.md (SDD SPEC-02 v2.0)
-- ==============================================================================

-- 1. 标准 RBAC 权限域（5 张表）
CREATE TABLE sys_user (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID (ASSIGN_ID)',
    username        VARCHAR(64)     NOT NULL COMMENT '登录账号/手机号',
    password_hash   VARCHAR(128)    NOT NULL COMMENT 'BCrypt 密码哈希',
    display_name    VARCHAR(64)     NOT NULL COMMENT '展示名称',
    phone           VARCHAR(24)     NULL     COMMENT '绑定手机号',
    region_tag      VARCHAR(64)     NULL     COMMENT '代理所属区域',
    status          TINYINT         NOT NULL DEFAULT 1 COMMENT '1=正常 0=禁用',
    daily_quota     INT             NOT NULL DEFAULT 20 COMMENT '每日允许生成条数上限',
    last_login_at   DATETIME        NULL,
    last_login_ip   VARCHAR(64)     NULL,
    created_by      BIGINT          NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0 COMMENT '逻辑删除 0=正常 1=已删',
    UNIQUE KEY uk_username_deleted (username, deleted),
    INDEX idx_phone_deleted (phone, deleted),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户与代理账号表';

CREATE TABLE sys_role (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    role_code       VARCHAR(32)     NOT NULL COMMENT '角色编码：ADMIN | USER',
    role_name       VARCHAR(64)     NOT NULL COMMENT '角色名称',
    description     VARCHAR(255)    NULL,
    is_system       TINYINT         NOT NULL DEFAULT 0 COMMENT '1=内置不可删',
    status          TINYINT         NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    UNIQUE KEY uk_role_code_deleted (role_code, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RBAC 角色表';

CREATE TABLE sys_permission (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    perm_code       VARCHAR(64)     NOT NULL COMMENT '权限标识',
    perm_name       VARCHAR(64)     NOT NULL COMMENT '权限名称',
    perm_type       VARCHAR(16)     NOT NULL DEFAULT 'API' COMMENT 'MENU | BUTTON | API',
    parent_id       BIGINT          NOT NULL DEFAULT 0,
    sort_order      INT             NOT NULL DEFAULT 100,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    UNIQUE KEY uk_perm_code_deleted (perm_code, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RBAC 权限点表';

CREATE TABLE sys_user_role (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    user_id         BIGINT          NOT NULL,
    role_id         BIGINT          NOT NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_role (user_id, role_id),
    INDEX idx_role_id (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户与角色关联表';

CREATE TABLE sys_role_permission (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    role_id         BIGINT          NOT NULL,
    permission_id   BIGINT          NOT NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_role_perm (role_id, permission_id),
    INDEX idx_perm_id (permission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色与权限关联表';

-- 2. 钱包与算力计费域（2 张表）
CREATE TABLE user_wallet (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    user_id             BIGINT          NOT NULL UNIQUE COMMENT '关联 sys_user.id',
    balance_cny         DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '当前可用余额',
    frozen_cny          DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '进行中任务预冻结金额',
    total_recharged_cny DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '历史累计充值金额',
    total_consumed_cny  DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '历史累计实际消耗金额',
    allow_overdraft     TINYINT         NOT NULL DEFAULT 0 COMMENT '是否允许后付费透支',
    version             INT             NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户余额与算力钱包表';

CREATE TABLE wallet_tx (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    tx_no               VARCHAR(40)     NOT NULL UNIQUE COMMENT '流水单号',
    wallet_id           BIGINT          NOT NULL,
    user_id             BIGINT          NOT NULL,
    tx_type             VARCHAR(24)     NOT NULL COMMENT 'RECHARGE|GIFT|FREEZE|CONSUME|UNFREEZE_REFUND|ADJUST',
    amount_cny          DECIMAL(12, 6)  NOT NULL COMMENT '变动金额（正入负出）',
    balance_before      DECIMAL(12, 6)  NOT NULL,
    balance_after       DECIMAL(12, 6)  NOT NULL,
    ref_task_id         BIGINT          NULL,
    operator_user_id    BIGINT          NULL,
    remark              VARCHAR(255)    NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_user_created (user_id, created_at DESC),
    INDEX idx_ref_task (ref_task_id),
    INDEX idx_tx_type_created (tx_type, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='钱包变动不可变流水表';

-- 3. 系统配置与审计域（3 张表）
CREATE TABLE system_setting (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    setting_key     VARCHAR(64)     NOT NULL UNIQUE,
    setting_value   VARCHAR(512)    NOT NULL,
    description     VARCHAR(255)    NULL,
    updated_by      BIGINT          NULL,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统全局配置表';

CREATE TABLE sys_audit_log (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    operator_id     BIGINT          NOT NULL,
    operator_name   VARCHAR(64)     NOT NULL,
    module          VARCHAR(32)     NOT NULL,
    action          VARCHAR(64)     NOT NULL,
    target_type     VARCHAR(32)     NULL,
    target_id       VARCHAR(64)     NULL,
    request_method  VARCHAR(12)     NULL,
    request_uri     VARCHAR(255)    NULL,
    client_ip       VARCHAR(64)     NULL,
    before_snapshot JSON            NULL,
    after_snapshot  JSON            NULL,
    success         TINYINT         NOT NULL DEFAULT 1,
    error_message   VARCHAR(255)    NULL,
    latency_ms      INT             NOT NULL DEFAULT 0,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_operator_created (operator_id, created_at DESC),
    INDEX idx_module_created (module, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理员敏感操作审计日志表';

CREATE TABLE sys_sms_log (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    user_id         BIGINT          NULL,
    phone           VARCHAR(24)     NOT NULL,
    scene           VARCHAR(32)     NOT NULL COMMENT 'LOGIN_CODE|VIDEO_BATCH_DONE|RECHARGE_OK|LOW_BALANCE|TEST',
    provider        VARCHAR(24)     NOT NULL DEFAULT 'ALIYUN' COMMENT 'ALIYUN | MOCK',
    sign_name       VARCHAR(64)     NULL,
    template_code   VARCHAR(64)     NULL,
    template_params JSON            NULL,
    aliyun_biz_id   VARCHAR(64)     NULL,
    aliyun_req_id   VARCHAR(64)     NULL,
    cost_cny        DECIMAL(12, 6)  NOT NULL DEFAULT 0.045000,
    client_ip       VARCHAR(64)     NULL,
    status          VARCHAR(16)     NOT NULL COMMENT 'SUCCESS | FAILED',
    error_message   VARCHAR(255)    NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_phone_created (phone, created_at DESC),
    INDEX idx_scene_created (scene, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='阿里云短信发送审计与成本表';

-- 4. AI 厂商与模型域（2 张表）
CREATE TABLE ai_provider (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    provider_code       VARCHAR(32)     NOT NULL,
    display_name        VARCHAR(64)     NOT NULL,
    category            VARCHAR(24)     NOT NULL COMMENT 'DOMESTIC|OVERSEAS|AGGREGATOR|CUSTOM',
    protocol            VARCHAR(32)     NOT NULL COMMENT 'OPENAI_COMPAT|ANTHROPIC|GEMINI|VOLC_SEEDANCE|ALI_WANX',
    base_url            VARCHAR(255)    NOT NULL,
    api_key_encrypted   TEXT            NULL,
    api_key_masked      VARCHAR(64)     NULL,
    apply_key_url       VARCHAR(255)    NOT NULL,
    enabled             TINYINT         NOT NULL DEFAULT 0,
    last_test_status    VARCHAR(16)     NULL,
    last_test_latency   INT             NULL,
    last_tested_at      DATETIME        NULL,
    sort_order          INT             NOT NULL DEFAULT 100,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    UNIQUE KEY uk_provider_code_deleted (provider_code, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI API 厂商配置表';

CREATE TABLE ai_model (
    id                      BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    provider_id             BIGINT          NOT NULL,
    model_code              VARCHAR(80)     NOT NULL,
    display_name            VARCHAR(80)     NOT NULL,
    capability              VARCHAR(24)     NOT NULL COMMENT 'TEXT_LLM|VIDEO_GEN|TTS_VOICE',
    billing_unit            VARCHAR(24)     NOT NULL COMMENT 'PER_1M_TOKENS|PER_VIDEO|PER_SECOND|PER_10K_CHARS',
    input_price_cny         DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    output_price_cny        DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    unit_price_cny          DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    display_multiplier      DECIMAL(6, 2)   NOT NULL DEFAULT 1.00,
    enabled                 TINYINT         NOT NULL DEFAULT 1,
    created_at              DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                 TINYINT         NOT NULL DEFAULT 0,
    UNIQUE KEY uk_provider_model_deleted (provider_id, model_code, deleted),
    INDEX idx_capability_enabled (capability, enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 模型目录与单价表';

-- 5. 核心短视频业务域（4 张表）
CREATE TABLE prompt_template (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    template_code       VARCHAR(64)     NOT NULL,
    name                VARCHAR(80)     NOT NULL,
    description         VARCHAR(255)    NOT NULL,
    engine_type         VARCHAR(24)     NOT NULL COMMENT 'FFMPEG_MASHUP | AI_VIDEO_API',
    llm_model_id        BIGINT          NOT NULL,
    video_model_id      BIGINT          NULL,
    tts_voice_code      VARCHAR(64)     NULL,
    system_prompt       TEXT            NOT NULL,
    variables_schema    JSON            NOT NULL,
    render_config_json  JSON            NOT NULL,
    estimated_cost_cny  DECIMAL(12, 6)  NOT NULL DEFAULT 0.120000,
    status              VARCHAR(16)     NOT NULL DEFAULT 'DRAFT' COMMENT 'PUBLISHED|DRAFT|ARCHIVED',
    usage_count         INT             NOT NULL DEFAULT 0,
    created_by          BIGINT          NOT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    UNIQUE KEY uk_tpl_code_deleted (template_code, deleted),
    INDEX idx_status_usage (status, usage_count DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理员预置提示词模板表';

CREATE TABLE media_asset (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    owner_user_id   BIGINT          NOT NULL,
    scope           VARCHAR(16)     NOT NULL DEFAULT 'PRIVATE' COMMENT 'SHARED|PRIVATE',
    category_tag    VARCHAR(32)     NULL,
    original_name   VARCHAR(180)    NOT NULL,
    media_type      VARCHAR(16)     NOT NULL COMMENT 'VIDEO|IMAGE|AUDIO_BGM',
    mime_type       VARCHAR(64)     NOT NULL,
    file_size_bytes BIGINT UNSIGNED NOT NULL,
    duration_sec    DECIMAL(8, 2)   NULL,
    width           INT             NULL,
    height          INT             NULL,
    storage_type    VARCHAR(16)     NOT NULL DEFAULT 'LOCAL' COMMENT 'LOCAL|S3',
    storage_path    VARCHAR(255)    NOT NULL,
    sha256_hash     VARCHAR(64)     NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    INDEX idx_owner_scope (owner_user_id, scope, created_at DESC),
    INDEX idx_sha256 (sha256_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='视频、图片与BGM素材表';

CREATE TABLE video_task (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    task_no             VARCHAR(32)     NOT NULL UNIQUE,
    batch_id            VARCHAR(36)     NOT NULL,
    batch_index         INT             NOT NULL DEFAULT 1,
    user_id             BIGINT          NOT NULL,
    template_id         BIGINT          NOT NULL,
    engine_type         VARCHAR(24)     NOT NULL COMMENT 'FFMPEG_MASHUP | AI_VIDEO_API',
    asset_ids_json      JSON            NOT NULL,
    variables_json      JSON            NOT NULL,
    dedup_enabled       TINYINT         NOT NULL DEFAULT 1,
    status              VARCHAR(24)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING|SCRIPT_GEN|VOICE_GEN|RENDERING|COMPLETED|FAILED',
    progress_pct        TINYINT         NOT NULL DEFAULT 0,
    status_message      VARCHAR(255)    NULL,
    generated_title     VARCHAR(180)    NULL,
    generated_caption   TEXT            NULL,
    generated_hashtags  JSON            NULL,
    external_job_id     VARCHAR(128)    NULL,
    output_storage_type VARCHAR(16)     NULL,
    output_storage_path VARCHAR(255)    NULL,
    output_file_size    BIGINT UNSIGNED NULL,
    output_duration_sec DECIMAL(8, 2)   NULL,
    output_md5          VARCHAR(32)     NULL,
    file_status         VARCHAR(16)     NOT NULL DEFAULT 'NONE' COMMENT 'NONE|AVAILABLE|EXPIRED|DELETED',
    expires_at          DATETIME        NULL,
    frozen_cny          DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    total_prompt_tokens INT             NOT NULL DEFAULT 0,
    total_comp_tokens   INT             NOT NULL DEFAULT 0,
    total_cost_cny      DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    total_billed_cny    DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    duration_ms         INT             NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    completed_at        DATETIME        NULL,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    INDEX idx_user_created (user_id, created_at DESC),
    INDEX idx_batch (batch_id),
    INDEX idx_status (status),
    INDEX idx_file_expire (file_status, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='视频生成任务与临时文件表';

CREATE TABLE usage_ledger (
    id                      BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    task_id                 BIGINT          NOT NULL DEFAULT 0,
    user_id                 BIGINT          NOT NULL,
    provider_id             BIGINT          NOT NULL,
    model_id                BIGINT          NOT NULL,
    provider_code_snapshot  VARCHAR(32)     NOT NULL,
    model_code_snapshot     VARCHAR(80)     NOT NULL,
    call_stage              VARCHAR(24)     NOT NULL COMMENT 'SCRIPT_LLM|PROMPT_REFINE|TTS|VIDEO_API|TEST_PING',
    prompt_tokens           INT             NOT NULL DEFAULT 0,
    completion_tokens       INT             NOT NULL DEFAULT 0,
    total_tokens            INT             NOT NULL DEFAULT 0,
    video_seconds           DECIMAL(8, 2)   NOT NULL DEFAULT 0.00,
    tts_chars               INT             NOT NULL DEFAULT 0,
    input_price_snapshot    DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    output_price_snapshot   DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    unit_price_snapshot     DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    multiplier_snapshot     DECIMAL(6, 2)   NOT NULL DEFAULT 1.00,
    cost_cny                DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    billed_cny              DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000,
    latency_ms              INT             NOT NULL DEFAULT 0,
    success                 TINYINT         NOT NULL DEFAULT 1,
    error_message           VARCHAR(255)    NULL,
    created_at              DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_created_provider (created_at, provider_id),
    INDEX idx_user_created (user_id, created_at),
    INDEX idx_task (task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Token 与费用审计不可变流水表';
