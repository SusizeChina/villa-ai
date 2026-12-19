# Spec 05 · 容器编排、环境变量与 CI/CD 流水线规格

> **SDD 编号**：`SPEC-05`  
> **覆盖目标**：`docker-compose.yaml` + `.env` / `.env.example` + `.gitlab-ci.yml` + `Jenkinsfile`

---

## 1. Docker Compose 编排拓扑（4 服务 + 统一网络与持久化卷）

| 服务名 | 镜像来源 | 对外端口 | 依赖与健康检查 | 持久化卷 |
| :--- | :--- | :--- | :--- | :--- |
| `nginx` | 多阶段构建：先编译 `frontend` (Next.js static export) 再拷贝至 `nginx:1.27-alpine` | `${WEB_PORT:-80}:80` | 依赖 `backend` healthy | 挂载 `deploy/nginx/default.conf` |
| `backend` | `backend/Dockerfile`（Maven JDK 21 构建 + `eclipse-temurin:21-jre` 运行，内置 `ffmpeg` + `fonts-noto-cjk`） | 仅内网 `8080`（开发可选暴露 `${BACKEND_PORT:-8089}`） | 依赖 `mysql`、`redis` healthy；`/actuator/health` 探针 | `${STORAGE_HOST_DIR:-./data/storage}:/data/storage` |
| `mysql` | `mysql:8.0` | 仅内网 `3306`（开发可选 `${MYSQL_PORT:-3306}`） | `mysqladmin ping` 健康检查 | `./data/mysql:/var/lib/mysql` |
| `redis` | `redis:7-alpine` | 仅内网 `6379` | `redis-cli ping` 健康检查 | `./data/redis:/data` |

宿主机相对路径以 `docker-compose.yaml` 所在目录为基准。首次使用空目录重建 MySQL 和 Redis 时会初始化新数据，原命名卷不会自动导入。素材与成片继续使用 `./data/storage`。

### Nginx 网关路由规则 (`deploy/nginx/default.conf`)
- `client_max_body_size 500M;`（支持代理一次上传多段高清工地实拍视频）
- `location /api/` → 代理至 `http://backend:8080`，设置 `proxy_read_timeout 300s;`
- `location /files/` → 代理至 `http://backend:8080`（关闭缓冲 `proxy_buffering off;`，支持 MP4 `Range` 流式拖动与大文件下载）
- `location /` → `root /usr/share/nginx/html; try_files $uri $uri.html $uri/ /index.html;`

---

### 中国本地开发与美国部署

- 中国本地运行 `docker compose build backend nginx`。默认 `UBUNTU_MIRROR=auto`，在构建容器中比较 Ubuntu 官方、阿里云和中科大 HTTPS 源，失败时换源。BuildKit 复用索引和安装包缓存。Maven、npm 默认使用国内镜像。
- 美国服务器优先拉取 CI 产物。配置可访问的 `BACKEND_IMAGE` 和 `WEB_IMAGE` 标签，登录镜像仓库后执行 `docker compose pull` 和 `docker compose up -d --no-build`。这条路径不安装 APT、Maven 或 npm 依赖。
- 美国 x86_64 主机需要从源码构建时，执行 `docker compose --env-file .env --env-file deploy/us-build.env up -d --build`。后一个文件仅覆盖 Ubuntu、Maven、npm 三项构建参数。ARM 主机保留 `UBUNTU_MIRROR=auto`，自动选用 ubuntu-ports。
- 这些设置不影响 Docker Hub 拉取基础镜像。变更厂商模式要重新构建前端，业务环境变量与密钥留在服务端。

## 2. `.env` 环境变量规格（严禁把真实 `.env` 提交 Git，只提交 `.env.example`）

后端通过 `env_file: ./.env` 读取业务配置，Spring 保留原有 `APP_*` 环境变量优先级。Compose 单独设置容器网络、数据库连接并清空后端的 MySQL root 密码。修改后使用 `docker compose up -d --no-deps --force-recreate backend` 重新加载。前端公开配置变更需重新构建 nginx。

