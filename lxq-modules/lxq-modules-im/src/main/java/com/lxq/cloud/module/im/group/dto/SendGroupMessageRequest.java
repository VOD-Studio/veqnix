package com.lxq.cloud.module.im.group.dto;

import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 发送群消息请求。
 *
 * @author lxq
 */
@Data
public class SendGroupMessageRequest
{
    @NotNull(message = "群ID不能为空")
    @Positive(message = "群ID不合法")
    private Long groupId;

    @NotBlank(message = "消息内容不能为空")
    @Size(max = ImMessageContentValidator.MAX_GROUP_GALLERY_CONTENT_LENGTH, message = "群消息内容过长")
    private String content;

    /** 1文字（默认）2图片 3语音 5引用回复 6视频 9文件，文件只传附件 ID。 */
    private Integer msgType = 1;

    /**
     * @提及成员用户ID列表（可选，仅群聊有意义）：发送时服务端按在群成员权威校验并快照昵称；
     * 含 -1 表示 @所有人（仅群主/管理员可用）；非在群成员与发送者本人会被静默剔除。
     */
    private List<Long> mentionUserIds;

    /** 普通正文去除首尾空白后，或引用回复的 text 内，使用 UTF-16 左闭右开区间。 */
    private List<MentionRange> mentionRanges;

    public record MentionRange(Long userId, Integer start, Integer end) {}

    @NotBlank(message = "客户端消息ID不能为空")
    @Size(max = 64, message = "客户端消息ID不能超过64个字符")
    @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]{7,63}$", message = "客户端消息ID格式不正确")
    private String clientMsgId;
}
