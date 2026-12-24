package com.lxq.cloud.module.ai.vo;

import lombok.Data;

import java.util.Date;

/**
 * 用户调用总览 VO
 *
 * @author lxq
 */
@Data
public class AiUserOverviewVo
{
    private Long userId;

    /** 登录名（平台 sys_user） */
    private String userName;

    /** 昵称（平台 sys_user） */
    private String nickName;

    /** 头像（平台 sys_user） */
    private String avatar;

    /** 会话总数 */
    private Long sessionCount;

    /** 累计调用次数 */
    private Long callCount;

    /** 累计 token */
    private Long totalTokens;

    /** 最近活跃时间 */
    private Date lastActiveTime;
}
