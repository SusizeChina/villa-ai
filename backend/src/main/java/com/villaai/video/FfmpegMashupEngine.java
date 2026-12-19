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
 * 文本大模型写差异化抖音脚本 → 字幕时间轴与音轨合成 → FFmpeg 多档竖屏混剪 + 抖音防搬运多维去重。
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
        RenderProfile quality = RenderProfile.parse(task.getComplexity());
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
        String renderedPrompt = ArchitecturalStyle.script(PromptTemplateService.renderPrompt(tpl.getSystemPrompt(), variables));
        String diversityInstruction = String.format(
                "这是本批次的第 %d 条差异化去重视频（随机种子：%s）。请确保开头3秒钩子、句式与讲解重点完全独特，严格返回 JSON。",
                task.getBatchIndex(), task.getBatchId().substring(0, 8));

        if (assets.isEmpty()) {
            diversityInstruction += "先讲正立面，再讲首层平面和剖面，围绕层数、面宽、进深和家庭需求讲解。";
        }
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

            var track = VideoNarration.synthesize(workDir, script.segments(), tpl.getTtsVoiceCode());

            // 3. RENDERING: FFmpeg 按档位规范化为竖屏 + 防搬运滤镜 + 字幕烧录
            progressCallback.accept("RENDERING", 68);
            List<Path> normalizedClips = new ArrayList<>();
            VillaIllustration drawing = assets.isEmpty() ? new VillaIllustration(tpl, variables) : null;
            int clipCount = drawing == null ? orderedAssets.size() : quality.shots;
            int totalFrames = Math.max(clipCount, (int)Math.ceil(track.millis() * quality.fps / 1000.0));

            boolean dedup = drawing == null && task.getDedupEnabled() != null && task.getDedupEnabled() == 1;
            double brightness = dedup ? (rng.nextDouble() * 0.04 - 0.02) : 0.0;
            double contrast = dedup ? (1.0 + rng.nextDouble() * 0.06 - 0.03) : 1.0;
            double saturation = dedup ? (1.0 + rng.nextDouble() * 0.08 - 0.04) : 1.0;
            double zoomFactor = dedup ? (1.02 + rng.nextDouble() * 0.04) : 1.0;
            double speedFactor = dedup ? (0.98 + rng.nextDouble() * 0.04) : 1.0;

            for (int i = 0; i < clipCount; i++) {
                Path src;
                String type;
                if (drawing != null) {
                    src = workDir.resolve("illustration_" + i + ".png");
                    drawing.paint(src, i, clipCount, quality == RenderProfile.PREMIUM ? 1620 : 1080);
                    type = "IMAGE";
                } else {
                    MediaAsset asset = orderedAssets.get(i);
                    src = storageService.resolveLocalPath(asset.getStoragePath());
                    type = asset.getMediaType();
                }
                int frames = (i+1) * totalFrames / clipCount - i * totalFrames / clipCount;
                Path outClip = workDir.resolve("clip_" + i + ".mp4");
                normalizeClip(src, outClip, type, frames, quality, brightness, contrast, saturation, zoomFactor, speedFactor);
                normalizedClips.add(outClip);
                progressCallback.accept("RENDERING", 68 + 18 * (i+1) / clipCount);
            }

            Path concatList = workDir.resolve("concat.txt");
            StringBuilder concatSb = new StringBuilder();
            for (Path clip : normalizedClips) {
                concatSb.append("file '").append(clip.toAbsolutePath().toString().replace("\\", "/").replace("'", "'\\''")).append("'\n");
            }
            Files.writeString(concatList, concatSb.toString(), StandardCharsets.UTF_8);

            Path finalMp4 = workDir.resolve(task.getTaskNo() + ".mp4");
            assembleFinalVideo(concatList, track, finalMp4, quality, drawing != null);

            // 4. 落盘至服务端临时存储目录
            progressCallback.accept("RENDERING", 95);
            String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
            String relOut = "temp/" + day + "/" + task.getTaskNo() + ".mp4";
            StorageService.StoredFile stored = storageService.storeFile(relOut, finalMp4);

            return new EngineOutput(
                    stored,
                    track.seconds(),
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

    private void normalizeClip(Path src, Path dest, String type, int frames, RenderProfile q,
                               double brightness, double contrast, double saturation, double zoom, double speed) throws Exception {
        boolean photo = "IMAGE".equalsIgnoreCase(type);
        List<String> cmd = new ArrayList<>(List.of(props.getVideo().getFfmpegBin(), "-y", "-nostdin", "-loglevel", "error"));
        if (photo) cmd.addAll(List.of("-loop", "1", "-framerate", String.valueOf(q.fps)));
        else cmd.addAll(List.of("-stream_loop", "-1"));
        cmd.addAll(List.of("-i", src.toAbsolutePath().toString()));
        String vf;
        if (photo) {
            // 静态图板完整入画，不能裁掉图框、尺寸或图签。
            vf = "scale=" + q.width + ":" + q.height + ":force_original_aspect_ratio=decrease:flags=lanczos,pad="
                    + q.width + ":" + q.height + ":(ow-iw)/2:(oh-ih)/2:color=0xf9f8f3";
        } else {
            vf = "setpts=" + (1.0 / speed) + "*PTS,scale=" + (int)Math.ceil(q.width*zoom) + ":" + (int)Math.ceil(q.height*zoom)
                    + ":force_original_aspect_ratio=increase,crop=" + q.width + ":" + q.height + ",fps=" + q.fps;
        }
        vf += String.format(Locale.US, ",eq=brightness=%.3f:contrast=%.3f:saturation=%.3f,setsar=1,format=yuv420p", brightness, contrast, saturation);
        cmd.addAll(List.of("-vf", vf, "-frames:v", String.valueOf(frames), "-an", "-c:v", "libx264", "-preset", "veryfast",
                "-threads", "3", "-crf", String.valueOf(q.crf - 3), dest.toAbsolutePath().toString()));
        runProcess(cmd, 180);
    }

    String referenceImage(MediaAsset asset, Path work) throws Exception {
        Path image = work.resolve("reference.jpg");
        runProcess(List.of(props.getVideo().getFfmpegBin(),"-loglevel","error","-y","-i",
                storageService.resolveLocalPath(asset.getStoragePath()).toString(),"-frames:v","1",
                "-vf","scale=1280:1280:force_original_aspect_ratio=decrease",image.toString()),30);
        return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(image));
    }

    // 外部模型负责建筑画面与旁白。每段只保留一张静态图板，避免模型偷偷加入镜头运动。
    VideoNarration.Track assembleAiSheets(Path work, List<ScriptJsonParser.Segment> parts,
                                         RenderProfile quality, String voice, Path output) throws Exception {
        List<String> lines = new ArrayList<>();
        for (int i=0; i<parts.size(); i++) {
            Path clip = work.resolve("input-"+i+".mp4");
            Path wave = work.resolve("voice-"+i+".wav");
            String line = parts.get(i).text().replaceAll("[{}<>]", "").replaceAll("[\\p{Cntrl}\\\\]", " ").strip();
            lines.add(line);
            // 当前模型没有返回音轨或返回静音时，才补录本段。
            try {
                runProcess(List.of(props.getVideo().getFfmpegBin(), "-loglevel", "error", "-y", "-i", clip.toString(),
                        "-map", "0:a:0", "-t", "5", "-ac", "1", "-ar", "22050", "-c:a", "pcm_s16le", wave.toString()), 30);
            } catch (BusinessException e) {
                Files.deleteIfExists(wave);
            }
            if (!Files.exists(wave) || !VideoNarration.audible(wave)) {
                Path local = Files.createDirectory(work.resolve("speech-"+i));
                var fallback = VideoNarration.synthesize(local, List.of(parts.get(i)), voice);
                Files.copy(fallback.audio(),wave,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        var track = VideoNarration.combine(work,lines);
        List<String> concat = new ArrayList<>();
        long previous = 0;
        for(int i=0;i<parts.size();i++) {
            Path image = work.resolve("sheet-"+i+".png");
            runProcess(List.of(props.getVideo().getFfmpegBin(), "-loglevel", "error", "-y", "-ss", "1", "-i",
                    work.resolve("input-"+i+".mp4").toString(), "-frames:v", "1", image.toString()),30);
            long until = (track.ends().get(i)*quality.fps+999)/1000;
            String filename = "plate-"+i+".mp4";
            normalizeClip(image,work.resolve(filename),"IMAGE",(int)(until-previous),quality,0,1,1,1,1);
            previous = until;
            concat.add("file '"+filename+"'");
        }
        Path list = Files.write(work.resolve("plates.txt"),concat);
        assembleFinalVideo(list,track,output,quality,false);
        return track;
    }

    private void assembleFinalVideo(Path source, VideoNarration.Track track, Path finalMp4, RenderProfile q, boolean illustrated) throws Exception {
        Path srtFile = track.subtitles();
        String escapedSrt = srtFile.toAbsolutePath().toString()
                .replace("\\", "/")
                .replace(":", "\\:")
                .replace("'", "\\'");
        // 中文硬字幕。设计图板使用固定的深色字幕栏。
        String subtitleFilter = "subtitles='" + escapedSrt + "':force_style='FontName=Noto Sans CJK SC,FontSize=15,PrimaryColour=&H0000D7FF,OutlineColour=&H00000000,BorderStyle=1,Outline=2,Alignment=2,MarginV=68'";

        if (illustrated) subtitleFilter = "subtitles='" + escapedSrt + "':force_style='FontName=Noto Sans CJK SC,FontSize=10,PrimaryColour=&H00FFFFFF,Outline=0,Shadow=0,Alignment=2,MarginL=15,MarginR=15,MarginV=39'";
        List<String> cmd = new ArrayList<>(List.of(props.getVideo().getFfmpegBin(), "-y", "-nostdin", "-loglevel", "error"));
        cmd.addAll(List.of("-f", "concat", "-safe", "0"));
        cmd.addAll(List.of("-i", source.toAbsolutePath().toString(), "-i", track.audio().toString(),
                "-vf", subtitleFilter, "-map", "0:v:0", "-map", "1:a:0",
                "-t", track.seconds().toPlainString(), "-af", "loudnorm=I=-16:TP=-1.5:LRA=11", "-ar", "44100",
                "-map_metadata", "-1",
                "-c:v", "libx264", "-preset", q == RenderProfile.PREMIUM ? "fast" : "veryfast", "-threads", "3", "-crf", String.valueOf(q.crf), "-pix_fmt", "yuv420p",
                "-c:a", "aac", "-b:a", "128k",
                "-movflags", "+faststart",
                finalMp4.toAbsolutePath().toString()
        ));
        runProcess(cmd, 240);
    }

    private void runProcess(List<String> cmd, int timeoutSec) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder out = new StringBuilder();
        Thread reader = Thread.startVirtualThread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (out.length() < 4000) out.append(line).append('\n');
                }
            }
            catch (IOException ignored) { /* process stream closed */ }
        });
        boolean finished;
        try {
            finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
        } finally {
            if (p.isAlive()) p.destroyForcibly();
            reader.join();
        }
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
