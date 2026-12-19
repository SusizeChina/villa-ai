package com.villaai.provider;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.villaai.common.AesGcmCrypto;
import com.villaai.provider.mapper.AiProviderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

@Component
@RequiredArgsConstructor
public class LockedProviderInitializer implements ApplicationRunner {
    private final AiProviderMapper mapper;
    private final AesGcmCrypto crypto;
    private final Environment env;

    private boolean locked;

    public boolean isLocked() { return locked; }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        // IDEA 的工作目录可能是仓库根目录或 backend，避免全局导入其他 .env 配置。
        Path root = Files.isRegularFile(Path.of("pom.xml")) ? Path.of("..") : Path.of(".");
        Properties defaults = new Properties();
        Path file = root.resolve(".env");
        if (Files.isRegularFile(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                defaults.load(reader);
            }
        }
        locked = "locked".equals(setting(defaults, "NEXT_PUBLIC_PROVIDER_MODE", ""));
        if (!locked) return;
        String key = env.getProperty("LOCKED_PROVIDER_API_KEY",
                setting(defaults, "NEXT_PUBLIC_LOCKED_PROVIDER_API_KEY", "")).trim();
        if (key.isBlank()) return;
        String url = setting(defaults, "NEXT_PUBLIC_LOCKED_PROVIDER_BASE_URL", "https://ai.lihq.chat/v1");
        if (url.isBlank()) throw new IllegalStateException("锁定厂商 Base URL 不能为空");
        AiProvider provider = mapper.selectOne(new LambdaQueryWrapper<AiProvider>()
                .eq(AiProvider::getProviderCode, "sub2api"));
        if (provider == null) throw new IllegalStateException("缺少 sub2api 厂商记录");
        String encrypted = provider.getApiKeyEncrypted();
        if (url.equals(provider.getBaseUrl()) && encrypted != null && !encrypted.isBlank()
                && key.equals(crypto.decrypt(encrypted))) return;
        AiProvider update = new AiProvider();
        update.setId(provider.getId());
        update.setBaseUrl(url);
        update.setApiKeyEncrypted(crypto.encrypt(key));
        update.setApiKeyMasked(AesGcmCrypto.maskSecret(key));
        mapper.updateById(update);
    }

    private String setting(Properties defaults, String name, String fallback) {
        String value = env.getProperty(name, defaults.getProperty(name, fallback)).trim();
        if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'")))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }
}
