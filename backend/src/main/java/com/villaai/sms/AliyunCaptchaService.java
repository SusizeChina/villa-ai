package com.villaai.sms;

import com.aliyun.captcha20230305.Client;
import com.aliyun.captcha20230305.models.VerifyIntelligentCaptchaRequest;
import com.aliyun.captcha20230305.models.VerifyIntelligentCaptchaResponse;
import com.aliyun.teaopenapi.models.Config;
import com.villaai.common.AesGcmCrypto;
import com.villaai.common.HmacSigner;
import com.villaai.config.AppProperties;
import com.villaai.system.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AliyunCaptchaService {
    public static final String APPLY_CONSOLE_URL = "https://yundun.console.aliyun.com/?p=captcha2";
    public static final String APPLY_RAM_AK_URL = "https://ram.console.aliyun.com/manage/ak";

    private final AppProperties props;
    private final SystemSettingService settingService;
    private final AesGcmCrypto crypto;
    private final StringRedisTemplate redis;

    public Map<String, Object> getPublicConfig() {
        AppProperties.Captcha cfg = props.getCaptcha();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("provider", settingService.get("captcha_provider", cfg.getProvider()));
        res.put("appId", settingService.get("aliyun_captcha_app_id", nvl(cfg.getAliyunAppId())));
        res.put("prefix", settingService.get("aliyun_captcha_prefix", nvl(cfg.getAliyunPrefix())));
        res.put("sceneId", settingService.get("aliyun_captcha_scene_id", nvl(cfg.getAliyunSceneId())));
        return res;
    }

    public Map<String, Object> getAdminConfigView() {
        AppProperties.Captcha cfg = props.getCaptcha();
        String encSk = settingService.get("aliyun_captcha_access_key_secret_enc", "");
        String rawSk = (encSk != null && !encSk.isBlank()) ? crypto.decrypt(encSk) : nvl(cfg.getAliyunAccessKeySecret());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("provider", settingService.get("captcha_provider", cfg.getProvider()));
        res.put("appId", settingService.get("aliyun_captcha_app_id", nvl(cfg.getAliyunAppId())));
        res.put("prefix", settingService.get("aliyun_captcha_prefix", nvl(cfg.getAliyunPrefix())));
        res.put("sceneId", settingService.get("aliyun_captcha_scene_id", nvl(cfg.getAliyunSceneId())));
        res.put("endpoint", settingService.get("aliyun_captcha_endpoint", nvl(cfg.getAliyunEndpoint())));
        res.put("accessKeyId", settingService.get("aliyun_captcha_access_key_id", nvl(cfg.getAliyunAccessKeyId())));
        res.put("accessKeySecretMasked", AesGcmCrypto.maskSecret(rawSk));
        res.put("applyConsoleUrl", settingService.get("aliyun_captcha_apply_url", APPLY_CONSOLE_URL));
        res.put("applyRamAkUrl", APPLY_RAM_AK_URL);
        return res;
    }

    public void saveAdminConfig(Map<String, Object> body, Long operatorId) {
        if (body.get("provider") != null) {
            settingService.set("captcha_provider", String.valueOf(body.get("provider")).trim(), "验证码通道模式", operatorId);
        }
        if (body.get("appId") != null) {
            settingService.set("aliyun_captcha_app_id", String.valueOf(body.get("appId")).trim(), "阿里云验证码2.0 AppId", operatorId);
        }
        if (body.get("prefix") != null) {
            settingService.set("aliyun_captcha_prefix", String.valueOf(body.get("prefix")).trim(), "阿里云验证码2.0 Prefix身份标", operatorId);
        }
        if (body.get("sceneId") != null) {
            settingService.set("aliyun_captcha_scene_id", String.valueOf(body.get("sceneId")).trim(), "阿里云验证码2.0 SceneId场景ID", operatorId);
        }
        if (body.get("endpoint") != null && !String.valueOf(body.get("endpoint")).isBlank()) {
            settingService.set("aliyun_captcha_endpoint", String.valueOf(body.get("endpoint")).trim(), "阿里云验证码2.0 校验接入点", operatorId);
        }
        if (body.get("accessKeyId") != null) {
            settingService.set("aliyun_captcha_access_key_id", String.valueOf(body.get("accessKeyId")).trim(), "阿里云验证码2.0 AK", operatorId);
        }
        if (body.get("accessKeySecret") != null && !String.valueOf(body.get("accessKeySecret")).isBlank()) {
            settingService.set("aliyun_captcha_access_key_secret_enc",
                    crypto.encrypt(String.valueOf(body.get("accessKeySecret")).trim()), "阿里云验证码2.0 SK密文", operatorId);
        }
        if (body.get("applyConsoleUrl") != null && !String.valueOf(body.get("applyConsoleUrl")).isBlank()) {
            settingService.set("aliyun_captcha_apply_url", String.valueOf(body.get("applyConsoleUrl")).trim(), "验证码2.0申请入口", operatorId);
        }
    }

    /**
     * 校验阿里云验证码 2.0 回调参数 captchaVerifyParam，并做 SHA-256 一次性防重放。
     */
    public boolean verify(String captchaVerifyParam) {
        if (captchaVerifyParam == null || captchaVerifyParam.isBlank()) {
            return false;
        }
        String replayKey = "villa:captcha:used:" + HmacSigner.sha256Hex(captchaVerifyParam);
        Boolean firstUse = redis.opsForValue().setIfAbsent(replayKey, "1", Duration.ofSeconds(180));
        if (!Boolean.TRUE.equals(firstUse)) {
            log.warn("Rejected replayed captchaVerifyParam");
            return false;
        }

        AppProperties.Captcha cfg = props.getCaptcha();
        String provider = settingService.get("captcha_provider", cfg.getProvider());
        if ("mock".equalsIgnoreCase(provider)) {
            return !"FAIL".equalsIgnoreCase(captchaVerifyParam);
        }

        try {
            String ak = settingService.get("aliyun_captcha_access_key_id", nvl(cfg.getAliyunAccessKeyId()));
            String encSk = settingService.get("aliyun_captcha_access_key_secret_enc", "");
            String sk = (encSk != null && !encSk.isBlank()) ? crypto.decrypt(encSk) : nvl(cfg.getAliyunAccessKeySecret());

            // 未单独填写验证码 AK/SK 时，自动复用阿里云短信的 RAM 子账号凭证
            if (ak.isBlank()) {
                ak = settingService.get("aliyun_sms_access_key_id", nvl(props.getSms().getAliyunAccessKeyId()));
            }
            if (sk.isBlank()) {
                String smsEncSk = settingService.get("aliyun_sms_access_key_secret_enc", "");
                sk = (smsEncSk != null && !smsEncSk.isBlank()) ? crypto.decrypt(smsEncSk) : nvl(props.getSms().getAliyunAccessKeySecret());
            }

            String endpoint = settingService.get("aliyun_captcha_endpoint", nvl(cfg.getAliyunEndpoint()));
            String sceneId = settingService.get("aliyun_captcha_scene_id", nvl(cfg.getAliyunSceneId()));

            Config config = new Config()
                    .setAccessKeyId(ak)
                    .setAccessKeySecret(sk)
                    .setEndpoint(endpoint.isBlank() ? "captcha.cn-shanghai.aliyuncs.com" : endpoint);
            Client client = new Client(config);
            VerifyIntelligentCaptchaRequest req = new VerifyIntelligentCaptchaRequest()
                    .setSceneId(sceneId)
                    .setCaptchaVerifyParam(captchaVerifyParam);
            VerifyIntelligentCaptchaResponse resp = client.verifyIntelligentCaptcha(req);
            boolean passed = resp != null && resp.getBody() != null
                    && resp.getBody().getResult() != null
                    && Boolean.TRUE.equals(resp.getBody().getResult().getVerifyResult());
            if (!passed) {
                log.warn("Aliyun Captcha 2.0 failed: code={}",
                        resp != null && resp.getBody() != null && resp.getBody().getResult() != null
                                ? resp.getBody().getResult().getVerifyCode() : "null");
            }
            return passed;
        } catch (Exception e) {
            log.error("Aliyun Captcha 2.0 invocation error", e);
            return false;
        }
    }

    private String nvl(String s) {
        return s == null ? "" : s;
    }
}
