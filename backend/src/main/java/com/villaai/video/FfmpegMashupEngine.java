package com.villaai.video;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.billing.BillingService;
import com.villaai.billing.UsageLedger;
import com.villaai.common.BusinessException;
import com.villaai.config.AppProperties;
import com.villaai.prompt.PromptTemplate;
import com.villaai.prompt.PromptTemplateService;
import com.villaai.provider.AiModel;
import com.villaai.provider.AiProvider;
import com.villaai.provider.LlmGateway;
import com.villaai.provider.LlmResponse;
import com.villaai.provider.mapper.AiModelMapper;
import com.villaai.provider.mapper.AiProviderMapper;
import com.villaai.storage.LocalFileStorageService;
import com.villaai.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * 引擎 A (FFMPEG_MASHUP)：
 * 文本大模型写差异化抖音脚本 → 字幕时间轴与音轨合成 → FFmpeg 1080x1920 竖屏混剪 + 抖音防搬运多维去重。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FfmpegMashupEngine {
    private final AiModelMapper modelMapper;
    private final AiProviderMapper providerMapper;
    private final LlmGateway llmGateway;
    private final BillingService billingService;
    private final LocalFileStorageService storageService;
    private final AppProperties props;
    private final ObjectMapper objectMapper;

    public record EngineOutput(
            StorageService.StoredFile storedFile,
            BigDecimal durationSec,
            String title,
            String caption,
            List<String> hashtags,
            int promptTokens,
            int completionTokens,
            BigDecimal costCny,
            BigDecimal billedCny
    ) {}

    public EngineOutput execute(VideoTask task, PromptTemplate tpl, List<MediaAsset> assets,
                                Map<String, String> variables, BiConsumer<String, Integer> progressCallback) {
        Long effectiveLlmModelId = tpl.getLlmModelId();
        if (variables != null && variables.get("_llmModelId") != null && !variables.get("_llmModelId").isBlank()) {
            try {
                effectiveLlmModelId = Long.parseLong(variables.get("_llmModelId").trim());
            } catch (NumberFormatException ignored) {}
        }
        AiModel llmModel = modelMapper.selectById(effectiveLlmModelId);
        if (llmModel == null) throw new BusinessException("所选文案大模型不存在");
        AiProvider llmProvider = providerMapper.selectById(llmModel.getProviderId());
        if (llmProvider == null) throw new BusinessException("关联 AI 厂商不存在");

        // 1. SCRIPT_GEN: 调用文本大模型生成差异化脚本 JSON
        progressCallback.accept("SCRIPT_GEN", 18);
        String renderedPrompt = PromptTemplateService.renderPrompt(tpl.getSystemPrompt(), variables);
        String diversityInstruction = String.format(
                "这是本批次的第 %d 条差异化去重视频（随机种子：%s）。请确保开头3秒钩子、句式与镜头节奏完全独特，严格返回 JSON。",
                task.getBatchIndex(), task.getBatchId().substring(0, 8));

        LlmResponse llmResp = llmGateway.chat(llmProvider, llmModel, renderedPrompt, diversityInstruction);
        UsageLedger llmLedger = billingService.recordLlmUsage(
                task.getId(), task.getUserId(), llmProvider, llmModel, "SCRIPT_LLM", llmResp);
        ScriptJsonParser.ParsedScript script = ScriptJsonParser.parse(objectMapper, llmResp.content(), variables);

        // 2. VOICE_GEN: 生成字幕 SRT 与伴音轨
        progressCallback.accept("VOICE_GEN", 45);
        Path workDir = null;
        try {
            workDir = storageService.createWorkDir(task.getTaskNo());
            Random rng = new Random((task.getBatchId() + "#" + task.getBatchIndex()).hashCode());

            // 打乱素材顺序实现内容层去重
            List<MediaAsset> orderedAssets = new ArrayList<>(assets);
            if (task.getDedupEnabled() != null && task.getDedupEnabled() == 1 && orderedAssets.size() > 1) {
                Collections.shuffle(orderedAssets, rng);
            }

            List<ScriptJsonParser.Segment> segments = script.segments();
            int totalDurationSec = segments.stream().mapToInt(ScriptJsonParser.Segment::durationSec).sum();
            totalDurationSec = Math.max(8, Math.min(60, totalDurationSec));

            Path srtFile = workDir.resolve("subtitles.srt");
            writeSrt(srtFile, segments);

            // 3. RENDERING: FFmpeg 逐片段规范化为 1080x1920 竖屏 + 防搬运滤镜 + 字幕烧录
            progressCallback.accept("RENDERING", 68);
            List<Path> normalizedClips = new ArrayList<>();
            int clipCount = Math.max(1, orderedAssets.size());
            int secPerClip = Math.max(3, (int) Math.ceil((double) totalDurationSec / clipCount));

            boolean dedup = task.getDedupEnabled() != null && task.getDedupEnabled() == 1;
            double brightness = dedup ? (rng.nextDouble() * 0.04 - 0.02) : 0.0;
            double contrast = dedup ? (1.0 + rng.nextDouble() * 0.06 - 0.03) : 1.0;
            double saturation = dedup ? (1.0 + rng.nextDouble() * 0.08 - 0.04) : 1.0;
            double zoomFactor = dedup ? (1.02 + rng.nextDouble() * 0.04) : 1.0;
            double speedFactor = dedup ? (0.98 + rng.nextDouble() * 0.04) : 1.0;

            for (int i = 0; i < orderedAssets.size(); i++) {
                MediaAsset asset = orderedAssets.get(i);
                Path src = storageService.resolveLocalPath(asset.getStoragePath());
                Path outClip = workDir.resolve("clip_" + i + ".mp4");
                normalizeClip(src, outClip, asset.getMediaType(), secPerClip, brightness, contrast, saturation, zoomFactor, speedFactor);
                normalizedClips.add(outClip);
            }

            Path concatList = workDir.resolve("concat.txt");
            StringBuilder concatSb = new StringBuilder();
            for (Path clip : normalizedClips) {
                concatSb.append("file '").append(clip.toAbsolutePath().toString().replace("\\", "/").replace("'", "'\\''")).append("'\n");
            }
            Files.writeString(concatList, concatSb.toString(), StandardCharsets.UTF_8);

            Path finalMp4 = workDir.resolve(task.getTaskNo() + ".mp4");
            assembleFinalVideo(concatList, srtFile, finalMp4, totalDurationSec);

            // 4. 落盘至服务端临时存储目录
            progressCallback.accept("RENDERING", 95);
            String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
            String relOut = "temp/" + day + "/" + task.getTaskNo() + ".mp4";
            StorageService.StoredFile stored = storageService.storeFile(relOut, finalMp4);

            return new EngineOutput(
                    stored,
                    BigDecimal.valueOf(totalDurationSec),
                    script.douyinTitle(),
                    script.fullSpokenText(),
                    script.hashtags(),
                    llmResp.promptTokens(),
                    llmResp.completionTokens(),
                    llmLedger.getCostCny(),
                    llmLedger.getBilledCny()
            );
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("FFmpeg mashup engine failed for task {}", task.getTaskNo(), e);
            throw new BusinessException("服务端 FFmpeg 渲染失败：" + e.getMessage());
        } finally {
            storageService.deleteWorkDir(workDir);
        }
    }

    private void normalizeClip(Path src, Path dest, String mediaType, int durationSec,
                               double brightness, double contrast, double saturation, double zoom, double speed) throws Exception {
        int scaledW = (int) Math.round(1080 * zoom);
        int scaledH = (int) Math.round(1920 * zoom);
        String eqFilter = String.format(Locale.US, "eq=brightness=%.3f:contrast=%.3f:saturation=%.3f", brightness, contrast, saturation);
        String vf;
        List<String> cmd = new ArrayList<>();
        cmd.add(props.getVideo().getFfmpegBin());
        cmd.add("-y");

        if ("IMAGE".equalsIgnoreCase(mediaType)) {
            // 静态别墅效果图：单帧输入直接交给 zoompan 展开为 durationSec*30 帧（严禁叠加 -loop 1 避免帧数平方爆炸）
            cmd.add("-i");
            cmd.add(src.toAbsolutePath().toString());
            vf = String.format(Locale.US,
                    "scale=%d:%d:force_original_aspect_ratio=increase,crop=1080:1920,zoompan=z='min(zoom+0.0008,1.12)':d=%d:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':s=1080x1920:fps=30,%s,format=yuv420p",
                    scaledW, scaledH, durationSec * 30, eqFilter);
            cmd.add("-vf");
            cmd.add(vf);
            cmd.add("-t");
            cmd.add(String.valueOf(durationSec));
        } else {
            cmd.add("-stream_loop");
            cmd.add("-1");
            cmd.add("-i");
            cmd.add(src.toAbsolutePath().toString());
            cmd.add("-t");
            cmd.add(String.valueOf(durationSec));
            vf = String.format(Locale.US,
                    "setpts=%.3f*PTS,scale=%d:%d:force_original_aspect_ratio=increase,crop=1080:1920,fps=30,%s,format=yuv420p",
                    1.0 / speed, scaledW, scaledH, eqFilter);
            cmd.add("-vf");
            cmd.add(vf);
        }
        cmd.add("-an");
        cmd.add("-c:v");
        cmd.add("libx264");
        cmd.add("-preset");
        cmd.add("veryfast");
        cmd.add("-crf");
        cmd.add("23");
        cmd.add(dest.toAbsolutePath().toString());
        runProcess(cmd, 180);
    }

    private void assembleFinalVideo(Path concatList, Path srtFile, Path finalMp4, int durationSec) throws Exception {
        String escapedSrt = srtFile.toAbsolutePath().toString()
                .replace("\\", "/")
                .replace(":", "\\:")
                .replace("'", "\\'");
        // 字幕定位避开抖音底部标题区（MarginV=68）与右侧点赞区
        String subtitleFilter = "subtitles='" + escapedSrt + "':force_style='FontName=Noto Sans CJK SC,FontSize=15,PrimaryColour=&H0000D7FF,OutlineColour=&H00000000,BorderStyle=1,Outline=2,Alignment=2,MarginV=68'";

        List<String> cmd = List.of(
                props.getVideo().getFfmpegBin(), "-y",
                "-f", "concat", "-safe", "0", "-i", concatList.toAbsolutePath().toString(),
                "-f", "lavfi", "-t", String.valueOf(durationSec), "-i", "anullsrc=channel_layout=stereo:sample_rate=44100",
                "-vf", subtitleFilter,
                "-map", "0:v:0", "-map", "1:a:0",
                "-shortest",
                "-map_metadata", "-1",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "22", "-pix_fmt", "yuv420p",
                "-c:a", "aac", "-b:a", "128k",
                "-movflags", "+faststart",
                finalMp4.toAbsolutePath().toString()
        );
        runProcess(cmd, 240);
    }

    private void writeSrt(Path srtFile, List<ScriptJsonParser.Segment> segments) throws IOException {
        StringBuilder sb = new StringBuilder();
        int curSec = 0;
        for (int i = 0; i < segments.size(); i++) {
            ScriptJsonParser.Segment seg = segments.get(i);
            int endSec = curSec + seg.durationSec();
            sb.append(i + 1).append('\n')
                    .append(formatSrtTime(curSec)).append(" --> ").append(formatSrtTime(endSec)).append('\n')
                    .append(seg.text()).append("\n\n");
            curSec = endSec;
        }
        Files.writeString(srtFile, sb.toString(), StandardCharsets.UTF_8);
    }

    private String formatSrtTime(int totalSec) {
        int h = totalSec / 3600;
        int m = (totalSec % 3600) / 60;
        int s = totalSec % 60;
        return String.format("%02d:%02d:%02d,000", h, m, s);
    }

    private void runProcess(List<String> cmd, int timeoutSec) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (out.length() < 4000) out.append(line).append('\n');
            }
        }
        boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly();
            throw new BusinessException("FFmpeg 渲染超时（>" + timeoutSec + "s）");
        }
        if (p.exitValue() != 0) {
            log.error("FFmpeg failed (exit={}): {}", p.exitValue(), out);
            throw new BusinessException("FFmpeg 执行异常（请确认容器/环境已安装 ffmpeg）");
        }
    }
}
