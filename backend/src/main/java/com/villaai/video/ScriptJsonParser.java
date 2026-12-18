package com.villaai.video;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 解析大模型返回的 JSON 脚本，同时自动替换抖音高敏极限词。
 */
public final class ScriptJsonParser {
    private static final Map<String, String> SENSITIVE_REPLACEMENTS = Map.of(
            "全网最低", "极具性价比",
            "第一", "领先",
            "绝对", "非常",
            "百分百", "高标准",
            "最便宜", "超实惠",
            "保证赚钱", "助力高效获客"
    );

    private ScriptJsonParser() {}

    public record Segment(String text, int durationSec) {}

    public record ParsedScript(
            String douyinTitle,
            List<String> hashtags,
            String videoPrompt,
            List<Segment> segments
    ) {
        public String fullSpokenText() {
            StringBuilder sb = new StringBuilder();
            for (Segment s : segments) {
                if (!sb.isEmpty()) sb.append(" ");
                sb.append(s.text());
            }
            return sb.toString();
        }
    }

    public static ParsedScript parse(ObjectMapper mapper, String rawContent, Map<String, String> vars) {
        String cleaned = extractJsonObject(rawContent);
        try {
            JsonNode root = mapper.readTree(cleaned);
            String title = sanitize(root.path("douyin_title").asText(defaultTitle(vars)));
            String videoPrompt = root.path("video_prompt").asText(
                    "Cinematic drone aerial push-in shot of a modern Chinese rural two-story villa, white walls and dark tiles, sunny courtyard, 4K photorealistic architecture");
            List<String> tags = new ArrayList<>();
            if (root.path("hashtags").isArray()) {
                for (JsonNode n : root.path("hashtags")) {
                    String tag = n.asText("").trim();
                    if (!tag.isEmpty()) tags.add(tag.startsWith("#") ? tag : "#" + tag);
                }
            }
            if (tags.isEmpty()) {
                tags.addAll(List.of("#农村自建房", "#乡村别墅", "#新中式别墅"));
            }
            List<Segment> segments = new ArrayList<>();
            if (root.path("segments").isArray()) {
                for (JsonNode s : root.path("segments")) {
                    String text = sanitize(s.path("text").asText("").trim());
                    int dur = Math.max(3, Math.min(12, s.path("durationSec").asInt(5)));
                    if (!text.isEmpty()) segments.add(new Segment(text, dur));
                }
            }
            if (segments.isEmpty()) {
                segments.add(new Segment(sanitize(title), 5));
            }
            return new ParsedScript(title, tags, videoPrompt, segments);
        } catch (Exception e) {
            String fallbackTitle = defaultTitle(vars);
            String body = sanitize(rawContent != null && !rawContent.isBlank()
                    ? rawContent.replaceAll("[\\r\\n]+", " ").substring(0, Math.min(140, rawContent.length()))
                    : fallbackTitle);
            return new ParsedScript(
                    fallbackTitle,
                    List.of("#农村自建房", "#乡村别墅", "#新中式别墅"),
                    "Cinematic aerial drone shot moving toward a rural Chinese villa, sunny daylight, realistic architecture, 4K",
                    List.of(new Segment(body, 6))
            );
        }
    }

    public static String sanitize(String input) {
        if (input == null) return "";
        String out = input;
        for (Map.Entry<String, String> e : SENSITIVE_REPLACEMENTS.entrySet()) {
            out = out.replace(e.getKey(), e.getValue());
        }
        return out;
    }

    private static String extractJsonObject(String raw) {
        if (raw == null) return "{}";
        String s = raw.trim();
        int first = s.indexOf('{');
        int last = s.lastIndexOf('}');
        if (first >= 0 && last > first) {
            return s.substring(first, last + 1);
        }
        return s;
    }

    private static String defaultTitle(Map<String, String> vars) {
        String region = vars != null ? vars.getOrDefault("地区", "老家") : "老家";
        String layout = vars != null ? vars.getOrDefault("户型", "120平二层新中式") : "120平二层新中式";
        String cost = vars != null ? vars.getOrDefault("造价", "35万") : "35万";
        return region + "花" + cost + "盖这套" + layout + "别墅，评论区扣1发全套图纸报价！";
    }
}
