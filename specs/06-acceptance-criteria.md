# Spec 06 · 端到端验收标准与测试用例矩阵（SDD QA Gate）

> **SDD 编号**：`SPEC-06`  
> **规则**：每个模块编码完成后，必须逐项通过对应验收标准（Given-When-Then），方可标记完成。

---

## 1. 认证与双角色隔离验收（Auth）

- **AC-01 双角色登录隔离**
  - **Given** 数据库存在 `ADMIN` 账号与 `USER` 账号；
  - **When** 普通用户在登录页切换至「管理员登录」提交，或携带 `USER` 的 JWT 访问 `/api/v1/admin/**`；
  - **Then** 登录页提示角色不匹配，且所有 `/api/v1/admin/**` 接口严格返回 `HTTP 403 Forbidden`。
- **AC-02 管理员禁用账号即时踢人与细粒度 RBAC**
  - **Given** 普通用户处于已登录状态，或某扩展角色仅拥有 `analytics:read` 权限；
  - **When** 管理员禁用该账号，或该扩展角色尝试调用 `PUT /api/v1/admin/providers/{id}`（需 `provider:write`）；
  - **Then** 被禁用用户下次请求立即返回 `HTTP 401`（命中 Redis 黑名单），无对应权限点角色返回 `HTTP 403`。
- **AC-02B 钱包并发防超扣、多退少补与失败自动退款**
  - **Given** 代理钱包余额 `¥1.00`，并发提交两条预估成本各 `¥0.80` 的任务；
  - **Then** 乐观锁确保最多仅 1 条成功冻结 `¥0.80`，另 1 条返回余额不足；若任务实际只消耗 `¥0.112`，完成后自动退回 `¥0.688` 并记录完整 `wallet_tx`（`FREEZE` + `CONSUME` + `UNFREEZE_REFUND`）；若任务失败，全额退回 `¥0.80`。
- **AC-02C 管理员操作审计日志与雪花 ID 精度校验**
  - **When** 管理员修改厂商 API Key 或给代理充值；
  - **Then** `sys_audit_log` 自动落库且 `before_snapshot`/`after_snapshot` 中不含明文 API Key；同时所有接口返回的 19 位雪花 ID 均为 JSON String，前端无末尾精度归零。
- **AC-02D 阿里云验证码 2.0 防刷与阿里云短信验证码登录**
  - **Given** 未携带或携带伪造/重放的 `captchaVerifyParam` 请求 `/api/v1/auth/sms/send`；
  - **Then** 后端调用 `VerifyIntelligentCaptcha` 返回 `captchaResult=false` 且绝不触发阿里云短信发送；通过阿里云验证码 2.0 滑块验证后成功发码并返回 `{ captchaResult: true, bizResult: true }`，60 秒内重复请求被冷却拦截；未建档手机号在 `allow_sms_auto_register=false` 时被拒绝登录；输入正确 6 位验证码成功登录，连续输错 5 次验证码立即作废；批量任务全部完成或管理员充值后异步触发短信通知并记录 `sys_sms_log`。

---

## 2. 管理员 · 模型厂商与 Sub2API 配置验收（Providers）

- **AC-03 预置 7 大厂商与官方申请 Key 直达**
  - **Given** 系统首次由 Flyway 初始化启动；
  - **When** 管理员打开 `/admin/providers`；
  - **Then** 页面展示 火山方舟·豆包、DeepSeek、阿里云百炼·通义千问、Sub2API、OpenAI、Anthropic Claude、Google Gemini 全部 7 张卡片，每张卡片的 `申请 API Key ↗` 按钮可新标签打开对应官方申请页。
- **AC-04 密钥加密存储与前端脱敏**
  - **Given** 管理员录入 `sk-sub2-test123456789f2a` 并保存；
  - **When** 查询 MySQL `ai_provider` 表与调用 `GET /api/v1/admin/providers`；
  - **Then** 数据库 `api_key_encrypted` 为 AES-256-GCM 密文（非明文），接口仅返回脱敏串 `sk-sub2-••••9f2a`。
- **AC-05 Sub2API 与官方厂商连通性测试**
  - **Given** 管理员填写任意兼容 OpenAI 的 `Sub2API` Base URL + 有效 API Key；
  - **When** 点击「测试连接」；
  - **Then** 接口真实请求目标模型并返回 `ok=true`、`httpStatus=200` 与精确 `latencyMs`。

---

## 3. 管理员 · 预置提示词模板验收（Prompts）

- **AC-06 普通用户不可见底层提示词**
  - **Given** 管理员创建并上架了带 `{{地区}}` `{{户型}}` `{{造价}}` 的模板；
  - **When** 普通用户调用 `GET /api/v1/studio/templates`；
  - **Then** 响应 JSON 中包含 `variablesSchema`、引擎类型与预估费用，**绝不包含 `systemPrompt` 字段**。
