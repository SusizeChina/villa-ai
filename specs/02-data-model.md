# Spec 02 · 数据模型与状态机规格（MySQL 8.0 + Redis · v2.0）

> **SDD 编号**：`SPEC-02`（v2.0 已同步标准 RBAC、钱包与充值流水、审计日志、雪花 `ASSIGN_ID` 与软删除规范）  
> **ORM**：MyBatis-Plus 3.5.x（`IdType.ASSIGN_ID` + `@TableLogic` + `MetaObjectHandler` + `@Version` 乐观锁）  
> **迁移管理**：Flyway（`V1__init_schema.sql`、`V2__seed_rbac_and_providers.sql`）  
> **字符集**：`utf8mb4` / `utf8mb4_0900_ai_ci`

---

## 1. 全局建模铁律（MyBatis-Plus + 前后端协同）

1. **雪花主键 (`ASSIGN_ID`)**：所有表主键统一为 `BIGINT NOT NULL PRIMARY KEY`（不设 `AUTO_INCREMENT`），由 MyBatis-Plus 内置雪花算法生成 64 位分布式趋势递增 ID。
2. **防前端精度丢失**：Spring Boot Jackson 全局将 `Long` / `BigInteger` 序列化为 **JSON String**，避免 19 位雪花 ID 在浏览器 JS (`Number.MAX_SAFE_INTEGER = 2^53 - 1`) 中末尾归零。
3. **软删除与不可变账本分离**：
   - 可变实体表（用户、角色、权限、厂商、模型、模板、素材、任务）统一带 `deleted TINYINT NOT NULL DEFAULT 0`（`@TableLogic`），保障历史外键与统计关联不断链；
   - **金融与审计账本表（`wallet_tx`、`usage_ledger`、`sys_audit_log`）遵循 Append-Only 不可变原则，不设软删除，严禁物理删改**。
4. **金额精度**：全库所有余额、单价、成本、账单金额统一 `DECIMAL(12, 6)`（精确到微元），Java 侧严格使用 `BigDecimal`。

---

## 2. 实体全景图（5 大域 · 15 张表）

```mermaid
erDiagram
    SYS_USER ||--o{ SYS_USER_ROLE : assigns
    SYS_ROLE ||--o{ SYS_USER_ROLE : assigned_to
    SYS_ROLE ||--o{ SYS_ROLE_PERMISSION : grants
    SYS_PERMISSION ||--o{ SYS_ROLE_PERMISSION : granted_by

    SYS_USER ||--|| USER_WALLET : owns
    USER_WALLET ||--o{ WALLET_TX : records
    SYS_USER ||--o{ SYS_AUDIT_LOG : performs

    AI_PROVIDER ||--o{ AI_MODEL : exposes
    PROMPT_TEMPLATE }o--|| AI_MODEL : binds_llm
    PROMPT_TEMPLATE }o--o| AI_MODEL : binds_video

    SYS_USER ||--o{ MEDIA_ASSET : uploads
    SYS_USER ||--o{ VIDEO_TASK : creates
    PROMPT_TEMPLATE ||--o{ VIDEO_TASK : uses
    VIDEO_TASK ||--o{ USAGE_LEDGER : incurs
    VIDEO_TASK ||--o{ WALLET_TX : settles
```

| 业务域 | 表数量 | 表清单 |
| :--- | :---: | :--- |
| **一、标准 RBAC 权限域** | 5 张 | `sys_user`、`sys_role`、`sys_permission`、`sys_user_role`、`sys_role_permission` |
| **二、钱包与算力计费域** | 2 张 | `user_wallet`、`wallet_tx` |
| **三、系统配置与审计域** | 3 张 | `system_setting`、`sys_audit_log`、`sys_sms_log` |
| **四、AI 厂商与模型域** | 2 张 | `ai_provider`、`ai_model` |
| **五、核心短视频业务域** | 4 张 | `prompt_template`、`media_asset`、`video_task`、`usage_ledger` |

---

## 3. 完整表结构 DDL 规格（Flyway V1 基准）

### 一、标准 RBAC 权限域（5 张表）

