-- SAA-20 表注释/字段注释补丁：对已存在的 saa20_hr 库执行本脚本即可补齐全部注释
-- 执行方式：mysql -uroot -p saa20_hr < schema-comments.sql

USE saa20_hr;

ALTER TABLE candidate COMMENT='候选人（基本信息 + AI 提取字段）';
ALTER TABLE candidate
    MODIFY COLUMN id                BIGINT AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN name              VARCHAR(64)  NOT NULL COMMENT '姓名',
    MODIFY COLUMN phone             VARCHAR(32)  NOT NULL COMMENT '手机号',
    MODIFY COLUMN email             VARCHAR(128) NOT NULL COMMENT '邮箱',
    MODIFY COLUMN gender            VARCHAR(8) COMMENT '性别',
    MODIFY COLUMN age               INT COMMENT '年龄',
    MODIFY COLUMN school            VARCHAR(128) COMMENT '毕业院校',
    MODIFY COLUMN education         VARCHAR(32) COMMENT '学历：博士/硕士/本科/大专/其他',
    MODIFY COLUMN full_time         BIT COMMENT '是否全日制（1=全日制）',
    MODIFY COLUMN tech_stack        VARCHAR(2048) COMMENT '技术栈（逗号分隔）',
    MODIFY COLUMN target_position   VARCHAR(128) COMMENT '意向岗位',
    MODIFY COLUMN position_category VARCHAR(32) COMMENT '岗位类别（由意向岗位关键词自动推断）：IT/PRODUCT/OTHER',
    MODIFY COLUMN work_years        INT COMMENT '工作年限',
    MODIFY COLUMN double_first_class BIT COMMENT '是否双一流院校（1=是）',
    MODIFY COLUMN work_experience   TEXT COMMENT '工作经历（公司/职位/起止时间）',
    MODIFY COLUMN project_experience TEXT COMMENT '项目经历（名称/描述/职责）',
    MODIFY COLUMN raw_text          LONGTEXT COMMENT '简历原文（附件解析出的全文）',
    MODIFY COLUMN extract_status    VARCHAR(16) DEFAULT 'PENDING' COMMENT '信息提取状态：PENDING 待提取 / SUCCESS 成功 / FAILED 缺失字段待人工补录',
    MODIFY COLUMN created_at        DATETIME COMMENT '创建时间',
    MODIFY COLUMN updated_at        DATETIME COMMENT '更新时间';

ALTER TABLE resume_file COMMENT='简历附件';
ALTER TABLE resume_file
    MODIFY COLUMN id           BIGINT AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    MODIFY COLUMN file_name    VARCHAR(255) COMMENT '原始文件名',
    MODIFY COLUMN file_path    VARCHAR(512) COMMENT '服务器存储路径',
    MODIFY COLUMN file_type    VARCHAR(16) COMMENT '文件类型：pdf/doc/docx',
    MODIFY COLUMN uploaded_at  DATETIME COMMENT '上传时间';

ALTER TABLE flow_instance COMMENT='筛选流程实例';
ALTER TABLE flow_instance
    MODIFY COLUMN id           BIGINT AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN flow_id      VARCHAR(64) NOT NULL COMMENT '流程实例ID（UUID，同时作为 Graph checkpoint 的 threadId）',
    MODIFY COLUMN candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    MODIFY COLUMN current_node VARCHAR(64) COMMENT '当前执行节点 key',
    MODIFY COLUMN status       VARCHAR(32) COMMENT '流程状态：RUNNING 进行中 / WAITING_HUMAN 等待人工处理 / FINISHED_PASSED 已通过 / FINISHED_REJECTED 未通过 / FAILED 异常',
    MODIFY COLUMN final_grade  VARCHAR(4) COMMENT '最终等级：S/A/B/C/D',
    MODIFY COLUMN final_score  DOUBLE COMMENT '最终总分（初筛综合分与笔试分加权）',
    MODIFY COLUMN created_at   DATETIME COMMENT '创建时间',
    MODIFY COLUMN updated_at   DATETIME COMMENT '更新时间';

