package com.lxq.cloud.module.im.group.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * IM 群聊消息实体。
 *
 * <p>与单聊 im_message 的关键差异：无 receiver_id / msg_status——群聊无单一接收者
 * 送达语义，未读/已读按成员维度落在 im_group_member 的 unread_count 与水位列上。</p>
 *
 * @author lxq
 */
@Data
@TableName("im_group_message")
public class ImGroupMessage implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private String clientMsgId;

    private Long groupId;

    private Long senderId;

    private String content;

    /** 消息类型（1文字 2图片 3语音 4已撤回 5引用回复 6视频），与单聊同语义 */
    private Integer msgType;

    /** @提及快照 JSON [{"userId":3,"nickName":"张三"}]；userId=-1 为 @所有人；空串=无提及（22 号脚本） */
    private String mentionJson;

    private String delFlag;

    private Boolean senderHidden;

    private LocalDateTime sendTime;

    private LocalDateTime updateTime;
}
