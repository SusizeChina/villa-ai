package com.villaai.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

/**
 * 统一文件存储策略接口：
 * 一期默认使用 LocalFileStorageService（服务端本地磁盘），
 * 二期新增 S3CompatibleStorageService（OSS/COS/MinIO/R2）即可零改动切换。
 */
public interface StorageService {
    String getStorageType();

    StoredFile store(String relativePath, InputStream inputStream) throws IOException;

    StoredFile storeFile(String relativePath, Path sourceFile) throws IOException;

    Path resolveLocalPath(String relativePath);

    boolean exists(String relativePath);

    boolean delete(String relativePath);

    long calculateUsedBytes(String subDir);

    record StoredFile(String storageType, String storagePath, long fileSizeBytes, String sha256, String md5) {}
}