ALTER TABLE flow_node_record COMMENT='流程节点执行记录';
ALTER TABLE flow_node_record
    MODIFY COLUMN id          BIGINT AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN flow_id     VARCHAR(64) NOT NULL COMMENT '流程实例ID',
    MODIFY COLUMN node_key    VARCHAR(64) NOT NULL COMMENT '节点 key（extract/filter/...）',
    MODIFY COLUMN node_name   VARCHAR(128) COMMENT '节点中文名',
    MODIFY COLUMN status      VARCHAR(16) COMMENT '节点状态：PENDING 待执行 / RUNNING 进行中 / PASSED 通过 / FAILED 不通过 / WAITING_HUMAN 等待人工',
    MODIFY COLUMN detail      LONGTEXT COMMENT '节点详细输出（提取字段/评分/题目/淘汰原因等，前端弹窗展示）',
    MODIFY COLUMN started_at  DATETIME COMMENT '开始时间',
    MODIFY COLUMN ended_at    DATETIME COMMENT '结束时间',
    MODIFY COLUMN duration_ms BIGINT COMMENT '执行耗时（毫秒，含看板最小停留时长）';

ALTER TABLE score_record COMMENT='五维评分记录';
ALTER TABLE score_record
    MODIFY COLUMN id           BIGINT AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN flow_id      VARCHAR(64) NOT NULL COMMENT '流程实例ID',
    MODIFY COLUMN candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    MODIFY COLUMN dimension    VARCHAR(64) COMMENT '评分维度：SKILL 专业技能 / COMMUNICATION 沟通表达 / STABILITY 职业稳定性 / EDUCATION 学历背景 / PROJECT 项目复杂度',
    MODIFY COLUMN score        DOUBLE COMMENT '维度得分（0-10）',
    MODIFY COLUMN weight       DOUBLE COMMENT '维度权重（来自 rule_config 的 weight.* 配置）',
    MODIFY COLUMN comment      VARCHAR(1024) COMMENT 'AI 评分评语';

ALTER TABLE question COMMENT='个性化面试题及作答';
ALTER TABLE question
    MODIFY COLUMN id           BIGINT AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN flow_id      VARCHAR(64) NOT NULL COMMENT '流程实例ID',
    MODIFY COLUMN candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    MODIFY COLUMN type         VARCHAR(16) COMMENT '题型：CODING 编程题 / CASE 案例分析题',
    MODIFY COLUMN content      TEXT COMMENT '题目内容',
    MODIFY COLUMN answer       LONGTEXT COMMENT '候选人作答内容',
    MODIFY COLUMN score        DOUBLE COMMENT 'AI 评分（0-100）',
    MODIFY COLUMN ai_comment   VARCHAR(1024) COMMENT 'AI 批阅评语';

ALTER TABLE offer_info COMMENT='录用 Offer 信息';
ALTER TABLE offer_info
    MODIFY COLUMN id           BIGINT AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN flow_id      VARCHAR(64) NOT NULL COMMENT '流程实例ID',
    MODIFY COLUMN candidate_id BIGINT NOT NULL COMMENT '候选人ID',
    MODIFY COLUMN position     VARCHAR(128) COMMENT '录用岗位',
    MODIFY COLUMN salary       VARCHAR(64) COMMENT '薪资待遇（如 25K·13薪）',
    MODIFY COLUMN entry_date   VARCHAR(32) COMMENT '入职日期',
    MODIFY COLUMN pdf_path     VARCHAR(512) COMMENT 'Offer PDF 文件路径',
    MODIFY COLUMN email_sent   BIT COMMENT 'Offer 邮件是否发送成功（1=是）',
    MODIFY COLUMN created_at   DATETIME COMMENT '创建时间';

ALTER TABLE rule_config COMMENT='筛选规则与阈值配置（运行期可动态修改）';
ALTER TABLE rule_config
    MODIFY COLUMN id          BIGINT AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN rule_key    VARCHAR(64) NOT NULL COMMENT '规则键（如 filter.age.limit / skills.java / grade.S）',
    MODIFY COLUMN rule_value  VARCHAR(512) COMMENT '规则值',
    MODIFY COLUMN description VARCHAR(255) COMMENT '规则说明',
    MODIFY COLUMN enabled     BIT DEFAULT 1 COMMENT '是否启用（1=启用）';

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

-- 后台管理用户表 sys_user 已于 2026-09-10 随库合并移除（HR 登录统一走平台鉴权）
