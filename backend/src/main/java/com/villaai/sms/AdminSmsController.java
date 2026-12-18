package com.villaai.sms;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.villaai.audit.AuditLog;
import com.villaai.auth.AuthContext;
import com.villaai.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminSmsController {
    private final AliyunSmsService smsService;
    private final AliyunCaptchaService captchaService;
    private final SysSmsLogMapper smsLogMapper;

    @GetMapping("/captcha/config")
    @PreAuthorize("hasAuthority('sms:manage')")
    public ApiResponse<Map<String, Object>> getCaptchaConfig() {
        return ApiResponse.ok(captchaService.getAdminConfigView());
    }

    @PutMapping("/captcha/config")
    @PreAuthorize("hasAuthority('sms:manage')")
    @AuditLog(module = "CAPTCHA", action = "UPDATE_CAPTCHA_CONFIG", targetType = "SYSTEM_SETTING")
    public ApiResponse<Void> saveCaptchaConfig(@RequestBody Map<String, Object> body) {
        captchaService.saveAdminConfig(body, AuthContext.current().getUserId());
        return ApiResponse.ok();
    }

    @GetMapping("/sms/config")
    @PreAuthorize("hasAuthority('sms:manage')")
    public ApiResponse<Map<String, Object>> getConfig() {
        return ApiResponse.ok(smsService.getConfigView());
    }

    @PutMapping("/sms/config")
    @PreAuthorize("hasAuthority('sms:manage')")
    @AuditLog(module = "SMS", action = "UPDATE_SMS_CONFIG", targetType = "SYSTEM_SETTING")
    public ApiResponse<Void> saveConfig(@RequestBody Map<String, Object> body) {
        smsService.saveConfig(body, AuthContext.current().getUserId());
        return ApiResponse.ok();
    }

    @PostMapping("/sms/test")
    @PreAuthorize("hasAuthority('sms:manage')")
    @AuditLog(module = "SMS", action = "SEND_TEST_SMS")
    public ApiResponse<AliyunSmsService.SmsSendResult> test(@RequestBody Map<String, String> body, HttpServletRequest req) {
        String ip = req.getHeader("X-Real-IP") != null ? req.getHeader("X-Real-IP") : req.getRemoteAddr();
        return ApiResponse.ok(smsService.sendTestSms(AuthContext.current().getUserId(), body.get("phone"), ip));
    }

    @GetMapping("/sms/logs")
    @PreAuthorize("hasAuthority('sms:manage')")
    public ApiResponse<Page<SysSmsLog>> logs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(smsLogMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<SysSmsLog>().orderByDesc(SysSmsLog::getCreatedAt)));
    }
}
