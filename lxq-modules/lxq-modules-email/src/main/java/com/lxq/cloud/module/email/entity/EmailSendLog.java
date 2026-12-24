package com.lxq.cloud.module.email.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

/**
 * 邮件发送日志
 *
 * @author lxq
 */
@Data
@Accessors(chain = true)
@TableName("email_send_log")
public class EmailSendLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 收件人ID（手动指定邮箱时为空） */
    private Long recipientId;

    /** 实际发送邮箱（调试模式下为重定向后的邮箱） */
    private String email;

    /** 邮件主题 */
    private String subject;

    /** 邮件内容（HTML） */
    private String content;

    /** 发送类型：SCHEDULED-定时 / MANUAL-手动 */
    private String sendType;

    /** 发送结果：SUCCESS / FAIL */
    private String status;

    /** 失败原因 */
    private String errorMsg;

    private LocalDateTime sendTime;
}
