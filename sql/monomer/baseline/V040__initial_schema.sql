-- 单体应用数据库 V040 基线
-- 仅用于空库，由发布脚本选择 monomer-lxq-cloud 后导入。
-- 表结构汇总自 02 号结构及截至 40 号的单体变更。种子仅包含系统配置和功能定义。
-- 不包含登录账号。sys_user 从 2 自增，保留用户 ID 1 供安装时创建超级管理员。

SET NAMES utf8mb4;

CREATE TABLE `ai_agent_action` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '操作ID',
  `action_token` varchar(64) NOT NULL COMMENT '前端确认令牌',
  `session_id` bigint DEFAULT NULL COMMENT '所属会话ID',
  `actor_user_id` bigint NOT NULL COMMENT '发起人用户ID',
  `target_user_id` bigint NOT NULL COMMENT '目标用户ID',
  `domain_type` varchar(32) NOT NULL COMMENT 'PROFILE/MAIL/RESUME/FORUM_POST_CREATE/FORUM_POST_UPDATE/FORUM_POST_DELETE/FORUM_COMMENT_CREATE/FORUM_COMMENT_DELETE/IM_SEND/IM_REVOKE',
  `resource_id` bigint DEFAULT NULL COMMENT '目标资源ID',
  `action_status` varchar(16) NOT NULL COMMENT 'PENDING/EXECUTING/EXECUTED/CANCELLED/EXPIRED/FAILED',
  `changes_json` longtext NOT NULL COMMENT '待变更字段JSON（不得包含明文凭据）',
  `before_json` longtext COMMENT '修改前安全快照',
  `after_json` longtext COMMENT '修改后安全快照',
  `admin_verification_required` tinyint(1) NOT NULL DEFAULT '0',
  `confirmation_method` varchar(32) DEFAULT NULL COMMENT 'BUTTON/TEXT',
  `expires_at` datetime NOT NULL,
  `confirmed_at` datetime DEFAULT NULL,
  `executed_at` datetime DEFAULT NULL,
  `error_message` varchar(512) DEFAULT NULL,
  `status` char(1) DEFAULT '0',
  `del_flag` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_agent_action_token` (`action_token`),
  KEY `idx_agent_actor_session` (`actor_user_id`,`session_id`,`action_status`),
  KEY `idx_agent_expiry` (`action_status`,`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI Agent两阶段操作表';

