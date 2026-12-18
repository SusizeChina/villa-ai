-- ==============================================================================
-- V2: 初始化 RBAC 角色与权限点、7 大 AI 厂商（含 Sub2API 及官方申请链接）、模型单价、
--     4 套乡村别墅预置提示词模板及全局系统参数
-- ==============================================================================

-- 1. 内置角色
INSERT INTO sys_role (id, role_code, role_name, description, is_system, status) VALUES
(1000000000000000001, 'ADMIN', '系统管理员', '拥有模型配置、提示词管理、代理与钱包管理、统计报表与审计全权限', 1, 1),
(1000000000000000002, 'USER',  '普通用户/代理商', '上传素材、选择预置提示词生成并下载临时成片、查看个人账单', 1, 1);

-- 2. 细粒度权限点
INSERT INTO sys_permission (id, perm_code, perm_name, perm_type, sort_order) VALUES
(1100000000000000001, 'studio:use',       '使用AI视频工作台',       'API', 10),
(1100000000000000002, 'provider:read',    '查看AI厂商配置',         'API', 20),
(1100000000000000003, 'provider:write',   '修改AI厂商与密钥配置',   'API', 21),
(1100000000000000004, 'prompt:read',      '查看预置提示词模板',     'API', 30),
(1100000000000000005, 'prompt:write',     '管理预置提示词模板',     'API', 31),
(1100000000000000006, 'analytics:read',   '查看Token与费用看板',    'API', 40),
(1100000000000000007, 'user:read',        '查看用户与钱包列表',     'API', 50),
(1100000000000000008, 'user:write',       '管理用户与钱包充值',     'API', 51),
(1100000000000000009, 'rbac:manage',      '管理RBAC角色与权限',     'API', 52),
(1100000000000000010, 'storage:manage',   '管理临时文件与清理',     'API', 60),
(1100000000000000011, 'sms:manage',       '管理阿里云短信与日志',   'API', 70),
(1100000000000000012, 'audit:read',       '查看管理员操作审计日志', 'API', 80);

-- ADMIN 拥有全部 12 项权限
INSERT INTO sys_role_permission (id, role_id, permission_id) VALUES
(1200000000000000001, 1000000000000000001, 1100000000000000001),
(1200000000000000002, 1000000000000000001, 1100000000000000002),
(1200000000000000003, 1000000000000000001, 1100000000000000003),
(1200000000000000004, 1000000000000000001, 1100000000000000004),
(1200000000000000005, 1000000000000000001, 1100000000000000005),
(1200000000000000006, 1000000000000000001, 1100000000000000006),
(1200000000000000007, 1000000000000000001, 1100000000000000007),
(1200000000000000008, 1000000000000000001, 1100000000000000008),
(1200000000000000009, 1000000000000000001, 1100000000000000009),
(1200000000000000010, 1000000000000000001, 1100000000000000010),
(1200000000000000011, 1000000000000000001, 1100000000000000011),
(1200000000000000012, 1000000000000000001, 1100000000000000012),
-- USER 拥有工作台权限
(1200000000000000013, 1000000000000000002, 1100000000000000001);

