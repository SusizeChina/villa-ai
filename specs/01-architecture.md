# Spec 01 · 系统架构设计规格

> **SDD 编号**：`SPEC-01`  
> **架构风格**：前后端彻底分离 · 后端 JDK 21 模块化单体（Modular Monolith）· 前端静态友好（Capacitor 原生 App 就绪）

---

## 1. 总体技术栈基线

| 层级 | 技术选型 | 版本要求 | 选型理由 |
| :--- | :--- | :--- | :--- |
| **Web / 扫码页前端** | Next.js (App Router) + React + TypeScript | Next.js 15.x / React 19 | `output: 'export'` 静态导出 + Nginx 托管，极省内存，后续直接接入 Capacitor 打包 iOS/Android 原生 App（调原生相册保存 MP4） |
| **UI 组件与样式** | Tailwind CSS + shadcn/ui + Lucide Icons + Recharts | Tailwind v4 / shadcn latest | 现代 SaaS 交付感强，100% 对齐 Figma 设计 Token |
| **统一接入网关** | Nginx | 1.27-alpine | 单端口统一入口：`/*` 托管前端静态资源，`/api/*` 与 `/files/*` 反向代理到后端，彻底消除 CORS，手机扫码同域直连 |
| **后端框架** | Spring Boot 3.x（模块化单体） | Spring Boot 3.4.x / 3.5.x | 成熟稳定、零微服务运维负担、内聚高 |
| **JVM 运行时** | Java JDK 21 (Eclipse Temurin) | JDK 21 LTS | **开启虚拟线程**（`spring.threads.virtual.enabled=true`），轻松扛住大量 AI 慢 I/O 与视频轮询 |
| **ORM 与迁移** | MyBatis-Plus + Flyway | MP 3.5.x + Flyway 10.x | 复杂聚合报表 SQL 灵活可控；统一雪花 `ASSIGN_ID` + `@TableLogic` 逻辑删除 + `@Version` 乐观锁；Flyway 保证建表可追溯 |
| **认证与鉴权** | Spring Security 6 + JJWT + Redis | 标准 RBAC + Stateless JWT | 5 表标准 RBAC（`@PreAuthorize("hasAuthority('provider:write')")`）；短期 AccessToken + 7天 RefreshToken；Redis 权限缓存与吊销黑名单 |
| **主数据库** | MySQL 8.0 | 8.0.x (`utf8mb4`) | 强一致事务状态机、高精度 `DECIMAL(12,6)` 费用流水 |
| **缓存与协同** | Redis 7 | 7-alpine | 异步任务队列、FFmpeg 渲染并发信号量、用户每日额度计数器、JWT 吊销与短期下载签名缓存 |
| **视频处理内核** | FFmpeg + `fonts-noto-cjk` | 随后端镜像内置 | 服务端稳定渲染 `1080×1920` 竖屏视频、中文字幕烧录、音频闪避与多维去重 |
| **短信与防刷** | 阿里云短信 (`dysmsapi20170525`) + 阿里云验证码 2.0 (`captcha20230305`) | 官方 V2 SDK + Redis 频控 | 支持 `mock`/`aliyun` 双模式切换；前端接入 `AliyunCaptcha.js` 弹出式滑块，后端调 `VerifyIntelligentCaptcha` 验签 + 手机号/IP 三层频控；虚拟线程异步发送业务通知 |
| **文件存储** | 本地磁盘存储（一期）→ S3/OSS（二期） | `StorageService` 抽象接口 | 一期挂 Docker Volume，二期切换 `.env` 的 `STORAGE_TYPE=s3` 无缝上云 |

---

## 2. 系统架构拓扑图

