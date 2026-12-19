-- 仅内置模板默认优先 AI，不写死某家厂商或虚构视频模型 ID。
UPDATE prompt_template
SET engine_type = 'AI_VIDEO_API',
    system_prompt = CONCAT(SUBSTRING_INDEX(system_prompt, '只返回合法 JSON', 1),
        '采用静态建筑设计图纸，禁止动画和运镜。按本次任务要求的图板数量逐张编写普通话解说和对应的简体中文字幕。只返回 JSON，包含 douyin_title、hashtags、video_prompt 和 segments，每段含 text 与 durationSec。')
WHERE id BETWEEN 3000000000000000101 AND 3000000000000000110 AND template_code LIKE 'tpl_home_%';