-- 3. 预置 7 大 AI 厂商（含官方快捷申请 API Key 入口与 Sub2API 通用接口）
INSERT INTO ai_provider (id, provider_code, display_name, category, protocol, base_url, apply_key_url, enabled, sort_order) VALUES
(2000000000000000001, 'doubao',   '火山方舟 · 豆包 (Doubao)', 'DOMESTIC',   'OPENAI_COMPAT', 'https://ark.cn-beijing.volces.com/api/v3',             'https://console.volcengine.com/ark/region:ark+cn-beijing/apiKey', 1, 10),
(2000000000000000002, 'deepseek', 'DeepSeek 深度求索',         'DOMESTIC',   'OPENAI_COMPAT', 'https://api.deepseek.com/v1',                          'https://platform.deepseek.com/api_keys',                          1, 20),
(2000000000000000003, 'qwen',     '阿里云百炼 · 通义千问',     'DOMESTIC',   'OPENAI_COMPAT', 'https://dashscope.aliyuncs.com/compatible-mode/v1',    'https://bailian.console.aliyun.com/?apiKey=1',                    1, 30),
(2000000000000000004, 'sub2api',  'Sub2API 通用聚合接口',      'AGGREGATOR', 'OPENAI_COMPAT', 'https://api.sub2api.com/v1',                           'https://sub2api.com',                                             1, 40),
(2000000000000000005, 'openai',   'OpenAI (GPT / Sora)',       'OVERSEAS',   'OPENAI_COMPAT', 'https://api.openai.com/v1',                            'https://platform.openai.com/api-keys',                            0, 50),
(2000000000000000006, 'claude',   'Anthropic (Claude)',        'OVERSEAS',   'ANTHROPIC',     'https://api.anthropic.com/v1',                         'https://console.anthropic.com/settings/keys',                     0, 60),
(2000000000000000007, 'gemini',   'Google (Gemini / Veo)',     'OVERSEAS',   'GEMINI',        'https://generativelanguage.googleapis.com/v1beta',     'https://aistudio.google.com/app/apikey',                          0, 70);

-- 4. 预置模型与参考单价（人民币）
INSERT INTO ai_model (id, provider_id, model_code, display_name, capability, billing_unit, input_price_cny, output_price_cny, unit_price_cny, display_multiplier, enabled) VALUES
(2100000000000000001, 2000000000000000001, 'doubao-1-5-pro-32k',      '豆包 1.5 Pro',           'TEXT_LLM',  'PER_1M_TOKENS', 0.800000,  2.000000, 0.000000, 1.50, 1),
(2100000000000000002, 2000000000000000001, 'doubao-seedance-1-0-pro', '豆包 Seedance 图生视频',  'VIDEO_GEN', 'PER_VIDEO',     0.000000,  0.000000, 1.500000, 1.20, 1),
(2100000000000000003, 2000000000000000002, 'deepseek-chat',           'DeepSeek-V3',            'TEXT_LLM',  'PER_1M_TOKENS', 2.000000,  8.000000, 0.000000, 1.50, 1),
(2100000000000000004, 2000000000000000002, 'deepseek-reasoner',       'DeepSeek-R1 深度思考',    'TEXT_LLM',  'PER_1M_TOKENS', 4.000000, 16.000000, 0.000000, 1.50, 1),
(2100000000000000005, 2000000000000000003, 'qwen-max',                '通义千问 Max',            'TEXT_LLM',  'PER_1M_TOKENS', 2.400000,  9.600000, 0.000000, 1.50, 1),
(2100000000000000006, 2000000000000000003, 'wanx2.1-i2v-turbo',       '通义万相 2.1 图生视频',   'VIDEO_GEN', 'PER_VIDEO',     0.000000,  0.000000, 1.200000, 1.30, 1),
(2100000000000000007, 2000000000000000004, 'gpt-4o',                  'Sub2API · GPT-4o',       'TEXT_LLM',  'PER_1M_TOKENS', 14.000000, 56.000000, 0.000000, 1.50, 1),
(2100000000000000008, 2000000000000000004, 'claude-sonnet-4-20250514','Sub2API · Claude Sonnet 4','TEXT_LLM', 'PER_1M_TOKENS', 21.000000, 105.000000, 0.000000, 1.50, 1),
(2100000000000000009, 2000000000000000004, 'gemini-2.5-pro',          'Sub2API · Gemini 2.5 Pro','TEXT_LLM', 'PER_1M_TOKENS', 9.000000, 72.000000, 0.000000, 1.50, 1),
(2100000000000000010, 2000000000000000005, 'gpt-4.1',                 'OpenAI GPT-4.1',         'TEXT_LLM',  'PER_1M_TOKENS', 14.500000, 58.000000, 0.000000, 1.50, 1),
(2100000000000000011, 2000000000000000005, 'sora-2',                  'OpenAI Sora 2 视频',     'VIDEO_GEN', 'PER_VIDEO',     0.000000,  0.000000, 3.600000, 1.20, 1),
(2100000000000000012, 2000000000000000006, 'claude-sonnet-4-20250514','Anthropic Claude Sonnet 4','TEXT_LLM','PER_1M_TOKENS', 21.750000, 108.750000, 0.000000, 1.50, 1),
(2100000000000000013, 2000000000000000007, 'gemini-2.5-pro',          'Google Gemini 2.5 Pro',  'TEXT_LLM',  'PER_1M_TOKENS', 9.060000, 72.500000, 0.000000, 1.50, 1);

