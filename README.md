# 乡墅智影 AI · 矩阵短视频批量生成平台

基于 **SDD（规格驱动开发）** 落地的垂直行业 AI 短视频批量生产与 Token 费用核算平台（首期内置乡村别墅行业爆款模板，支持多厂商及 Sub2API 通用接入）。

## 核心特性

- **双角色与标准 RBAC + 算力钱包**：Spring Security 6 + 无状态 JWT + Redis 秒级踢人、5 表标准 RBAC、雪花 `ASSIGN_ID`（Jackson 全局 Long→String 防精度丢失）、乐观锁算力钱包（预冻结 + 按实多退少补 + 失败全额退款）与 `@AuditLog` 脱敏审计。
- **阿里云短信 + 阿里云验证码 2.0**：登录页支持「账号密码」与「手机号 + 阿里云验证码 2.0 弹出滑块 + 阿里云短信验证码」，内置 60s 冷却、单手机号/单 IP 日限频，及批量成片完成/充值到账/低余额异步短信通知（本地开发支持 `mock` 模式零费用联调）。
- **多厂商 API 网关 + Sub2API 聚合**：开箱预置 火山方舟·豆包、DeepSeek、阿里云百炼·通义千问、Sub2API、OpenAI、Anthropic Claude、Google Gemini，每个厂商均配官方申请 API Key 快捷入口、AES-256-GCM 密钥加密、单价/倍率配置与一键测通。
- **双视频生成引擎（一期全部可运行）**：
  - **引擎 A (`FFMPEG_MASHUP`)**：文本大模型生成差异化脚本 JSON → 违禁词过滤 → 服务端 FFmpeg `1080×1920` 竖屏混剪 + Ken Burns 运镜 + 抖音安全区中文字幕 + 防搬运多维去重（随机排序/微缩放/色彩微调/清除元数据重算 MD5）。
  - **引擎 B (`AI_VIDEO_API`)**：LLM 润色运镜提示词 → 直调豆包 Seedance / 通义万相 Wanx / OpenAI-Sub2API 兼容视频 API 异步轮询拉取成片。
- **服务端临时存储与手机扫码直取**：默认本地磁盘存储（`StorageService` 策略抽象，二期无缝切 S3/OSS），24 小时过期自动清理；每条成片自动生成带 HMAC 签名的手机扫码落地页二维码，扫码免登录保存发抖音。
- **Next.js 静态友好前端 + 原生 App 就绪**：Next.js `output: 'export'` 纯静态产物交给 Nginx 统一反代，已预留 `capacitor.config.ts` 后续一键打包 iOS/Android App。

## SDD 规格目录

所有架构、表结构、接口契约与验收标准详见 `specs/`：
- `specs/00-prd.md` — 需求边界与 Figma 5 页原型映射
- `specs/01-architecture.md` — 系统架构与模块化单体规范
- `specs/02-data-model.md` — 16 张表 MySQL 8.0 DDL 与状态机
- `specs/03-openapi.yaml` — OpenAPI 3.1 接口真源
- `specs/04-ai-video-pipeline.md` — 多厂商适配、双视频引擎与费用核算公式
- `specs/05-devops-cicd.md` — Docker Compose、`.env`、GitLab CI 与 Jenkinsfile 规范
- `specs/06-acceptance-criteria.md` — 16 条端到端验收标准

## 快速启动（Docker Compose 一键编排）

```bash
# 1. 复制环境变量模板并按需修改密钥/端口
cp .env.example .env

# 2. 一键构建并启动 MySQL 8.0 + Redis 7 + JDK 21 后端(含FFmpeg与中文字体) + Nginx 前端网关
docker compose --env-file .env up -d --build
```

启动完成后访问 `http://localhost:8088`：
- 默认管理员账号：`admin` / `Admin@123456`（可在 `.env` 修改）
- 默认演示代理账号：`13800136210` / `User@123456`

## 原生 App 打包演进（Capacitor）

```bash
cd frontend
npm run build
npm install @capacitor/core @capacitor/cli @capacitor/android @capacitor/ios
npx cap add android
npx cap sync
```
