package com.villaai.video;

import java.util.List;

/** 所有模板共用的画面约束，独立于可编辑的业务提示词。 */
public final class ArchitecturalStyle {
    private ArchitecturalStyle() {}

    public static final String RULE = "采用专业建筑设计图纸风格，浅色图纸、黑灰线稿、轴网、尺寸标注和图签。"
            + "静态正投影，图板之间直接切换，禁止动画、卡通、推拉摇移、航拍、三维漫游或动态绘制。"
            + "按方案示意讲解，不虚构尺寸、施工细节或现场实拍。";

    public static final List<String> SHEETS = List.of("正立面图", "首层平面图", "建筑剖面图", "侧立面图", "屋顶平面图", "入户局部图", "功能分区图");

    public static String storyboard(int count) {
        return "本次严格按以下顺序生成" + count + "张图纸：" + String.join("、", SHEETS.subList(0, count))
                + "。输出 JSON 包含 douyin_title、hashtags、video_prompt（同一建筑的外观、层数、面宽、进深，不含镜头指令）、segments。"
                + "segments 必须正好" + count + "段，每段对应一张图，durationSec 为5，text 是一句12至18字的普通话解说，也用作中文字幕。";
    }

    public static String nativePrompt(String subject, int index, String speech) {
        return subject + "\n" + RULE + "\n本段只展示一张" + SHEETS.get(index) + "，竖屏9:16，底部留出字幕区。"
                + "必须原生生成清晰的普通话人声旁白，5秒内逐字念完以下解说，不要音乐、环境音或额外台词。"
                + "字幕由系统按原文统一烧录，请勿重复绘制字幕。旁白原文：「" + speech + "」";
    }

    public static String script(String prompt) {
        return prompt + "\n【全局画面规则，优先于模板中的画面要求】" + RULE
                + "只返回模板约定的 JSON。口播要适合静态图纸讲解，不读出制图指令。";
    }
}
