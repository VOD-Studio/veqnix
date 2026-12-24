package com.lxq.cloud.module.im.collab.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * IM 群投票票据实体：唯一键 (vote_id, option_id, user_id) 支持多选各投一票；
 * 改票由服务层整删重插。
 *
 * @author lxq
 */
@Data
@TableName("im_group_vote_ballot")
public class ImGroupVoteBallot implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long voteId;

    private Long optionId;

    private Long userId;

    private LocalDateTime createTime;
}
