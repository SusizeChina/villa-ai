package com.villaai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app")
public class AppProperties {
    private String publicBaseUrl = "https://villa.lihq.chat";
    private Jwt jwt = new Jwt();
    private Crypto crypto = new Crypto();
    private Storage storage = new Storage();
    private Video video = new Video();
    private Init init = new Init();
    private Sms sms = new Sms();
    private Captcha captcha = new Captcha();

    @Data
    public static class Jwt {
        private String secret;
        private long accessTtlSeconds = 7200;
        private long refreshTtlSeconds = 604800;
    }

    @Data
    public static class Crypto {
        private String masterKey;
        private String fileSignSecret;
    }

    @Data
    public static class Storage {
        private String type = "local";
        private String localRoot = "./data/storage";
        private int tempVideoRetentionHours = 24;
    }

    @Data
    public static class Video {
        private java.math.BigDecimal renderBasicCny = new java.math.BigDecimal("0.02");
        private java.math.BigDecimal renderStandardCny = new java.math.BigDecimal("0.06");
        private java.math.BigDecimal renderPremiumCny = new java.math.BigDecimal("0.15");
        private int ffmpegMaxConcurrency = 2;
        private String ffmpegBin = "ffmpeg";
        private String ffprobeBin = "ffprobe";
        private String fontPath = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc";
    }

    @Data
    public static class Init {
        private String adminUsername = "admin";
        private String adminPassword = "Admin@123456";
        private String demoUserPhone = "13800136210";
        private String demoUserPassword = "User@123456";
    }

    @Data
    public static class Sms {
        private String provider = "mock";
        private String aliyunAccessKeyId = "";
        private String aliyunAccessKeySecret = "";
        private String aliyunSignName = "乡墅智影";
        private String aliyunTplLogin = "SMS_000000001";
        private String aliyunTplVideoDone = "SMS_000000002";
        private String aliyunTplRecharge = "SMS_000000003";
        private String aliyunTplLowBalance = "SMS_000000004";
        private int dailyLimitPerPhone = 10;
        private int dailyLimitPerIp = 30;
        private boolean allowAutoRegister = false;
    }

    @Data
    public static class Captcha {
        private String provider = "mock";
        private String aliyunAppId = "";
        private String aliyunAccessKeyId = "";
        private String aliyunAccessKeySecret = "";
        private String aliyunEndpoint = "captcha.cn-shanghai.aliyuncs.com";
        private String aliyunPrefix = "";
        private String aliyunSceneId = "";
    }
}
