-- 将系统内置外部 API 与多模态媒体模型配置统一纳入 ai_model_config 管理。
-- 内置项（is_builtin = 1）不允许删除，系统定死的接口仅允许修改密钥、备注与启停状态。
ALTER TABLE `ai_model_config`
    MODIFY COLUMN `provider` VARCHAR(32) NOT NULL COMMENT '服务商（kimi/dashscope/deepseek/tavily/qweather/custom）',
    MODIFY COLUMN `base_url` VARCHAR(255) NOT NULL DEFAULT '' COMMENT '接口地址（系统固定接口只读展示）',
    MODIFY COLUMN `api_key` TEXT NOT NULL COMMENT '接口密钥或私钥 PEM',
    MODIFY COLUMN `model_code` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '模型标识',
    MODIFY COLUMN `model_type` VARCHAR(32) NOT NULL DEFAULT 'chat' COMMENT '类型（chat/vision/embedding/search/weather/image/video/voice/transcribe/video_vision）',
    ADD COLUMN `is_builtin` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否系统内置固定项（1是，不可删除）' AFTER `dimensions`,
    ADD COLUMN `builtin_code` VARCHAR(32) NULL DEFAULT NULL COMMENT '系统内置编码（tavily_search/deepseek_search/qweather/media_image/media_video/media_voice/media_transcribe/media_video_vision）' AFTER `is_builtin`,
    ADD COLUMN `extra_config` TEXT NULL COMMENT '扩展配置 JSON（如和风天气 kid/sub、语音合成 voice 音色）' AFTER `builtin_code`,
    ADD UNIQUE KEY `uk_ai_model_builtin_code` (`builtin_code`);

-- 预置系统内置固定 API / 媒体槽位：api_key 留空时运行时自动兼容继承原站点集成配置与环境变量，平滑无中断迁移。
INSERT IGNORE INTO `ai_model_config`
    (`model_name`, `provider`, `base_url`, `api_key`, `model_code`, `model_type`,
     `temperature`, `max_tokens`, `top_p`, `dimensions`, `is_builtin`, `builtin_code`, `extra_config`,
     `status`, `del_flag`, `create_by`, `create_time`, `remark`)
VALUES
    ('Tavily 联网搜索', 'tavily', 'https://api.tavily.com/search', '', 'tavily-search', 'search',
     NULL, NULL, NULL, NULL, 1, 'tavily_search', NULL,
     '0', '0', 'system', NOW(), '系统内置：群机器人联网搜索与实时新闻主通道，仅修改密钥即可生效'),
    ('DeepSeek 联网搜索（兜底）', 'deepseek', 'https://api.deepseek.com/v1/tools/search', '', 'deepseek-search', 'search',
     NULL, NULL, NULL, NULL, 1, 'deepseek_search', NULL,
     '0', '0', 'system', NOW(), '系统内置：Tavily 额度耗尽时自动回退；留空密钥时自动复用当前启用的 DeepSeek 模型密钥'),
    ('和风天气', 'qweather', '', '', 'qweather-eddsa', 'weather',
     NULL, NULL, NULL, NULL, 1, 'qweather', '{"kid":"","sub":""}',
     '0', '0', 'system', NOW(), '系统内置：用于天气订阅邮件、明早天气与群机器人实时天气查询（Ed25519 私钥 + Kid + Sub）'),
    ('群机器人生图模型', 'custom', '', '', '', 'image',
     NULL, NULL, NULL, NULL, 1, 'media_image', NULL,
     '0', '0', 'system', NOW(), '系统内置：OpenAI 兼容 /images/generations 端点，供群机器人生成图片'),
    ('群机器人生视频模型', 'custom', '', '', '', 'video',
     NULL, NULL, NULL, NULL, 1, 'media_video', NULL,
     '0', '0', 'system', NOW(), '系统内置：OpenAI 兼容 /videos 端点，供群机器人生成视频'),
    ('语音合成模型（TTS）', 'custom', '', '', '', 'voice',
     NULL, NULL, NULL, NULL, 1, 'media_voice', '{"voice":"alloy"}',
     '0', '0', 'system', NOW(), '系统内置：OpenAI 兼容 /audio/speech 端点，供群机器人语音回复'),
    ('语音转文字模型（STT）', 'custom', '', '', '', 'transcribe',
     NULL, NULL, NULL, NULL, 1, 'media_transcribe', NULL,
     '0', '0', 'system', NOW(), '系统内置：OpenAI 兼容 /audio/transcriptions 端点，同时用于聊天语音转文字'),
    ('视频理解模型', 'custom', '', '', '', 'video_vision',
     NULL, NULL, NULL, NULL, 1, 'media_video_vision', NULL,
     '0', '0', 'system', NOW(), '系统内置：OpenAI 兼容多模态端点，供群机器人解析群内视频附件');