| 变量名 | 示例 / 默认值 | 说明 |
| :--- | :--- | :--- |
| `APP_ENV` | `prod` / `dev` | 运行环境标识 |
| `NEXT_PUBLIC_PROVIDER_MODE` | `locked` | 根目录 .env 统一配置，支持 locked、local、custom。锁定时工作台默认选择 Sub2API 首个可用文案模型。 |
| `VIDEO_RENDER_BASIC_CNY` / `VIDEO_RENDER_STANDARD_CNY` / `VIDEO_RENDER_PREMIUM_CNY` | 0.02 / 0.06 / 0.15 | 仅备用合成，每条渲染费，按档递增 |
| `UBUNTU_MIRROR` | auto | 构建时在 Ubuntu 官方、阿里云和中科大镜像间测速与切换 |
| `TZ` | `Asia/Shanghai` | 容器时区 |
| `BACKEND_PORT` | `8089` | 宿主机后端端口，容器内固定 8080 |
| `WEB_PORT` | `8088` | 宿主机对外 Web 入口端口 |
| `PUBLIC_BASE_URL` | `https://villa.lihq.chat` | 用于生成手机扫码下载二维码的完整公网/局域网前缀 |
| `MYSQL_ROOT_PASSWORD` | `change_me_root_pwd` | MySQL root 密码 |
| `MYSQL_DATABASE` | `villa_ai_video` | 数据库名 |
| `MYSQL_USER` | `villa_app` | 应用账号 |
| `MYSQL_PASSWORD` | `change_me_app_pwd` | 应用密码 |
| `REDIS_PASSWORD` | `change_me_redis_pwd` | Redis 认证密码 |
| `JWT_SECRET` | `<至少32字节随机Base64>` | Spring Security JWT 签名密钥 |
| `JWT_ACCESS_TTL_SECONDS` | `7200` | Access Token 有效期（2小时） |
| `JWT_REFRESH_TTL_SECONDS` | `604800` | Refresh Token 有效期（7天） |
| `APP_CRYPTO_MASTER_KEY` | `<32字节随机Base64>` | AES-256-GCM 加密数据库 API Key 的主密钥 |
| `FILE_SIGN_SECRET` | `<32字节随机串>` | 临时视频下载链接 HMAC-SHA256 签名密钥 |
| `STORAGE_TYPE` | `local`（未来可切 `s3`） | 存储实现策略开关 |
| `STORAGE_LOCAL_ROOT` | `/data/storage` | 容器内本地文件存储根目录 |
| `STORAGE_HOST_DIR` | `./data/storage` | 宿主机映射存储路径 |
| `TEMP_VIDEO_RETENTION_HOURS` | `24` | 服务端临时成片默认保留时长（小时） |
| `VIDEO_FFMPEG_MAX_CONCURRENCY` | `2` | 单机同时执行 FFmpeg 渲染最大并发数 |
| `INIT_ADMIN_USERNAME` | `admin` | 首次启动默认管理员账号 |
| `INIT_ADMIN_PASSWORD` | `Admin@123456` | 首次启动默认管理员初始密码（上线后需修改） |
| `SMS_PROVIDER` | `mock` / `aliyun` | 短信发送实现开关（本地开发用 `mock`，生产切 `aliyun`） |
| `ALIYUN_SMS_ACCESS_KEY_ID` | `<RAM子账号AK>` | 阿里云短信最小权限 RAM AccessKeyId |
| `ALIYUN_SMS_ACCESS_KEY_SECRET` | `<RAM子账号SK>` | 阿里云短信 AccessKeySecret（也支持后台热配加密覆盖） |
| `ALIYUN_SMS_SIGN_NAME` | `乡墅智影` | 已在阿里云备案通过的短信签名 |
| `ALIYUN_SMS_TPL_LOGIN` | `SMS_xxxxxxxx` | 登录验证码模板 ID（变量 `${code}`） |
| `ALIYUN_SMS_TPL_VIDEO_DONE` | `SMS_xxxxxxxx` | 批量视频生成完成通知模板 ID |
| `ALIYUN_SMS_TPL_RECHARGE` | `SMS_xxxxxxxx` | 钱包充值到账通知模板 ID |
| `ALIYUN_SMS_TPL_LOW_BALANCE` | `SMS_xxxxxxxx` | 余额不足预警通知模板 ID |
| `SMS_DAILY_LIMIT_PER_PHONE` | `10` | 单手机号每日发送短信上限 |
| `SMS_DAILY_LIMIT_PER_IP` | `30` | 单 IP 每日发送短信上限 |
| `CAPTCHA_PROVIDER` | `mock` / `aliyun` | 验证码实现开关（本地开发用 `mock`，生产切 `aliyun` 阿里云验证码 2.0，支持后台热配置） |
| `ALIYUN_CAPTCHA_APP_ID` | `<应用AppId>` | 阿里云验证码 2.0 应用 AppId（支持管理员后台热配） |
| `ALIYUN_CAPTCHA_ACCESS_KEY_ID` | `<RAM子账号AK>` | 阿里云验证码 2.0 AccessKeyId（可与短信共用具备 Captcha+SMS 权限的 RAM 子账号） |
| `ALIYUN_CAPTCHA_ACCESS_KEY_SECRET` | `<RAM子账号SK>` | 阿里云验证码 2.0 AccessKeySecret |
| `ALIYUN_CAPTCHA_ENDPOINT` | `captcha.cn-shanghai.aliyuncs.com` | 阿里云验证码 2.0 服务端校验接入点 |
| `ALIYUN_CAPTCHA_PREFIX` | `<控制台身份标prefix>` | 阿里云验证码 2.0 前端身份标（通过接口下发前端） |
| `ALIYUN_CAPTCHA_SCENE_ID` | `<场景ID>` | 阿里云验证码 2.0 登录滑块场景 ID（通过接口下发前端） |
| `ALLOW_SMS_AUTO_REGISTER` | `false` | 是否允许未建档手机号短信登录自动注册（默认关闭，后台 `system_setting` 可动态切换） |