#### 3.1 `sys_user` — 系统用户与代理账号表
```sql
CREATE TABLE sys_user (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID (ASSIGN_ID)',
    username        VARCHAR(64)     NOT NULL COMMENT '登录账号/手机号',
    password_hash   VARCHAR(128)    NOT NULL COMMENT 'BCrypt 密码哈希',
    display_name    VARCHAR(64)     NOT NULL COMMENT '展示名称（如：湖南代理·张建国）',
    phone           VARCHAR(24)     NULL     COMMENT '联系电话',
    region_tag      VARCHAR(64)     NULL     COMMENT '代理所属区域（如：湖南长沙）',
    status          TINYINT         NOT NULL DEFAULT 1 COMMENT '1=正常 0=禁用',
    daily_quota     INT             NOT NULL DEFAULT 20 COMMENT '每日允许生成条数上限（防刷兜底）',
    last_login_at   DATETIME        NULL,
    last_login_ip   VARCHAR(64)     NULL,
    created_by      BIGINT          NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0 COMMENT '逻辑删除 0=正常 1=已删',
    UNIQUE KEY uk_username_deleted (username, deleted),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户与代理账号表';
```

#### 3.2 `sys_role` — 角色表
```sql
CREATE TABLE sys_role (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    role_code       VARCHAR(32)     NOT NULL COMMENT '角色编码：ADMIN | USER | OPERATOR(可扩展)',
    role_name       VARCHAR(64)     NOT NULL COMMENT '角色名称',
    description     VARCHAR(255)    NULL,
    is_system       TINYINT         NOT NULL DEFAULT 0 COMMENT '1=内置不可删',
    status          TINYINT         NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    UNIQUE KEY uk_role_code_deleted (role_code, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RBAC 角色表';
```

#### 3.3 `sys_permission` — 细粒度权限与菜单资源表
```sql
CREATE TABLE sys_permission (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    perm_code       VARCHAR(64)     NOT NULL COMMENT '权限标识如 provider:write / prompt:write / analytics:read / studio:generate',
    perm_name       VARCHAR(64)     NOT NULL COMMENT '权限名称',
    perm_type       VARCHAR(16)     NOT NULL DEFAULT 'API' COMMENT 'MENU | BUTTON | API',
    parent_id       BIGINT          NOT NULL DEFAULT 0,
    sort_order      INT             NOT NULL DEFAULT 100,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    UNIQUE KEY uk_perm_code_deleted (perm_code, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RBAC 权限点表';
```

#### 3.4 `sys_user_role` — 用户角色关联表
```sql
CREATE TABLE sys_user_role (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    user_id         BIGINT          NOT NULL,
    role_id         BIGINT          NOT NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_role (user_id, role_id),
    INDEX idx_role_id (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户与角色关联表';
```

#### 3.5 `sys_role_permission` — 角色权限关联表
```sql
CREATE TABLE sys_role_permission (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    role_id         BIGINT          NOT NULL,
    permission_id   BIGINT          NOT NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_role_perm (role_id, permission_id),
    INDEX idx_perm_id (permission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色与权限关联表';
```

---

### 二、钱包与算力计费域（2 张表）

#### 3.6 `user_wallet` — 用户算力/余额钱包表（1 : 1 绑定 `sys_user`）
```sql
CREATE TABLE user_wallet (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    user_id             BIGINT          NOT NULL UNIQUE COMMENT '关联 sys_user.id',
    balance_cny         DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '当前可用余额（人民币/等值算力点）',
    frozen_cny          DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '进行中任务预冻结金额',
    total_recharged_cny DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '历史累计充值金额',
    total_consumed_cny  DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '历史累计实际消耗金额',
    allow_overdraft     TINYINT         NOT NULL DEFAULT 0 COMMENT '是否允许后付费透支（1=大客户月结，0=预付费不足拦截）',
    version             INT             NOT NULL DEFAULT 0 COMMENT 'MyBatis-Plus @Version 乐观锁防并发超扣',
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户余额与算力钱包表';
```