- **AC-07 管理员试跑测 Token**
  - **When** 管理员点击模板编辑器「试跑测 Token」；
  - **Then** 返回渲染后的脚本 JSON，以及精确的 `promptTokens`、`completionTokens` 和按 `BigDecimal` 算出的 `costCny`。

---

## 4. 双视频引擎生成、去重与临时下载验收（Video & Storage）

- **AC-08 引擎 A（`FFMPEG_MASHUP`）批量去重出片**
  - **Given** 普通用户上传 2 张别墅效果图 + 1 段工地短视频，选择引擎 A 模板，设置 `count = 3`、`dedupEnabled = true`；
  - **When** 点击「一键批量生成」并等待任务全部完成；
  - **Then**
    1. 产出 3 条 `1080×1920` 可播放 MP4（含中文硬字幕与清晰人声配音）；
    2. 3 条成片的 `output_md5` 互不相同，生成的抖音标题/文案互不雷同；
    3. 均可在页面点击下载，且扫码页 `/download?taskId=...&exp=...&sig=...` 免登录可流畅预览与保存。
- **AC-09 引擎 B（`AI_VIDEO_API`）图生视频异步出片**
  - **Given** 管理员配置好豆包 Seedance / 通义万相 / Sub2API 视频模型，用户上传 1 张静态别墅效果图并选择引擎 B 模板；
  - **When** 提交生成任务；
  - **Then** 后端成功提交外部异步视频任务并持久化 `external_job_id`，轮询完成后将成片拉回服务端本地临时目录并标记 `COMPLETED` 可下载。
- **AC-10 服务端临时文件过期自动清理**
  - **Given** 将一条已完成任务的 `expires_at` 设为过去时间；
  - **When** 定时清理任务执行（或管理员点击手动清理）；
  - **Then** 磁盘上对应 MP4 文件被物理删除，`video_task.file_status` 变为 `EXPIRED`，下载链接返回过期提示，但 `usage_ledger` 费用统计记录完整保留。

---

## 5. Token 与费用度量统计验收（Billing & Analytics）

- **AC-11 费用精度与历史账单不可篡改性**
  - **Given** 模型 A 输入单价 ¥2.0 / 百万 Token、输出单价 ¥8.0 / 百万 Token，发生 1 次 `1000 入 / 500 出` 调用；
  - **Then** `usage_ledger.cost_cny` 严格等于 `0.006000`；即使管理员随后将单价改为 ¥4.0 / ¥16.0，该历史流水与历史日统计总额保持不变。
- **AC-12 看板数据一致性与导出**
  - **When** 打开 `/admin/analytics` 并导出 CSV；
  - **Then** KPI「总计 API 成本」严格等于明细流水汇总值，CSV 文件带 UTF-8 BOM 在 Excel 中打开中文无乱码。

---

## 6. 工程与容器交付验收（DevOps）

- **AC-13 一键编排启动**
  - **When** 复制 `.env.example` 为 `.env` 并执行 `docker compose up -d --build`；
  - **Then** `mysql`、`redis`、`backend`、`nginx` 四个容器全部 `healthy`，通过浏览器访问 `http://localhost:${WEB_PORT}` 即可完成从登录到下载 MP4 的全流程。
- **AC-14 静态导出与原生 App 就绪检查**
  - **When** 在 `frontend/` 执行 `npm run build`；
  - **Then** 零报错产出纯静态目录 `out/`，无运行时 SSR 依赖，可直接对接 `capacitor.config.ts`。


## 模板选型与压缩预览

- 内置 10 套 AI 优先的乡墅图纸模板。默认绑定留空，按模型 ID 升序取同类型首个可用项。厂商需启用并已保存密钥，模型需启用。locked 模式只选 sub2api。有效的管理员选择优先，失效时重新解析，无可用文案模型时禁止提交。缺少已配置的视频模型时，提交前显示备用方案和费用。
- 成片列表通过 coverUrl 懒加载 JPEG 封面，previewUrl 按需生成最大 360×640 的 H.264 预览，原片下载和扫码保持原画质。两者沿用原片签名、有效期与清理流程。

- 未上传素材也能提交，清空选择后不重新勾选历史素材。管理员登录页密码为空，切换角色不带入普通用户密码。
- 三档视频的图纸数、分辨率、预计费用和结算一致。模型价格变动时拒绝旧报价，失败不重复扣费，通知失败不回滚已结算任务。
- AI 返回的图纸以静帧展示，严禁推拉或动画，必须有普通话音轨和同步中文字幕。不存在有效配音且补录失败时任务失败，不提供静音下载。
