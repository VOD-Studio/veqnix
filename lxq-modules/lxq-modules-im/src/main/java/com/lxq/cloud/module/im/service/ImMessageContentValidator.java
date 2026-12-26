package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImAttachmentDescriptor;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 聊天消息内容校验器（单聊/群聊共用，2026-09-11 自 ImMessageService 抽取）。
 *
 * <p>统一约束：文本 2000 字上限、NUL 字符拦截、媒体消息 {"url":"/file/statics/..."} JSON 形态、
 * 语音 1~120 秒时长、引用回复四字段结构。单聊 ImMessageService 与群聊 ImGroupMessageService
 * 均委托本组件，避免两份媒体正则漂移。</p>
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class ImMessageContentValidator
{
    public static final int TEXT_MESSAGE_TYPE = 1;
    public static final int IMAGE_MESSAGE_TYPE = 2;
    public static final int VOICE_MESSAGE_TYPE = 3;
    /** 已撤回：仅由撤回接口写入，发送通道不接受该类型 */
    public static final int REVOKED_MESSAGE_TYPE = 4;
    public static final int QUOTED_MESSAGE_TYPE = 5;
    /** 视频（2026-09-11）：content 为 {"url":"/file/statics/xx.mp4"}，duration 可选（秒） */
    public static final int VIDEO_MESSAGE_TYPE = 6;
    /** 游戏对局邀请卡片（2026-09-14，仅单聊系统消息）：content 为 {inviteId,roomId,roomNo,gameType,gameName,status} */
    public static final int GAME_INVITE_MESSAGE_TYPE = 7;
    /** 拍一拍系统消息（2026-09-14，单聊+群聊）：content 为 {actorId,actorNickName,targetId,targetNickName,suffix} */
    public static final int PAT_MESSAGE_TYPE = 8;
    /** 文件消息请求只传 attachmentId，落库时由服务端补全描述。 */
    public static final int FILE_MESSAGE_TYPE = 9;
    /** 群任务卡片（2026-12-09，仅群聊系统消息）：content 为 {"type":"task","taskId":..,"title":..,"remindTime":..} */
    public static final int TASK_MESSAGE_TYPE = 10;
    /** 群投票卡片（2026-12-09，仅群聊系统消息）：content 为 {"type":"vote","voteId":..,"title":..,"mode":..,"options":[..]} */
    public static final int VOTE_MESSAGE_TYPE = 11;
    /** 群动态系统提醒（2026-12-13，仅群聊系统消息）：公告/群昵称/入退群/踢人/禁言/管理员等持久化记录 */
    public static final int GROUP_NOTICE_MESSAGE_TYPE = 12;
    /** 群机器人待确认操作卡片：content 为 {token,title,preview,expiresAt}。 */
    public static final int BOT_CONFIRMATION_MESSAGE_TYPE = 13;
    public static final int MAX_VOICE_DURATION_SECONDS = 120;
    public static final int MAX_CONTENT_LENGTH = 2000;
    public static final int MAX_GROUP_GALLERY_CONTENT_LENGTH = 4096;

    /** 引用消息 content 中被引用片段/昵称的最大长度 */
    private static final int QUOTE_SNIPPET_MAX = 200;
    private static final int QUOTE_SENDER_MAX = 64;
    private static final Pattern ATTACHMENT_ID =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /**
     * 媒体/头像/表情 URL 路径段的统一字符约束（三处校验共用）：
     * 仅排除双引号、反斜杠与控制符——文件服务命名保留原文件名 basename，
     * Windows 截图等常见文件名含空格与中文（如"屏幕截图 2025-11-30 132238.png"），
     * 不得做字符集白名单；双引号/反斜杠会破坏 content 的 JSON 嵌套，必须排除。
     */
    public static final String MEDIA_PATH_CLASS = "[^\"\\\\\\x00-\\x1F\\x7F]";

    /**
     * 媒体消息 content 的 JSON 形态：图片 {"url":"/file/statics/xx.png"}，
     * 语音 {"url":"/file/statics/xx.webm","duration":12}。
     * url 固定为相对路径（入库不含主机名，环境迁移不失联）。
     */
    /** 图片批量发送的单批上限（微信式"合并发送"，与前端暂存区 STAGE_MAX 同值） */
    public static final int MAX_IMAGE_BATCH_SIZE = 9;

    /**
     * 第 3 组（可选，图片和视频）：批量合并发送的批次标记 ,"batch":"批次ID","i":序号,"n":总数。
     * 每项仍是独立消息（撤回/引用/已读/审计零改动），客户端按 batch 把相邻消息叠成一组展示；
     * 老客户端忽略该字段，退化为逐张显示。批次 ID 由发送端随机生成，字符集收窄防注入。
     */
    private static final Pattern MEDIA_CONTENT_PATTERN = Pattern.compile(
            "\\{\"url\":\"(/file/statics/" + MEDIA_PATH_CLASS + "{1,181})\"(?:,\"duration\":(\\d{1,3}))?"
                    + "(?:,\"batch\":\"([A-Za-z0-9_-]{6,40})\",\"i\":(\\d),\"n\":(\\d))?\\}");
    private static final Pattern LOCAL_IMAGE_URL = Pattern.compile("/file/statics/" + MEDIA_PATH_CLASS + "{1,181}");

    private final ObjectMapper objectMapper;

    /** 内容基础校验：非空/2000 上限/NUL 字符，返回 strip 后的内容。 */
    public String normalizeContent(String content)
    {
        return normalizeContent(content, false);
    }

    /** 群图集允许携带多张图片的完整上传地址。其他群消息保持原来的正文限制。 */
    public String normalizeGroupContent(String content, int msgType)
    {
        return normalizeContent(content, msgType == IMAGE_MESSAGE_TYPE);
    }

    private String normalizeContent(String content, boolean allowGallery)
    {
        if (content == null || content.strip().isEmpty())
        {
            throw new ServiceException("消息内容不能为空");
        }
        String value = content.strip();
        if (value.length() > MAX_CONTENT_LENGTH
                && !(allowGallery && value.length() <= MAX_GROUP_GALLERY_CONTENT_LENGTH && isImageGallery(value)))
        {
            throw new ServiceException("消息内容不能超过2000个字符");
        }
        if (value.indexOf('\0') >= 0)
        {
            throw new ServiceException("消息内容包含非法字符");
        }
        return value;
    }

    /** 消息类型归一化：null 默认文字。 */
    public int normalizeMsgType(Integer msgType)
    {
        return msgType == null ? TEXT_MESSAGE_TYPE : msgType;
    }

    /**
     * 图片/语音/视频消息的内容校验：content 必须是{"url":...}形态的 JSON，
     * 语音必须带 1~120 秒的 duration，图片不得携带 duration，视频 duration 可选。
     * 引用消息（类型5）content 为 {"quoteId":..,"quoteText":"..","quoteSender":"..","text":".."}，
     * 字段结构与长度在此校验，quoteId 归属会话/群由各业务 service 另行校验。
     */
    public void validateMessageType(int msgType, String content)
    {
        if (msgType == TEXT_MESSAGE_TYPE)
        {
            return;
        }
        if (msgType == FILE_MESSAGE_TYPE)
        {
            parseAttachmentRequest(content);
            return;
        }
        if (msgType == QUOTED_MESSAGE_TYPE)
        {
            JsonNode quote = parseQuoteContent(content);
            if (quote.get("text").asText().isBlank())
            {
                throw new ServiceException("引用回复的正文不能为空");
            }
            return;
        }
        if (msgType == GAME_INVITE_MESSAGE_TYPE)
        {
            validateGameInviteContent(content);
            return;
        }
        if (msgType != IMAGE_MESSAGE_TYPE && msgType != VOICE_MESSAGE_TYPE && msgType != VIDEO_MESSAGE_TYPE)
        {
            throw new ServiceException("不支持的消息类型");
        }
        java.util.regex.Matcher matcher = MEDIA_CONTENT_PATTERN.matcher(content);
        if (!matcher.matches())
        {
            if (msgType == IMAGE_MESSAGE_TYPE && isImageGallery(content)) return;
            throw new ServiceException(switch (msgType)
            {
                case IMAGE_MESSAGE_TYPE -> "图片消息内容不合法";
                case VOICE_MESSAGE_TYPE -> "语音消息内容不合法";
                default -> "视频消息内容不合法";
            });
        }
        String duration = matcher.group(2);
        if (msgType == IMAGE_MESSAGE_TYPE && duration != null)
        {
            throw new ServiceException("图片消息不应包含语音时长");
        }
        if (matcher.group(3) != null)
        {
            // 批次标记仅图片和视频可带，序号须落在 [0, n)，总数 2~9（单张不需要批次）
            int index = Integer.parseInt(matcher.group(4));
            int total = Integer.parseInt(matcher.group(5));
            if (msgType == VOICE_MESSAGE_TYPE || total < 2 || total > MAX_IMAGE_BATCH_SIZE || index >= total)
            {
                throw new ServiceException("媒体批次信息不合法，一次最多合并发送" + MAX_IMAGE_BATCH_SIZE + "项");
            }
        }
        if (msgType == VOICE_MESSAGE_TYPE
                && (duration == null || Integer.parseInt(duration) < 1
                        || Integer.parseInt(duration) > MAX_VOICE_DURATION_SECONDS))
        {
            throw new ServiceException("语音时长必须在1到120秒之间");
        }
        // 视频消息 duration 可选（前端尽力从元数据读取，读取失败不带）；
        // 正则限定 1~3 位数字，上限 999 秒与 50MB 文件上限量级匹配
    }

    /** 校验群聊游戏邀请卡片，避免普通消息伪造不可解析的结构化内容。 */
    public void validateGameInviteContent(String content)
    {
        try
        {
            JsonNode root = objectMapper.readTree(content);
            if (root == null || !root.isObject()
                    || root.path("roomId").asLong(0) <= 0
                    || root.path("roomNo").asText("").isBlank()
                    || root.path("gameType").asText("").isBlank()
                    || root.path("gameName").asText("").isBlank()
                    || !"OPEN".equals(root.path("status").asText("")))
            {
                throw new ServiceException("游戏邀请卡片内容不合法");
            }
        }
        catch (JsonProcessingException ex)
        {
            throw new ServiceException("游戏邀请卡片内容不合法");
        }
    }

    private boolean isImageGallery(String content)
    {
        try
        {
            JsonNode gallery = objectMapper.reader()
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                            DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                    .readTree(content);
            if (gallery == null || !gallery.isObject()) return false;
            JsonNode images = gallery.path("images");
            JsonNode caption = gallery.path("caption");
            if (!images.isArray() || images.size() < 2 || images.size() > MAX_IMAGE_BATCH_SIZE
                    || gallery.size() != (caption.isMissingNode() ? 2 : 3)
                    || !isGalleryImageUrl(gallery.path("url")))
                return false;
            if (!caption.isMissingNode()
                    && (!caption.isTextual() || caption.asText().codePointCount(0, caption.asText().length()) > 300))
                return false;
            for (JsonNode image : images)
            {
                if (!image.isObject() || image.size() != 1 || !isGalleryImageUrl(image.path("url"))) return false;
            }
            return gallery.path("url").asText().equals(images.get(0).path("url").asText());
        }
        catch (JsonProcessingException ignored)
        {
            return false;
        }
    }

    private static boolean isGalleryImageUrl(JsonNode value)
    {
        if (!value.isTextual() || !LOCAL_IMAGE_URL.matcher(value.asText()).matches()) return false;
        String path = value.asText().substring("/file/statics/".length());
        return java.util.Arrays.stream(path.split("/", -1))
                .noneMatch(segment -> segment.isEmpty() || segment.startsWith("."));
    }

    public String parseAttachmentRequest(String content)
    {
        try
        {
            JsonNode node = objectMapper.reader()
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                            DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                    .readTree(content);
            if (node != null && node.isObject() && node.size() == 1)
            {
                JsonNode id = node.path("attachmentId");
                if (id.isTextual() && ATTACHMENT_ID.matcher(id.asText()).matches())
                {
                    return id.asText();
                }
            }
        }
        catch (JsonProcessingException ignored)
        {
            // 非法 JSON 与不合法的附件 ID 使用同一条提示。
        }
        throw new ServiceException("文件消息内容不合法");
    }

    public String attachmentMessageContent(ImAttachmentDescriptor attachment)
    {
        try
        {
            return objectMapper.writeValueAsString(attachment);
        }
        catch (JsonProcessingException exception)
        {
            throw new ServiceException("文件信息保存失败");
        }
    }

    /** 文件消息落库内容由服务器补全，按附件 ID 判定是否为同一条发送请求。 */
    public boolean matchesSendContent(int msgType, String requestContent, String storedContent)
    {
        if (msgType != FILE_MESSAGE_TYPE)
        {
            return Objects.equals(requestContent, storedContent);
        }
        if (storedContent == null)
        {
            return false;
        }
        try
        {
            String storedId = objectMapper.readTree(storedContent).path("attachmentId").asText("");
            return parseAttachmentRequest(requestContent).equals(storedId);
        }
        catch (JsonProcessingException exception)
        {
            return false;
        }
    }

    /** 引用消息 content 结构校验：固定四字段、quoteId 为正整数、片段/昵称限长。 */
    public JsonNode parseQuoteContent(String content)
    {
        JsonNode node;
        try
        {
            node = objectMapper.readTree(content);
        }
        catch (IOException exception)
        {
            throw new ServiceException("引用消息内容不合法");
        }
        if (node == null || !node.isObject() || node.size() != 4
                || !node.path("quoteId").isIntegralNumber() || node.path("quoteId").asLong() <= 0
                || !node.path("quoteText").isTextual() || node.path("quoteText").asText().length() > QUOTE_SNIPPET_MAX
                || !node.path("quoteSender").isTextual() || node.path("quoteSender").asText().length() > QUOTE_SENDER_MAX
                || !node.path("text").isTextual() || node.path("text").asText().length() > MAX_CONTENT_LENGTH)
        {
            throw new ServiceException("引用消息内容不合法");
        }
        return node;
    }

    /** 提取引用目标消息ID（结构不合法时抛"引用消息内容不合法"）。 */
    public long extractQuoteId(String content)
    {
        try
        {
            return objectMapper.readTree(content).path("quoteId").asLong();
        }
        catch (IOException exception)
        {
            throw new ServiceException("引用消息内容不合法");
        }
    }
}
