-- 收件人表
CREATE TABLE IF NOT EXISTS email_recipient (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id     BIGINT       DEFAULT NULL COMMENT '门户账号所有者ID',
    name        VARCHAR(64)  NOT NULL COMMENT '收件人姓名',
    email       VARCHAR(128) NOT NULL COMMENT '邮箱地址',
    province    VARCHAR(32)  DEFAULT NULL COMMENT '省份（用于天气查询）',
    city        VARCHAR(32)  DEFAULT NULL COMMENT '城市（用于天气查询）',
    enabled     TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用（定时任务只发给启用的收件人）',
    remark      VARCHAR(255) DEFAULT NULL COMMENT '备注',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_email (user_id, email),
    KEY idx_recipient_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '邮件收件人';

-- 邮件发送日志表
CREATE TABLE IF NOT EXISTS email_send_log (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    recipient_id BIGINT       DEFAULT NULL COMMENT '收件人ID（手动指定邮箱时为空）',
    email        VARCHAR(128) NOT NULL COMMENT '实际发送邮箱（调试模式下为重定向后的邮箱）',
    subject      VARCHAR(255) DEFAULT NULL COMMENT '邮件主题',
    content      MEDIUMTEXT   COMMENT '邮件内容（HTML）',
    send_type    VARCHAR(16)  NOT NULL DEFAULT 'MANUAL' COMMENT '发送类型：SCHEDULED-定时 / MANUAL-手动',
    status       VARCHAR(16)  NOT NULL COMMENT '发送结果：SUCCESS / FAIL',
    error_msg    TEXT         COMMENT '失败原因',
    send_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
    PRIMARY KEY (id),
    KEY idx_email (email),
    KEY idx_send_time (send_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '邮件发送日志';

-- 门户用户邮件配置（SMTP 密码仅保存 AES-GCM 密文）
CREATE TABLE IF NOT EXISTS user_mail_config (
    id                      BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id                 BIGINT       NOT NULL COMMENT '门户账号ID',
    smtp_host               VARCHAR(128) DEFAULT NULL COMMENT 'SMTP主机',
    smtp_port               INT          DEFAULT NULL COMMENT 'SMTP端口',
    smtp_username           VARCHAR(128) DEFAULT NULL COMMENT 'SMTP用户名',
    smtp_password_encrypted VARCHAR(1024) DEFAULT NULL COMMENT 'SMTP凭据AES-GCM密文',
    smtp_ssl                TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用SSL/TLS',
    receive_rules           TEXT         COMMENT '收发规则JSON/文本',
    template_preference     VARCHAR(128) DEFAULT NULL COMMENT '模板偏好',
    create_time             DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time             DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_mail_config_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '门户用户邮件配置';

-- ============================================================
-- 修复首次建表时因脚本编码问题产生的乱码字段注释（幂等，可重复执行）
-- ============================================================
ALTER TABLE email_recipient COMMENT = '邮件收件人';
ALTER TABLE email_recipient
    MODIFY COLUMN id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN name        VARCHAR(64)  NOT NULL COMMENT '收件人姓名',
    MODIFY COLUMN email       VARCHAR(128) NOT NULL COMMENT '邮箱地址',
    MODIFY COLUMN province    VARCHAR(32)  DEFAULT NULL COMMENT '省份（用于天气查询）',
    MODIFY COLUMN city        VARCHAR(32)  DEFAULT NULL COMMENT '城市（用于天气查询）',
    MODIFY COLUMN enabled     TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用（定时任务只发给启用的收件人）',
    MODIFY COLUMN remark      VARCHAR(255) DEFAULT NULL COMMENT '备注',
    MODIFY COLUMN create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    MODIFY COLUMN update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间';

ALTER TABLE email_send_log COMMENT = '邮件发送日志';
ALTER TABLE email_send_log
    MODIFY COLUMN id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    MODIFY COLUMN recipient_id BIGINT       DEFAULT NULL COMMENT '收件人ID（手动指定邮箱时为空）',
    MODIFY COLUMN email        VARCHAR(128) NOT NULL COMMENT '实际发送邮箱（调试模式下为重定向后的邮箱）',
    MODIFY COLUMN subject      VARCHAR(255) DEFAULT NULL COMMENT '邮件主题',
    MODIFY COLUMN content      MEDIUMTEXT   COMMENT '邮件内容（HTML）',
    MODIFY COLUMN send_type    VARCHAR(16)  NOT NULL DEFAULT 'MANUAL' COMMENT '发送类型：SCHEDULED-定时 / MANUAL-手动',
    MODIFY COLUMN status       VARCHAR(16)  NOT NULL COMMENT '发送结果：SUCCESS / FAIL',
    MODIFY COLUMN error_msg    TEXT         COMMENT '失败原因',
    MODIFY COLUMN send_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间';
