# Spec 04 · 多厂商 AI 网关、双视频引擎与费用核算规格

> **SDD 编号**：`SPEC-04`  
> **覆盖核心需求**：多厂商模型对接（含 Sub2API 与官方 Key 申请直达）、双引擎一期全部可运行、抖音级防搬运去重、Token/成本精确核算

---

## 1. 预置厂商清单与快捷申请 API Key 目录（Flyway V2 种子数据）

系统初始化时自动预置以下 7 家核心厂商（管理员开箱即见，点一下直达官方 Key 申请页）：

| 厂商编码 (`provider_code`) | 展示名称 | 类别 | 默认协议 (`protocol`) | 默认 Base URL | 快捷申请 API Key 链接 (`apply_key_url`) | 预置典型模型 |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `doubao` | 火山方舟 · 豆包 | `DOMESTIC` | `OPENAI_COMPAT` + `VOLC_SEEDANCE` | `https://ark.cn-beijing.volces.com/api/v3` | `https://console.volcengine.com/ark/region:ark+cn-beijing/apiKey` | `doubao-1-5-pro-32k`、`doubao-seedance-1-0-pro` |
| `deepseek` | DeepSeek 深度求索 | `DOMESTIC` | `OPENAI_COMPAT` | `https://api.deepseek.com/v1` | `https://platform.deepseek.com/api_keys` | `deepseek-chat`、`deepseek-reasoner` |
| `qwen` | 阿里云百炼 · 通义千问 | `DOMESTIC` | `OPENAI_COMPAT` + `ALI_WANX` | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `https://bailian.console.aliyun.com/?apiKey=1` | `qwen-max`、`qwen-plus`、`wanx2.1-i2v-turbo` |
| `sub2api` | Sub2API 通用聚合接口 | `AGGREGATOR` | `OPENAI_COMPAT` | `https://api.sub2api.com/v1`（可自定义） | `https://sub2api.com`（管理员可改） | `gpt-4o`、`claude-sonnet-4`、`gemini-2.5-pro` |
| `openai` | OpenAI (GPT / Sora) | `OVERSEAS` | `OPENAI_COMPAT` | `https://api.openai.com/v1` | `https://platform.openai.com/api-keys` | `gpt-4.1`、`gpt-4o`、`sora-2` |
| `claude` | Anthropic (Claude) | `OVERSEAS` | `ANTHROPIC` | `https://api.anthropic.com/v1` | `https://console.anthropic.com/settings/keys` | `claude-sonnet-4-20250514`、`claude-3-7-sonnet` |
| `gemini` | Google (Gemini / Veo) | `OVERSEAS` | `GEMINI` | `https://generativelanguage.googleapis.com/v1beta` | `https://aistudio.google.com/app/apikey` | `gemini-2.5-pro`、`gemini-2.5-flash`、`veo-2.0` |

> **扩展能力**：管理员可点击「+ 新增自定义 / Sub2API 接口」，填写任意兼容 OpenAI `/v1/chat/completions` 或 `/v1/videos/generations` 的中转网关（如 OneAPI / NewAPI / 硅基流动 / 自建代理）。

---

## 2. 统一多厂商调用网关规格（`LlmGateway`）

采用 **策略模式 + JDK 21 `RestClient`**，所有厂商适配器返回统一的 `LlmResponse`：

```java
public record LlmResponse(
    String content,
    int promptTokens,
    int completionTokens,
    int totalTokens,
    long latencyMs,
    String rawRequestId
) {}
```

### 2.1 各协议 Token 提取规则（防漏记）
1. **`OPENAI_COMPAT`（豆包 / DeepSeek / 通义千问 / OpenAI / Sub2API）**：
   - 端点：`POST {baseUrl}/chat/completions`
   - 请求头：`Authorization: Bearer {decryptedKey}`
   - 提取 `response.usage.prompt_tokens`、`response.usage.completion_tokens`、`response.usage.total_tokens`。
2. **`ANTHROPIC`（Claude 直连）**：
   - 端点：`POST {baseUrl}/messages`
   - 请求头：`x-api-key: {decryptedKey}`、`anthropic-version: 2023-06-01`
   - 提取 `response.usage.input_tokens`、`response.usage.output_tokens`。
3. **`GEMINI`（Google AI Studio 直连）**：
   - 端点：`POST {baseUrl}/models/{modelCode}:generateContent?key={decryptedKey}`
   - 提取 `response.usageMetadata.promptTokenCount`、`candidatesTokenCount`、`totalTokenCount`。
