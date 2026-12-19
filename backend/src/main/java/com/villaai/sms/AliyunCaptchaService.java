package com.villaai.sms;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 轻量开源图形验证码服务（纯 SVG 矢量生成，无 AWT/字体环境依赖，跨 Windows/Linux/Docker 零坑）：
 * - 生成 4 位防混淆字母数字（排除 0/O/1/I/l）
 * - Redis 存储 3 分钟有效，校验一次立即删除防止重放
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AliyunCaptchaService {
    private static final String CHARS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String[] COLORS = {"#4F46E5", "#0F766E", "#B45309", "#BE123C", "#1D4ED8", "#6D28D9"};
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TTL_SECONDS = 180;

    private final StringRedisTemplate redis;

    public Map<String, Object> generateImageCaptcha() {
        String captchaId = UUID.randomUUID().toString().replace("-", "");
        StringBuilder code = new StringBuilder(4);
        for (int i = 0; i < 4; i++) {
            code.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
        }
        String codeStr = code.toString();
        redis.opsForValue().set("villa:captcha:img:" + captchaId, codeStr, Duration.ofSeconds(TTL_SECONDS));

        String svg = renderSvg(codeStr);
        String base64 = Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("captchaId", captchaId);
        res.put("imageBase64", "data:image/svg+xml;base64," + base64);
        res.put("expiresInSec", TTL_SECONDS);
        return res;
    }

    /**
     * 校验图形验证码（忽略大小写，校验一次立即销毁防止重放）。
     */
    public boolean verifyImageCaptcha(String captchaId, String captchaCode) {
        if (captchaId == null || captchaId.isBlank() || captchaCode == null || captchaCode.isBlank()) {
            return false;
        }
        String key = "villa:captcha:img:" + captchaId.trim();
        String expected = redis.opsForValue().get(key);
        redis.delete(key);
        if (expected == null || expected.isBlank()) {
            log.warn("Graphic captcha expired or already used: captchaId={}", captchaId);
            return false;
        }
        return expected.equalsIgnoreCase(captchaCode.trim());
    }

    private String renderSvg(String code) {
        StringBuilder sb = new StringBuilder();
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"130\" height=\"42\" viewBox=\"0 0 130 42\">");
        sb.append("<rect width=\"130\" height=\"42\" rx=\"8\" fill=\"#F8FAFC\"/>");

        // 4 条干扰曲线
        for (int i = 0; i < 4; i++) {
            int x1 = RANDOM.nextInt(25);
            int y1 = RANDOM.nextInt(42);
            int cx = 35 + RANDOM.nextInt(60);
            int cy = RANDOM.nextInt(42);
            int x2 = 100 + RANDOM.nextInt(30);
            int y2 = RANDOM.nextInt(42);
            String color = COLORS[RANDOM.nextInt(COLORS.length)];
            sb.append(String.format(
                    "<path d=\"M%d %d Q%d %d %d %d\" stroke=\"%s\" stroke-opacity=\"0.28\" stroke-width=\"1.4\" fill=\"none\"/>",
                    x1, y1, cx, cy, x2, y2, color));
        }

        // 14 个干扰噪点
        for (int i = 0; i < 14; i++) {
            int cx = 6 + RANDOM.nextInt(118);
            int cy = 4 + RANDOM.nextInt(34);
            String color = COLORS[RANDOM.nextInt(COLORS.length)];
            sb.append(String.format("<circle cx=\"%d\" cy=\"%d\" r=\"1.3\" fill=\"%s\" fill-opacity=\"0.35\"/>", cx, cy, color));
        }

        // 4 个随机旋转字符
        for (int i = 0; i < code.length(); i++) {
            int x = 18 + i * 26 + RANDOM.nextInt(5);
            int y = 29 + RANDOM.nextInt(5) - 2;
            int rot = RANDOM.nextInt(31) - 15;
            String color = COLORS[RANDOM.nextInt(COLORS.length)];
            sb.append(String.format(
                    "<text x=\"%d\" y=\"%d\" fill=\"%s\" font-family=\"monospace,sans-serif\" font-size=\"24\" font-weight=\"700\" transform=\"rotate(%d %d %d)\">%c</text>",
                    x, y, color, rot, x, y, code.charAt(i)));
        }

        sb.append("</svg>");
        return sb.toString();
    }
}
