package com.villaai.video;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.villaai.auth.AuthPrincipal;
import com.villaai.common.BusinessException;
import com.villaai.storage.StorageService;
import com.villaai.video.mapper.MediaAssetMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AssetService {
    private final MediaAssetMapper assetMapper;
    private final StorageService storageService;

    public List<MediaAsset> uploadBatch(MultipartFile[] files, String scope, String categoryTag, AuthPrincipal user) {
        if (files == null || files.length == 0) {
            throw new BusinessException("请至少上传一个图片或视频素材");
        }
        String effectiveScope = ("SHARED".equalsIgnoreCase(scope) && user.isAdmin()) ? "SHARED" : "PRIVATE";
        String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        List<MediaAsset> saved = new ArrayList<>();

        for (MultipartFile file : files) {
            if (file.isEmpty()) continue;
            String origName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "asset";
            String mime = file.getContentType() != null ? file.getContentType().toLowerCase() : "application/octet-stream";
            String mediaType = detectMediaType(origName, mime);
            String ext = extractExt(origName, mediaType);
            String relPath = "assets/" + day + "/" + UUID.randomUUID().toString().replace("-", "") + ext;

            try {
                StorageService.StoredFile stored = storageService.store(relPath, file.getInputStream());
                MediaAsset asset = new MediaAsset();
                asset.setOwnerUserId(user.getUserId());
                asset.setScope(effectiveScope);
                asset.setCategoryTag(categoryTag);
                asset.setOriginalName(origName);
                asset.setMediaType(mediaType);
                asset.setMimeType(mime);
                asset.setFileSizeBytes(stored.fileSizeBytes());
                asset.setStorageType(stored.storageType());
                asset.setStoragePath(stored.storagePath());
                asset.setSha256Hash(stored.sha256());
                assetMapper.insert(asset);
                saved.add(asset);
            } catch (IOException e) {
                throw new BusinessException("保存素材失败：" + origName);
            }
        }
        return saved;
    }

    public List<MediaAsset> listAccessible(AuthPrincipal user, String scope) {
        LambdaQueryWrapper<MediaAsset> qw = new LambdaQueryWrapper<>();
        if ("SHARED".equalsIgnoreCase(scope)) {
            qw.eq(MediaAsset::getScope, "SHARED");
        } else if ("PRIVATE".equalsIgnoreCase(scope)) {
            qw.eq(MediaAsset::getOwnerUserId, user.getUserId()).eq(MediaAsset::getScope, "PRIVATE");
        } else {
            qw.and(w -> w.eq(MediaAsset::getScope, "SHARED")
                    .or().eq(MediaAsset::getOwnerUserId, user.getUserId()));
        }
        qw.orderByDesc(MediaAsset::getCreatedAt).last("LIMIT 100");
        return assetMapper.selectList(qw);
    }

    public void deleteAsset(Long assetId, AuthPrincipal user) {
        MediaAsset asset = assetMapper.selectById(assetId);
        if (asset == null) return;
        if (!user.isAdmin() && !user.getUserId().equals(asset.getOwnerUserId())) {
            throw BusinessException.forbidden("无权删除他人素材");
        }
        assetMapper.deleteById(assetId);
    }

    private String detectMediaType(String filename, String mime) {
        String low = filename.toLowerCase();
        if (mime.startsWith("video/") || low.endsWith(".mp4") || low.endsWith(".mov") || low.endsWith(".mkv")) {
            return "VIDEO";
        }
        if (mime.startsWith("audio/") || low.endsWith(".mp3") || low.endsWith(".wav")) {
            return "AUDIO_BGM";
        }
        if (mime.startsWith("image/") || low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png") || low.endsWith(".webp")) {
            return "IMAGE";
        }
        throw new BusinessException("不支持的文件类型：" + filename + "（仅支持 MP4/MOV/JPG/PNG/WEBP/MP3）");
    }

    private String extractExt(String filename, String mediaType) {
        int idx = filename.lastIndexOf('.');
        if (idx > 0 && idx < filename.length() - 1) {
            return filename.substring(idx).toLowerCase();
        }
        return switch (mediaType) {
            case "VIDEO" -> ".mp4";
            case "AUDIO_BGM" -> ".mp3";
            default -> ".jpg";
        };
    }
}