#### 3.7 `wallet_tx` — 钱包充值/扣费/退款不可变流水表（Append-Only）
```sql
CREATE TABLE wallet_tx (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    tx_no               VARCHAR(40)     NOT NULL UNIQUE COMMENT '流水单号如 WTX-20261217-XXXX',
    wallet_id           BIGINT          NOT NULL,
    user_id             BIGINT          NOT NULL,
    tx_type             VARCHAR(24)     NOT NULL COMMENT 'RECHARGE(充值)|GIFT(赠送)|FREEZE(预冻)|CONSUME(实扣)|UNFREEZE_REFUND(差额退回/失败退款)|ADJUST(调账)',
    amount_cny          DECIMAL(12, 6)  NOT NULL COMMENT '变动金额（正数入账，负数出账）',
    balance_before      DECIMAL(12, 6)  NOT NULL COMMENT '变动前可用余额',
    balance_after       DECIMAL(12, 6)  NOT NULL COMMENT '变动后可用余额',
    ref_task_id         BIGINT          NULL     COMMENT '关联 video_task.id（消费/退款时）',
    operator_user_id    BIGINT          NULL     COMMENT '操作管理员 ID（充值/调账时）',
    remark              VARCHAR(255)    NULL     COMMENT '备注（如：微信转账充值 500 元 / 代理加盟赠送额度）',
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_user_created (user_id, created_at DESC),
    INDEX idx_ref_task (ref_task_id),
    INDEX idx_tx_type_created (tx_type, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='钱包变动不可变流水表';
```

> **并发扣费资金安全闭环（预冻结 + 按实多退少补）**：  
> 1. 用户提交任务前，按模板 `estimated_cost_cny × count` 在事务内乐观锁冻结 `frozen_cny`（余额不足且 `allow_overdraft=0` 直接拒绝提交）；  
> 2. 任务完成算出精确 `total_billed_cny` 后，从冻结额扣除实耗、多余冻结额自动退回 `balance_cny` 并记 `CONSUME` + `UNFREEZE_REFUND`；  
> 3. 若任务失败，冻结金额 100% 自动退回可用余额。

---

### 三、系统配置与审计域（2 张表）

#### 3.8 `system_setting` — 全局系统参数表
```sql
CREATE TABLE system_setting (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    setting_key     VARCHAR(64)     NOT NULL UNIQUE,
    setting_value   VARCHAR(512)    NOT NULL,
    description     VARCHAR(255)    NULL,
    updated_by      BIGINT          NULL,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统全局配置表';
```

#### 3.9 `sys_audit_log` — 管理员操作审计日志表（Append-Only）
```sql
CREATE TABLE sys_audit_log (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    operator_id     BIGINT          NOT NULL COMMENT '操作人 sys_user.id',
    operator_name   VARCHAR(64)     NOT NULL COMMENT '操作人名称快照',
    module          VARCHAR(32)     NOT NULL COMMENT 'PROVIDER|PROMPT|USER|WALLET|STORAGE|SETTING|AUTH',
    action          VARCHAR(64)     NOT NULL COMMENT '如 UPDATE_API_KEY / UPDATE_MODEL_PRICE / RECHARGE_WALLET / DISABLE_USER',
    target_type     VARCHAR(32)     NULL     COMMENT '目标实体类型',
    target_id       VARCHAR(64)     NULL     COMMENT '目标实体雪花 ID',
    request_method  VARCHAR(12)     NULL,
    request_uri     VARCHAR(255)    NULL,
    client_ip       VARCHAR(64)     NULL,
    before_snapshot JSON            NULL     COMMENT '变更前脱敏快照（API Key 自动掩码，绝不落明文）',
    after_snapshot  JSON            NULL     COMMENT '变更后脱敏快照',
    success         TINYINT         NOT NULL DEFAULT 1,
    error_message   VARCHAR(255)    NULL,
    latency_ms      INT             NOT NULL DEFAULT 0,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_operator_created (operator_id, created_at DESC),
    INDEX idx_module_created (module, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理员敏感操作审计日志表';
```

