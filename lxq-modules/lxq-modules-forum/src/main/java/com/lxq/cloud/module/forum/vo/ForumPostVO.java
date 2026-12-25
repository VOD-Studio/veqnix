package com.lxq.cloud.module.forum.vo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 帖子视图（作者昵称/头像由 mapper JOIN sys_user 组装）。
 *
 * @author lxq
 */
@Data
public class ForumPostVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long postId;

    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    private String title;

    private String content;

    /** 服务端由 attachmentsJson 解析出的附件列表 */
    private List<ForumAttachment> attachments;

    /** SQL 原文传输字段，接口不输出 */
    @JsonIgnore
    private String attachmentsJson;

    private Integer commentCount;

    private Integer likeCount;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /** 删除标志（0存在 2删除）：后台管理列表展示用，门户浏览恒为 0 */
    private String delFlag;
}