```mermaid
flowchart TB
    subgraph "客户端层"
        WEB["PC Web 浏览器<br/>(管理员 / 普通用户)"]
        MOBILE["手机微信/浏览器<br/>(扫码预览下载页)"]
        APP["未来原生 App<br/>(Capacitor 打包 + 原生相册保存)"]
    end

    subgraph "统一网关层 (Docker: nginx)"
        NGX["Nginx Reverse Proxy<br/>:80 / :443"]
    end

    subgraph "后端模块化单体 (Docker: backend · JDK 21 + Virtual Threads + FFmpeg)"
        SEC["Spring Security 6 + JWT Filter<br/>+ Signed File URL Validator"]
        MOD_AUTH["auth 模块<br/>登录 / 用户 / 每日额度"]
        MOD_PROV["provider 模块<br/>多厂商 / Sub2API / AES加密 / 测通"]
        MOD_PROMPT["prompt 模块<br/>预置提示词 / 变量槽位"]
        MOD_VIDEO["video 模块<br/>素材 / 任务状态机 / 双引擎调度"]
        MOD_BILL["billing 模块<br/>Token计量 / BigDecimal核算 / 看板"]
        MOD_STORE["storage 模块<br/>StorageService (Local → S3/OSS)"]
        WORKER["异步执行池<br/>(虚拟线程 + Redis 并发信号量)"]
        FFMPEG["内置 FFmpeg + Noto Sans SC"]
    end

    subgraph "数据与存储中间件"
        MYSQL[("MySQL 8.0<br/>Flyway 管理表结构")]
        REDIS[("Redis 7<br/>队列 / 信号量 / 限流 / 吊销")]
        VOL[("本地挂载卷 ./data/storage<br/>素材永久 + 成片24h临时")]
    end

    subgraph "外部 AI 厂商 API"
        LLM["文本大模型<br/>豆包 / DeepSeek / 千问 / GPT / Claude / Gemini / Sub2API"]
        VAPI["视频 & TTS API<br/>豆包 Seedance / 万相 / Veo / Sora / TTS"]
    end

    WEB --> NGX
    MOBILE --> NGX
    APP --> NGX
    NGX -->|"/* 静态资源"| WEB_STATIC["Next.js Export 静态产物"]
    NGX -->|"/api/* & /files/*"| SEC
    SEC --> MOD_AUTH & MOD_PROV & MOD_PROMPT & MOD_VIDEO & MOD_BILL
    MOD_VIDEO --> WORKER
    WORKER --> FFMPEG
    WORKER --> MOD_STORE
    WORKER --> MOD_BILL
    WORKER --> LLM
    WORKER --> VAPI
    MOD_AUTH & MOD_PROV & MOD_PROMPT & MOD_VIDEO & MOD_BILL --> MYSQL
    MOD_AUTH & MOD_VIDEO --> REDIS
    MOD_STORE --> VOL
```

---

## 3. 后端单体包结构规范（Package by Feature）

工程根目录规划如下（Monorepo 结构，便于单一仓库统一 CI/CD 与 SDD 协同）：

```text
e:\video\
├── specs/                        # SDD 规格真源目录
├── backend/                      # Spring Boot 3.x + JDK 21 (Maven)
│   ├── Dockerfile                # eclipse-temurin:21-jre + ffmpeg + fonts-noto-cjk
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/villaai/
│       │   ├── VillaAiApplication.java
│       │   ├── common/           # 统一响应 Result<T>、异常体系、AES加解密、常量
│       │   ├── config/           # SecurityConfig、MyBatisPlusConfig、RedisConfig、VirtualThreadConfig
│       │   ├── auth/             # 标准 RBAC(user/role/permission)、JWT 认证、阿里云验证码2.0验签、每日额度
│       │   ├── sms/              # 阿里云 Dysmsapi 适配、mock 调试模式、异步业务通知与 sys_sms_log
│       │   ├── audit/            # @AuditLog 自定义注解 + Spring AOP 自动落库 sys_audit_log
│       │   ├── wallet/           # user_wallet 乐观锁冻结/实扣/退款、wallet_tx 充值流水
│       │   ├── provider/         # 厂商预设目录、配置管理、LlmGateway + 策略适配器
│       │   ├── prompt/           # 提示词模板管理、{{变量}}渲染器
│       │   ├── video/            # 素材管理、VideoTask状态机、EngineA(FFmpeg)、EngineB(VideoAPI)
│       │   ├── billing/          # UsageLedger流水、BigDecimal成本计算器、统计看板与CSV导出
│       │   └── storage/          # StorageService接口、LocalFileStorageService、定时清理任务
│       └── resources/
│           ├── application.yml
│           └── db/migration/     # Flyway SQL: V1__init_schema.sql, V2__seed_defaults.sql
├── frontend/                     # Next.js (Static Export) + Tailwind + shadcn/ui
│   ├── Dockerfile                # 构建静态产物并交给 Nginx
│   ├── next.config.ts            # output: 'export', images: { unoptimized: true }
│   ├── capacitor.config.ts       # 预留原生 App 打包配置
│   └── src/
│       ├── app/                  # /login, /studio, /download/[token], /admin/*
│       ├── components/           # shadcn/ui + 业务组件
│       ├── lib/api/              # 严格对齐 specs/03-openapi.yaml 的类型化请求层
│       └── stores/               # Zustand 登录态与任务轮询状态
├── deploy/
│   └── nginx/default.conf        # 统一网关配置（静态托管 + /api 反代 + 大文件上传限制）
├── docker-compose.yaml
├── .env.example
├── .gitlab-ci.yml
└── Jenkinsfile
```

