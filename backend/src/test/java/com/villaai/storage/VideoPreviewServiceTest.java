package com.villaai.storage;

import com.villaai.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class VideoPreviewServiceTest {
    @Test
    void rendersAndCachesWithoutReplacingOriginal(@TempDir Path dir) throws Exception {
        var props = new AppProperties();
        var service = new VideoPreviewService(props);
        Path source = dir.resolve("乡墅 sample.mp4");
        Process input;
        try {
            input = new ProcessBuilder("ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i",
                    "testsrc2=size=720x1280:rate=30", "-f", "lavfi", "-i", "sine=frequency=440",
                    "-t", "2", "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", source.toString())
                    .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        } catch (IOException e) {
            assumeTrue(false, "FFmpeg unavailable");
            return;
        }
        assertEquals(0, input.waitFor());
        var original = Files.readAllBytes(source);
        Path poster = service.render(source, true);
        var image = javax.imageio.ImageIO.read(poster.toFile());
        assertEquals(216, image.getWidth());
        assertEquals(384, image.getHeight());
        Path preview = service.render(source, false);
        assertTrue(Files.size(preview) > 0 && Files.size(preview) < original.length);
        var modified = Files.getLastModifiedTime(preview);
        props.getVideo().setFfmpegBin("unavailable-ffmpeg");
        assertEquals(modified, Files.getLastModifiedTime(service.render(source, false)));
        assertArrayEquals(original, Files.readAllBytes(source));
        System.out.printf("Preview bytes %d -> %d%n", original.length, Files.size(preview));
    }
}