CREATE TABLE `ai_audit_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '审计ID',
  `action_id` bigint NOT NULL,
  `actor_user_id` bigint NOT NULL,
  `target_user_id` bigint NOT NULL,
  `domain_type` varchar(32) NOT NULL COMMENT '同 ai_agent_action.domain_type',
  `operation_type` varchar(32) NOT NULL,
  `before_json` longtext,
  `after_json` longtext,
  `confirmation_method` varchar(32) DEFAULT NULL,
  `result_status` varchar(16) NOT NULL,
  `result_message` varchar(512) DEFAULT NULL,
  `client_ip` varchar(64) DEFAULT NULL,
  `status` char(1) DEFAULT '0',
  `del_flag` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_audit_action` (`action_id`),
  KEY `idx_audit_actor_time` (`actor_user_id`,`create_time`),
  KEY `idx_audit_target_time` (`target_user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI Agent操作审计日志';

CREATE TABLE `ai_mcp_tool` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '工具ID',
  `tool_name` varchar(128) NOT NULL COMMENT '工具名称（与 MCP Server 暴露的工具名一致）',
  `server_name` varchar(128) DEFAULT NULL COMMENT '所属 MCP Server 名称',
  `description` varchar(512) DEFAULT NULL COMMENT '工具描述',
  `endpoint` varchar(512) DEFAULT NULL COMMENT 'MCP 服务端点（SSE/HTTP 地址，stdio 服务可为空）',
  `auth_config` text COMMENT '鉴权配置JSON',
  `status` char(1) DEFAULT '1' COMMENT '是否启用（0启用 1禁用）',
  `del_flag` char(1) DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `remark` varchar(255) DEFAULT NULL COMMENT '备注',
  `create_by` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_mcp_tool_name` (`tool_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI-MCP工具配置表';

CREATE TABLE `ai_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `session_id` bigint NOT NULL COMMENT '会话ID',
  `user_id` bigint NOT NULL COMMENT '发送用户ID（冗余，便于统计）',
  `role` varchar(16) NOT NULL COMMENT '角色：user/assistant',
  `content` longtext COMMENT '消息内容（可含 ```echarts 图表代码块）',
  `reasoning_content` longtext COMMENT '深度思考内容（reasoning_content 字段 / <think> 标签块剥离结果）',
  `steps_json` longtext COMMENT '过程步骤JSON数组 [{seq,text,ts}]（status 事件流落库，历史回放思考面板用）',
  `token_usage` int DEFAULT '0' COMMENT '本次消息消耗 token 数',
  `sql_executed` text COMMENT '本轮对话执行的 SQL（如有，审计用）',
  `attachments` longtext COMMENT '附件元数据JSON数组 [{kind,name,url,size}]（kind=image|file，url 为 /statics/... 相对路径）',
  `status` char(1) DEFAULT '0' COMMENT '状态（0正常 1停用）',
  `del_flag` char(1) DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_by` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_ai_message_session` (`session_id`),
  KEY `idx_ai_message_user_time` (`user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI消息表';

CREATE TABLE `ai_model_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '模型配置ID',
  `model_name` varchar(64) NOT NULL COMMENT '模型显示名称',
  `provider` varchar(16) NOT NULL COMMENT '服务商（kimi/dashscope/custom）',
  `base_url` varchar(255) NOT NULL COMMENT 'OpenAI兼容接口地址',
  `api_key` varchar(512) NOT NULL COMMENT 'API Key',
  `model_code` varchar(64) NOT NULL COMMENT '模型标识（kimi-k3/qwen-plus等）',
  `model_type` varchar(16) NOT NULL DEFAULT 'chat' COMMENT '模型类型（chat 文本对话 / vision 视觉多模态 / embedding 向量），同类型启用互斥',
  `temperature` double DEFAULT '1' COMMENT '温度',
  `max_tokens` int DEFAULT '8192' COMMENT '最大输出token',
  `top_p` double DEFAULT NULL COMMENT 'top_p',
  `dimensions` int DEFAULT NULL COMMENT '向量维度（仅 embedding 类型使用）',
  `status` char(1) DEFAULT '1' COMMENT '状态（0当前启用 1停用）',
  `del_flag` char(1) DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_by` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(255) DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`id`),
  KEY `idx_ai_model_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI模型配置表';

CREATE TABLE `ai_sensitive_word` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '敏感词ID',
  `word` varchar(128) NOT NULL COMMENT '敏感词',
  `status` char(1) DEFAULT '0' COMMENT '状态（0启用 1停用）',
  `del_flag` char(1) DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `remark` varchar(255) DEFAULT NULL COMMENT '备注',
  `create_by` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_sensitive_word` (`word`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI敏感词表';

CREATE TABLE `ai_session` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '会话ID',
  `user_id` bigint NOT NULL COMMENT '所属用户ID',
  `session_name` varchar(128) DEFAULT '新会话' COMMENT '会话名称',
  `context_summary` text COMMENT '历史上下文摘要（数据蒸馏结果）',
  `message_count` int DEFAULT '0' COMMENT '消息总数（用于判断是否触发摘要压缩）',
  `status` char(1) DEFAULT '0' COMMENT '状态（0正常 1停用）',
  `del_flag` char(1) DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_by` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '最近活跃时间',
  PRIMARY KEY (`id`),
  KEY `idx_ai_session_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI会话表';

CREATE TABLE `ai_skill` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '技能ID',
  `name` varchar(128) NOT NULL COMMENT '技能名称',
  `type` varchar(8) NOT NULL DEFAULT 'USER' COMMENT '类型（USER用户级 GLOBAL全局级）',
  `user_id` bigint DEFAULT NULL COMMENT '归属用户ID（全局技能为空）',
  `trigger_conditions` text COMMENT '触发条件JSON：{"keywords":[],"intents":[]}',
  `actions` text COMMENT '推荐动作JSON：{"preferSql":true,"tables":[],"chartType":"","promptHint":""}',
  `hit_count` bigint DEFAULT '0' COMMENT '命中次数',
  `status` char(1) DEFAULT '0' COMMENT '状态（0启用 1停用）',
  `del_flag` char(1) DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `remark` varchar(255) DEFAULT NULL COMMENT '备注',
  `create_by` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_ai_skill_user` (`user_id`,`type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI技能表';

CREATE TABLE `ai_sql_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `user_id` bigint NOT NULL COMMENT '执行用户ID',
  `session_id` bigint DEFAULT NULL COMMENT '会话ID',
  `target_db` varchar(64) DEFAULT NULL COMMENT '目标业务库（NL2SQL 路由键）',
  `sql_text` text COMMENT '执行的 SQL（仅 SELECT）',
  `result_summary` varchar(512) DEFAULT NULL COMMENT '结果摘要（前几行预览）',
  `row_count` int DEFAULT '0' COMMENT '返回行数',
  `exec_time` bigint DEFAULT '0' COMMENT '执行耗时（毫秒）',
  `status` char(1) DEFAULT '0' COMMENT '执行状态（0成功 1失败）',
  `error_msg` varchar(512) DEFAULT NULL COMMENT '失败原因',
  `del_flag` char(1) DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_by` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_ai_sql_log_user` (`user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI-SQL执行日志表';

CREATE TABLE `ai_user_stat` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '统计ID',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `total_tokens` bigint DEFAULT '0' COMMENT '累计消耗 token',
  `call_count` bigint DEFAULT '0' COMMENT '累计调用次数',
  `last_active_time` datetime DEFAULT NULL COMMENT '最近活跃时间',
  `status` char(1) DEFAULT '0' COMMENT '状态（0正常 1停用）',
  `del_flag` char(1) DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_by` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_user_stat_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI用户统计表';

CREATE TABLE `candidate` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `age` int DEFAULT NULL COMMENT '年龄',
  `created_at` datetime DEFAULT NULL COMMENT '创建时间',
  `double_first_class` bit(1) DEFAULT NULL COMMENT '是否双一流院校（1=是）',
  `education` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '学历：博士/硕士/本科/大专/其他',
  `email` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '邮箱',
  `extract_status` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT 'PENDING' COMMENT '信息提取状态：PENDING 待提取 / SUCCESS 成功 / FAILED 缺失字段待人工补录',
  `full_time` bit(1) DEFAULT NULL COMMENT '是否全日制（1=全日制）',
  `gender` varchar(8) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '性别',
  `name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '姓名',
  `phone` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '手机号',
  `position_category` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '岗位类别（由意向岗位关键词自动推断）：IT/PRODUCT/OTHER',
  `project_experience` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '项目经历（名称/描述/职责）',
  `raw_text` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '简历原文（附件解析出的全文）',
  `school` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '毕业院校',
  `target_position` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '意向岗位',
  `tech_stack` varchar(2048) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '技术栈（逗号分隔）',
  `updated_at` datetime DEFAULT NULL COMMENT '更新时间',
  `work_experience` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '工作经历（公司/职位/起止时间）',
  `work_years` int DEFAULT NULL COMMENT '工作年限',
  `ip` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `owner_user_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_candidate_owner` (`owner_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='候选人（基本信息 + AI 提取字段）';

CREATE TABLE `email_recipient` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint DEFAULT NULL COMMENT '门户账号所有者ID',
  `name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '收件人姓名',
  `email` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '邮箱地址',
  `province` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '省份（用于天气查询）',
  `city` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '城市（用于天气查询）',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否启用（定时任务只发给启用的收件人）',
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_recipient_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='邮件收件人';

CREATE TABLE `email_send_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `recipient_id` bigint DEFAULT NULL COMMENT '收件人ID（手动指定邮箱时为空）',
  `email` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '实际发送邮箱（调试模式下为重定向后的邮箱）',
  `subject` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '邮件主题',
  `content` mediumtext CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '邮件内容（HTML）',
  `send_type` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT 'MANUAL' COMMENT '发送类型：SCHEDULED-定时 / MANUAL-手动',
  `status` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '发送结果：SUCCESS / FAIL',
  `error_msg` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '失败原因',
  `send_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_email` (`email`) USING BTREE,
  KEY `idx_send_time` (`send_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='邮件发送日志';

CREATE TABLE `flow_instance` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `candidate_id` bigint NOT NULL COMMENT '候选人ID',
  `created_at` datetime DEFAULT NULL COMMENT '创建时间',
  `current_node` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '当前执行节点 key',
  `final_grade` varchar(4) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '最终等级：S/A/B/C/D',
  `final_score` double DEFAULT NULL COMMENT '最终总分（初筛综合分与笔试分加权）',
  `flow_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '流程实例ID（UUID，同时作为 Graph checkpoint 的 threadId）',
  `status` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '流程状态：RUNNING 进行中 / WAITING_HUMAN 等待人工处理 / FINISHED_PASSED 已通过 / FINISHED_REJECTED 未通过 / FAILED 异常',
  `updated_at` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `UKj0ktpfgadgh09hvo80bwfvvtc` (`flow_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='筛选流程实例';

CREATE TABLE `flow_node_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `detail` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '节点详细输出（提取字段/评分/题目/淘汰原因等，前端弹窗展示）',
  `duration_ms` bigint DEFAULT NULL COMMENT '执行耗时（毫秒，含看板最小停留时长）',
  `ended_at` datetime DEFAULT NULL COMMENT '结束时间',
  `flow_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '流程实例ID',
  `node_key` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '节点 key（extract/filter/...）',
  `node_name` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点中文名',
  `started_at` datetime DEFAULT NULL COMMENT '开始时间',
  `status` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点状态：PENDING 待执行 / RUNNING 进行中 / PASSED 通过 / FAILED 不通过 / WAITING_HUMAN 等待人工',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='流程节点执行记录';

CREATE TABLE `forum_comment` (
  `comment_id` bigint NOT NULL AUTO_INCREMENT COMMENT '评论ID',
  `post_id` bigint NOT NULL COMMENT '所属帖子ID',
  `user_id` bigint NOT NULL COMMENT '评论用户ID（跨库JOIN不建外键）',
  `floor` int unsigned DEFAULT NULL COMMENT '楼层号（仅顶层评论分配，帖内从1递增不回收；层内回复为NULL不占楼）',
  `root_comment_id` bigint DEFAULT NULL COMMENT '所属根评论ID（两层结构：顶层为NULL；回复的回复仍挂同一根，最深两层）',
  `reply_to_comment_id` bigint DEFAULT NULL COMMENT '直接被回复的评论ID（层内回复展示“回复@某人”用）',
  `reply_to_user_id` bigint DEFAULT NULL COMMENT '被回复用户ID（冗余，免二次取楼）',
  `content` varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '评论内容（纯文字，可空当仅图片时）',
  `attachments` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '图片附件JSON数组 [{kind:image,url:/statics/...,size,name}]（评论仅支持图片）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建者用户名快照（审计用）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`comment_id`),
  UNIQUE KEY `uk_forum_comment_floor` (`post_id`,`floor`),
  KEY `idx_forum_comment_root` (`root_comment_id`),
  CONSTRAINT `chk_forum_comment_delflag` CHECK ((`del_flag` in (_utf8mb4'0',_utf8mb4'2')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='论坛评论表（两层：楼层 + 层内回复）';

CREATE TABLE `forum_post` (
  `post_id` bigint NOT NULL AUTO_INCREMENT COMMENT '帖子ID',
  `user_id` bigint NOT NULL COMMENT '发帖用户ID（monomer-lxq-cloud.sys_user.user_id，跨库JOIN不建外键）',
  `title` varchar(150) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '帖子标题',
  `content` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '帖子正文（可空，纯图/视频帖）',
  `attachments` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '媒体附件JSON数组 [{kind:image|video,url:/statics/...,size,name}]（url 相对路径）',
  `comment_count` int unsigned NOT NULL DEFAULT '0' COMMENT '有效评论数（评论逻辑删除时同事务增减）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建者用户名快照（审计用，展示以JOIN昵称为准）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`post_id`),
  KEY `idx_forum_post_time` (`create_time`),
  KEY `idx_forum_post_user_time` (`user_id`,`create_time`),
  CONSTRAINT `chk_forum_post_delflag` CHECK ((`del_flag` in (_utf8mb4'0',_utf8mb4'2')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='论坛帖子表';

CREATE TABLE `game_ddz_move` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `room_id` bigint NOT NULL COMMENT '房间ID',
  `round_no` int NOT NULL COMMENT '发牌轮次（对应当前局；重发后新 DEAL 行 round_no 递增）',
  `move_no` int NOT NULL COMMENT '动作序号（房间内从 1 递增；与 move_count 条件 UPDATE 构成幂等双保险）',
  `seat_no` tinyint unsigned DEFAULT NULL COMMENT '动作座位（DEAL/SETTLE 系统动作为 NULL）',
  `user_id` bigint DEFAULT NULL COMMENT '动作用户ID（DEAL/SETTLE 为 NULL，超时自动动作为座位玩家）',
  `action` varchar(12) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '动作（DEAL发牌/BID叫分/PLAY出牌/PASS过牌/SETTLE结算）',
  `bid_score` tinyint unsigned DEFAULT NULL COMMENT 'BID：叫分（0=不叫）',
  `cards_json` text CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '牌数据 JSON（DEAL={"hands":{"座位":[牌]}, "bottom":[底牌]}；PLAY=[牌ID数组]；SETTLE=结算摘要）',
  `combo_type` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT 'PLAY：服务端判定牌型（审计/回放展示）',
  `combo_rank` int DEFAULT NULL COMMENT 'PLAY：牌型主 rank 快照（比较基准）',
  `multiplier_after` int unsigned DEFAULT NULL COMMENT 'PLAY：本手后的实时倍数（炸弹/王炸翻倍快照）',
  `auto_flag` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '是否超时自动动作（1=超时系统代跑）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '动作时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_ddz_move_room_no` (`room_id`,`move_no`),
  KEY `idx_game_ddz_move_room_round` (`room_id`,`round_no`),
  KEY `idx_game_ddz_move_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='斗地主动作日志表（局面唯一事实来源：当前局面由本表重放推导，手牌不落列）';

CREATE TABLE `game_ddz_room` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '房间ID',
  `room_no` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '房间号（D+时间戳+随机，用户展示与后台检索）',
  `game_type` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'ddz' COMMENT '游戏类型编码（冗余，恒为 ddz）',
  `player_mode` tinyint unsigned NOT NULL COMMENT '人数模式（3=三人一副牌 4=四人两副牌）',
  `owner_id` bigint NOT NULL COMMENT '房主用户ID（建房人，固定 0 号座位）',
  `status` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'WAITING' COMMENT '状态（WAITING/BIDDING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED）',
  `landlord_seat` tinyint unsigned DEFAULT NULL COMMENT '地主座位号（叫分结束时写入；BIDDING 期为 NULL）',
  `bid_score` tinyint unsigned DEFAULT NULL COMMENT '地主叫分（1/2/3，倍数基数）',
  `multiplier` int unsigned DEFAULT NULL COMMENT '最终倍数（结算固化=叫分×2^炸弹数×春天2）',
  `spring_flag` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '春天标记（1=春天或反春天，结算写入）',
  `result` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '结果（LANDLORD_WIN/FARMER_WIN，认输同口径判胜负）',
  `round_no` int NOT NULL DEFAULT '0' COMMENT '发牌轮次（全不叫重新发牌 +1）',
  `current_seat` tinyint unsigned DEFAULT NULL COMMENT '当前动作座位（BIDDING=叫分者 PLAYING=出牌者；终局置 NULL）',
  `deadline` datetime(3) DEFAULT NULL COMMENT '当前动作截止时间（超时自动不叫/过牌/出最小单张；服务重启由启动扫描重挂）',
  `move_count` int NOT NULL DEFAULT '0' COMMENT '动作数（与 game_ddz_move 行数一致；条件 UPDATE 乐观锁字段）',
  `start_time` datetime(3) DEFAULT NULL COMMENT '开局时间（首次发牌）',
  `end_time` datetime(3) DEFAULT NULL COMMENT '结束时间',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_ddz_room_no` (`room_no`),
  KEY `idx_game_ddz_room_owner` (`owner_id`,`status`),
  KEY `idx_game_ddz_room_status` (`status`,`player_mode`),
  KEY `idx_game_ddz_room_create` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='斗地主房间表（多人牌局，独立于双人 game_room）';

CREATE TABLE `game_ddz_room_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `room_id` bigint NOT NULL COMMENT '房间ID（斗地主房间；独立成表避免与 game_room_message 的房间自增 ID 混用）',
  `sender_id` bigint NOT NULL COMMENT '发送者用户ID（入座成员与终局后查看者）',
  `content` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '消息内容（纯文本，1~500 字符）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发送时间',
  PRIMARY KEY (`id`),
  KEY `idx_game_ddz_room_message_room` (`room_id`,`id`),
  KEY `idx_game_ddz_room_message_sender` (`sender_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='斗地主房间聊天消息表（对局内文字聊天，独立于 IM 体系）';

CREATE TABLE `game_ddz_seat` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `room_id` bigint NOT NULL COMMENT '房间ID',
  `seat_no` tinyint unsigned NOT NULL COMMENT '座位号（0=房主；出牌顺序 0→1→2→3 循环）',
  `user_id` bigint NOT NULL COMMENT '入座用户ID',
  `role` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '本局角色（0未定 1地主 2农民；叫分结束写入，重新发牌时重置）',
  `bid_score` tinyint unsigned DEFAULT NULL COMMENT '本人本局叫分（0=不叫；展示用）',
  `is_winner` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '是否胜方（结算写入）',
  `rematch` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '再来一局意愿（全员确认后自动建新房同座次）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '入座时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_ddz_seat_room_user` (`room_id`,`user_id`),
  UNIQUE KEY `uk_game_ddz_seat_room_seat` (`room_id`,`seat_no`),
  KEY `idx_game_ddz_seat_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='斗地主座位表（房间成员与角色/结算/再来一局意愿）';

CREATE TABLE `game_invite` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '邀请ID',
  `room_id` bigint NOT NULL COMMENT '房间ID',
  `game_type` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '游戏类型编码（冗余，列表展示免 JOIN 房间）',
  `inviter_id` bigint NOT NULL COMMENT '邀请人（房主）用户ID',
  `invitee_id` bigint NOT NULL COMMENT '受邀人用户ID',
  `status` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'PENDING' COMMENT '状态（PENDING/ACCEPTED/REJECTED/EXPIRED/CANCELED）',
  `expire_time` datetime(3) NOT NULL COMMENT '过期时间（PENDING 超过此时间不可接受，查询时惰性置 EXPIRED）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_game_invite_invitee` (`invitee_id`,`status`),
  KEY `idx_game_invite_room` (`room_id`,`status`),
  KEY `idx_game_invite_inviter` (`inviter_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='游戏对战邀请表';

CREATE TABLE `game_move` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `room_id` bigint NOT NULL COMMENT '房间ID',
  `player_id` bigint NOT NULL COMMENT '落子用户ID',
  `color` tinyint NOT NULL COMMENT '棋子颜色（1黑 2白）',
  `x` int NOT NULL COMMENT '横坐标（0~board_size-1）',
  `y` int NOT NULL COMMENT '纵坐标（0~board_size-1）',
  `move_no` int NOT NULL COMMENT '步数（从 1 递增，房间内唯一）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '落子时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_move_room_no` (`room_id`,`move_no`),
  KEY `idx_game_move_player` (`player_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='游戏落子记录表';

CREATE TABLE `game_nms_move` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `room_id` bigint NOT NULL COMMENT '房间ID',
  `round_no` int NOT NULL COMMENT '大轮次（动作发生时）',
  `move_no` int NOT NULL COMMENT '动作序号（房间内从 1 递增，与 move_count 一致）',
  `seat_no` tinyint unsigned DEFAULT NULL COMMENT '动作座位（系统动作 NULL）',
  `user_id` bigint DEFAULT NULL COMMENT '动作用户ID（系统动作 NULL，超时/机器人自动动作为座位玩家）',
  `action` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '动作（START开局/PLAY出牌/RESPOND应答/DISCARD弃牌/VOTE投票/TRADE交易/SKILL技能/ROUND结算/COST生活成本/PERFORM绩效/EVENT公司事件/DIE死亡/SETTLE终局）',
  `detail_json` text CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行为摘要 JSON（进行中只记公开行为不泄露隐藏身份，SETTLE 行落终局全量）',
  `auto_flag` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '是否自动动作（1=超时系统代跑/机器人）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '动作时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_nms_move_room_no` (`room_id`,`move_no`),
  KEY `idx_game_nms_move_room_round` (`room_id`,`round_no`),
  KEY `idx_game_nms_move_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='牛马杀动作审计日志表（进行中脱敏，终局行全量；实时局面以 state_json 为准）';

CREATE TABLE `game_nms_room` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '房间ID',
  `room_no` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '房间号（N+时间戳+随机，用户展示与后台检索）',
  `game_type` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'nms' COMMENT '游戏类型编码（冗余，恒为 nms）',
  `player_mode` tinyint unsigned NOT NULL COMMENT '人数模式（4~8）',
  `bot_level` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'NORMAL' COMMENT '机器人难度（SIMPLE/NORMAL/HARD，机器人补位用）',
  `owner_id` bigint NOT NULL COMMENT '房主用户ID（建房人，固定 0 号座位）',
  `status` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'WAITING' COMMENT '状态（WAITING/DEALING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED）',
  `round_no` int NOT NULL DEFAULT '0' COMMENT '当前大轮次（全部存活玩家各行动一次为一圈）',
  `phase` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '当前回合阶段（PREPARE/JUDGE/DRAW/PLAY/DISCARD/END/SETTLE/VOTE，终局置 NULL）',
  `current_seat` tinyint unsigned DEFAULT NULL COMMENT '当前待动作座位（出牌阶段=当前回合玩家，交互询问=被询问者，终局置 NULL）',
  `deadline` datetime(3) DEFAULT NULL COMMENT '当前动作截止时间（出牌/应答/投票/弃牌超时自动默认处理；重启由启动扫描重挂）',
  `state_version` int NOT NULL DEFAULT '0' COMMENT '状态版本号（每次动作路径 +1，条件 UPDATE 乐观锁）',
  `state_json` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '全量状态快照 JSON（内存权威引擎序列化：玩家/牌堆/工作队列/询问/日志，含隐藏信息，严禁直出客户端）',
  `result` varchar(24) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '结果（BOSS_WIN/WORKER_WIN/SPY_WIN）',
  `winner_camp` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '胜方阵营（BOSS_SIDE/REBEL_SIDE/SPY_SIDE）',
  `move_count` int NOT NULL DEFAULT '0' COMMENT '审计动作数（与 game_nms_move 行数一致，条件 UPDATE 乐观锁辅助字段）',
  `start_time` datetime(3) DEFAULT NULL COMMENT '开局时间（身份分配发牌）',
  `end_time` datetime(3) DEFAULT NULL COMMENT '结束时间',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_nms_room_no` (`room_no`),
  KEY `idx_game_nms_room_owner` (`owner_id`,`status`),
  KEY `idx_game_nms_room_status` (`status`,`player_mode`),
  KEY `idx_game_nms_room_create` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='牛马杀房间表（4~8人身份推理卡牌，局面事实来源=state_json 快照）';

CREATE TABLE `game_nms_room_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `room_id` bigint NOT NULL COMMENT '房间ID（牛马杀房间；独立成表避免与其他游戏房间消息自增 ID 混用）',
  `sender_id` bigint NOT NULL COMMENT '发送者用户ID（入座成员与终局后查看者）',
  `content` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '消息内容（纯文本，1~500 字符）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发送时间',
  PRIMARY KEY (`id`),
  KEY `idx_game_nms_room_message_room` (`room_id`,`id`),
  KEY `idx_game_nms_room_message_sender` (`sender_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='牛马杀房间聊天消息表（对局内文字聊天，独立于 IM 体系）';

CREATE TABLE `game_nms_seat` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `room_id` bigint NOT NULL COMMENT '房间ID',
  `seat_no` tinyint unsigned NOT NULL COMMENT '座位号（0=房主；行动顺位 0→1→…→N-1 循环）',
  `user_id` bigint NOT NULL COMMENT '入座用户ID（机器人补位时为正数虚拟 ID 段，见 NmsBotService）',
  `is_bot` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '是否机器人（1=机器人，昵称头像服务端生成）',
  `bot_level` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '机器人难度（覆盖房间默认，NULL=用房间默认）',
  `role` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '身份（BOSS/LOYAL_STAFF/SLAVE_WORKER/SPY；开局写入，结算后全员可见）',
  `alive` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '是否存活（快照冗余列，结算固化）',
  `hp` tinyint unsigned DEFAULT NULL COMMENT '终局体力（快照冗余列）',
  `money` int DEFAULT NULL COMMENT '终局存款/公账（快照冗余列）',
  `is_winner` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '是否胜方（结算写入）',
  `rematch` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '再来一局意愿（全员确认后自动建新房同座次）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '入座时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_nms_seat_room_user` (`room_id`,`user_id`),
  UNIQUE KEY `uk_game_nms_seat_room_seat` (`room_id`,`seat_no`),
  KEY `idx_game_nms_seat_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='牛马杀座位表（房间成员/机器人标记/身份与结算冗余列）';

CREATE TABLE `game_quick_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '快捷消息ID',
  `game_type` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '游戏类型编码，目前支持 ddz 和 nms',
  `content` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '快捷消息正文',
  `sort` int unsigned NOT NULL DEFAULT '0' COMMENT '展示顺序，小值优先',
  `enabled` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '是否启用，1启用，0停用',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '创建者',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '更新者',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_quick_message_type_content` (`game_type`,`content`),
  KEY `idx_game_quick_message_list` (`game_type`,`enabled`,`sort`,`id`),
  CONSTRAINT `chk_game_quick_message_enabled` CHECK ((`enabled` in (0,1)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='游戏房间聊天快捷消息配置';

CREATE TABLE `game_room` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '房间ID',
  `room_no` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '房间号（G+时间戳+随机，用户展示与后台检索）',
  `game_type` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '游戏类型编码（game_type.type_code）',
  `owner_id` bigint NOT NULL COMMENT '房主用户ID（建房人；首期房主执黑先行）',
  `black_player_id` bigint DEFAULT NULL COMMENT '黑方用户ID（接受邀请时落定）',
  `white_player_id` bigint DEFAULT NULL COMMENT '白方用户ID（接受邀请时落定）',
  `status` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'WAITING' COMMENT '状态（WAITING/INVITING/PLAYING/FINISHED/CANCELED/EXPIRED）',
  `result` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '结果（BLACK_WIN/WHITE_WIN/DRAW/BLACK_RESIGN/WHITE_RESIGN/BLACK_TIMEOUT/WHITE_TIMEOUT/ABORTED）',
  `winner_id` bigint DEFAULT NULL COMMENT '胜者用户ID（平局/流局为 NULL）',
  `board_size` int NOT NULL DEFAULT '15' COMMENT '棋盘边长（N×N）',
  `current_turn` tinyint DEFAULT NULL COMMENT '当前回合颜色（1黑 2白；仅 PLAYING 非空。回合推进走条件 UPDATE 防并发双出手）',
  `move_count` int NOT NULL DEFAULT '0' COMMENT '已落子步数（与 game_move 行数一致，终局固化）',
  `final_board_json` text CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '最终棋盘 JSON（二维数组 0空 1黑 2白；仅终局固化，进行中棋盘由 game_move 重放）',
  `rematch_black` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '再来一局意愿：黑方已确认（双方确认后自动建新房黑白互换）',
  `rematch_white` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '再来一局意愿：白方已确认',
  `start_time` datetime(3) DEFAULT NULL COMMENT '开局时间（接受邀请即开局）',
  `end_time` datetime(3) DEFAULT NULL COMMENT '结束时间',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_room_no` (`room_no`),
  KEY `idx_game_room_owner` (`owner_id`,`status`),
  KEY `idx_game_room_black` (`black_player_id`,`status`),
  KEY `idx_game_room_white` (`white_player_id`,`status`),
  KEY `idx_game_room_type_time` (`game_type`,`create_time`),
  KEY `idx_game_room_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='游戏对局房间表';

CREATE TABLE `game_room_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `room_id` bigint NOT NULL COMMENT '房间ID',
  `sender_id` bigint NOT NULL COMMENT '发送者用户ID（对局双方与观战者均可）',
  `content` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '消息内容（纯文本，1~500 字符）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发送时间',
  PRIMARY KEY (`id`),
  KEY `idx_game_room_message_room` (`room_id`,`id`),
  KEY `idx_game_room_message_sender` (`sender_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='游戏对局内聊天消息表（对局双方+观战者）';

CREATE TABLE `game_type` (
  `type_code` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '游戏类型编码（如 gomoku）',
  `name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '展示名（如 五子棋）',
  `description` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '玩法说明（门户游戏中心卡片）',
  `enabled` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '是否启用（1启用 0停用；停用后不可新建房间，历史可查）',
  `sort` int NOT NULL DEFAULT '0' COMMENT '展示排序（小在前）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`type_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='游戏类型配置表';

CREATE TABLE `game_user_stat` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `game_type` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '游戏类型编码（gomoku/ddz；战绩与排行按类型隔离）',
  `total_games` int unsigned NOT NULL DEFAULT '0' COMMENT '总场次（已结算对局；平局只计场次不计胜负）',
  `win_games` int unsigned NOT NULL DEFAULT '0' COMMENT '胜场数',
  `lose_games` int unsigned NOT NULL DEFAULT '0' COMMENT '负场数',
  `spring_games` int unsigned NOT NULL DEFAULT '0' COMMENT '春天胜局数（本人获胜且对局带春天标记；斗地主专用，五子棋恒 0）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '首次记录时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最近战绩变更时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_user_stat_user_type` (`user_id`,`game_type`),
  KEY `idx_game_user_stat_type_total` (`game_type`,`total_games`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='游戏战绩统计表（每用户每游戏一行，结算时 UPSERT 累计）';

CREATE TABLE `gen_table` (
  `table_id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `table_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '表名称',
  `table_comment` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '表描述',
  `sub_table_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '关联子表的表名',
  `sub_table_fk_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '子表关联的外键名',
  `class_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '实体类名称',
  `tpl_category` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT 'crud' COMMENT '使用的模板（crud单表操作 tree树表操作）',
  `tpl_web_type` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '前端模板类型（element-ui模版 element-plus模版）',
  `package_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '生成包路径',
  `module_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '生成模块名',
  `business_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '生成业务名',
  `function_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '生成功能名',
  `function_author` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '生成功能作者',
  `form_col_num` int DEFAULT '1' COMMENT '表单布局（单列 双列 三列）',
  `gen_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '生成代码方式（0zip压缩包 1自定义路径）',
  `gen_path` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '/' COMMENT '生成路径（不填默认项目路径）',
  `options` varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '其它生成选项',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`table_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='代码生成业务表';

CREATE TABLE `gen_table_column` (
  `column_id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `table_id` bigint DEFAULT NULL COMMENT '归属表编号',
  `column_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '列名称',
  `column_comment` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '列描述',
  `column_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '列类型',
  `java_type` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT 'JAVA类型',
  `java_field` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT 'JAVA字段名',
  `is_pk` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '是否主键（1是）',
  `is_increment` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '是否自增（1是）',
  `is_required` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '是否必填（1是）',
  `is_insert` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '是否为插入字段（1是）',
  `is_edit` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '是否编辑字段（1是）',
  `is_list` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '是否列表字段（1是）',
  `is_query` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '是否查询字段（1是）',
  `query_type` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT 'EQ' COMMENT '查询方式（等于、不等于、大于、小于、范围）',
  `html_type` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '显示类型（文本框、文本域、下拉框、复选框、单选框、日期控件）',
  `dict_type` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '字典类型',
  `sort` int DEFAULT NULL COMMENT '排序',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`column_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='代码生成业务表字段';

CREATE TABLE `graph_thread` (
  `thread_id` varchar(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `thread_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `is_released` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`thread_id`) USING BTREE,
  UNIQUE KEY `IDX_GRAPH_THREAD_NAME_RELEASED` (`thread_name`,`is_released`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC;

CREATE TABLE `im_conversation` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '会话ID',
  `user_a_id` bigint NOT NULL COMMENT '会话用户A ID（固定为较小用户ID）',
  `user_b_id` bigint NOT NULL COMMENT '会话用户B ID（固定为较大用户ID）',
  `last_message_id` bigint DEFAULT NULL COMMENT '最后一条消息ID',
  `last_message_time` datetime(3) DEFAULT NULL COMMENT '最后一条消息发送时间',
  `user_a_unread_count` int unsigned NOT NULL DEFAULT '0' COMMENT '用户A未读消息数量',
  `user_b_unread_count` int unsigned NOT NULL DEFAULT '0' COMMENT '用户B未读消息数量',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '会话状态（0正常 1停用）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_im_conversation_users` (`user_a_id`,`user_b_id`),
  KEY `idx_im_conversation_user_a_time` (`user_a_id`,`last_message_time`),
  KEY `idx_im_conversation_user_b_time` (`user_b_id`,`last_message_time`),
  KEY `idx_im_conversation_last_time` (`last_message_time`),
  CONSTRAINT `chk_im_conversation_user_order` CHECK ((`user_a_id` < `user_b_id`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='一对一聊天会话表';

CREATE TABLE `im_friend_remark` (
  `owner_user_id` bigint NOT NULL COMMENT '备注设置者用户ID',
  `friend_user_id` bigint NOT NULL COMMENT '被备注的平台用户ID',
  `remark` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '好友私有备注（1~50字）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`owner_user_id`,`friend_user_id`),
  KEY `idx_im_friend_remark_friend` (`friend_user_id`),
  CONSTRAINT `chk_im_friend_remark_text` CHECK ((char_length(trim(`remark`)) between 1 and 50)),
  CONSTRAINT `chk_im_friend_remark_users` CHECK ((`owner_user_id` <> `friend_user_id`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM好友私有备注';

CREATE TABLE `im_group` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '群ID',
  `group_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '群名称（1~30字符）',
  `group_avatar` varchar(190) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '群头像（/file/statics/... 相对路径，空串为未设置，前端首字彩色兜底）',
  `owner_id` bigint NOT NULL COMMENT '群主用户ID',
  `member_count` int unsigned NOT NULL DEFAULT '0' COMMENT '当前在群成员数（冗余列，随成员变更在同一事务内维护）',
  `last_message_id` bigint DEFAULT NULL COMMENT '最后一条消息ID',
  `last_message_time` datetime(3) DEFAULT NULL COMMENT '最后一条消息发送时间',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '群状态（0正常 1已解散）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_im_group_owner` (`owner_id`,`status`),
  KEY `idx_im_group_last_time` (`last_message_time`),
  CONSTRAINT `chk_im_group_status` CHECK ((`status` in (_utf8mb4'0',_utf8mb4'1')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群聊会话表';

CREATE TABLE `im_group_member` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '成员记录ID',
  `group_id` bigint NOT NULL COMMENT '群ID',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `role` tinyint unsigned NOT NULL DEFAULT '3' COMMENT '角色（1群主 2管理员 3普通成员）',
  `join_message_id` bigint NOT NULL DEFAULT '0' COMMENT '入群水位：入群时刻群最后消息ID，本人仅可见 id 大于此值的消息（新成员不看入群前历史）',
  `last_read_message_id` bigint NOT NULL DEFAULT '0' COMMENT '已读水位：本人已读到的最大消息ID',
  `unread_count` int unsigned NOT NULL DEFAULT '0' COMMENT '未读消息数',
  `muted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否被禁言(0否 1是；禁言期间不能发群消息)',
  `mention_unread` tinyint(1) NOT NULL DEFAULT '0' COMMENT '有人@我未读标记(0/1；群已读时清除)',
  `join_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '本次入群时间（重新入群时刷新）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '成员状态（0在群 1已退出/被移出）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_im_group_member` (`group_id`,`user_id`),
  KEY `idx_im_group_member_user` (`user_id`,`status`),
  CONSTRAINT `chk_im_group_member_role` CHECK ((`role` in (1,2,3))),
  CONSTRAINT `chk_im_group_member_status` CHECK ((`status` in (_utf8mb4'0',_utf8mb4'1')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群成员表';

CREATE TABLE `im_group_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `client_msg_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '客户端消息唯一ID（用于幂等去重）',
  `group_id` bigint NOT NULL COMMENT '所属群ID',
  `sender_id` bigint NOT NULL COMMENT '发送者用户ID',
  `content` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '消息内容（类型1/5为文本或引用JSON，2/3为媒体JSON，4为空）',
  `msg_type` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '消息类型（1文字 2图片 3语音 4已撤回 5引用回复）',
  `mention_json` varchar(2000) COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '@提及快照JSON [{"userId":3,"nickName":"张三"}]；userId=-1为@所有人；空串=无提及',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `send_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发送时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_im_group_message_sender_client` (`sender_id`,`client_msg_id`),
  KEY `idx_im_group_message_group` (`group_id`,`id`),
  KEY `idx_im_group_message_send_time` (`send_time`),
  CONSTRAINT `chk_im_group_message_type` CHECK ((`msg_type` in (1,2,3,4,5,6,7,8)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群聊消息表';

CREATE TABLE `im_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `client_msg_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '客户端消息唯一ID（用于幂等去重）',
  `conversation_id` bigint NOT NULL COMMENT '所属会话ID',
  `sender_id` bigint NOT NULL COMMENT '发送者用户ID',
  `receiver_id` bigint NOT NULL COMMENT '接收者用户ID',
  `content` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '消息内容（类型1/5为文本或引用JSON，2/3为媒体JSON，4为空）',
  `msg_type` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '消息类型（1文字 2图片 3语音 4已撤回 5引用回复）',
  `msg_status` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '消息状态（0已发送 1已送达 2已读）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `send_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发送时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_im_message_sender_client` (`sender_id`,`client_msg_id`),
  KEY `idx_im_message_conversation` (`conversation_id`),
  KEY `idx_im_message_sender_receiver` (`sender_id`,`receiver_id`),
  KEY `idx_im_message_send_time` (`send_time`),
  KEY `idx_im_message_conversation_status` (`conversation_id`,`msg_status`),
  KEY `idx_im_message_receiver_status_time` (`receiver_id`,`msg_status`,`del_flag`,`send_time`),
  CONSTRAINT `chk_im_message_status` CHECK ((`msg_status` in (0,1,2))),
  CONSTRAINT `chk_im_message_users` CHECK ((`sender_id` <> `receiver_id`)),
  CONSTRAINT `im_message_chk_2` CHECK ((`msg_type` in (1,2,3,4,5,6,7,8)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='一对一聊天消息表';

CREATE TABLE `im_notify` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '通知ID',
  `user_id` bigint NOT NULL COMMENT '接收者用户ID',
  `domain` varchar(32) COLLATE utf8mb4_bin NOT NULL COMMENT '业务域(user/user-role/user-password/user-status/forum-post/forum-comment/mail-config/mail-recipient/resume)',
  `title` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '通知标题',
  `content` varchar(500) COLLATE utf8mb4_bin NOT NULL COMMENT '通知内容',
  `detail_json` text COLLATE utf8mb4_bin COMMENT '字段级变更明细JSON数组 [{label,oldValue,newValue}]（值截断脱敏）',
  `related_id` bigint DEFAULT NULL COMMENT '关联业务ID(帖子/评论/简历等)',
  `actor_user_id` bigint DEFAULT NULL COMMENT '操作人用户ID(审计冗余)',
  `read_flag` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已读(0否 1是)',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_notify_user_read_time` (`user_id`,`read_flag`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='站内通知(用户数据被他人修改提醒)';

CREATE TABLE `im_sticker_favorite` (
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `url` varchar(190) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '表情地址（/file/statics/... 相对路径）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '收藏时间',
  PRIMARY KEY (`user_id`,`url`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 自定义表情收藏';

CREATE TABLE `ip_record` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `ban_reason` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `banned` bit(1) NOT NULL,
  `banned_at` datetime(6) DEFAULT NULL,
  `first_seen_at` datetime(6) DEFAULT NULL,
  `ip` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `last_seen_at` datetime(6) DEFAULT NULL,
  `submit_count` int NOT NULL,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `UK3g7lvngadnxvniecmojrjp44e` (`ip`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC;

CREATE TABLE `job_position` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '岗位名称',
  `category` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '岗位类别：IT/PRODUCT/OTHER',
  `required_skills` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '岗位必需技能（逗号分隔，用于硬性初筛技能匹配）',
  `min_work_years` int DEFAULT NULL COMMENT '最低工作年限（覆盖全局 filter.workyears.min 规则）',
  `salary_range` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '薪资范围（如 20K-35K·13薪，用于 Offer）',
  `headcount` int DEFAULT NULL COMMENT '招聘人数',
  `requirements` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '岗位要求（JD）',
  `enabled` bit(1) DEFAULT b'1' COMMENT '是否启用（1=启用，求职者下拉框只显示启用的岗位）',
  `created_at` datetime DEFAULT NULL COMMENT '创建时间',
  `updated_at` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `name` (`name`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='招聘岗位';

CREATE TABLE `kb_document` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `title` varchar(200) NOT NULL COMMENT '文档标题',
  `file_url` varchar(500) NOT NULL COMMENT '源文件相对路径 形如 /statics/yyyy/MM/dd/xxx.pdf',
  `file_name` varchar(200) NOT NULL COMMENT '源文件名',
  `file_size` bigint NOT NULL DEFAULT '0' COMMENT '源文件字节数 以磁盘实测为准',
  `char_count` int NOT NULL DEFAULT '0' COMMENT '抽取出的文本字符数',
  `status` varchar(16) NOT NULL DEFAULT 'PARSING' COMMENT '索引状态 PARSING解析中 EMBEDDING向量化中 READY可检索 FAILED失败',
  `error_msg` varchar(500) DEFAULT NULL COMMENT '失败原因',
  `enabled` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '1启用 0停用 停用的文档不参与检索',
  `chunk_strategy` varchar(16) NOT NULL DEFAULT 'PARAGRAPH' COMMENT '分片策略编码',
  `chunk_params` varchar(512) DEFAULT NULL COMMENT '分片参数 JSON（长度/重叠/前缀/标题层级/分隔符）',
  `chunk_count` int NOT NULL DEFAULT '0' COMMENT '分块数',
  `create_by` varchar(64) DEFAULT NULL COMMENT '上传者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_kb_document_file` (`file_url`),
  KEY `idx_kb_document_list` (`enabled`,`status`,`id`),
  CONSTRAINT `chk_kb_document_enabled` CHECK ((`enabled` in (0,1))),
  CONSTRAINT `chk_kb_document_status` CHECK ((`status` in (_utf8mb4'PARSING',_utf8mb4'EMBEDDING',_utf8mb4'READY',_utf8mb4'FAILED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 知识库文档';

CREATE TABLE `music_account` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '平台用户ID sys_user.user_id',
  `provider` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '音乐平台编码 netease qq kugou 等',
  `provider_user_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '平台侧用户ID',
  `nickname` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '平台昵称快照',
  `avatar_url` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '平台头像快照',
  `credential_enc` text CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '加密后的平台凭据 v1 前缀 AES-GCM',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '0正常 2已失效需重新扫码',
  `bind_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
  `last_refresh_time` datetime DEFAULT NULL COMMENT '最近一次续期成功时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_music_account_user_provider` (`user_id`,`provider`),
  KEY `idx_music_account_provider_user` (`provider`,`provider_user_id`),
  KEY `idx_music_account_status` (`status`),
  CONSTRAINT `chk_music_account_bind_status` CHECK ((`status` in (_utf8mb4'0',_utf8mb4'2')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='平台用户与音乐平台账号绑定';

CREATE TABLE `music_netease_account` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '平台用户ID sys_user.user_id',
  `kite_account_id` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT 'kite 托管账号ID 不透明且不含 cookie',
  `netease_user_id` bigint DEFAULT NULL COMMENT '网易云用户ID',
  `nickname` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '网易云昵称快照',
  `avatar_url` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '网易云头像快照',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '0正常 2已失效需重新扫码',
  `bind_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
  `last_refresh_time` datetime DEFAULT NULL COMMENT '最近一次续期成功时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_music_account_user` (`user_id`),
  UNIQUE KEY `uk_music_account_kite` (`kite_account_id`),
  UNIQUE KEY `uk_music_account_netease` (`netease_user_id`),
  KEY `idx_music_account_status` (`status`),
  CONSTRAINT `chk_music_account_status` CHECK ((`status` in (_utf8mb4'0',_utf8mb4'2')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='平台用户与网易云账号绑定';

CREATE TABLE `music_site_playlist` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `provider` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'netease' COMMENT '音乐平台编码',
  `playlist_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '平台原生歌单ID',
  `name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '歌单名快照',
  `cover_url` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '封面快照',
  `track_count` int DEFAULT NULL COMMENT '曲目数快照',
  `sort` int unsigned NOT NULL DEFAULT '0' COMMENT '播放器标签顺序 小值优先',
  `enabled` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `remark` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  `sync_time` datetime DEFAULT NULL COMMENT '最近同步网易云信息时间',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_music_site_playlist_provider` (`provider`,`playlist_id`),
  KEY `idx_music_site_playlist_list` (`enabled`,`sort`,`id`),
  CONSTRAINT `chk_music_site_playlist_enabled` CHECK ((`enabled` in (0,1)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='门户播放器站点歌单';

CREATE TABLE `offer_info` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `candidate_id` bigint NOT NULL COMMENT '候选人ID',
  `created_at` datetime DEFAULT NULL COMMENT '创建时间',
  `email_sent` bit(1) DEFAULT NULL COMMENT 'Offer 邮件是否发送成功（1=是）',
  `entry_date` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '入职日期',
  `flow_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '流程实例ID',
  `pdf_path` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT 'Offer PDF 文件路径',
  `position` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '录用岗位',
  `salary` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '薪资待遇（如 25K·13薪）',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='录用 Offer 信息';

CREATE TABLE `portal_migration_backup_20260905` (
  `backup_key` varchar(128) NOT NULL,
  `backup_value` text,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`backup_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='V20260905回滚元数据';

CREATE TABLE `question` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `ai_comment` varchar(1024) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT 'AI 批阅评语',
  `answer` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '候选人作答内容',
  `candidate_id` bigint NOT NULL COMMENT '候选人ID',
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '题目内容',
  `flow_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '流程实例ID',
  `score` double DEFAULT NULL COMMENT 'AI 评分（0-100）',
  `type` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '题型：CODING 编程题 / CASE 案例分析题',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='个性化面试题及作答';

CREATE TABLE `resume_file` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `candidate_id` bigint NOT NULL COMMENT '候选人ID',
  `file_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '原始文件名',
  `file_path` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `file_type` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '文件类型：pdf/doc/docx',
  `uploaded_at` datetime DEFAULT NULL COMMENT '上传时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='简历附件';

CREATE TABLE `rule_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `description` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '规则说明',
  `enabled` bit(1) DEFAULT b'1' COMMENT '是否启用（1=启用）',
  `rule_key` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '规则键（如 filter.age.limit / skills.java / grade.S）',
  `rule_value` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '规则值',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `UKqti2mgds4hdhqp6xbjq0a4f1f` (`rule_key`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='筛选规则与阈值配置（运行期可动态修改）';

CREATE TABLE `score_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `candidate_id` bigint NOT NULL COMMENT '候选人ID',
  `comment` varchar(1024) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT 'AI 评分评语',
  `dimension` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '评分维度：SKILL 专业技能 / COMMUNICATION 沟通表达 / STABILITY 职业稳定性 / EDUCATION 学历背景 / PROJECT 项目复杂度',
  `flow_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '流程实例ID',
  `score` double DEFAULT NULL COMMENT '维度得分（0-10）',
  `weight` double DEFAULT NULL COMMENT '维度权重（来自 rule_config 的 weight.* 配置）',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='五维评分记录';

CREATE TABLE `sys_config` (
  `config_id` int NOT NULL AUTO_INCREMENT COMMENT '参数主键',
  `config_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '参数名称',
  `config_key` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '参数键名',
  `config_value` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '参数键值',
  `config_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT 'N' COMMENT '系统内置（Y是 N否）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`config_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='参数配置表';

CREATE TABLE `sys_dept` (
  `dept_id` bigint NOT NULL AUTO_INCREMENT COMMENT '部门id',
  `parent_id` bigint DEFAULT '0' COMMENT '父部门id',
  `ancestors` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '祖级列表',
  `dept_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '部门名称',
  `order_num` int DEFAULT '0' COMMENT '显示顺序',
  `leader` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '负责人',
  `phone` varchar(11) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '联系电话',
  `email` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '邮箱',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '部门状态（0正常 1停用）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`dept_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='部门表';

CREATE TABLE `sys_dict_data` (
  `dict_code` bigint NOT NULL AUTO_INCREMENT COMMENT '字典编码',
  `dict_sort` int DEFAULT '0' COMMENT '字典排序',
  `dict_label` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '字典标签',
  `dict_value` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '字典键值',
  `dict_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '字典类型',
  `css_class` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '样式属性（其他样式扩展）',
  `list_class` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '表格回显样式',
  `is_default` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT 'N' COMMENT '是否默认（Y是 N否）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '状态（0正常 1停用）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`dict_code`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='字典数据表';

CREATE TABLE `sys_dict_type` (
  `dict_id` bigint NOT NULL AUTO_INCREMENT COMMENT '字典主键',
  `dict_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '字典名称',
  `dict_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '字典类型',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '状态（0正常 1停用）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`dict_id`) USING BTREE,
  UNIQUE KEY `dict_type` (`dict_type`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='字典类型表';

CREATE TABLE `sys_job` (
  `job_id` bigint NOT NULL AUTO_INCREMENT COMMENT '任务ID',
  `job_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '任务名称',
  `job_group` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'DEFAULT' COMMENT '任务组名',
  `invoke_target` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '调用目标字符串',
  `cron_expression` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT 'cron执行表达式',
  `misfire_policy` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '3' COMMENT '计划执行错误策略（1立即执行 2执行一次 3放弃执行）',
  `concurrent` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '1' COMMENT '是否并发执行（0允许 1禁止）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '状态（0正常 1暂停）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '备注信息',
  PRIMARY KEY (`job_id`,`job_name`,`job_group`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='定时任务调度表';

CREATE TABLE `sys_job_log` (
  `job_log_id` bigint NOT NULL AUTO_INCREMENT COMMENT '任务日志ID',
  `job_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '任务名称',
  `job_group` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '任务组名',
  `invoke_target` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '调用目标字符串',
  `job_message` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '日志信息',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '执行状态（0正常 1失败）',
  `exception_info` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '异常信息',
  `start_time` datetime DEFAULT NULL COMMENT '执行开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '执行结束时间',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`job_log_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='定时任务调度日志表';

CREATE TABLE `sys_logininfor` (
  `info_id` bigint NOT NULL AUTO_INCREMENT COMMENT '访问ID',
  `user_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '用户账号',
  `ipaddr` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '登录IP地址',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '登录状态（0成功 1失败）',
  `msg` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '提示信息',
  `access_time` datetime DEFAULT NULL COMMENT '访问时间',
  PRIMARY KEY (`info_id`) USING BTREE,
  KEY `idx_sys_logininfor_s` (`status`) USING BTREE,
  KEY `idx_sys_logininfor_lt` (`access_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='系统访问记录';

CREATE TABLE `sys_menu` (
  `menu_id` bigint NOT NULL AUTO_INCREMENT COMMENT '菜单ID',
  `menu_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '菜单名称',
  `parent_id` bigint DEFAULT '0' COMMENT '父菜单ID',
  `order_num` int DEFAULT '0' COMMENT '显示顺序',
  `path` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '路由地址',
  `component` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '组件路径',
  `query` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '路由参数',
  `route_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '路由名称',
  `is_frame` int DEFAULT '1' COMMENT '是否为外链（0是 1否）',
  `is_cache` int DEFAULT '0' COMMENT '是否缓存（0缓存 1不缓存）',
  `menu_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '菜单类型（M目录 C菜单 F按钮）',
  `visible` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '菜单状态（0显示 1隐藏）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '菜单状态（0正常 1停用）',
  `perms` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '权限标识',
  `icon` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '#' COMMENT '菜单图标',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`menu_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='菜单权限表';

CREATE TABLE `sys_notice` (
  `notice_id` int NOT NULL AUTO_INCREMENT COMMENT '公告ID',
  `notice_title` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '公告标题',
  `notice_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '公告类型（1通知 2公告）',
  `notice_content` longblob COMMENT '公告内容',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '公告状态（0正常 1关闭）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`notice_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='通知公告表';

CREATE TABLE `sys_notice_read` (
  `read_id` bigint NOT NULL AUTO_INCREMENT COMMENT '已读主键',
  `notice_id` int NOT NULL COMMENT '公告id',
  `user_id` bigint NOT NULL COMMENT '用户id',
  `read_time` datetime NOT NULL COMMENT '阅读时间',
  PRIMARY KEY (`read_id`) USING BTREE,
  UNIQUE KEY `uk_user_notice` (`user_id`,`notice_id`) USING BTREE COMMENT '同一用户同一公告只记录一次'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='公告已读记录表';

CREATE TABLE `sys_oper_log` (
  `oper_id` bigint NOT NULL AUTO_INCREMENT COMMENT '日志主键',
  `title` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '模块标题',
  `business_type` int DEFAULT '0' COMMENT '业务类型（0其它 1新增 2修改 3删除）',
  `method` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '方法名称',
  `request_method` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '请求方式',
  `operator_type` int DEFAULT '0' COMMENT '操作类别（0其它 1后台用户 2手机端用户）',
  `oper_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '操作人员',
  `dept_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '部门名称',
  `oper_url` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '请求URL',
  `oper_ip` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '主机地址',
  `oper_location` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '操作地点',
  `oper_param` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '请求参数',
  `json_result` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '返回参数',
  `status` int DEFAULT '0' COMMENT '操作状态（0正常 1异常）',
  `error_msg` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '错误消息',
  `oper_time` datetime DEFAULT NULL COMMENT '操作时间',
  `cost_time` bigint DEFAULT '0' COMMENT '消耗时间',
  PRIMARY KEY (`oper_id`) USING BTREE,
  KEY `idx_sys_oper_log_bt` (`business_type`) USING BTREE,
  KEY `idx_sys_oper_log_s` (`status`) USING BTREE,
  KEY `idx_sys_oper_log_ot` (`oper_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='操作日志记录';

CREATE TABLE `sys_post` (
  `post_id` bigint NOT NULL AUTO_INCREMENT COMMENT '岗位ID',
  `post_code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '岗位编码',
  `post_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '岗位名称',
  `post_sort` int NOT NULL COMMENT '显示顺序',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '状态（0正常 1停用）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`post_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='岗位信息表';

CREATE TABLE `sys_role` (
  `role_id` bigint NOT NULL AUTO_INCREMENT COMMENT '角色ID',
  `role_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '角色名称',
  `role_key` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '角色权限字符串',
  `role_sort` int NOT NULL COMMENT '显示顺序',
  `data_scope` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '1' COMMENT '数据范围（1：全部数据权限 2：自定数据权限 3：本部门数据权限 4：本部门及以下数据权限）',
  `menu_check_strictly` tinyint(1) DEFAULT '1' COMMENT '菜单树选择项是否关联显示',
  `dept_check_strictly` tinyint(1) DEFAULT '1' COMMENT '部门树选择项是否关联显示',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '角色状态（0正常 1停用）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`role_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='角色信息表';

CREATE TABLE `sys_role_dept` (
  `role_id` bigint NOT NULL COMMENT '角色ID',
  `dept_id` bigint NOT NULL COMMENT '部门ID',
  PRIMARY KEY (`role_id`,`dept_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='角色和部门关联表';

CREATE TABLE `sys_role_menu` (
  `role_id` bigint NOT NULL COMMENT '角色ID',
  `menu_id` bigint NOT NULL COMMENT '菜单ID',
  PRIMARY KEY (`role_id`,`menu_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='角色和菜单关联表';

CREATE TABLE `sys_user` (
  `user_id` bigint NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `dept_id` bigint DEFAULT NULL COMMENT '部门ID',
  `user_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '用户账号',
  `nick_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '用户昵称',
  `user_type` varchar(2) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '00' COMMENT '用户类型（00系统用户）',
  `email` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '用户邮箱',
  `phonenumber` varchar(11) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '手机号码',
  `sex` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '用户性别（0男 1女 2未知）',
  `avatar` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '头像地址',
  `password` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '密码',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '账号状态（0正常 1停用）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `login_ip` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '最后登录IP',
  `login_date` datetime DEFAULT NULL COMMENT '最后登录时间',
  `pwd_update_date` datetime DEFAULT NULL COMMENT '密码最后更新时间',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '创建者',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT '' COMMENT '更新者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL COMMENT '备注',
  `portal_active_user_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin GENERATED ALWAYS AS ((case when (`del_flag` = _utf8mb4'0') then `user_name` else NULL end)) STORED,
  `portal_active_email` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin GENERATED ALWAYS AS ((case when ((`del_flag` = _utf8mb4'0') and (trim(`email`) <> _utf8mb4'')) then lower(trim(`email`)) else NULL end)) STORED,
  `im_signature` varchar(200) COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT 'IM个人签名（资料卡展示，本人可改）',
  `pat_suffix` varchar(50) COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '拍一拍用语后缀（空=默认"拍了拍"；如"的肩膀"）',
  `email_verified` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '邮箱已验证（0未验证登录受限 1已验证）',
  PRIMARY KEY (`user_id`) USING BTREE,
  UNIQUE KEY `uk_portal_active_user_name` (`portal_active_user_name`),
  UNIQUE KEY `uk_portal_active_email` (`portal_active_email`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='用户信息表';

CREATE TABLE `sys_user_post` (
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `post_id` bigint NOT NULL COMMENT '岗位ID',
  PRIMARY KEY (`user_id`,`post_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='用户与岗位关联表';

CREATE TABLE `sys_user_role` (
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `role_id` bigint NOT NULL COMMENT '角色ID',
  PRIMARY KEY (`user_id`,`role_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin ROW_FORMAT=DYNAMIC COMMENT='用户和角色关联表';

CREATE TABLE `sys_user_wechat` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '绑定记录ID',
  `user_id` bigint NOT NULL COMMENT '用户ID（sys_user.user_id）',
  `platform` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '微信平台（WEBSITE开放平台网站应用扫码 OA认证服务号网页授权）',
  `appid` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '微信应用appid（绑定以 platform+appid+openid 为准）',
  `openid` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '微信openid（应用内用户标识）',
  `unionid` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '微信unionid（开放平台主体统一标识，可能为空；空时不参与唯一约束）',
  `nickname` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '绑定时微信昵称快照（留痕，不回写用户资料）',
  `avatar` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '绑定时微信头像URL快照',
  `sex` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '微信性别原值（微信语义 1男 2女 0未知；写 sys_user.sex 时另行转换）',
  `country` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '微信返回国家',
  `province` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '微信返回省份',
  `city` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '微信返回城市',
  `language` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '微信返回语言（zh_CN 等）',
  `privilege` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '微信特权信息（JSON 数组原文，扫码登录为空）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '绑定状态（0绑定中 1已解绑留痕）',
  `bind_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '绑定时间',
  `unbind_time` datetime(3) DEFAULT NULL COMMENT '解绑时间（status=1 时有值）',
  `active_openid` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin GENERATED ALWAYS AS ((case when (`status` = _utf8mb4'0') then `openid` else NULL end)) STORED,
  `active_unionid` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin GENERATED ALWAYS AS ((case when ((`status` = _utf8mb4'0') and (`unionid` <> _utf8mb4'')) then `unionid` else NULL end)) STORED,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_user_wechat_openid` (`platform`,`appid`,`active_openid`),
  UNIQUE KEY `uk_sys_user_wechat_unionid` (`active_unionid`),
  KEY `idx_sys_user_wechat_user` (`user_id`,`status`),
  CONSTRAINT `chk_sys_user_wechat_status` CHECK ((`status` in (_utf8mb4'0',_utf8mb4'1')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='用户微信绑定表';

CREATE TABLE `user_mail_config` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `smtp_host` varchar(128) DEFAULT NULL,
  `smtp_port` int DEFAULT NULL,
  `smtp_username` varchar(128) DEFAULT NULL,
  `smtp_password_encrypted` varchar(1024) DEFAULT NULL COMMENT 'AES-256-GCM密文',
  `smtp_ssl` tinyint(1) NOT NULL DEFAULT '1',
  `receive_rules` text,
  `template_preference` varchar(128) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_mail_config_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门户用户邮件配置';

CREATE TABLE `graph_checkpoint` (
  `checkpoint_id` varchar(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `thread_id` varchar(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `node_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `next_node_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `state_data` json NOT NULL,
  `saved_at` timestamp NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`checkpoint_id`) USING BTREE,
  KEY `GRAPH_FK_THREAD` (`thread_id`) USING BTREE,
  CONSTRAINT `GRAPH_FK_THREAD` FOREIGN KEY (`thread_id`) REFERENCES `graph_thread` (`thread_id`) ON DELETE CASCADE ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC;

CREATE TABLE `kb_image` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `document_id` bigint NOT NULL COMMENT '所属文档 kb_document.id',
  `file_url` varchar(500) NOT NULL COMMENT '图片相对路径 形如 /statics/kb/xxx.png（文件服务根目录 kb 子目录 匿名可访问）',
  `file_name` varchar(255) DEFAULT NULL COMMENT 'docx 内的原文件名 如 image1.png',
  `mime` varchar(64) NOT NULL COMMENT 'MIME 类型 image/png 等',
  `size_bytes` bigint NOT NULL DEFAULT '0' COMMENT '图片字节数',
  `content_hash` char(64) NOT NULL COMMENT '图片字节 SHA-256 十六进制 重新分片时同图复用识别结果',
  `description` text COMMENT '视觉模型生成的中文描述 亦是检索分片的正文',
  `status` varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING待识别 READY已识别 FAILED识别失败',
  `error_msg` varchar(500) DEFAULT NULL COMMENT '识别失败原因',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_kb_image_doc_hash` (`document_id`,`content_hash`),
  CONSTRAINT `fk_kb_image_document` FOREIGN KEY (`document_id`) REFERENCES `kb_document` (`id`) ON DELETE CASCADE,
  CONSTRAINT `chk_kb_image_status` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'READY',_utf8mb4'FAILED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 知识库文档图片';

CREATE TABLE `kb_chunk` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `document_id` bigint NOT NULL COMMENT '所属文档 kb_document.id',
  `seq` int NOT NULL COMMENT '块序号 从 1 起',
  `content` text NOT NULL COMMENT '块内容 含文档标题与章节路径前缀',
  `char_count` int NOT NULL DEFAULT '0' COMMENT '块字符数',
  `embedding` longblob COMMENT '向量 float32 小端序列 已做 L2 归一化 未配置向量模型时为空',
  `embedding_dim` smallint DEFAULT NULL COMMENT '向量维度',
  `embedding_model` varchar(96) DEFAULT NULL COMMENT '向量模型签名（模型标识:维度）',
  `image_id` bigint DEFAULT NULL COMMENT '关联的图片 kb_image.id（图片描述分片专用，文本分片为 NULL）',
  `enabled` tinyint NOT NULL DEFAULT '1' COMMENT '1 启用 0 停用（停用的分片不参与检索）',
  `edited` tinyint NOT NULL DEFAULT '0' COMMENT '1 人工修改或新增过',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_kb_chunk_doc_seq` (`document_id`,`seq`),
  KEY `fk_kb_chunk_image` (`image_id`),
  FULLTEXT KEY `ft_kb_chunk_content` (`content`) /*!50100 WITH PARSER `ngram` */ ,
  CONSTRAINT `fk_kb_chunk_document` FOREIGN KEY (`document_id`) REFERENCES `kb_document` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_kb_chunk_image` FOREIGN KEY (`image_id`) REFERENCES `kb_image` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 知识库文档分块';

START TRANSACTION;

-- 平台配置与字典
INSERT INTO `sys_config` (`config_id`, `config_name`, `config_key`, `config_value`, `config_type`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`) VALUES
  (1,'主框架页-默认皮肤样式名称','sys.index.skinName','skin-blue','Y','admin','2026-11-23 10:13:56','',NULL,'蓝色 skin-blue、绿色 skin-green、紫色 skin-purple、红色 skin-red、黄色 skin-yellow'),
  (3,'主框架页-侧边栏主题','sys.index.sideTheme','theme-dark','Y','admin','2026-11-23 10:13:56','',NULL,'深色主题theme-dark，浅色主题theme-light'),
  (4,'账号自助-是否开启用户注册功能','sys.account.registerUser','true','Y','admin','2026-11-23 10:13:56','',NULL,'是否开启注册用户功能（true开启，false关闭）'),
  (5,'用户登录-黑名单列表','sys.login.blackIPList','','Y','admin','2026-11-23 10:13:56','',NULL,'设置登录IP黑名单限制，多个匹配项以;分隔，支持匹配（*通配、网段）'),
  (6,'用户管理-初始密码修改策略','sys.account.initPasswordModify','1','Y','admin','2026-11-23 10:13:56','',NULL,'0：初始密码修改策略关闭，没有任何提示，1：提醒用户，如果未修改初始密码，则在登录时就会提醒修改密码对话框'),
  (7,'用户管理-账号密码更新周期','sys.account.passwordValidateDays','0','Y','admin','2026-11-23 10:13:56','',NULL,'密码更新周期（填写数字，数据初始化值为0不限制，若修改必须为大于0小于365的正整数），如果超过这个周期登录系统时，则在登录时就会提醒修改密码对话框'),
  (8,'用户管理-密码字符范围','sys.account.chrtype','0','Y','admin','2026-11-23 10:13:56','',NULL,'默认任意字符范围，0任意（密码可以输入任意字符），1数字（密码只能为0-9数字），2英文字母（密码只能为a-z和A-Z字母），3字母和数字（密码必须包含字母，数字）,4字母数字和特殊字符（目前支持的特殊字符包括：~!@#$%^&*()-=_+）');

INSERT INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES
  (100,0,'0','默认部门',0,NULL,NULL,NULL,'0','0','admin','2026-11-15 00:00:00','',NULL);

INSERT INTO `sys_post` (`post_id`, `post_code`, `post_name`, `post_sort`, `status`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`) VALUES
  (1,'ceo','董事长',1,'0','admin','2026-11-23 10:13:56','',NULL,''),
  (2,'se','项目经理',2,'0','admin','2026-11-23 10:13:56','',NULL,''),
  (3,'hr','人力资源',3,'0','admin','2026-11-23 10:13:56','',NULL,''),
  (4,'user','普通员工',4,'0','admin','2026-11-23 10:13:57','',NULL,'');

INSERT INTO `sys_dict_type` (`dict_id`, `dict_name`, `dict_type`, `status`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`) VALUES
  (1,'用户性别','sys_user_sex','0','admin','2026-11-23 10:13:56','',NULL,'用户性别列表'),
  (2,'菜单状态','sys_show_hide','0','admin','2026-11-23 10:13:56','',NULL,'菜单状态列表'),
  (3,'系统开关','sys_normal_disable','0','admin','2026-11-23 10:13:56','',NULL,'系统开关列表'),
  (4,'任务状态','sys_job_status','0','admin','2026-11-23 10:13:56','',NULL,'任务状态列表'),
  (5,'任务分组','sys_job_group','0','admin','2026-11-23 10:13:56','',NULL,'任务分组列表'),
  (6,'系统是否','sys_yes_no','0','admin','2026-11-23 10:13:56','',NULL,'系统是否列表'),
  (7,'通知类型','sys_notice_type','0','admin','2026-11-23 10:13:56','',NULL,'通知类型列表'),
  (8,'通知状态','sys_notice_status','0','admin','2026-11-23 10:13:56','',NULL,'通知状态列表'),
  (9,'操作类型','sys_oper_type','0','admin','2026-11-23 10:13:56','',NULL,'操作类型列表'),
  (10,'系统状态','sys_common_status','0','admin','2026-11-23 10:13:56','',NULL,'登录状态列表');

INSERT INTO `sys_dict_data` (`dict_code`, `dict_sort`, `dict_label`, `dict_value`, `dict_type`, `css_class`, `list_class`, `is_default`, `status`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`) VALUES
  (1,1,'男','0','sys_user_sex','','','Y','0','admin','2026-11-23 10:13:56','',NULL,'性别男'),
  (2,2,'女','1','sys_user_sex','','','N','0','admin','2026-11-23 10:13:56','',NULL,'性别女'),
  (3,3,'未知','2','sys_user_sex','','','N','0','admin','2026-11-23 10:13:56','',NULL,'性别未知'),
  (4,1,'显示','0','sys_show_hide','','primary','Y','0','admin','2026-11-23 10:13:56','',NULL,'显示菜单'),
  (5,2,'隐藏','1','sys_show_hide','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'隐藏菜单'),
  (6,1,'正常','0','sys_normal_disable','','primary','Y','0','admin','2026-11-23 10:13:56','',NULL,'正常状态'),
  (7,2,'停用','1','sys_normal_disable','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'停用状态'),
  (8,1,'正常','0','sys_job_status','','primary','Y','0','admin','2026-11-23 10:13:56','',NULL,'正常状态'),
  (9,2,'暂停','1','sys_job_status','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'停用状态'),
  (10,1,'默认','DEFAULT','sys_job_group','','','Y','0','admin','2026-11-23 10:13:56','',NULL,'默认分组'),
  (11,2,'系统','SYSTEM','sys_job_group','','','N','0','admin','2026-11-23 10:13:56','',NULL,'系统分组'),
  (12,1,'是','Y','sys_yes_no','','primary','Y','0','admin','2026-11-23 10:13:56','',NULL,'系统默认是'),
  (13,2,'否','N','sys_yes_no','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'系统默认否'),
  (14,1,'通知','1','sys_notice_type','','warning','Y','0','admin','2026-11-23 10:13:56','',NULL,'通知'),
  (15,2,'公告','2','sys_notice_type','','success','N','0','admin','2026-11-23 10:13:56','',NULL,'公告'),
  (16,1,'正常','0','sys_notice_status','','primary','Y','0','admin','2026-11-23 10:13:56','',NULL,'正常状态'),
  (17,2,'关闭','1','sys_notice_status','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'关闭状态'),
  (18,99,'其他','0','sys_oper_type','','info','N','0','admin','2026-11-23 10:13:56','',NULL,'其他操作'),
  (19,1,'新增','1','sys_oper_type','','info','N','0','admin','2026-11-23 10:13:56','',NULL,'新增操作'),
  (20,2,'修改','2','sys_oper_type','','info','N','0','admin','2026-11-23 10:13:56','',NULL,'修改操作'),
  (21,3,'删除','3','sys_oper_type','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'删除操作'),
  (22,4,'授权','4','sys_oper_type','','primary','N','0','admin','2026-11-23 10:13:56','',NULL,'授权操作'),
  (23,5,'导出','5','sys_oper_type','','warning','N','0','admin','2026-11-23 10:13:56','',NULL,'导出操作'),
  (24,6,'导入','6','sys_oper_type','','warning','N','0','admin','2026-11-23 10:13:56','',NULL,'导入操作'),
  (25,7,'强退','7','sys_oper_type','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'强退操作'),
  (26,8,'生成代码','8','sys_oper_type','','warning','N','0','admin','2026-11-23 10:13:56','',NULL,'生成操作'),
  (27,9,'清空数据','9','sys_oper_type','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'清空操作'),
  (28,1,'成功','0','sys_common_status','','primary','N','0','admin','2026-11-23 10:13:56','',NULL,'正常状态'),
  (29,2,'失败','1','sys_common_status','','danger','N','0','admin','2026-11-23 10:13:56','',NULL,'停用状态');

-- 菜单与角色权限
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `route_name`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`) VALUES
  (1,'系统管理',0,1,'system',NULL,'','',1,0,'M','0','0','','system','admin','2026-11-23 10:13:56','',NULL,'系统管理目录'),
  (2,'系统监控',0,2,'monitor',NULL,'','',1,0,'M','0','0','','monitor','admin','2026-11-23 10:13:56','',NULL,'系统监控目录'),
  (3,'系统工具',0,3,'tool',NULL,'','',1,0,'M','0','0','','tool','admin','2026-11-23 10:13:56','',NULL,'系统工具目录'),
  (100,'用户管理',1,1,'user','system/user/index','','',1,0,'C','0','0','system:user:list','user','admin','2026-11-23 10:13:56','',NULL,'用户管理菜单'),
  (101,'角色管理',1,2,'role','system/role/index','','',1,0,'C','0','0','system:role:list','peoples','admin','2026-11-23 10:13:56','',NULL,'角色管理菜单'),
  (102,'菜单管理',1,3,'menu','system/menu/index','','',1,0,'C','0','0','system:menu:list','tree-table','admin','2026-11-23 10:13:56','',NULL,'菜单管理菜单'),
  (103,'部门管理',1,4,'dept','system/dept/index','','',1,0,'C','0','0','system:dept:list','tree','admin','2026-11-23 10:13:56','',NULL,'部门管理菜单'),
  (104,'岗位管理',1,5,'post','system/post/index','','',1,0,'C','0','0','system:post:list','post','admin','2026-11-23 10:13:56','',NULL,'岗位管理菜单'),
  (105,'字典管理',1,6,'dict','system/dict/index','','',1,0,'C','0','0','system:dict:list','dict','admin','2026-11-23 10:13:56','',NULL,'字典管理菜单'),
  (106,'参数设置',1,7,'config','system/config/index','','',1,0,'C','0','0','system:config:list','edit','admin','2026-11-23 10:13:56','',NULL,'参数设置菜单'),
  (107,'通知公告',1,8,'notice','system/notice/index','','',1,0,'C','0','0','system:notice:list','message','admin','2026-11-23 10:13:56','',NULL,'通知公告菜单'),
  (108,'日志管理',1,9,'log','','','',1,0,'M','0','0','','log','admin','2026-11-23 10:13:56','',NULL,'日志管理菜单'),
  (109,'在线用户',2,1,'online','monitor/online/index','','',1,0,'C','0','0','monitor:online:list','online','admin','2026-11-23 10:13:56','',NULL,'在线用户菜单'),
  (110,'定时任务',2,2,'job','monitor/job/index','','',1,0,'C','0','0','monitor:job:list','job','admin','2026-11-23 10:13:56','',NULL,'定时任务菜单'),
  (111,'服务监控',2,1,'server','monitor/server/index',NULL,'ServerMonitor',1,0,'C','0','0','monitor:server','server','admin','2026-11-15 00:00:00','',NULL,'服务器监控（CPU/内存/JVM/磁盘实时信息）'),
  (112,'缓存监控',2,2,'cache','monitor/cache/index',NULL,'CacheMonitor',1,0,'C','0','0','monitor:cache','redis','admin','2026-11-15 00:00:00','',NULL,'Redis 缓存监控（服务器信息与 key 空间统计）'),
  (113,'缓存列表',2,3,'cache-list','monitor/cache/list',NULL,'CacheList',1,0,'C','0','0','monitor:cache:list','list','admin','2026-11-15 00:00:00','',NULL,'Redis 缓存列表（按缓存名称浏览键、查看值与清理）'),
  (114,'表单构建',3,1,'build','tool/build/index','','',1,0,'C','0','0','tool:build:list','build','admin','2026-11-23 10:13:56','',NULL,'表单构建菜单'),
  (115,'代码生成',3,2,'gen','tool/gen/index','','',1,0,'C','0','0','tool:gen:list','code','admin','2026-11-23 10:13:56','',NULL,'代码生成菜单'),
  (130,'清理指定键',113,1,'',NULL,NULL,NULL,1,0,'F','0','0','monitor:cache:clearCacheKey','#','admin','2026-11-15 00:00:00','',NULL,'缓存列表：清理单个键'),
  (131,'清理指定缓存名',113,2,'',NULL,NULL,NULL,1,0,'F','0','0','monitor:cache:clearCacheName','#','admin','2026-11-15 00:00:00','',NULL,'缓存列表：清理某前缀下全部键'),
  (132,'清空全部缓存',113,3,'',NULL,NULL,NULL,1,0,'F','0','0','monitor:cache:clearAllCache','#','admin','2026-11-15 00:00:00','',NULL,'缓存列表：清空 Redis 当前库全部 key（含在线令牌）'),
  (500,'操作日志',108,1,'operlog','system/operlog/index','','',1,0,'C','0','0','system:operlog:list','form','admin','2026-11-23 10:13:56','',NULL,'操作日志菜单'),
  (501,'登录日志',108,2,'logininfor','system/logininfor/index','','',1,0,'C','0','0','system:logininfor:list','logininfor','admin','2026-11-23 10:13:56','',NULL,'登录日志菜单'),
  (1000,'用户查询',100,1,'','','','',1,0,'F','0','0','system:user:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1001,'用户新增',100,2,'','','','',1,0,'F','0','0','system:user:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1002,'用户修改',100,3,'','','','',1,0,'F','0','0','system:user:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1003,'用户删除',100,4,'','','','',1,0,'F','0','0','system:user:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1004,'用户导出',100,5,'','','','',1,0,'F','0','0','system:user:export','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1005,'用户导入',100,6,'','','','',1,0,'F','0','0','system:user:import','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1006,'重置密码',100,7,'','','','',1,0,'F','0','0','system:user:resetPwd','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1007,'角色查询',101,1,'','','','',1,0,'F','0','0','system:role:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1008,'角色新增',101,2,'','','','',1,0,'F','0','0','system:role:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1009,'角色修改',101,3,'','','','',1,0,'F','0','0','system:role:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1010,'角色删除',101,4,'','','','',1,0,'F','0','0','system:role:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1011,'角色导出',101,5,'','','','',1,0,'F','0','0','system:role:export','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1012,'菜单查询',102,1,'','','','',1,0,'F','0','0','system:menu:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1013,'菜单新增',102,2,'','','','',1,0,'F','0','0','system:menu:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1014,'菜单修改',102,3,'','','','',1,0,'F','0','0','system:menu:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1015,'菜单删除',102,4,'','','','',1,0,'F','0','0','system:menu:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1016,'部门查询',103,1,'','','','',1,0,'F','0','0','system:dept:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1017,'部门新增',103,2,'','','','',1,0,'F','0','0','system:dept:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1018,'部门修改',103,3,'','','','',1,0,'F','0','0','system:dept:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1019,'部门删除',103,4,'','','','',1,0,'F','0','0','system:dept:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1020,'岗位查询',104,1,'','','','',1,0,'F','0','0','system:post:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1021,'岗位新增',104,2,'','','','',1,0,'F','0','0','system:post:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1022,'岗位修改',104,3,'','','','',1,0,'F','0','0','system:post:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1023,'岗位删除',104,4,'','','','',1,0,'F','0','0','system:post:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1024,'岗位导出',104,5,'','','','',1,0,'F','0','0','system:post:export','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1025,'字典查询',105,1,'#','','','',1,0,'F','0','0','system:dict:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1026,'字典新增',105,2,'#','','','',1,0,'F','0','0','system:dict:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1027,'字典修改',105,3,'#','','','',1,0,'F','0','0','system:dict:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1028,'字典删除',105,4,'#','','','',1,0,'F','0','0','system:dict:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1029,'字典导出',105,5,'#','','','',1,0,'F','0','0','system:dict:export','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1030,'参数查询',106,1,'#','','','',1,0,'F','0','0','system:config:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1031,'参数新增',106,2,'#','','','',1,0,'F','0','0','system:config:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1032,'参数修改',106,3,'#','','','',1,0,'F','0','0','system:config:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1033,'参数删除',106,4,'#','','','',1,0,'F','0','0','system:config:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1034,'参数导出',106,5,'#','','','',1,0,'F','0','0','system:config:export','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1035,'公告查询',107,1,'#','','','',1,0,'F','0','0','system:notice:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1036,'公告新增',107,2,'#','','','',1,0,'F','0','0','system:notice:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1037,'公告修改',107,3,'#','','','',1,0,'F','0','0','system:notice:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1038,'公告删除',107,4,'#','','','',1,0,'F','0','0','system:notice:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1039,'操作查询',500,1,'#','','','',1,0,'F','0','0','system:operlog:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1040,'操作删除',500,2,'#','','','',1,0,'F','0','0','system:operlog:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1041,'日志导出',500,3,'#','','','',1,0,'F','0','0','system:operlog:export','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1042,'登录查询',501,1,'#','','','',1,0,'F','0','0','system:logininfor:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1043,'登录删除',501,2,'#','','','',1,0,'F','0','0','system:logininfor:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1044,'日志导出',501,3,'#','','','',1,0,'F','0','0','system:logininfor:export','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1045,'账户解锁',501,4,'#','','','',1,0,'F','0','0','system:logininfor:unlock','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1046,'在线查询',109,1,'#','','','',1,0,'F','0','0','monitor:online:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1047,'批量强退',109,2,'#','','','',1,0,'F','0','0','monitor:online:batchLogout','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1048,'单条强退',109,3,'#','','','',1,0,'F','0','0','monitor:online:forceLogout','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1049,'任务查询',110,1,'#','','','',1,0,'F','0','0','monitor:job:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1050,'任务新增',110,2,'#','','','',1,0,'F','0','0','monitor:job:add','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1051,'任务修改',110,3,'#','','','',1,0,'F','0','0','monitor:job:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1052,'任务删除',110,4,'#','','','',1,0,'F','0','0','monitor:job:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1053,'状态修改',110,5,'#','','','',1,0,'F','0','0','monitor:job:changeStatus','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1054,'任务导出',110,6,'#','','','',1,0,'F','0','0','monitor:job:export','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1055,'生成查询',115,1,'#','','','',1,0,'F','0','0','tool:gen:query','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1056,'生成修改',115,2,'#','','','',1,0,'F','0','0','tool:gen:edit','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1057,'生成删除',115,3,'#','','','',1,0,'F','0','0','tool:gen:remove','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1058,'导入代码',115,2,'#','','','',1,0,'F','0','0','tool:gen:import','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1059,'预览代码',115,4,'#','','','',1,0,'F','0','0','tool:gen:preview','#','admin','2026-11-23 10:13:56','',NULL,''),
  (1060,'生成代码',115,5,'#','','','',1,0,'F','0','0','tool:gen:code','#','admin','2026-11-23 10:13:56','',NULL,''),
  (2000,'邮件中心',2117,5,'email',NULL,'','',1,0,'M','0','0','','message','integration','2026-11-15 00:00:00','',NULL,'邮件管理微服务目录'),
  (2001,'收件人管理',2000,1,'recipient','email/recipients','','',1,0,'C','0','0','','peoples','integration','2026-11-15 00:00:00','admin','2026-11-15 00:00:00','收件人/发送/日志（迁移自邮件系统）'),
  (2020,'简历筛选',2117,7,'resume',NULL,'','',1,0,'M','0','0','','peoples','integration','2026-11-15 00:00:00','',NULL,'人事简历智能筛选目录'),
  (2021,'候选人看板',2020,1,'board','resume/index','','',1,0,'C','0','0','','form','integration','2026-11-15 00:00:00','',NULL,'候选人提交/流程看板（匿名可用）'),
  (2022,'筛选管理',2020,2,'manage',NULL,'','',1,0,'M','0','0','','list','integration','2026-11-15 00:00:00','admin','2026-11-15 00:00:00','岗位/规则/提交记录管理（需登录）'),
  (2040,'AI助手',2117,9,'ai',NULL,'','',1,0,'M','0','0','','robot','integration','2026-11-15 00:00:00','',NULL,'AI 智能问答微服务目录'),
  (2041,'智能问答',2040,1,'chat','ai/chat/index','','',1,0,'C','0','0','ai:chat:list','message','integration','2026-11-15 00:00:00','',NULL,'NL2SQL 智能问答'),
  (2042,'用户总览',2040,2,'overview','ai/overview/index','','',1,0,'C','0','0','ai:overview:list','user','integration','2026-11-15 00:00:00','',NULL,'AI 用户调用总览'),
  (2043,'统计看板',2040,3,'dashboard','ai/dashboard/index','','',1,0,'C','0','0','ai:dashboard:list','chart','integration','2026-11-15 00:00:00','',NULL,'AI 调用统计图表'),
  (2044,'技能管理',2040,4,'skill','ai/skill/index','','',1,0,'C','0','0','ai:skill:list','component','integration','2026-11-15 00:00:00','',NULL,'AI Skill 进化管理'),
  (2045,'敏感词管理',2040,5,'sensitive','ai/sensitive/index','','',1,0,'C','0','0','ai:sensitive:list','lock','integration','2026-11-15 00:00:00','',NULL,'AI 敏感词'),
  (2046,'MCP工具',2040,6,'mcp','ai/mcp/index','','',1,0,'C','0','0','ai:mcp:list','tool','integration','2026-11-15 00:00:00','',NULL,'AI MCP 工具管理'),
  (2047,'SQL审计日志',2040,7,'sqllog','ai/sqllog/index','','',1,0,'C','0','0','ai:sqllog:list','log','integration','2026-11-15 00:00:00','',NULL,'NL2SQL 执行审计'),
  (2101,'岗位管理',2022,1,'positions','resume/admin/positions',NULL,'',1,0,'C','0','0',NULL,'post','admin','2026-11-15 00:00:00','',NULL,'简历筛选-岗位管理（自 resume/admin.vue 拆分）'),
  (2102,'筛选规则',2022,2,'rules','resume/admin/rules',NULL,'',1,0,'C','0','0',NULL,'checkbox','admin','2026-11-15 00:00:00','',NULL,'简历筛选-筛选规则（自 resume/admin.vue 拆分）'),
  (2103,'IP 管理',2022,3,'ips','resume/admin/ips',NULL,'',1,0,'C','0','0',NULL,'client','admin','2026-11-15 00:00:00','',NULL,'简历筛选-IP管理（自 resume/admin.vue 拆分）'),
  (2104,'提交记录',2022,4,'records','resume/admin/records',NULL,'',1,0,'C','0','0',NULL,'clipboard','admin','2026-11-15 00:00:00','',NULL,'简历筛选-提交记录（自 resume/admin.vue 拆分）'),
  (2105,'发送邮件',2000,2,'send','email/send',NULL,'',1,0,'C','0','0',NULL,'email','admin','2026-11-15 00:00:00','',NULL,'邮件管理-发送邮件（自 email/index.vue 拆分）'),
  (2106,'发送日志',2000,3,'logs','email/logs',NULL,'',1,0,'C','0','0',NULL,'log','admin','2026-11-15 00:00:00','',NULL,'邮件管理-发送日志（自 email/index.vue 拆分）'),
  (2107,'模型配置',2040,8,'model','ai/model/index',NULL,'',1,0,'C','0','0','ai:model:list','server','admin','2026-11-15 00:00:00','',NULL,'AI 模型配置管理（多服务商/互斥启用/全局生效）'),
  (2108,'模型查询',2107,1,'',NULL,NULL,'',1,0,'F','0','0','ai:model:query','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2109,'模型新增',2107,2,'',NULL,NULL,'',1,0,'F','0','0','ai:model:add','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2110,'模型修改',2107,3,'',NULL,NULL,'',1,0,'F','0','0','ai:model:edit','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2111,'模型启停',2107,4,'',NULL,NULL,'',1,0,'F','0','0','ai:model:status','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2112,'模型删除',2107,5,'',NULL,NULL,'',1,0,'F','0','0','ai:model:remove','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2113,'测试连接',2107,6,'',NULL,NULL,'',1,0,'F','0','0','ai:model:test','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2114,'聊天管理',2117,55,'im',NULL,NULL,'',1,0,'M','0','0','','wechat','admin','2026-11-15 00:00:00','',NULL,'即时聊天审计目录'),
  (2115,'聊天记录',2114,1,'chatlog','im/chatlog/index',NULL,'',1,0,'C','0','0','im:chat:list','message','admin','2026-11-15 00:00:00','',NULL,'全部用户一对一会话与消息审计'),
  (2116,'查看对话',2115,1,'',NULL,NULL,'',1,0,'F','0','0','im:chat:query','#','admin','2026-11-15 00:00:00','',NULL,'查看会话消息明细'),
  (2117,'门户管理',0,10,'forum',NULL,NULL,'',1,0,'M','0','0','','list','admin','2026-11-15 00:00:00','',NULL,'门户论坛帖子管理目录'),
  (2118,'帖子管理',2117,20,'post','forum/post/index',NULL,'ForumPost',1,0,'C','0','0','forum:post:list','form','admin','2026-11-15 00:00:00','',NULL,'全部帖子查看/编辑/删除（论坛管理员）'),
  (2119,'帖子查询',2118,1,'',NULL,NULL,'',1,0,'F','0','0','forum:post:query','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2120,'帖子修改',2118,2,'',NULL,NULL,'',1,0,'F','0','0','forum:post:edit','#','admin','2026-11-15 00:00:00','',NULL,'编辑任意帖子'),
  (2121,'帖子删除',2118,3,'',NULL,NULL,'',1,0,'F','0','0','forum:post:remove','#','admin','2026-11-15 00:00:00','',NULL,'删除任意帖子'),
  (2122,'群聊记录',2114,2,'grouplog','im/grouplog/index',NULL,'',1,0,'C','0','0','im:chat:list','peoples','admin','2026-11-15 00:00:00','',NULL,'全部群聊会话与消息审计（管理员视角不带入群水位，解散群留痕可查）'),
  (2123,'查看群对话',2122,1,'',NULL,NULL,'',1,0,'F','0','0','im:chat:query','#','admin','2026-11-15 00:00:00','',NULL,'查看群消息明细'),
  (2124,'游戏管理',2117,70,'game',NULL,NULL,'',1,0,'M','0','0','','component','admin','2026-11-15 00:00:00','',NULL,'游戏模块管理目录（后续新游戏管理页挂此目录下）'),
  (2125,'对局记录',2124,1,'record','game/record/index',NULL,'GameRecord',1,0,'C','0','0','game:record:list','form','admin','2026-11-15 00:00:00','',NULL,'全部对局审计：列表筛选/详情/最终棋盘可视化/落子按步回放（route_name 必填防与门户路由撞名 404）'),
  (2126,'查看对局',2125,1,'',NULL,NULL,'',1,0,'F','0','0','game:record:query','#','admin','2026-11-15 00:00:00','',NULL,'查看对局详情与落子记录'),
  (2127,'战绩排行',2124,2,'stats','game/stats/index',NULL,'GameStats',1,0,'C','0','0','game:stats:list','peoples','admin','2026-11-15 00:00:00','',NULL,'全平台游戏战绩排行：场次/胜场/胜率多维排序（route_name 必填防与门户路由撞名 404）'),
  (2128,'查看战绩',2127,1,'',NULL,NULL,'',1,0,'F','0','0','game:stats:query','#','admin','2026-11-15 00:00:00','',NULL,'查看战绩明细'),
  (2129,'牛马杀记录',2124,3,'nmsrecord','game/nmsrecord/index',NULL,'GameNmsRecord',1,0,'C','0','0','game:record:list','clipboard','admin','2026-11-15 00:00:00','',NULL,'牛马杀对局记录（复用 game:record:list 权限口径，独立页面；route_name 必填防与门户路由撞名 404）'),
  (2130,'查看牛马杀',2129,1,'',NULL,NULL,'',1,0,'F','0','0','game:record:query','#','admin','2026-11-15 00:00:00','',NULL,'查看牛马杀对局明细'),
  (2131,'快捷消息',2124,4,'quickmessage','game/quickmessage/index',NULL,'GameQuickMessage',1,0,'C','0','0','game:quick:list','message','admin','2026-11-15 00:00:00','',NULL,'按游戏维护房间聊天快捷消息'),
  (2132,'新增快捷消息',2131,1,'',NULL,NULL,'',1,0,'F','0','0','game:quick:add','#','admin','2026-11-15 00:00:00','',NULL,'新增游戏快捷消息'),
  (2133,'修改快捷消息',2131,2,'',NULL,NULL,'',1,0,'F','0','0','game:quick:edit','#','admin','2026-11-15 00:00:00','',NULL,'修改和启停游戏快捷消息'),
  (2134,'删除快捷消息',2131,3,'',NULL,NULL,'',1,0,'F','0','0','game:quick:remove','#','admin','2026-11-15 00:00:00','',NULL,'删除游戏快捷消息'),
  (2135,'音乐管理',2117,80,'music',NULL,NULL,'',1,0,'M','0','0','','tool','admin','2026-11-15 00:00:00','',NULL,'云音乐模块管理目录'),
  (2136,'站点歌单',2135,1,'playlist','music/playlist/index',NULL,'MusicSitePlaylist',1,0,'C','0','0','music:playlist:list','list','admin','2026-11-15 00:00:00','',NULL,'门户播放器歌单与匿名可播白名单'),
  (2137,'新增站点歌单',2136,1,'',NULL,NULL,'',1,0,'F','0','0','music:playlist:add','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2138,'修改站点歌单',2136,2,'',NULL,NULL,'',1,0,'F','0','0','music:playlist:edit','#','admin','2026-11-15 00:00:00','',NULL,'修改、启停与同步'),
  (2139,'删除站点歌单',2136,3,'',NULL,NULL,'',1,0,'F','0','0','music:playlist:remove','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2140,'曲库检索',2135,2,'library','music/library/index',NULL,'MusicLibrary',1,0,'C','0','0','music:library:list','search','admin','2026-11-15 00:00:00','',NULL,'检索网易云单曲与歌单并试听'),
  (2141,'网易云绑定',2135,3,'account','music/account/index',NULL,'MusicAccount',1,0,'C','0','0','music:account:list','peoples','admin','2026-11-15 00:00:00','',NULL,'平台用户网易云绑定审计'),
  (2142,'强制解绑',2141,1,'',NULL,NULL,'',1,0,'F','0','0','music:account:remove','#','admin','2026-11-15 00:00:00','',NULL,'解绑已绑定的平台账号'),
  (2143,'知识库管理',2040,9,'knowledge','kb/doc/index',NULL,'KbDoc',1,0,'C','0','0','kb:doc:list','documentation','admin','2026-11-15 00:00:00','admin','2026-11-15 00:00:00','AI 助手全局知识库 文档上传 索引 检索测试'),
  (2144,'新增知识库文档',2143,1,'',NULL,NULL,'',1,0,'F','0','0','kb:doc:add','#','admin','2026-11-15 00:00:00','',NULL,''),
  (2145,'修改知识库文档',2143,2,'',NULL,NULL,'',1,0,'F','0','0','kb:doc:edit','#','admin','2026-11-15 00:00:00','',NULL,'启停'),
  (2146,'删除知识库文档',2143,3,'',NULL,NULL,'',1,0,'F','0','0','kb:doc:remove','#','admin','2026-11-15 00:00:00','',NULL,'级联删除分块与向量'),
  (2147,'重建知识库索引',2143,4,'',NULL,NULL,'',1,0,'F','0','0','kb:doc:rebuild','#','admin','2026-11-15 00:00:00','',NULL,'失败重试与向量模型变更后全量重建');

INSERT INTO `sys_role` (`role_id`, `role_name`, `role_key`, `role_sort`, `data_scope`, `menu_check_strictly`, `dept_check_strictly`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`) VALUES
  (1,'超级管理员','admin',1,'1',1,1,'0','0','admin','2026-11-23 10:13:56','',NULL,'超级管理员'),
  (2,'普通角色','qrdinary_character',2,'2',1,1,'0','0','admin','2026-11-23 10:13:56','',NULL,'普通角色'),
  (107,'论坛管理员','forum_admin',4,'1',1,1,'0','0','admin','2026-11-15 00:00:00','',NULL,'可管理门户论坛全部帖子（查看/编辑/删除）'),
  (108,'游戏管理员','game_admin',25,'1',1,1,'0','0','admin','2026-11-15 00:00:00','',NULL,'查看后台全部游戏对局记录与棋盘回放（游戏管理目录唯一授权角色）'),
  (109,'AI管理员','ai_admin',30,'1',1,1,'0','0','admin','2026-11-15 00:00:00','',NULL,'管理 AI 模块全部后台功能：问答审计/用户总览/统计看板/技能/敏感词/MCP 工具/SQL 审计/模型配置/知识库'),
  (110,'音乐管理员','music_admin',31,'1',1,1,'0','0','admin','2026-11-15 00:00:00','',NULL,'管理音乐模块全部后台功能：站点歌单/曲库检索/平台账号绑定');

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
  (107,2117),
  (107,2118),
  (107,2119),
  (107,2120),
  (107,2121),
  (108,2117),
  (108,2124),
  (108,2125),
  (108,2126),
  (108,2127),
  (108,2128),
  (108,2129),
  (108,2130),
  (108,2131),
  (108,2132),
  (108,2133),
  (108,2134),
  (109,2040),
  (109,2041),
  (109,2042),
  (109,2043),
  (109,2044),
  (109,2045),
  (109,2046),
  (109,2047),
  (109,2107),
  (109,2108),
  (109,2109),
  (109,2110),
  (109,2111),
  (109,2112),
  (109,2113),
  (109,2117),
  (109,2143),
  (109,2144),
  (109,2145),
  (109,2146),
  (109,2147),
  (110,2117),
  (110,2135),
  (110,2136),
  (110,2137),
  (110,2138),
  (110,2139),
  (110,2140),
  (110,2141),
  (110,2142);

-- 游戏类型与快捷消息
INSERT INTO `game_type` (`type_code`, `name`, `description`, `enabled`, `sort`, `create_time`, `update_time`) VALUES
  ('ddz','斗地主','欢乐斗地主玩法：3人一副牌或4人两副牌，叫分定地主，先出完手牌的一方获胜；炸弹翻倍、春天双倍，支持好友邀请与大厅直接加入',1,2,'2026-11-15 00:00:00.000','2026-11-15 00:00:00.000'),
  ('gomoku','五子棋','15×15 棋盘，黑先轮流落子，横竖斜任意方向先连成五子者获胜；支持认输、满盘平局与断线判负',1,1,'2026-11-15 00:00:00.000','2026-11-15 00:00:00.000'),
  ('nms','牛马杀','4~8 人职场身份推理卡牌：老板明牌，忠臣/牛马/间谍暗置，体力资产双轨生命线，攻击防御救援一应俱全，支持机器人补位单开一桌',1,3,'2026-11-15 00:00:00.000','2026-11-15 00:00:00.000');

INSERT INTO `game_quick_message` (`id`, `game_type`, `content`, `sort`, `enabled`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES
  (1,'ddz','快点啊，我等的花都谢了！',10,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (2,'ddz','大家好，很高兴见到各位！',20,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (3,'ddz','和你合作真是太愉快了！',30,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (4,'ddz','你的牌打得也太好了！',40,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (5,'ddz','不要走，决战到天亮！',50,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (6,'ddz','这把牌有点意思！',60,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (7,'ddz','稳住，我们能赢！',70,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (8,'ddz','别急，让我好好想想。',80,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (9,'ddz','不好意思，刚才走神了。',90,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (10,'ddz','再来一局，谁也别跑！',100,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (11,'ddz','这牌也太难出了吧！',110,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (12,'ddz','打得漂亮，佩服佩服！',120,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (13,'nms','老板别急，这波我有方案。',10,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (14,'nms','先别动手，听我解释！',20,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (15,'nms','这位同事，你的身份很可疑。',30,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (16,'nms','我手里没牌，真的帮不了你。',40,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (17,'nms','救我一下，下回一定还你人情！',50,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (18,'nms','别集火我，真正的威胁在那边。',60,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (19,'nms','合作一轮？先把最危险的处理掉。',70,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (20,'nms','这件装备很适合我，考虑让一下？',80,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (21,'nms','稳住，胜负还没定。',90,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (22,'nms','打得漂亮，这波配合到位！',100,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (23,'nms','我先观望，你们继续。',110,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000'),
  (24,'nms','下班是不可能下班的，继续战斗！',120,1,'admin','2026-11-15 00:00:00.000','admin','2026-11-15 00:00:00.000');

-- AI 工具目录与内置敏感词
INSERT INTO `ai_mcp_tool` (`id`, `tool_name`, `server_name`, `description`, `endpoint`, `auth_config`, `status`, `del_flag`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES
  (1,'searchMusic','lxq-music','搜索网易云音乐单曲或歌单','in-process://lxq-modules-music',NULL,'0','0','站内 music 模块自研对接音乐平台，只读','admin','2026-11-15 00:00:00','','2026-11-15 00:00:00'),
  (2,'getMusicPlaylist','lxq-music','查看网易云歌单详情与曲目','in-process://lxq-modules-music',NULL,'0','0','站内 music 模块自研对接音乐平台，只读','admin','2026-11-15 00:00:00','','2026-11-15 00:00:00'),
  (3,'getSongLyrics','lxq-music','获取歌曲歌词（含翻译）','in-process://lxq-modules-music',NULL,'0','0','站内 music 模块自研对接音乐平台，只读','admin','2026-11-15 00:00:00','','2026-11-15 00:00:00'),
  (4,'getMyMusic','lxq-music','查询本人网易云绑定状态与每日推荐','in-process://lxq-modules-music',NULL,'0','0','站内 music 模块自研对接音乐平台，只读','admin','2026-11-15 00:00:00','','2026-11-15 00:00:00'),
  (5,'searchKnowledge','lxq-knowledge','检索平台知识库 制度 流程 手册 玩法说明 FAQ','in-process://lxq-modules-ai',NULL,'0','0','站内 ai.knowledge 直调 只读 关键词与向量双路检索','admin','2026-11-15 00:00:00','',NULL);

INSERT INTO `ai_sensitive_word` (`id`, `word`, `status`, `del_flag`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES
  (16,'法轮功','0','0','内置-政治敏感','','2026-11-15 00:00:00','',NULL),
  (17,'枪支弹药','0','0','内置-违禁品','','2026-11-15 00:00:00','',NULL),
  (18,'毒品买卖','0','0','内置-违法','','2026-11-15 00:00:00','',NULL),
  (19,'网络赌博','0','0','内置-违法','','2026-11-15 00:00:00','',NULL),
  (20,'诈骗','0','0','内置-违法','','2026-11-15 00:00:00','',NULL),
  (21,'传销','0','0','内置-违法','','2026-11-15 00:00:00','',NULL),
  (22,'假币','0','0','内置-违法','','2026-11-15 00:00:00','',NULL),
  (23,'代开发票','0','0','内置-违法','','2026-11-15 00:00:00','',NULL),
  (24,'走私','0','0','内置-违法','','2026-11-15 00:00:00','',NULL),
  (25,'木马病毒','0','0','内置-网络安全','','2026-11-15 00:00:00','',NULL),
  (26,'暴力恐怖','0','0','内置-暴恐','','2026-11-15 00:00:00','',NULL),
  (27,'色情服务','0','0','内置-色情','','2026-11-15 00:00:00','',NULL),
  (28,'自杀','0','0','内置-公共安全','','2026-11-15 00:00:00','',NULL),
  (29,'黑客攻击','0','0','内置-网络安全','','2026-11-15 00:00:00','',NULL),
  (30,'人体炸弹','0','0','内置-暴恐','','2026-11-15 00:00:00','',NULL);

COMMIT;
