-- 仅替换四套内置示例。空模型绑定在读取和提交时按能力选择首个可用模型。
ALTER TABLE prompt_template MODIFY llm_model_id BIGINT NULL;
DELETE FROM prompt_template WHERE template_code IN ('tpl_villa_cost_01','tpl_villa_pitfall_02','tpl_villa_i2v_03','tpl_villa_emotion_04');
INSERT INTO prompt_template (id,template_code,name,description,engine_type,llm_model_id,video_model_id,tts_voice_code,
    system_prompt,variables_schema,render_config_json,estimated_cost_cny,status,usage_count,created_by) VALUES
(3000000000000000101, 'tpl_home_senior', '一层田园平房 · 12×9米', '从夜里起床到卫生间要走几步讲起，沿卧室、走廊、卫生间走一遍？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为一层田园平房，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「从夜里起床到卫生间要走几步讲起，沿卧室、走廊、卫生间走一遍」提出一个具体问题，换一种说法，不要自我介绍。用家属陪父母看房的口吻。对照门槛、转弯和夜灯位置，提醒核对净宽与防滑；收尾问父母更习惯住哪一侧。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"12×9米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"三室一厅，父母常住","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000102, 'tpl_home_compact', '一层现代小宅 · 8×9米', '72㎡外轮廓里，餐桌和过道怎么安排才不打架？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为一层现代小宅，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「72㎡外轮廓里，餐桌和过道怎么安排才不打架」提出一个具体问题，换一种说法，不要自我介绍。用一顿晚饭串起入户放菜、厨房出餐和餐椅拉开的顺序。对比靠墙桌与独立餐桌的取舍，别把轮廓面积说成套内面积。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"8×9米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"两室一厅，小家庭","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000103, 'tpl_home_courtyard', '一层中式三合院 · 18×9.5米', '下雨天从厢房到堂屋，哪一段最容易淋雨？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为一层中式三合院，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「下雨天从厢房到堂屋，哪一段最容易淋雨」提出一个具体问题，换一种说法，不要自我介绍。跟着一次雨天串门，从院门到檐廊再到堂屋。说明连廊遮雨和院内日照的取舍，提醒核对排水去向。尺寸指院落外包范围。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"18×9.5米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"正房配两翼，围合庭院","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000104, 'tpl_home_narrow', '二层现代窄面宽 · 8.5×13.5米', '两边难开窗，进深中段的餐厅怎么借光？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为二层现代窄面宽，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「两边难开窗，进深中段的餐厅怎么借光」提出一个具体问题，换一种说法，不要自我介绍。模拟中午不开灯看房，从前窗走到楼梯再看后院。比较楼梯上方采光与留小天井的代价，问两侧能否开窗，勿保证日照效果。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"8.5×13.5米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"两开间，侧面邻房紧贴","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000105, 'tpl_home_family', '二层新中式 · 12×10米', '早上七点，老人起床和孩子上学会不会互相打扰？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为二层新中式，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「早上七点，老人起床和孩子上学会不会互相打扰」提出一个具体问题，换一种说法，不要自我介绍。用两条同时发生的动线交替讲述。看一层老人房与公卫、二层卧室与楼梯，点出电视墙靠床头的噪声风险，结尾问常住几口人。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"12×10米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"四室，三代同住","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000106, 'tpl_home_terrace', '二层轻法式露台宅 · 13×11米', '露台多留一米，楼下和卧室分别得到什么、失去什么？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为二层轻法式露台宅，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「露台多留一米，楼下和卧室分别得到什么、失去什么」提出一个具体问题，换一种说法，不要自我介绍。用晴天喝茶与雨后清扫两个场景对照，讲门口高差、排水维护和卧室进深。立面只选一个细节讲比例，避免堆砌装饰名词。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"13×11米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"四室，楼上带露台","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000107, 'tpl_home_duplex', '二层简欧双拼 · 20×11米', '兄弟两家一起盖房，先把哪三处边界说清楚？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为二层简欧双拼，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「兄弟两家一起盖房，先把哪三处边界说清楚」提出一个具体问题，换一种说法，不要自我介绍。左右两户轮流带看。按停车入户、相邻房间隔音、公共院落维护三件事展开。说明尺寸为两户合计，避免推断产权归属。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"20×11米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"两户并排，每户独立入户","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000108, 'tpl_home_atrium', '三层现代挑空宅 · 10×12米', '站在二楼回看客厅，挑空值得少一间房吗？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为三层现代挑空宅，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「站在二楼回看客厅，挑空值得少一间房吗」提出一个具体问题，换一种说法，不要自我介绍。先说视线和空间感，再从楼上家人的视角说传声、清洁和空调负担，给出保留局部楼板的比较思路，最后让观众二选一。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"10×12米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"五室，客厅局部挑空","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000109, 'tpl_home_festival', '三层徽派乡墅 · 14×11米', '春节能摆两桌，平常两个人住会不会太空？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为三层徽派乡墅，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「春节能摆两桌，平常两个人住会不会太空」提出一个具体问题，换一种说法，不要自我介绍。从年夜饭倒叙到平日生活，分别讲首层餐厨、二层家人起居、顶层客房的使用频率。借白墙黛瓦引入院景，别把装饰当结构。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"14×11米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"六室，平日两人、节日团聚","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001),
(3000000000000000110, 'tpl_home_vertical', '四层现代商住宅 · 9×14米', '临街门面关门以后，家人能不能单独回家？', 'FFMPEG_MASHUP', NULL, NULL, 'zh-CN-YunxiNeural',
'你是回乡建房家庭的看房向导，用普通话写一条竖屏看房口播。方案为四层现代商住宅，地区{{地区}}，面宽×进深{{尺寸}}，空间需求{{户型}}，预算说明{{造价}}。
前三秒围绕「临街门面关门以后，家人能不能单独回家」提出一个具体问题，换一种说法，不要自我介绍。分顾客与家人两个视角，按临街入口、独立楼梯、楼上安静区和屋顶家务区讲解。明确商住用途、层数、消防与限高须先向当地核实。
尺寸和户型是示意条件，如输入有变化，以输入为准，不照搬题中的数值。没有预算就不报价格；有预算仅按用户给的范围和口径讨论。未证实的细节用建议或提问，不能声称看过实景，不承诺审批、结构安全或造价。
只返回合法 JSON，douyin_title 为不超过22字的具体标题，hashtags 为三个带#的话题，segments 为7段可直接朗读的短句，每段仅含 text 和整数 durationSec（4到6秒），全篇约120字。不要输出镜头指令、Markdown或额外说明。',
'[{"key":"地区","label":"建房地区","placeholder":"如湖南长沙","defaultValue":"","required":false},{"key":"尺寸","label":"面宽 × 进深","placeholder":"如 12×9 米","defaultValue":"9×14米","required":false},{"key":"户型","label":"居住需求","placeholder":"填写房间与常住人数","defaultValue":"首层临街，上部自住","required":false},{"key":"造价","label":"预算与范围（选填）","placeholder":"留空不报造价","defaultValue":"","required":false}]',
'{"width":1080,"height":1920,"fps":30,"dedupDefault":true}', 0.110000, 'PUBLISHED', 0, 1000000000000000001);
