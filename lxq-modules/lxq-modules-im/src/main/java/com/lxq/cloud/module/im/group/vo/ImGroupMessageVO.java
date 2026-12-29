package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.group.service.ImMentionCodec;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 群消息展示对象。
 *
 * <p>不带 receiverId/status（群聊无单接收者送达语义）；不带发送者昵称——
 * 门户端昵称/头像从群成员名录映射，避免每条消息 JOIN sys_user。</p>
 *
 * @author lxq
 */
@Data
public class ImGroupMessageVO
{
    private Long msgId;

    private String clientMsgId;

    private Long groupId;

    private Long senderId;

    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private boolean senderBot;

    /** 被引用消息的发送者，供客户端按当前查看者的备注解析，正文始终使用公开称呼。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long quoteSenderId;

    private String content;

    private Integer msgType;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String federationStatus;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String federationId;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long federationSeq;

    /** 其他站点发送时的事务 ID，用来替换同一条消息的草稿。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String federationTxnId;

    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private boolean edited;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<Reaction> reactions;

    /** 机器人的权限申请或执行确认；只有卡片消息才有。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private FederationCard federationCard;

    /** 随消息广播给全体成员，因此不含查看者；由浏览器按登录用户决定显示哪种界面。 */
    public record FederationCard(com.fasterxml.jackson.databind.JsonNode content, String bot, String fallback,
                                 java.util.Map<String, CardPerson> people) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CardPerson(String name, String avatar) {}

    public record Reaction(String emoji, List<String> userIds,
                           @JsonInclude(JsonInclude.Include.NON_NULL) ReactionMedia media) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReactionMedia(String url, String mimeType, String alt, Integer width, Integer height) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String senderFederationId;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String senderDisplayName;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String senderAvatar;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<ImSiteBadge> senderSiteBadges;

    /** @提及快照（空列表=无提及；userId=-1 为 @所有人），前端据此高亮与"有人@我"判定 */
    private List<ImMentionVO> mentionList = List.of();

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime sendTime;

    public static ImGroupMessageVO from(ImGroupMessage message)
    {
        ImGroupMessageVO view = new ImGroupMessageVO();
        view.setMsgId(message.getId());
        view.setClientMsgId(message.getClientMsgId());
        view.setGroupId(message.getGroupId());
        view.setSenderId(message.getSenderId());
        view.setSenderBot(ImGroupBotService.isBotUserId(message.getSenderId()));
        view.setContent(message.getContent());
        view.setMsgType(message.getMsgType());
        view.setMentionList(ImMentionCodec.parse(message.getMentionJson()));
        view.setSendTime(message.getSendTime());
        return view;
    }
}
