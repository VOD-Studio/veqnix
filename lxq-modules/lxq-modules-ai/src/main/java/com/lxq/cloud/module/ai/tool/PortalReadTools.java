package com.lxq.cloud.module.ai.tool;

import com.lxq.cloud.module.ai.service.PortalPublicInfoService;
import com.lxq.cloud.module.ai.service.PortalScopedDataService;
import com.lxq.cloud.module.forum.service.ForumCommentService;
import com.lxq.cloud.module.forum.service.ForumPostService;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import com.lxq.cloud.module.forum.vo.ForumPageResult;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.cloud.module.im.service.ImConversationService;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.service.ImUserService;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 门户只读工具集（所有登录用户可用，Function Calling 按需检索）。
 *
 * <p>安全边界：userId 一律取自 ToolContext（编排方从鉴权快照注入），服务端强制过滤；
 * 论坛帖子/评论/公告/岗位为公共数据（匿名可见）；本人资料/邮件/简历/AI 用量只查当前用户。</p>
 *
 * @author lxq
 */
@Component
public class PortalReadTools
{
    private static final Logger log = LoggerFactory.getLogger(PortalReadTools.class);

    /** 工具返回文本统一上限（控制上下文膨胀） */
    private static final int RESULT_MAX = 3000;

    /** 聊天记录时间展示格式（LocalDateTime 直接 toString 会带 T，模型观感差） */
    private static final DateTimeFormatter CHAT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 引用消息 content 为 {"quoteId":..,"quoteText":"..","quoteSender":"..","text":".."}，取正文 text */
    private static final Pattern QUOTE_TEXT = Pattern.compile("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private final ForumPostService forumPostService;
    private final ForumCommentService forumCommentService;
    private final ImUserService imUserService;
    private final ImConversationService imConversationService;
    private final ImMessageService imMessageService;
    private final PortalScopedDataService scopedDataService;
    private final PortalPublicInfoService publicInfoService;

    public PortalReadTools(ForumPostService forumPostService,
                           ForumCommentService forumCommentService,
                           ImUserService imUserService,
                           ImConversationService imConversationService,
                           ImMessageService imMessageService,
                           PortalScopedDataService scopedDataService,
                           PortalPublicInfoService publicInfoService)
    {
        this.forumPostService = forumPostService;
        this.forumCommentService = forumCommentService;
        this.imUserService = imUserService;
        this.imConversationService = imConversationService;
        this.imMessageService = imMessageService;
        this.scopedDataService = scopedDataService;
        this.publicInfoService = publicInfoService;
    }

    @Tool(description = "搜索或浏览论坛公开帖子（公共数据）。返回帖子ID、标题、作者、内容摘要、评论数、发布时间；onlyMine=true 时只查我自己发布的帖子")
    public String searchForumPosts(
            @ToolParam(description = "标题/内容关键词，浏览最新可传空字符串") String keyword,
            @ToolParam(description = "是否只查我自己发布的帖子") boolean onlyMine,
            @ToolParam(description = "页码，从 1 开始") int pageNum,
            @ToolParam(description = "每页条数，建议不超过 10") int pageSize,
            ToolContext toolContext)
    {
        Long userId = AiToolSupport.contextLong(toolContext, "userId");
        if (userId == null)
        {
            return "会话身份缺失，无法查询论坛帖子";
        }
        AiToolSupport.report(toolContext, "正在检索论坛帖子（"
                + (onlyMine ? "我的帖子" : "公开帖子") + (keyword == null || keyword.isBlank() ? "" : "，关键词：" + keyword) + "）…");
        try
        {
            int safePage = Math.max(1, pageNum);
            int safeSize = Math.min(Math.max(1, pageSize), 20);
            ForumPageResult<ForumPostVO> page = forumPostService.page(onlyMine ? userId : null,
                    safePage, safeSize, keyword);
            Map<String, String> remarks = remarkMap(userId);
            StringBuilder sb = new StringBuilder();
            sb.append("共 ").append(page.getTotal()).append(" 条（第 ").append(page.getPageNum())
                    .append(" 页，每页 ").append(page.getPageSize()).append(" 条，")
                    .append(page.isHasMore() ? "还有更多" : "已是最后一页").append("）\n");
            for (ForumPostVO post : page.getRecords())
            {
                sb.append("- 帖子ID:").append(post.getPostId())
                        .append(" 标题:").append(post.getTitle())
                        .append(" 作者:").append(displayName(remarks, post.getUserId(),
                                post.getNickName(), post.getUserName()))
                        .append(" 评论数:").append(post.getCommentCount())
                        .append(" 发布时间:").append(post.getCreateTime())
                        .append("\n  摘要:").append(brief(post.getContent(), 120)).append('\n');
            }
            return truncate(sb.toString());
        }
        catch (ServiceException e)
        {
            return "论坛帖子查询失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] searchForumPosts 失败: {}", e.getMessage());
            return "论坛帖子查询暂时不可用，请稍后重试";
        }
    }

