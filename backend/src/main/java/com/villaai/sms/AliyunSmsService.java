package com.villaai.sms;

import com.aliyun.dysmsapi20170525.Client;
import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;
import com.aliyun.teaopenapi.models.Config;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.common.AesGcmCrypto;
import com.villaai.common.BusinessException;
import com.villaai.config.AppProperties;
import com.villaai.system.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AliyunSmsService {
    private static final BigDecimal SMS_UNIT_COST = new BigDecimal("0.045000");
    private final AppProperties props;
    private final SystemSettingService settingService;
    private final AesGcmCrypto crypto;
    private final StringRedisTemplate redis;
    private final SysSmsLogMapper smsLogMapper;
    private final ObjectMapper objectMapper;
    private final SecureRandom random = new SecureRandom();

    public record SmsSendResult(boolean success, String bizId, String requestId, String debugCode, String error) {}

    /**
     * 发送 6 位登录验证码（含 60s 冷却 + 单手机号日限 + 单 IP 日限）。
     */
    public SmsSendResult sendLoginCode(String phone, String clientIp) {
        validateRateLimit(phone, clientIp);

        String code = String.format("%06d", random.nextInt(1_000_000));
        String codeKey = "villa:sms:code:login:" + phone;
        redis.opsForValue().set(codeKey, code + ":0", Duration.ofMinutes(5));
        redis.opsForValue().set("villa:sms:cooldown:" + phone, "1", Duration.ofSeconds(60));

        String tpl = settingService.get("aliyun_sms_tpl_login", props.getSms().getAliyunTplLogin());
        Map<String, String> params = Map.of("code", code);
        Map<String, String> maskedParams = Map.of("code", "******");

        SmsSendResult res = dispatchSms(null, phone, "LOGIN_CODE", tpl, params, maskedParams, clientIp);
        if (!res.success()) {
            throw new BusinessException("短信发送失败：" + res.error());
        }
        return new SmsSendResult(true, res.bizId(), res.requestId(),
                isMockMode() ? code : null, null);
    }

    /**
     * 校验 6 位登录短信验证码（错 5 次立即作废）。
     */
    public void verifyLoginCode(String phone, String inputCode) {
        String codeKey = "villa:sms:code:login:" + phone;
        String stored = redis.opsForValue().get(codeKey);
        if (stored == null) {
            throw new BusinessException("验证码已过期或未发送，请重新获取");
        }
        String[] parts = stored.split(":");
        String expected = parts[0];
        int failCount = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;

        if (!expected.equals(inputCode)) {
            failCount++;
            if (failCount >= 5) {
                redis.delete(codeKey);
                throw new BusinessException("验证码错误次数过多，已作废，请重新获取");
            }
            Long ttl = redis.getExpire(codeKey);
            redis.opsForValue().set(codeKey, expected + ":" + failCount,
                    Duration.ofSeconds(ttl != null && ttl > 0 ? ttl : 180));
            throw new BusinessException("短信验证码错误（剩余 " + (5 - failCount) + " 次机会）");
        }
        redis.delete(codeKey);
    }

    @Async
    public void notifyBatchVideoCompleted(Long userId, String phone, int count, int retentionHours) {
        if (phone == null || phone.isBlank() || !settingService.getBoolean("sms_notify_video_done", true)) {
            return;
        }
        String tpl = settingService.get("aliyun_sms_tpl_video_done", props.getSms().getAliyunTplVideoDone());
        Map<String, String> params = Map.of("count", String.valueOf(count), "hours", String.valueOf(retentionHours));
        dispatchSms(userId, phone, "VIDEO_BATCH_DONE", tpl, params, params, "system");
    }

    @Async
    public void notifyRechargeSuccess(Long userId, String phone, BigDecimal amount, BigDecimal balance) {
        if (phone == null || phone.isBlank() || !settingService.getBoolean("sms_notify_recharge", true)) {
            return;
        }
        String tpl = settingService.get("aliyun_sms_tpl_recharge", props.getSms().getAliyunTplRecharge());
        Map<String, String> params = Map.of(
                "amount", amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(),
                "balance", balance.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
        );
        dispatchSms(userId, phone, "RECHARGE_OK", tpl, params, params, "system");
    }

    @Async
    public void notifyLowBalance(Long userId, String phone, BigDecimal balance) {
        if (phone == null || phone.isBlank() || !settingService.getBoolean("sms_notify_low_balance", true)) {
            return;
        }
        String dedupKey = "villa:sms:lowbal:" + userId;
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(dedupKey, "1", Duration.ofHours(24)))) {
            return;
        }
        String tpl = settingService.get("aliyun_sms_tpl_low_balance", props.getSms().getAliyunTplLowBalance());
        Map<String, String> params = Map.of("balance", balance.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
        dispatchSms(userId, phone, "LOW_BALANCE", tpl, params, params, "system");
    }

    public SmsSendResult sendTestSms(Long operatorId, String phone, String clientIp) {
        String tpl = settingService.get("aliyun_sms_tpl_login", props.getSms().getAliyunTplLogin());
        Map<String, String> params = Map.of("code", "888888");
        return dispatchSms(operatorId, phone, "TEST", tpl, params, params, clientIp);
    }

    private void validateRateLimit(String phone, String clientIp) {
        if (Boolean.TRUE.equals(redis.hasKey("villa:sms:cooldown:" + phone))) {
            throw BusinessException.tooManyRequests("操作过于频繁，请 60 秒后再试");
        }
        String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String phoneDayKey = "villa:sms:limit:phone:" + phone + ":" + day;
        Long phoneCnt = redis.opsForValue().increment(phoneDayKey);
        if (phoneCnt != null && phoneCnt == 1L) redis.expire(phoneDayKey, Duration.ofHours(24));
        if (phoneCnt != null && phoneCnt > props.getSms().getDailyLimitPerPhone()) {
            throw BusinessException.tooManyRequests("该手机号今日获取验证码已达上限");
        }

        if (clientIp != null && !clientIp.isBlank()) {
            String ipDayKey = "villa:sms:limit:ip:" + clientIp + ":" + day;
            Long ipCnt = redis.opsForValue().increment(ipDayKey);
            if (ipCnt != null && ipCnt == 1L) redis.expire(ipDayKey, Duration.ofHours(24));
            if (ipCnt != null && ipCnt > props.getSms().getDailyLimitPerIp()) {
                throw BusinessException.tooManyRequests("当前网络请求短信次数已达今日上限");
            }
        }
    }

    private boolean isMockMode() {
        String provider = settingService.get("sms_provider", props.getSms().getProvider());
        return !"aliyun".equalsIgnoreCase(provider);
    }

    private SmsSendResult dispatchSms(Long userId, String phone, String scene, String templateCode,
                                      Map<String, String> params, Map<String, String> logParams, String clientIp) {
        String signName = settingService.get("aliyun_sms_sign_name", props.getSms().getAliyunSignName());
        boolean mock = isMockMode();
        SysSmsLog entry = new SysSmsLog();
        entry.setUserId(userId);
        entry.setPhone(phone);
        entry.setScene(scene);
        entry.setProvider(mock ? "MOCK" : "ALIYUN");
        entry.setSignName(signName);
        entry.setTemplateCode(templateCode);
        try {
            entry.setTemplateParams(objectMapper.writeValueAsString(logParams));
        } catch (Exception ignored) {}
        entry.setClientIp(clientIp);
        entry.setCreatedAt(LocalDateTime.now());

        if (mock) {
            log.info("[MOCK SMS] phone={}, scene={}, sign={}, tpl={}, params={}", phone, scene, signName, templateCode, params);
            entry.setStatus("SUCCESS");
            entry.setAliyunBizId("MOCK-BIZ-" + System.currentTimeMillis());
            entry.setAliyunReqId("MOCK-REQ-" + System.currentTimeMillis());
            entry.setCostCny(BigDecimal.ZERO);
            smsLogMapper.insert(entry);
            return new SmsSendResult(true, entry.getAliyunBizId(), entry.getAliyunReqId(), null, null);
        }

        try {
            String ak = settingService.get("aliyun_sms_access_key_id", props.getSms().getAliyunAccessKeyId());
            String encSk = settingService.get("aliyun_sms_access_key_secret_enc", "");
            String sk = (encSk != null && !encSk.isBlank())
                    ? crypto.decrypt(encSk)
                    : props.getSms().getAliyunAccessKeySecret();

            Config config = new Config()
                    .setAccessKeyId(ak)
                    .setAccessKeySecret(sk)
                    .setEndpoint("dysmsapi.aliyuncs.com");
            Client client = new Client(config);
            SendSmsRequest req = new SendSmsRequest()
                    .setPhoneNumbers(phone)
                    .setSignName(signName)
                    .setTemplateCode(templateCode)
                    .setTemplateParam(objectMapper.writeValueAsString(params));
            SendSmsResponse resp = client.sendSms(req);
            String code = resp.getBody() != null ? resp.getBody().getCode() : "ERR";
            boolean ok = "OK".equalsIgnoreCase(code);
            entry.setAliyunBizId(resp.getBody() != null ? resp.getBody().getBizId() : null);
            entry.setAliyunReqId(resp.getBody() != null ? resp.getBody().getRequestId() : null);
            entry.setStatus(ok ? "SUCCESS" : "FAILED");
            entry.setCostCny(ok ? SMS_UNIT_COST : BigDecimal.ZERO);
            entry.setErrorMessage(ok ? null : (code + ": " + (resp.getBody() != null ? resp.getBody().getMessage() : "unknown")));
            smsLogMapper.insert(entry);
            return new SmsSendResult(ok, entry.getAliyunBizId(), entry.getAliyunReqId(), null, entry.getErrorMessage());
        } catch (Exception e) {
            log.error("Aliyun SMS send error", e);
            entry.setStatus("FAILED");
            entry.setCostCny(BigDecimal.ZERO);
            entry.setErrorMessage(e.getMessage());
            smsLogMapper.insert(entry);
            return new SmsSendResult(false, null, null, null, e.getMessage());
        }
    }

    public Map<String, Object> getConfigView() {
        Map<String, Object> res = new LinkedHashMap<>();
        String encSk = settingService.get("aliyun_sms_access_key_secret_enc", "");
        String rawSk = (encSk != null && !encSk.isBlank()) ? crypto.decrypt(encSk) : props.getSms().getAliyunAccessKeySecret();
        res.put("provider", settingService.get("sms_provider", props.getSms().getProvider()));
        res.put("accessKeyId", settingService.get("aliyun_sms_access_key_id", props.getSms().getAliyunAccessKeyId()));
        res.put("accessKeySecretMasked", AesGcmCrypto.maskSecret(rawSk));
        res.put("signName", settingService.get("aliyun_sms_sign_name", props.getSms().getAliyunSignName()));
        res.put("tplLogin", settingService.get("aliyun_sms_tpl_login", props.getSms().getAliyunTplLogin()));
        res.put("tplVideoDone", settingService.get("aliyun_sms_tpl_video_done", props.getSms().getAliyunTplVideoDone()));
        res.put("tplRecharge", settingService.get("aliyun_sms_tpl_recharge", props.getSms().getAliyunTplRecharge()));
        res.put("tplLowBalance", settingService.get("aliyun_sms_tpl_low_balance", props.getSms().getAliyunTplLowBalance()));
        res.put("notifyVideoDone", settingService.getBoolean("sms_notify_video_done", true));
        res.put("notifyRecharge", settingService.getBoolean("sms_notify_recharge", true));
        res.put("notifyLowBalance", settingService.getBoolean("sms_notify_low_balance", true));
        res.put("allowSmsAutoRegister", settingService.getBoolean("allow_sms_auto_register", props.getSms().isAllowAutoRegister()));
        return res;
    }

    public void saveConfig(Map<String, Object> body, Long operatorId) {
        if (body.get("provider") != null) settingService.set("sms_provider", String.valueOf(body.get("provider")), "短信通道模式", operatorId);
        if (body.get("accessKeyId") != null) settingService.set("aliyun_sms_access_key_id", String.valueOf(body.get("accessKeyId")), "阿里云短信AK", operatorId);
        if (body.get("accessKeySecret") != null && !String.valueOf(body.get("accessKeySecret")).isBlank()) {
            settingService.set("aliyun_sms_access_key_secret_enc", crypto.encrypt(String.valueOf(body.get("accessKeySecret"))), "阿里云短信SK密文", operatorId);
        }
        if (body.get("signName") != null) settingService.set("aliyun_sms_sign_name", String.valueOf(body.get("signName")), "短信签名", operatorId);
        if (body.get("tplLogin") != null) settingService.set("aliyun_sms_tpl_login", String.valueOf(body.get("tplLogin")), "登录验证码模板", operatorId);
        if (body.get("tplVideoDone") != null) settingService.set("aliyun_sms_tpl_video_done", String.valueOf(body.get("tplVideoDone")), "视频完成模板", operatorId);
        if (body.get("tplRecharge") != null) settingService.set("aliyun_sms_tpl_recharge", String.valueOf(body.get("tplRecharge")), "充值模板", operatorId);
        if (body.get("tplLowBalance") != null) settingService.set("aliyun_sms_tpl_low_balance", String.valueOf(body.get("tplLowBalance")), "低余额模板", operatorId);
        if (body.get("notifyVideoDone") != null) settingService.set("sms_notify_video_done", String.valueOf(body.get("notifyVideoDone")), null, operatorId);
        if (body.get("notifyRecharge") != null) settingService.set("sms_notify_recharge", String.valueOf(body.get("notifyRecharge")), null, operatorId);
        if (body.get("notifyLowBalance") != null) settingService.set("sms_notify_low_balance", String.valueOf(body.get("notifyLowBalance")), null, operatorId);
        if (body.get("allowSmsAutoRegister") != null) settingService.set("allow_sms_auto_register", String.valueOf(body.get("allowSmsAutoRegister")), null, operatorId);
    }
}
