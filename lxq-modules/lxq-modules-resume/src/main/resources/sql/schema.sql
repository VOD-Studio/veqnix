-- SAA-20 人事简历智能筛选系统数据库初始化脚本
-- 说明：应用配置 spring.jpa.hibernate.ddl-auto=update，启动时会自动建表；
-- 本脚本用于手工初始化数据库（可选），并提供完整的表/字段注释参考。
-- 已存在的库可执行 schema-comments.sql 补齐注释。
-- Graph checkpoint 表由 spring-ai-alibaba-graph-core 的 MysqlSaver(CREATE_IF_NOT_EXISTS) 自动创建。

CREATE DATABASE IF NOT EXISTS saa20_hr DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

USE saa20_hr;

-- 候选人（基本信息 + AI 提取字段）
CREATE TABLE IF NOT EXISTS candidate (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    owner_user_id       BIGINT COMMENT '关联门户账号ID（匿名/历史数据可为空）',
    name                VARCHAR(64)  NOT NULL COMMENT '姓名',
    phone               VARCHAR(32)  NOT NULL COMMENT '手机号',
    email               VARCHAR(128) NOT NULL COMMENT '邮箱',
    gender              VARCHAR(8) COMMENT '性别',
    age                 INT COMMENT '年龄',
    school              VARCHAR(128) COMMENT '毕业院校',
    education           VARCHAR(32) COMMENT '学历：博士/硕士/本科/大专/其他',
    full_time           BIT COMMENT '是否全日制（1=全日制）',
    tech_stack          VARCHAR(2048) COMMENT '技术栈（逗号分隔）',
    target_position     VARCHAR(128) COMMENT '意向岗位',
    position_category   VARCHAR(32) COMMENT '岗位类别（由意向岗位关键词自动推断）：IT/PRODUCT/OTHER',
    work_years          INT COMMENT '工作年限',
    double_first_class  BIT COMMENT '是否双一流院校（1=是）',
    work_experience     TEXT COMMENT '工作经历（公司/职位/起止时间）',
    project_experience  TEXT COMMENT '项目经历（名称/描述/职责）',
    raw_text            LONGTEXT COMMENT '简历原文（附件解析出的全文）',
    extract_status      VARCHAR(16) DEFAULT 'PENDING' COMMENT '信息提取状态：PENDING 待提取 / SUCCESS 成功 / FAILED 缺失字段待人工补录',
    created_at          DATETIME COMMENT '创建时间',
    updated_at          DATETIME COMMENT '更新时间',
    INDEX idx_candidate_owner (owner_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='候选人（基本信息 + AI 提取字段）';

-- 简历附件
CREATE TABLE IF NOT EXISTS resume_file (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    file_name    VARCHAR(255) COMMENT '原始文件名',
    file_path    VARCHAR(512) COMMENT '服务器存储路径',
    file_type    VARCHAR(16) COMMENT '文件类型：pdf/doc/docx',
    uploaded_at  DATETIME COMMENT '上传时间',
    INDEX idx_candidate (candidate_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='简历附件';

-- 流程实例（flow_id 同时作为 Graph 的 threadId）
CREATE TABLE IF NOT EXISTS flow_instance (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    flow_id      VARCHAR(64) UNIQUE NOT NULL COMMENT '流程实例ID（UUID，同时作为 Graph checkpoint 的 threadId）',
    candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    current_node VARCHAR(64) COMMENT '当前执行节点 key',
    status       VARCHAR(32) COMMENT '流程状态：RUNNING 进行中 / WAITING_HUMAN 等待人工处理 / FINISHED_PASSED 已通过 / FINISHED_REJECTED 未通过 / FAILED 异常',
    final_grade  VARCHAR(4) COMMENT '最终等级：S/A/B/C/D',
    final_score  DOUBLE COMMENT '最终总分（初筛综合分与笔试分加权）',
    created_at   DATETIME COMMENT '创建时间',
    updated_at   DATETIME COMMENT '更新时间',
    INDEX idx_candidate (candidate_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='筛选流程实例';

-- 流程节点执行记录（状态 + 耗时 + 详细输出）
CREATE TABLE IF NOT EXISTS flow_node_record (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    flow_id     VARCHAR(64) NOT NULL COMMENT '流程实例ID',
    node_key    VARCHAR(64) NOT NULL COMMENT '节点 key（extract/filter/...）',
    node_name   VARCHAR(128) COMMENT '节点中文名',
    status      VARCHAR(16) COMMENT '节点状态：PENDING 待执行 / RUNNING 进行中 / PASSED 通过 / FAILED 不通过 / WAITING_HUMAN 等待人工',
    detail      LONGTEXT COMMENT '节点详细输出（提取字段/评分/题目/淘汰原因等，前端弹窗展示）',
    started_at  DATETIME COMMENT '开始时间',
    ended_at    DATETIME COMMENT '结束时间',
    duration_ms BIGINT COMMENT '执行耗时（毫秒，含看板最小停留时长）',
    INDEX idx_flow (flow_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='流程节点执行记录';

-- 各维度评分
CREATE TABLE IF NOT EXISTS score_record (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    flow_id      VARCHAR(64) NOT NULL COMMENT '流程实例ID',
    candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    dimension    VARCHAR(64) COMMENT '评分维度：SKILL 专业技能 / COMMUNICATION 沟通表达 / STABILITY 职业稳定性 / EDUCATION 学历背景 / PROJECT 项目复杂度',
    score        DOUBLE COMMENT '维度得分（0-10）',
    weight       DOUBLE COMMENT '维度权重（来自 rule_config 的 weight.* 配置）',
    comment      VARCHAR(1024) COMMENT 'AI 评分评语',
    INDEX idx_flow (flow_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='五维评分记录';

-- 生成的面试题及作答
CREATE TABLE IF NOT EXISTS question (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    flow_id      VARCHAR(64) NOT NULL COMMENT '流程实例ID',
    candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    type         VARCHAR(16) COMMENT '题型：CODING 编程题 / CASE 案例分析题',
    content      TEXT COMMENT '题目内容',
    answer       LONGTEXT COMMENT '候选人作答内容',
    score        DOUBLE COMMENT 'AI 评分（0-100）',
    ai_comment   VARCHAR(1024) COMMENT 'AI 批阅评语',
    INDEX idx_flow (flow_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个性化面试题及作答';

-- Offer
CREATE TABLE IF NOT EXISTS offer_info (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    flow_id      VARCHAR(64) NOT NULL COMMENT '流程实例ID',
    candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    position     VARCHAR(128) COMMENT '录用岗位',
    salary       VARCHAR(64) COMMENT '薪资待遇（如 25K·13薪）',
    entry_date   VARCHAR(32) COMMENT '入职日期',
    pdf_path     VARCHAR(512) COMMENT 'Offer PDF 文件路径',
    email_sent   BIT COMMENT 'Offer 邮件是否发送成功（1=是）',
    created_at   DATETIME COMMENT '创建时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='录用 Offer 信息';

-- 规则/阈值配置（支持动态修改）
CREATE TABLE IF NOT EXISTS rule_config (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    rule_key    VARCHAR(64) UNIQUE NOT NULL COMMENT '规则键（如 filter.age.limit / skills.java / grade.S）',
    rule_value  VARCHAR(512) COMMENT '规则值',
    description VARCHAR(255) COMMENT '规则说明',
    enabled     BIT DEFAULT 1 COMMENT '是否启用（1=启用）'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='筛选规则与阈值配置（运行期可动态修改）';

-- 招聘岗位（求职者下拉框数据源，驱动初筛必需技能/最低年限与 Offer 薪资）
CREATE TABLE IF NOT EXISTS job_position (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    name            VARCHAR(128) UNIQUE NOT NULL COMMENT '岗位名称',
    category        VARCHAR(32) COMMENT '岗位类别：IT/PRODUCT/OTHER',
    required_skills VARCHAR(512) COMMENT '岗位必需技能（逗号分隔，用于硬性初筛技能匹配）',
    min_work_years  INT COMMENT '最低工作年限（覆盖全局 filter.workyears.min 规则）',
    salary_range    VARCHAR(64) COMMENT '薪资范围（如 20K-35K·13薪，用于 Offer）',
    headcount       INT COMMENT '招聘人数',
    requirements    TEXT COMMENT '岗位要求（JD）',
    enabled         BIT DEFAULT 1 COMMENT '是否启用（1=启用，求职者下拉框只显示启用的岗位）',
    created_at      DATETIME COMMENT '创建时间',
    updated_at      DATETIME COMMENT '更新时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='招聘岗位';

-- 后台管理用户表 sys_user 已于 2026-09-10 随库合并移除（原 SAA 系统遗留登录表；HR 登录统一走平台鉴权 monomer-lxq-cloud.sys_user）
