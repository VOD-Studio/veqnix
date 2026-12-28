-- 模型配置新增两个按行生效的开关（均默认关闭，存量模型行为不变）。
-- use_proxy：该模型的请求经站点出站代理（AI_MODEL_PROXY_URL）发出，仅 chat/vision/embedding 有效；
-- is_reasoning：按 OpenAI 推理模型发送参数（max_completion_tokens，不带温度与 top_p），仅 chat/vision 有效。
ALTER TABLE `ai_model_config`
    ADD COLUMN `use_proxy`    TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否经站点出站代理访问（1是；仅 chat/vision/embedding）' AFTER `extra_config`,
    ADD COLUMN `is_reasoning` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否按 OpenAI 推理模型发送参数（1是；仅 chat/vision）' AFTER `use_proxy`;