---

## 4. 核心工程约束与演进策略

### 4.1 鉴权与安全设计（Spring Security 6 + JWT）
1. **双 Token 机制**：
   - `accessToken`：有效期 `2h`（可配），Payload 含 `uid`、`username`、`role`（`ADMIN` / `USER`）、`jti`。
   - `refreshToken`：有效期 `7d`（勾选“7天免登录”），存 Redis `auth:refresh:{uid}:{jti}`，刷新时轮换。
2. **即时禁用/踢人**：管理员禁用某用户或用户点击退出时，写入 Redis `auth:blacklist:{jti}`（TTL 与 Token 剩余时间一致），`JwtAuthenticationFilter` 每次校验拦截。
3. **临时视频扫码直下免登录**：
   - 下载 URL 形如 `/files/temp/{taskId}?exp=1797600000&sig=HMAC_SHA256(...)`。
   - Security 放行 `/files/temp/**` 与 `/api/v1/public/download/**`，但 Controller 强制验证 HMAC 签名与未过期，且支持 HTTP `Range` 请求头实现手机浏览器流畅播放拖动。
4. **API Key 静态加密**：
   - 数据库 `ai_provider.api_key_encrypted` 使用 **AES-256-GCM**（随机 12 字节 IV + AuthTag，Base64 编码），主密钥从 `.env` 的 `APP_CRYPTO_MASTER_KEY` 注入。
5. **雪花 ID 序列化与审计脱敏**：
   - Jackson 全局配置 `ToStringSerializer` 将 `Long` / `long` 序列化为 JSON 字符串，杜绝浏览器前端 53 位精度截断；
   - 管理员所有写操作标注 `@AuditLog(module, action)`，AOP 自动脱敏 `apiKey` / `password` 字段后落库 `sys_audit_log`。

### 4.2 高并发与资源保护策略
- **FFmpeg 并发隔离**：Redis 分布式信号量（或本地 `Semaphore` 配合 `.env` 的 `VIDEO_FFMPEG_MAX_CONCURRENCY=2`），超过并发上限的任务保持在 `PENDING` 排队，防止 CPU 100% 拖死接口。
- **单用户防刷限流**：提交任务前原子扣减 Redis 每日额度 `quota:daily:{uid}:{yyyyMMdd}`（与 `sys_user.daily_quota` 比对）；若任务因系统故障失败则自动回退额度。
- **服务重启断点恢复**：应用启动 `ApplicationRunner` 自动扫描 MySQL 中卡在中间态（`SCRIPT_GEN`/`VOICE_GEN`/`RENDERING`）超过阈值的任务，自动重新入队或标记为可一键重试。

### 4.3 前端静态化与原生 App 打包演进约束
- Next.js 严格遵循以下规范，确保未来 `npx cap add ios && npx cap add android` 零重构：
  1. 禁用 Next.js API Routes、Server Actions 和运行时 SSR（所有数据通过浏览器端 `fetch` 请求 Java 后端 `/api/v1/**`）。
  2. 动态详情页（如 `/download`）优先采用 Query 参数（`/download?token=...`）或客户端路由，避免静态导出枚举动态路径失败。
  3. 下载动作封装统一工具函数 `saveVideoToDevice(url, filename)`：Web 端触发 `<a download>`，检测到 Capacitor 原生环境时直接调用 `@capacitor/filesystem` + 相册插件保存至系统相册。