-- 5. 预置 4 套乡村别墅行业提示词模板（涵盖引擎 A 混剪去重 与 引擎 B 图生视频）
INSERT INTO prompt_template (
    id, template_code, name, description, engine_type, llm_model_id, video_model_id, tts_voice_code,
    system_prompt, variables_schema, render_config_json, estimated_cost_cny, status, usage_count, created_by
) VALUES
(
    3000000000000000001, 'tpl_villa_cost_01', '新中式别墅造价科普',
    '黄金3秒报价钩子 + 实拍卡点解说 + 评论区扣1领图纸，最适合矩阵日更起号',
    'FFMPEG_MASHUP', 2100000000000000003, NULL, 'zh-CN-YunxiNeural',
    '# 角色设定\n你是拥有200万粉丝的乡村别墅建设抖音爆款编导，擅长用接地气、强信任感的口播打造高留资短视频。\n# 输入变量\n- 目标地区：{{地区}}\n- 户型面积：{{户型}}\n- 参考造价：{{造价}}\n# 要求\n1. 前3秒抛出反常识造价钩子，直接点名{{地区}}与{{造价}}；\n2. 全篇口播120~160字（适配35~45秒），严禁出现“全网最低/绝对/第一”等抖音极限词；\n3. 严格输出 JSON：{"douyin_title":"...","hashtags":["#农村自建房","#乡村别墅","#新中式"],"segments":[{"text":"...","durationSec":5}]}',
    '[{"key":"地区","label":"地区","placeholder":"如：湖南长沙","defaultValue":"湖南长沙","required":false},{"key":"户型","label":"户型面积","placeholder":"如：二层 120㎡","defaultValue":"二层 120㎡","required":false},{"key":"造价","label":"参考造价","placeholder":"如：35万毛坯","defaultValue":"35万毛坯","required":false}]',
    '{"width":1080,"height":1920,"fps":30,"subtitleStyle":"yellow_outline","dedupDefault":true}',
    0.110000, 'PUBLISHED', 342, 1000000000000000001
),
(
    3000000000000000002, 'tpl_villa_pitfall_02', '农村自建房避坑指南',
    '施工痛点切入 + 工地实拍细节对比 + 私信发施工报价表，转化精准建房客户',
    'FFMPEG_MASHUP', 2100000000000000001, NULL, 'zh-CN-YunjianNeural',
    '# 角色设定\n你是专注农村自建房15年的总工程师，擅长一针见血讲清回乡盖房避坑细节。\n# 变量\n地区：{{地区}} | 户型：{{户型}} | 造价：{{造价}}\n# 要求\n1. 开头用“回{{地区}}盖房千万别踩这3个坑”抓停留；\n2. 结合{{户型}}与{{造价}}给出透明省钱建议；\n3. 严格输出 JSON：{"douyin_title":"...","hashtags":["#自建房避坑","#农村盖房","#乡村别墅"],"segments":[{"text":"...","durationSec":5}]}',
    '[{"key":"地区","label":"地区","placeholder":"如：四川成都","defaultValue":"四川成都","required":false},{"key":"户型","label":"户型面积","placeholder":"如：二层 130㎡","defaultValue":"二层 130㎡","required":false},{"key":"造价","label":"参考造价","placeholder":"如：38万全包","defaultValue":"38万全包","required":false}]',
    '{"width":1080,"height":1920,"fps":30,"subtitleStyle":"white_box","dedupDefault":true}',
    0.090000, 'PUBLISHED', 218, 1000000000000000001
),
(
    3000000000000000003, 'tpl_villa_i2v_03', '静态效果图 AI 航拍运镜',
    '直调视频大模型（豆包 Seedance / 万相），让静态别墅效果图动起来变成5秒航拍大片',
    'AI_VIDEO_API', 2100000000000000001, 2100000000000000002, NULL,
    '# 任务\n根据用户提供的乡村别墅外观效果图与参数（地区：{{地区}}，户型：{{户型}}，造价：{{造价}}），生成一段电影级写实航拍视频提示词(video_prompt)以及配套抖音发布文案。\n严格输出 JSON：{"video_prompt":"航拍无人机缓慢向前推进并微微环绕拍摄一座位于中国乡村的精致新中式二层别墅，白墙黛瓦，阳光明媚，院落绿植微风摇曳，建筑结构稳固写实，电影级4K光影","douyin_title":"...","hashtags":["#新中式别墅","#农村自建房","#别墅设计"],"segments":[{"text":"...","durationSec":5}]}',
    '[{"key":"地区","label":"地区","placeholder":"如：浙江杭州","defaultValue":"浙江杭州","required":false},{"key":"户型","label":"户型面积","placeholder":"如：新中式三层 150㎡","defaultValue":"新中式三层 150㎡","required":false},{"key":"造价","label":"参考造价","placeholder":"如：48万精装","defaultValue":"48万精装","required":false}]',
    '{"width":1080,"height":1920,"durationSec":5,"ratio":"9:16","dedupDefault":true}',
    1.800000, 'PUBLISHED', 89, 1000000000000000001
),
(
    3000000000000000004, 'tpl_villa_emotion_04', '回乡建房情怀口播',
    '温暖走心叙事 + 父母养老共鸣钩子，极易引发同城老乡评论互动与转发',
    'FFMPEG_MASHUP', 2100000000000000005, NULL, 'zh-CN-XiaoxiaoNeural',
    '# 角色设定\n你是擅长情感共鸣的乡村别墅短视频策划师，以温暖真诚的口吻讲述在外打拼回乡建房给父母养老的故事。\n# 变量\n地区：{{地区}} | 户型：{{户型}} | 造价：{{造价}}\n# 要求\n严格输出 JSON：{"douyin_title":"...","hashtags":["#回乡建房","#农村别墅","#给父母盖房"],"segments":[{"text":"...","durationSec":5}]}',
    '[{"key":"地区","label":"地区","placeholder":"如：广东清远","defaultValue":"广东清远","required":false},{"key":"户型","label":"户型面积","placeholder":"如：二层带院子 125㎡","defaultValue":"二层带院子 125㎡","required":false},{"key":"造价","label":"参考造价","placeholder":"如：36万","defaultValue":"36万","required":false}]',
    '{"width":1080,"height":1920,"fps":30,"subtitleStyle":"yellow_outline","dedupDefault":true}',
    0.120000, 'PUBLISHED', 156, 1000000000000000001
);

-- 6. 全局系统参数种子
INSERT INTO system_setting (id, setting_key, setting_value, description) VALUES
(4000000000000000001, 'temp_video_retention_hours', '24',    '服务端临时成片默认保留时长（小时）'),
(4000000000000000002, 'default_user_daily_quota',   '20',    '新开普通用户默认每日生成条数上限'),
(4000000000000000003, 'usd_to_cny_rate',            '7.25',  '海外模型美元换算人民币参考汇率'),
(4000000000000000004, 'allow_sms_auto_register',    'false', '是否允许未建档手机号短信登录自动注册'),
(4000000000000000005, 'low_balance_alert_cny',      '5.00',  '用户余额不足预警阈值（人民币）'),
(4000000000000000006, 'sms_notify_video_done',      'true',  '批量视频生成完成是否发送阿里云短信通知'),
(4000000000000000007, 'sms_notify_recharge',        'true',  '管理员充值到账是否发送阿里云短信通知'),
(4000000000000000008, 'sms_notify_low_balance',     'true',  '余额不足是否触发阿里云短信预警');
