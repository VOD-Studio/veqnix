package com.lxq.cloud.module.email.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 邮件收件人
 *
 * @author lxq
 */
@Data
@TableName("email_recipient")
public class EmailRecipient {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 门户账号所有者；历史系统级收件人可为空，仅管理员可见。 */
    private Long userId;

    /** 订阅人昵称（管理员列表视图回填，不落表） */
    @TableField(exist = false)
    private String ownerName;

    /** 订阅邮箱验证码（新增订阅时必须经邮件验证，防无效邮箱；不落表） */
    @TableField(exist = false)
    private String verifyCode;

    /** 收件人姓名 */
    private String name;

    /** 邮箱地址 */
    private String email;

    /** 省份（用于天气查询） */
    private String province;

    /** 城市（用于天气查询） */
    private String city;

    /** 是否启用（定时任务只发给启用的收件人） */
    private Boolean enabled;

    /** 备注 */
    private String remark;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