4. **兜底估算**：极少数第三方中转未返回 `usage` 时，按中文 `1.5 字符 ≈ 1 Token`、英文 `4 字符 ≈ 1 Token` 进行兜底估算并打标告警，确保账单不为 0。

---

## 3. 双视频生成引擎规格（一期两套全部实现可跑）

### 3.1 引擎 A：`FFMPEG_MASHUP`（AI 爆款文案 + TTS 配音 + 服务端 FFmpeg 智能混剪与抖音去重）

最贴合乡村别墅实拍工地、完工航拍、户型图/效果图混剪，单条成本仅 **¥0.05 ~ ¥0.20**。

#### 执行管线（4 阶段）
1. **阶段 1 · AI 差异化脚本生成 (`SCRIPT_GEN`, 0% → 25%)**：
   - 渲染管理员预置 `system_prompt` 中的 `{{变量}}`，注入批次序号 `batchIndex` 与已生成的历史开头钩子，要求 LLM 强制输出差异化 JSON：
     ```json
     {
       "douyin_title": "长沙老家35万盖120平新中式，邻居天天围观！",
       "hashtags": ["#农村自建房", "#乡村别墅", "#新中式别墅"],
       "segments": [
         { "text": "在湖南老家花35万盖一套120平二层新中式，到底够不够？", "emotion": "curious" },
         { "text": "看这套刚封顶的实景案例，四室两厅带大露台...", "emotion": "confident" }
       ]
     }
     ```
   - 自动过一遍内置抖音违禁极限词词库（如“绝对”“全网最低”“第一”→ 同义安全词替换）。
   - 记录 `usage_ledger`（`call_stage = SCRIPT_LLM`）。
2. **阶段 2 · 拟人化 AI 配音与字幕时间轴 (`VOICE_GEN`, 25% → 50%)**：
   - `TtsAdapter` 策略支持：
     - **火山引擎 / OpenAI 兼容 TTS**（商用高拟人音色，按字数写入 `usage_ledger`）；
     - **内置 Edge-TTS / 免费演示降级音色**（零额外 Key 依赖，保证开箱即跑通，方便 Demo 演示）。
   - 每段口播独立生成音频并用 `ffprobe` 精准测量时长（毫秒级），自动拼接完整音频轨 + 生成精准 **ASS/SRT 中文字幕文件**（字号、描边、位置自动避开抖音右侧点赞栏 `right ≥ 140px` 与底部标题栏 `bottom ≥ 320px` 安全区）。
3. **阶段 3 · 素材智能编排与防搬运去重滤镜 (`RENDERING`, 50% → 95%)**：
   - **随机编排**：批量多条任务使用不同随机种子（`seed = batchId + batchIndex`），打乱素材顺序与截取起止点，保证每条成片的**首帧封面与前 3 秒截然不同**。
   - **图片动态运镜**：静态别墅效果图/户型图自动应用 FFmpeg `zoompan`（Ken Burns 缓慢推进/拉远运镜），转为 `1080×1920 @ 30fps` 丝滑片段。
   - **抖音深度去重参数**（当 `dedupEnabled = true` 时自动叠加）：
     - 微幅缩放裁剪：`1.02x ~ 1.07x` 随机裁剪再缩回 `1080×1920`；
     - 色彩微调：`eq=brightness=±0.02:contrast=1±0.03:saturation=1±0.04`；
     - 轻微变速与抽/补帧：画面与节奏微扰 `0.98x ~ 1.02x`；
     - 随机轻量转场：`xfade`（fade / slideleft / smoothright）；
     - 音频混音：随机切入内置无版权 BGM 并在人声段压低至 `-18dB`；
     - 清除源元数据并重算编码指纹：`-map_metadata -1 -c:v libx264 -preset veryfast -crf 22 -pix_fmt yuv420p -movflags +faststart`。
4. **阶段 4 · 落盘、指纹与过期标记 (`COMPLETED`, 100%)**：
   - 通过 `StorageService.put()` 写入临时目录 `temp/{yyyyMMdd}/{taskNo}.mp4`；
   - 计算并记录文件 `MD5`、字节大小、精确时长、`expires_at = now + retentionHours`；
   - 汇总写入 `video_task.total_prompt_tokens / total_comp_tokens / total_cost_cny`。

---

