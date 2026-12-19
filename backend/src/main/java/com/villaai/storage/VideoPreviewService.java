package com.villaai.storage;

import com.villaai.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class VideoPreviewService {
    private final AppProperties props;
    private final Semaphore slots = new Semaphore(2, true);
    private final Object[] locks = java.util.stream.IntStream.range(0, 64).mapToObj(i -> new Object()).toArray();
    public static final String COVER = ".cover.jpg";
    public static final String PREVIEW = ".preview.mp4";

    public Path render(Path source, boolean cover) throws IOException, InterruptedException {
        Path target = source.resolveSibling(source.getFileName() + (cover ? COVER : PREVIEW));
        if (Files.isRegularFile(target)) return target;
        synchronized (locks[Math.floorMod(target.hashCode(), locks.length)]) {
            if (Files.isRegularFile(target)) return target;
            if (!slots.tryAcquire(8, TimeUnit.SECONDS)) throw new IOException("预览队列繁忙");
            try {
                return encode(source, target, cover);
            } finally {
                slots.release();
            }
        }
    }

    private Path encode(Path source, Path target, boolean cover) throws IOException, InterruptedException {
        Path tmp = Files.createTempFile(target.getParent(), "preview-", cover ? ".jpg" : ".mp4");
        try {
            var cmd = new ArrayList<>(List.of(props.getVideo().getFfmpegBin(), "-nostdin", "-y", "-loglevel", "error",
                    "-threads", "2", "-i", source.toString(), "-map", "0:v:0", "-sn", "-dn"));
            if (cover) {
                cmd.addAll(List.of("-frames:v", "1", "-vf", "scale=216:384:force_original_aspect_ratio=decrease", "-q:v", "5"));
            } else {
                cmd.addAll(List.of("-map", "0:a:0?", "-vf", "fps=20,scale=360:640:force_original_aspect_ratio=decrease:force_divisible_by=2",
                        "-c:v", "libx264", "-threads", "2", "-preset", "veryfast", "-crf", "28", "-pix_fmt", "yuv420p",
                        "-maxrate", "600k", "-bufsize", "1200k", "-c:a", "aac", "-b:a", "64k", "-movflags", "+faststart"));
            }
            cmd.add(tmp.toString());
            Process process = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            try {
                if (!process.waitFor(cover ? 10 : 45, TimeUnit.SECONDS) || process.exitValue() != 0 || Files.size(tmp) == 0)
                    throw new IOException("FFmpeg 预览生成失败");
            } finally {
                if (process.isAlive()) process.destroyForcibly().waitFor();
            }
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            if (!Files.exists(source)) {
                Files.deleteIfExists(target);
                throw new IOException("原片已清理");
            }
            return target;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
