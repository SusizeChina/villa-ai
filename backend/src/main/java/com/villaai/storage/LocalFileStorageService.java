package com.villaai.storage;

import com.villaai.common.HmacSigner;
import com.villaai.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.stream.Stream;

@Slf4j
@Service
public class LocalFileStorageService implements StorageService {
    private final Path rootDir;
    private final HmacSigner hmacSigner;
    private final AppProperties props;

    public LocalFileStorageService(AppProperties props, HmacSigner hmacSigner) throws IOException {
        this.props = props;
        this.hmacSigner = hmacSigner;
        this.rootDir = Paths.get(props.getStorage().getLocalRoot()).toAbsolutePath().normalize();
        Files.createDirectories(this.rootDir.resolve("assets"));
        Files.createDirectories(this.rootDir.resolve("temp"));
        Files.createDirectories(this.rootDir.resolve("work"));
    }

    @Override
    public String getStorageType() {
        return "LOCAL";
    }

    @Override
    public StoredFile store(String relativePath, InputStream inputStream) throws IOException {
        Path target = safeResolve(relativePath);
        Files.createDirectories(target.getParent());
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            long total = 0;
            byte[] buf = new byte[8192];
            try (OutputStream out = Files.newOutputStream(target)) {
                int n;
                while ((n = inputStream.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    sha256.update(buf, 0, n);
                    md5.update(buf, 0, n);
                    total += n;
                }
            }
            return new StoredFile("LOCAL", normalizeRel(relativePath), total,
                    HexFormat.of().formatHex(sha256.digest()),
                    HexFormat.of().formatHex(md5.digest()));
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Hash calculation failed", e);
        }
    }

    @Override
    public StoredFile storeFile(String relativePath, Path sourceFile) throws IOException {
        try (InputStream in = Files.newInputStream(sourceFile)) {
            return store(relativePath, in);
        }
    }

    @Override
    public Path resolveLocalPath(String relativePath) {
        return safeResolve(relativePath);
    }

    @Override
    public boolean exists(String relativePath) {
        return relativePath != null && Files.exists(safeResolve(relativePath));
    }

    @Override
    public boolean delete(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) return false;
        try {
            return Files.deleteIfExists(safeResolve(relativePath));
        } catch (IOException e) {
            log.warn("Failed to delete file {}: {}", relativePath, e.getMessage());
            return false;
        }
    }

    @Override
    public long calculateUsedBytes(String subDir) {
        Path dir = safeResolve(subDir);
        if (!Files.exists(dir)) return 0L;
        try (Stream<Path> stream = Files.walk(dir)) {
            return stream.filter(Files::isRegularFile).mapToLong(p -> {
                try { return Files.size(p); } catch (IOException e) { return 0L; }
            }).sum();
        } catch (IOException e) {
            return 0L;
        }
    }

    public Path createWorkDir(String taskNo) throws IOException {
        Path dir = rootDir.resolve("work").resolve(taskNo);
        Files.createDirectories(dir);
        return dir;
    }

    public void deleteWorkDir(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }

    public String createSignedTempDownloadPath(Long taskId, long expEpochSec) {
        String sig = hmacSigner.sign("temp:" + taskId + ":" + expEpochSec);
        return "/files/temp/" + taskId + "?exp=" + expEpochSec + "&sig=" + sig;
    }

    public String createSignedMobileLandingUrl(Long taskId, long expEpochSec) {
        String sig = hmacSigner.sign("temp:" + taskId + ":" + expEpochSec);
        String base = props.getPublicBaseUrl().replaceAll("/+$", "");
        return base + "/download?taskId=" + taskId + "&exp=" + expEpochSec + "&sig=" + sig;
    }

    public boolean verifySignedTempToken(Long taskId, long expEpochSec, String sig) {
        if (Instant.now().getEpochSecond() > expEpochSec) {
            return false;
        }
        return hmacSigner.verify("temp:" + taskId + ":" + expEpochSec, sig);
    }

    private Path safeResolve(String relativePath) {
        Path resolved = rootDir.resolve(normalizeRel(relativePath)).normalize();
        if (!resolved.startsWith(rootDir)) {
            throw new SecurityException("Illegal path traversal detected: " + relativePath);
        }
        return resolved;
    }

    private String normalizeRel(String p) {
        return p.replace("\\", "/").replaceAll("^/+", "");
    }
}