#### 3.9B `sys_sms_log` — 阿里云短信发送审计与成本流水表（Append-Only）
```sql
CREATE TABLE sys_sms_log (
    id              BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    user_id         BIGINT          NULL     COMMENT '关联用户ID（登录未注册场景可空）',
    phone           VARCHAR(24)     NOT NULL COMMENT '接收手机号',
    scene           VARCHAR(32)     NOT NULL COMMENT 'LOGIN_CODE|VIDEO_BATCH_DONE|RECHARGE_OK|LOW_BALANCE|TEST',
    provider        VARCHAR(24)     NOT NULL DEFAULT 'ALIYUN' COMMENT 'ALIYUN | MOCK',
    sign_name       VARCHAR(64)     NULL     COMMENT '短信签名',
    template_code   VARCHAR(64)     NULL     COMMENT '阿里云短信模板编码',
    template_params JSON            NULL     COMMENT '脱敏后模板参数（验证码掩码存储）',
    aliyun_biz_id   VARCHAR(64)     NULL     COMMENT '阿里云回执 BizId',
    aliyun_req_id   VARCHAR(64)     NULL     COMMENT '阿里云 RequestId',
    cost_cny        DECIMAL(12, 6)  NOT NULL DEFAULT 0.045000 COMMENT '单条短信估算成本',
    client_ip       VARCHAR(64)     NULL     COMMENT '触发请求的客户端IP',
    status          VARCHAR(16)     NOT NULL COMMENT 'SUCCESS | FAILED',
    error_message   VARCHAR(255)    NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_phone_created (phone, created_at DESC),
    INDEX idx_scene_created (scene, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='阿里云短信发送审计与成本表';
```

---

### 四、AI 厂商与模型域（2 张表）

#### 3.10 `ai_provider` — AI API 厂商配置表
```sql
CREATE TABLE ai_provider (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    provider_code       VARCHAR(32)     NOT NULL COMMENT 'doubao|deepseek|qwen|sub2api|openai|claude|gemini|custom_xxx',
    display_name        VARCHAR(64)     NOT NULL,
    category            VARCHAR(24)     NOT NULL COMMENT 'DOMESTIC|OVERSEAS|AGGREGATOR|CUSTOM',
    protocol            VARCHAR(32)     NOT NULL COMMENT 'OPENAI_COMPAT|ANTHROPIC|GEMINI|VOLC_SEEDANCE|ALI_WANX',
    base_url            VARCHAR(255)    NOT NULL,
    api_key_encrypted   TEXT            NULL     COMMENT 'AES-256-GCM 密文',
    api_key_masked      VARCHAR(64)     NULL     COMMENT '脱敏串如 sk-sub2-••••9f2a',
    apply_key_url       VARCHAR(255)    NOT NULL COMMENT '快捷跳转官方申请 API Key 链接',
    enabled             TINYINT         NOT NULL DEFAULT 0,
    last_test_status    VARCHAR(16)     NULL     COMMENT 'SUCCESS|FAILED',
    last_test_latency   INT             NULL,
    last_tested_at      DATETIME        NULL,
    sort_order          INT             NOT NULL DEFAULT 100,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    UNIQUE KEY uk_provider_code_deleted (provider_code, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI API 厂商配置表';
```

#### 3.11 `ai_model` — 厂商模型与单价表
```sql
CREATE TABLE ai_model (
    id                      BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    provider_id             BIGINT          NOT NULL COMMENT '关联 ai_provider.id',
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
```

---

### 五、核心短视频业务域（4 张表）

#### 3.12 `prompt_template` — 管理员预置生成视频提示词模板表
```sql
CREATE TABLE prompt_template (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    template_code       VARCHAR(64)     NOT NULL,
    name                VARCHAR(80)     NOT NULL,
    description         VARCHAR(255)    NOT NULL,
    engine_type         VARCHAR(24)     NOT NULL COMMENT 'FFMPEG_MASHUP | AI_VIDEO_API',
    llm_model_id        BIGINT          NOT NULL,
    video_model_id      BIGINT          NULL,
    tts_voice_code      VARCHAR(64)     NULL,
    system_prompt       TEXT            NOT NULL COMMENT '底层系统提示词（普通用户不可见）',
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
```

#### 3.13 `media_asset` — 总部共享与代理私有素材表
```sql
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
```