### 3.2 引擎 B：`AI_VIDEO_API`（直调视频生成大模型 API：图生视频 / 文生视频）

适用于仅有静态别墅外观效果图，想直接调用视频大模型生成 5~10 秒航拍/运镜大片的场景。

#### 执行管线（4 阶段）
1. **阶段 1 · 提示词翻译与抖音文案生成 (`SCRIPT_GEN`, 0% → 20%)**：
   - 调用绑定的文本 LLM，将管理员预置提示词 + 用户变量转化为两部分：
     1. `video_prompt`（适配视频大模型的运镜与画面描述词，如“航拍镜头缓慢推进至新中式二层乡村别墅，白墙黛瓦，阳光明媚，电影级写实光影”）；
     2. `douyin_title`、`generated_caption`、`hashtags`（供代理直接发抖音复制）。
   - 记录 `usage_ledger`（`call_stage = PROMPT_REFINE`）。
2. **阶段 2 · 提交外部视频大模型异步任务 (`RENDERING`, 20% → 40%)**：
   - 统一 `VideoModelAdapter` 接口，一期内置 3 种可直接运行的协议适配：
     1. **`VOLC_SEEDANCE`（火山方舟豆包 Seedance）**：`POST /contents/generations/tasks`（传 `image_url` / Base64 别墅首帧图 + `video_prompt` + `ratio=9:16` + `duration=5`）→ 轮询 `GET /contents/generations/tasks/{id}`；
     2. **`ALI_WANX`（阿里云百炼通义万相 Wanx I2V）**：`POST /services/aigc/video-generation/video-synthesis`（`X-DashScope-Async: enable`）→ 轮询 `GET /tasks/{task_id}`；
     3. **`OPENAI_VIDEO_COMPAT`（OpenAI Sora / Sub2API / Veo 兼容接口）**：标准异步视频提交与轮询端点（支持自定义路径模板配置）。
   - 拿到外部 `external_job_id` 立即持久化到 `video_task`，防止服务重启丢状态。
3. **阶段 3 · 虚拟线程异步轮询与拉取回传 (`RENDERING`, 40% → 90%)**：
   - 利用 JDK 21 虚拟线程每 5 秒轮询一次（上限 10 分钟超时），实时更新进度条；
   - 视频生成完毕后，后端从厂商临时 URL 下载 MP4，若开启 `dedupEnabled` 则过一遍轻量 FFmpeg 元数据清洗与标题字幕包装（可选），再写入本地临时存储。
4. **阶段 4 · 按条/按秒计费与完成 (`COMPLETED`, 100%)**：
   - 写入 `usage_ledger`（`call_stage = VIDEO_API`，记录 `video_seconds` 与 `unit_price_snapshot`）；
   - 更新 `video_task` 为 `COMPLETED` 与 `24h` 临时过期时间。

---

## 4. Token 与人民币费用精确计算公式（`BigDecimal` 铁律）

所有计算采用 `RoundingMode.HALF_UP`，保留 6 位小数落库，前端展示 3 位小数（如 `¥0.112`）：

1. **按 Token 计费（`PER_1M_TOKENS`，文本大模型）**：
   $$\text{cost}_{\text{cny}} = \frac{\text{promptTokens}}{1{,}000{,}000} \times P_{\text{in}} + \frac{\text{completionTokens}}{1{,}000{,}000} \times P_{\text{out}}$$
2. **按条固定计费（`PER_VIDEO`，视频大模型）**：
   $$\text{cost}_{\text{cny}} = 1 \times P_{\text{unit}}$$
3. **按秒计费（`PER_SECOND`，视频大模型）**：
   $$\text{cost}_{\text{cny}} = \text{videoSeconds} \times P_{\text{unit}}$$
4. **按万字计费（`PER_10K_CHARS`，商业 TTS 配音）**：
   $$\text{cost}_{\text{cny}} = \frac{\text{ttsChars}}{10{,}000} \times P_{\text{unit}}$$
5. **对外展示/售卖费用（含管理员配置的倍率 `displayMultiplier`）**：
   $$\text{billed}_{\text{cny}} = \text{cost}_{\text{cny}} \times M_{\text{display}}$$
6. **单条视频总成本**：聚合该 `task_id` 下全部 `usage_ledger` 记录求和（`LLM + TTS + VIDEO_API`），确保“每一条视频花了多少 Token、多少钱”可 100% 追溯到每一次底层 API 请求。