    @Tool(description = "查看论坛帖子详情（公共数据），可选附带首页评论楼层")
    public String getForumPostDetail(
            @ToolParam(description = "帖子ID") Long postId,
            @ToolParam(description = "是否附带首页评论") boolean includeComments,
            ToolContext toolContext)
    {
        if (postId == null || postId <= 0)
        {
            return "帖子ID不合法";
        }
        AiToolSupport.report(toolContext, "正在读取帖子 #" + postId + " 的详情…");
        try
        {
            ForumPostVO post = forumPostService.detail(postId);
            Map<String, String> remarks = remarkMap(AiToolSupport.contextLong(toolContext, "userId"));
            StringBuilder sb = new StringBuilder();
            sb.append("标题:").append(post.getTitle()).append('\n')
                    .append("作者:").append(displayName(remarks, post.getUserId(),
                            post.getNickName(), post.getUserName()))
                    .append("  发布时间:").append(post.getCreateTime())
                    .append("  评论数:").append(post.getCommentCount()).append('\n')
                    .append("正文:").append(brief(post.getContent(), 1500)).append('\n');
            if (includeComments)
            {
                ForumPageResult<ForumCommentVO> comments = forumCommentService.page(postId, 1, 10);
                sb.append("—— 首页评论（共 ").append(comments.getTotal()).append(" 条）——\n");
                appendComment(sb, comments.getRecords(), 0, remarks);
                for (ForumCommentVO floor : comments.getRecords())
                {
                    if (floor.getReplies() != null && !floor.getReplies().isEmpty())
                    {
                        sb.append("  层内回复：\n");
                        appendComment(sb, floor.getReplies(), 1, remarks);
                    }
                }
            }
            return truncate(sb.toString());
        }
        catch (ServiceException e)
        {
            return "帖子详情读取失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] getForumPostDetail 失败: {}", e.getMessage());
            return "帖子详情读取暂时不可用，请稍后重试";
        }
    }

    private void appendComment(StringBuilder sb, List<ForumCommentVO> comments, int indent,
                               Map<String, String> remarks)
    {
        String pad = indent > 0 ? "  - " : "- ";
        for (ForumCommentVO comment : comments)
        {
            sb.append(pad).append("评论ID:").append(comment.getCommentId())
                    .append(" ").append(displayName(remarks, comment.getUserId(),
                            comment.getNickName(), comment.getUserName()))
                    .append("：").append(brief(comment.getContent(), 200)).append('\n');
        }
    }

    /** 查看者的好友备注映射（userId 字符串 → 备注文本）；未登录/无备注返回 null 走昵称回退。 */
    private Map<String, String> remarkMap(Long viewerId)
    {
        if (viewerId == null)
        {
            return null;
        }
        return imUserService.listFriendRemarks(viewerId).stream()
                .filter(item -> item.getUserId() != null && item.getRemark() != null)
                .collect(Collectors.toMap(item -> String.valueOf(item.getUserId()),
                        ImUserVO::getRemark, (left, right) -> left));
    }

    /** 展示名统一口径：查看者设置的备注优先，回退昵称/账号（与门户界面同名规则一致）。 */
    private String displayName(Map<String, String> remarks, Long userId, String nickName, String userName)
    {
        if (userId != null && remarks != null)
        {
            String remark = remarks.get(String.valueOf(userId));
            if (remark != null && !remark.isBlank())
            {
                return remark;
            }
        }
        return nickName != null ? nickName : userName;
    }

    @Tool(description = "查询平台公共信息：notice=通知公告（最新10条），job=在招岗位列表")
    public String getPublicInfo(
            @ToolParam(description = "信息类型：notice 或 job") String infoType,
            ToolContext toolContext)
    {
        String type = infoType == null ? "" : infoType.trim().toLowerCase(Locale.ROOT);
        AiToolSupport.report(toolContext, "正在读取平台公共信息（" + type + "）…");
        return switch (type)
        {
            case "notice", "公告", "通知" -> truncate(publicInfoService.notices());
            case "job", "position", "岗位" -> truncate(publicInfoService.jobPositions());
            default -> "未知的信息类型：" + infoType + "（支持 notice=公告 / job=岗位）";
        };
    }

    @Tool(description = "查询当前登录用户本人的数据：profile=个人资料，mail=邮件配置与订阅，resume=我的简历列表，aiUsage=最近7天AI使用统计。只能查到本人数据")
    public String getMyPersonalData(
            @ToolParam(description = "数据类型：profile / mail / resume / aiUsage 之一") String dataType,
            ToolContext toolContext)
    {
        Long userId = AiToolSupport.contextLong(toolContext, "userId");
        String username = AiToolSupport.contextString(toolContext, "username");
        if (userId == null)
        {
            return "会话身份缺失，无法查询个人数据";
        }
        String type = dataType == null ? "" : dataType.trim().toLowerCase(Locale.ROOT);
        AiToolSupport.report(toolContext, "正在按权限闸门读取你的" + switch (type)
        {
            case "profile", "mail", "resume", "aiUsage" -> "个人数据（" + type + "）";
            default -> "个人数据";
        } + "…");
        try
        {
            Object data = switch (type)
            {
                case "profile", "资料" -> scopedDataService.myProfile(userId, username);
                case "mail", "email", "邮件" -> scopedDataService.myMail(userId, username);
                case "resume", "cv", "简历" -> scopedDataService.myResumes(userId, username);
                case "aiusage", "usage", "用量" -> scopedDataService.myAiUsage(userId);
                default -> null;
            };
            if (data == null)
            {
                return "未知的数据类型：" + dataType + "（支持 profile / mail / resume / aiUsage）";
            }
            return truncate(scopedDataService.toJson(data));
        }
        catch (ServiceException e)
        {
            return "个人数据查询失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] getMyPersonalData 失败: {}", e.getMessage());
            return "个人数据查询暂时不可用，请稍后重试";
        }
    }

    @Tool(description = "按昵称/账号关键词查找可联系的同事（发 IM 消息前先用来把姓名解析成用户ID）。返回 userId、昵称、账号、在线状态")
    public String findImContacts(
            @ToolParam(description = "昵称或账号关键词") String keyword,
            @ToolParam(description = "页码，从 1 开始") int pageNum,
            ToolContext toolContext)
    {
        Long userId = AiToolSupport.contextLong(toolContext, "userId");
        if (userId == null)
        {
            return "会话身份缺失，无法查找联系人";
        }
        AiToolSupport.report(toolContext, "正在查找联系人" + (keyword == null || keyword.isBlank() ? "" : "（关键词：" + keyword + "）") + "…");
        try
        {
            ImPageResult<ImUserVO> page = imUserService.pageUsers(userId, keyword, Math.max(1, pageNum), 10);
            StringBuilder sb = new StringBuilder();
            sb.append("共匹配 ").append(page.getTotal()).append(" 位同事：\n");
            for (ImUserVO user : page.getRecords())
            {
                // 昵称按查看者口径输出：接口 remark 字段已做"备注优先、回退昵称"合并
                sb.append("- userId:").append(user.getUserId())
                        .append(" 昵称:").append(user.getRemark() != null ? user.getRemark() : user.getNickName())
                        .append(" 账号:").append(user.getUserName())
                        .append(user.isOnline() ? " [在线]" : " [离线]")
                        .append('\n');
            }
            return truncate(sb.toString());
        }
        catch (ServiceException e)
        {
            return "联系人查找失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] findImContacts 失败: {}", e.getMessage());
            return "联系人查找暂时不可用，请稍后重试";
        }
    }

    @Tool(description = "读取我与某位同事的 IM 聊天记录（只能读本人参与的会话，服务端强制校验）。"
            + "用户想总结/回顾与某人的聊天时：先按姓名调 findImContacts 解析出对方 userId，再调本工具取最近消息，然后基于真实记录作答")
    public String getImChatHistory(
            @ToolParam(description = "对方用户ID（用 findImContacts 把姓名解析得到）") Long peerUserId,
            @ToolParam(description = "页码，从 1 开始；1=最近一页，需要更早的消息再翻页") int pageNum,
            @ToolParam(description = "每页条数，建议不超过 30") int pageSize,
            ToolContext toolContext)
    {
        Long userId = AiToolSupport.contextLong(toolContext, "userId");
        if (userId == null)
        {
            return "会话身份缺失，无法读取聊天记录";
        }
        if (peerUserId == null || peerUserId <= 0)
        {
            return "对方用户ID不合法，请先用 findImContacts 把姓名解析为 userId";
        }
        if (peerUserId.equals(userId))
        {
            return "不能查询与自己的聊天记录";
        }
        try
        {
            String peerName;
            try
            {
                // 资料卡口径取名：查看者设置的备注优先，回退昵称
                peerName = imUserService.getProfile(userId, peerUserId).getRemark();
            }
            catch (ServiceException e)
            {
                return "对方用户不可用：" + e.getMessage();
            }
            Long conversationId = imConversationService.findConversationId(userId, peerUserId);
            if (conversationId == null)
            {
                return "你与" + peerName + "还没有聊天记录";
            }
            AiToolSupport.report(toolContext, "正在读取你与" + peerName + "的聊天记录…");
            ImPageResult<ImMessageVO> page = imMessageService.history(userId, conversationId,
                    Math.max(1, pageNum), Math.min(Math.max(1, pageSize), 50));
            StringBuilder sb = new StringBuilder();
            sb.append("与 ").append(peerName).append("（userId:").append(peerUserId).append("）共 ")
                    .append(page.getTotal()).append(" 条消息（第 ").append(page.getPageNum())
                    .append(" 页，本页 ").append(page.getRecords().size())
                    .append(" 条，按时间从旧到新；更早的消息可用更大页码查询）：\n");
            for (ImMessageVO message : page.getRecords())
            {
                sb.append('[').append(CHAT_TIME.format(message.getSendTime())).append("] ")
                        .append(Objects.equals(message.getSenderId(), userId) ? "我" : peerName)
                        .append("：").append(brief(messageContent(message), 300)).append('\n');
            }
            return truncate(sb.toString());
        }
        catch (ServiceException e)
        {
            return "聊天记录读取失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] getImChatHistory 失败: {}", e.getMessage());
            return "聊天记录读取暂时不可用，请稍后重试";
        }
    }

    /** 消息内容转摘要文本：图片/语音/撤回给占位说明，引用消息取正文 text 字段。 */
    private String messageContent(ImMessageVO message)
    {
        int type = message.getMsgType() == null ? 1 : message.getMsgType();
        return switch (type)
        {
            case 2 -> "[图片]";
            case 3 -> "[语音]";
            case 4 -> "[已撤回]";
            case 5 -> quoteText(message.getContent());
            default -> message.getContent();
        };
    }

    /** 引用消息 content 为四字段 JSON，取其中 text 正文（取不到则原样返回）。 */
    private String quoteText(String content)
    {
        if (content == null)
        {
            return "[引用回复]";
        }
        Matcher matcher = QUOTE_TEXT.matcher(content);
        return matcher.find() ? "[引用] " + matcher.group(1) : "[引用回复] " + content;
    }

    private String brief(String text, int max)
    {
        if (text == null || text.isEmpty())
        {
            return "（空）";
        }
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    private String truncate(String text)
    {
        return text.length() > RESULT_MAX ? text.substring(0, RESULT_MAX) + "\n...（结果过长截断）" : text;
    }
}
