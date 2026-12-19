package com.villaai.auth;

import com.villaai.common.ApiResponse;
import com.villaai.sms.AliyunCaptchaService;
import com.villaai.sms.AliyunSmsService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;
    private final AliyunCaptchaService captchaService;
    private final AliyunSmsService smsService;

    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@Valid @RequestBody PasswordLoginReq req, HttpServletRequest httpReq) {
        return ApiResponse.ok(authService.loginByPassword(
                req.getUsername().trim(), req.getPassword(), req.getExpectedRole(), req.isRememberMe(), resolveIp(httpReq)));
    }

    @GetMapping("/captcha/image")
    public ApiResponse<Map<String, Object>> captchaImage() {
        return ApiResponse.ok(captchaService.generateImageCaptcha());
    }

    /**
     * 校验开源图形验证码通过后发送登录短信验证码（一次性防重放）。
     */
    @PostMapping("/sms/send")
    public ApiResponse<Map<String, Object>> sendSms(@Valid @RequestBody SendSmsReq req, HttpServletRequest httpReq) {
        Map<String, Object> result = new LinkedHashMap<>();
        boolean captchaOk = captchaService.verifyImageCaptcha(req.getCaptchaId(), req.getCaptchaCode());
        if (!captchaOk) {
            result.put("captchaResult", false);
            result.put("bizResult", false);
            result.put("message", "图形验证码错误或已过期，请点击图片刷新后重试");
            return ApiResponse.ok(result);
        }

        AliyunSmsService.SmsSendResult smsRes = smsService.sendLoginCode(req.getPhone().trim(), resolveIp(httpReq));
        result.put("captchaResult", true);
        result.put("bizResult", smsRes.success());
        result.put("cooldownSec", 60);
        if (smsRes.debugCode() != null) {
            result.put("debugCode", smsRes.debugCode());
        }
        return ApiResponse.ok(result);
    }

    @PostMapping("/login-sms")
    public ApiResponse<Map<String, Object>> loginSms(@Valid @RequestBody SmsLoginReq req, HttpServletRequest httpReq) {
        return ApiResponse.ok(authService.loginBySms(
                req.getPhone().trim(), req.getCode().trim(), req.getExpectedRole(), req.isRememberMe(), resolveIp(httpReq)));
    }

    @PostMapping("/refresh")
    public ApiResponse<Map<String, Object>> refresh(@RequestBody Map<String, String> body) {
        return ApiResponse.ok(authService.refresh(body.get("refreshToken")));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout() {
        authService.logout(AuthContext.current());
        return ApiResponse.ok();
    }

    @GetMapping("/me")
    public ApiResponse<Map<String, Object>> me() {
        return ApiResponse.ok(authService.getCurrentUserProfile(AuthContext.current().getUserId()));
    }

    private String resolveIp(HttpServletRequest req) {
        String ip = req.getHeader("X-Real-IP");
        if (ip == null || ip.isBlank()) ip = req.getHeader("X-Forwarded-For");
        if (ip != null && ip.contains(",")) ip = ip.split(",")[0].trim();
        return (ip == null || ip.isBlank()) ? req.getRemoteAddr() : ip;
    }

    @Data
    public static class PasswordLoginReq {
        @NotBlank(message = "请输入账号或手机号")
        private String username;
        @NotBlank(message = "请输入密码")
        private String password;
        private String expectedRole = "USER";
        private boolean rememberMe = true;
    }

    @Data
    public static class SendSmsReq {
        @NotBlank(message = "请输入手机号")
        private String phone;
        @NotBlank(message = "请先获取图形验证码")
        private String captchaId;
        @NotBlank(message = "请输入图形验证码")
        private String captchaCode;
    }

    @Data
    public static class SmsLoginReq {
        @NotBlank(message = "请输入手机号")
        private String phone;
        @NotBlank(message = "请输入6位短信验证码")
        private String code;
        private String expectedRole = "USER";
        private boolean rememberMe = true;
    }
}