---

## 3. GitLab CI/CD（`.gitlab-ci.yml`）流水线规格

标准 4 阶段流水线，所有密钥走 GitLab CI/CD Variables（Protected + Masked）：

1. **`spec_and_lint`**：校验 `specs/03-openapi.yaml` 语法合法性、前端 `npm run lint` & `tsc --noEmit`、后端 Maven 编译检查。
2. **`test`**：运行后端 JUnit 5 单元测试（含 AES 加密、BigDecimal 费用核算、变量替换、状态机测试）与前端构建校验。
3. **`build_images`**：使用 Docker Buildx 构建并推送两张带 Git SHA 标签的镜像至镜像仓库（`$CI_REGISTRY_IMAGE/backend:$CI_COMMIT_SHORT_SHA` 与 `$CI_REGISTRY_IMAGE/web:$CI_COMMIT_SHORT_SHA`）。
4. **`deploy`**（`main` 分支自动或手动触发）：SSH 登录目标部署机，同步 `docker-compose.yaml` 与镜像 Tag，执行 `docker compose --env-file .env pull && docker compose --env-file .env up -d --remove-orphans`，最后探测 `/api/v1/actuator/health` 确认健康上线。

---

## 4. Jenkins 流水线（`Jenkinsfile`）规格

声明式 Declarative Pipeline，适配企业内网 Jenkins Agent（需安装 Docker、Maven/JDK21 或使用容器化 Agent）：

1. **`Checkout & Env Check`**：拉取代码、确认版本标签（`BUILD_NUMBER` + `GIT_COMMIT`）。
2. **`Parallel Build & Test`**：
   - Branch A：Backend `mvn -B clean test package -DskipTests=false`（JDK 21）
   - Branch B：Frontend `npm ci && npm run lint && npm run build`（验证静态导出零报错）
3. **`Docker Build & Push`**：构建并推送 `backend` 与 `nginx-web` 镜像至 Harbor/私有镜像库（凭据走 Jenkins Credentials）。
4. **`Deploy via Docker Compose`**：注入 `.env` 凭据文件至部署机并滚动重启 `docker compose up -d`，执行健康检查，失败自动输出容器日志并标红。
