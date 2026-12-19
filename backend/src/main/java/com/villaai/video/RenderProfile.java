package com.villaai.video;

import com.villaai.config.AppProperties;
import com.villaai.common.BusinessException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

/** 画质由服务端决定，报价和任务共用同一套档位。 */
public enum RenderProfile {
    BASIC("轻量", 720, 24, 25, 3),
    STANDARD("标准", 1080, 30, 22, 5),
    PREMIUM("精细", 1080, 30, 17, 7);

    final String label;
    final int width, height, fps, crf, shots;

    RenderProfile(String label, int width, int fps, int crf, int shots) {
        this.label = label;
        this.width = width;
        this.height = width * 16 / 9;
        this.fps = fps;
        this.crf = crf;
        this.shots = shots;
    }

    public static RenderProfile parse(String code) {
        if (code == null) return STANDARD;
        try { return valueOf(code); }
        catch (IllegalArgumentException e) { throw new BusinessException("无效的生成复杂度"); }
    }

    public record Option(String code, String label, int width, int fps, int shots, BigDecimal feeCny, List<String> sheets) {}

    public static List<Option> options(AppProperties.Video config) {
        BigDecimal[] fees = {config.getRenderBasicCny(), config.getRenderStandardCny(), config.getRenderPremiumCny()};
        for (int i = 0; i < fees.length; i++) {
            if (fees[i].signum() < 0 || fees[i].scale() > 6 || fees[i].compareTo(new BigDecimal("99999")) > 0
                    || (i > 0 && fees[i].compareTo(fees[i-1]) <= 0)) {
                throw new BusinessException("渲染单价须非负、按档递增且最多六位小数");
            }
        }
        return Arrays.stream(values()).map(q -> new Option(q.name(), q.label, q.width, q.fps, q.shots, fees[q.ordinal()], ArchitecturalStyle.SHEETS.subList(0, q.shots))).toList();
    }
}
