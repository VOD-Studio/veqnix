package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 拍一拍结果（2026-09-14 起持久化为 msgType=8 系统消息，双方/全员走消息链路实时收帧；
 * REST 返回值供发起方本地乐观插行，clientMsgId 与落库消息一致，WS 推送到达后按幂等键合并去重）。
 *
 * <p>文案由前端按视角拼接：接收方"{actorNickName}拍了拍你{suffix}"、发起方"你拍了拍{targetNickName}{suffix}"；
 * suffix 为目标用户设置的拍一拍用语后缀，空串即默认"拍了拍"话术。</p>
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImPatVO
{
    /** 群聊场景定位（g{groupId} 会话插行）；单聊为 null */
    private Long groupId;

    /** 单聊场景定位（conversationId 会话插行）；群聊为 null */
    private Long conversationId;

    private Long actorUserId;

    private String actorNickName;

    private Long targetUserId;

    private String targetNickName;

    /** 目标用户设置的拍一拍用语后缀（空=默认） */
    private String suffix;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime time;

    /** 落库消息的 clientMsgId（前端乐观插行用它与 WS 推送去重） */
    private String clientMsgId;
}