#### 3.14 `video_task` — 视频生成任务与服务端临时成片表
```sql
CREATE TABLE video_task (
    id                  BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    task_no             VARCHAR(32)     NOT NULL UNIQUE COMMENT '可读编号如 VID-20261217-0001',
    batch_id            VARCHAR(36)     NOT NULL,
    batch_index         INT             NOT NULL DEFAULT 1,
    user_id             BIGINT          NOT NULL,
    template_id         BIGINT          NOT NULL,
    engine_type         VARCHAR(24)     NOT NULL COMMENT 'FFMPEG_MASHUP | AI_VIDEO_API',
    complexity          VARCHAR(16)     NULL COMMENT 'BASIC | STANDARD | PREMIUM',
    render_fee_cny      DECIMAL(12,6)   NOT NULL DEFAULT 0 COMMENT '备用合成渲染费快照',
    asset_ids_json      JSON            NOT NULL COMMENT '空数组走无素材生成',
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
    frozen_cny          DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '提交时预冻结金额',
    total_prompt_tokens INT             NOT NULL DEFAULT 0,
    total_comp_tokens   INT             NOT NULL DEFAULT 0,
    total_cost_cny      DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '真实成本汇总',
    total_billed_cny    DECIMAL(12, 6)  NOT NULL DEFAULT 0.000000 COMMENT '按倍率实扣余额',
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
```

#### 3.15 `usage_ledger` — Token 与 API 费用不可变审计流水表（Append-Only）
```sql
CREATE TABLE usage_ledger (
    id                      BIGINT          NOT NULL PRIMARY KEY COMMENT '雪花ID',
    task_id                 BIGINT          NOT NULL DEFAULT 0 COMMENT '关联 video_task.id（试跑/测通为0）',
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
```

---

## 4. 任务状态机与 Redis Key 空间规范

```mermaid
stateDiagram-v2
    [*] --> PENDING : 扣每日额度 + 钱包预冻结
    PENDING --> SCRIPT_GEN : Worker 领取任务
    SCRIPT_GEN --> VOICE_GEN : 引擎A 文案 JSON 成功
    VOICE_GEN --> RENDERING : TTS 配音完成
    SCRIPT_GEN --> RENDERING : 引擎B 提交外部视频 API
    RENDERING --> COMPLETED : 成片落盘 + 按实扣费/多退少补 + 设24h过期
    SCRIPT_GEN --> FAILED : LLM 调用异常（自动全额解冻退款）
    VOICE_GEN --> FAILED : TTS 失败（自动全额解冻退款）
    RENDERING --> FAILED : FFmpeg/视频API 失败（自动全额解冻退款）
    FAILED --> PENDING : 用户重新发起重试
```

| Redis Key 模式 | 类型 | TTL | 用途 |
| :--- | :--- | :--- | :--- |
| `villa:auth:refresh:{uid}:{jti}` | String | 7d | 有效 Refresh Token 白名单 |
| `villa:auth:blacklist:{jti}` | String | Access剩余TTL | 登出或管理员禁用后的秒级踢人黑名单 |
| `villa:auth:perms:{uid}` | String(JSON) | 15m | RBAC 角色权限点缓存（变更角色权限时主动失效） |
| `villa:quota:daily:{uid}:{yyyyMMdd}` | String(INCR) | 48h | 普通用户当日任务条数防刷计数 |
| `villa:queue:video:tasks` | List | 永久 | 待执行的视频生成任务雪花 ID 队列 |
| `villa:lock:cleanup` | String(NX EX) | 300s | 临时视频定时清理防重入锁 |
| `villa:captcha:used:{sha256}` | String | 180s | 阿里云验证码 2.0 `captchaVerifyParam` 防重放摘要 |
| `villa:sms:code:login:{phone}` | String(JSON) | 300s | 6 位登录短信验证码及错次计数（错 5 次立即作废） |
| `villa:sms:cooldown:{phone}` | String | 60s | 同手机号 60 秒发送冷却锁 |
| `villa:sms:limit:phone:{phone}:{day}` | String(INCR) | 24h | 同手机号单日发送上限（默认 10 条） |
| `villa:sms:limit:ip:{ip}:{day}` | String(INCR) | 24h | 同 IP 单日发送上限（默认 30 条防轰炸） |
