package com.lxq.cloud.module.im.collab.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * IM 群投票选项实体。
 *
 * @author lxq
 */
@Data
@TableName("im_group_vote_option")
public class ImGroupVoteOption implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long voteId;

    private String content;

    private String federationOptionId;

    /** 展示顺序（从0起） */
    private Integer sortNo;
}
