package com.lxq.cloud.module.ai.tool;

import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.dto.ChatAttachment;
import com.lxq.cloud.module.ai.service.AiAgentActionService;
import com.lxq.cloud.module.forum.vo.ForumAttachment;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 门户写草稿工具集（所有登录用户可用）。
 *
 * <p>工具只生成「待确认预览」（ai_agent_action PENDING，2 分钟过期），绝不直接写业务库；
 * 用户在确认卡片上点“确认执行”后才由 AiAgentActionService.confirm 执行并审计。
 * 新域一律只能操作当前用户自己的内容（userId 取自 ToolContext，服务端归属校验双重把关）。</p>
 *
 * @author lxq
 */
@Component
public class PortalWriteTools
{
    private static final Logger log = LoggerFactory.getLogger(PortalWriteTools.class);

    private final AiAgentActionService agentActionService;

    public PortalWriteTools(AiAgentActionService agentActionService)
    {
        this.agentActionService = agentActionService;
    }

    @Tool(description = "为当前用户生成【发布论坛帖子】的待确认预览。确认前帖子不会发布。标题1-150字；"
            + "正文1-2000字，若用户本轮上传了图片可只写文字说明（图片会自动作为帖子附件，不必要求用户另行提供）")
    public String draftForumPost(
            @ToolParam(description = "帖子标题，1-150 字") String title,
            @ToolParam(description = "帖子正文，可空（有图片附件时）") String content,
            ToolContext toolContext)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("title", title);
        params.put("content", content);
        List<ForumAttachment> images = turnImages(toolContext);
        if (!images.isEmpty())
        {
            params.put("attachments", images);
        }
        return draft(toolContext, AiAgentActionService.DOMAIN_FORUM_POST_CREATE, params, "发布论坛帖子");
    }

    /** 本轮用户上传的图片（已上传到文件服务的 /statics/ 路径）转为帖子附件素材 */
    private List<ForumAttachment> turnImages(ToolContext toolContext)
    {
        return AiToolSupport.<ChatAttachment>contextList(toolContext, "turnAttachments").stream()
                .filter(a -> "image".equals(a.getKind())
                        && a.getUrl() != null && a.getUrl().startsWith("/statics/"))
                .map(a -> {
                    ForumAttachment attachment = new ForumAttachment();
                    attachment.setKind("image");
                    attachment.setUrl(a.getUrl());
                    attachment.setName(a.getName());
                    attachment.setSize(a.getSize());
                    return attachment;
                })
                .toList();
    }

    @Tool(description = "生成【编辑我自己发布的帖子】的待确认预览，只传需要修改的字段，另一项保持原样")
    public String draftForumPostUpdate(
            @ToolParam(description = "帖子ID，必须是当前用户自己发布的帖子") Long postId,
            @ToolParam(description = "新标题，不修改可传空") String title,
            @ToolParam(description = "新正文，不修改可传空") String content,
            ToolContext toolContext)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("postId", postId);
        if (title != null && !title.isBlank()) params.put("title", title);
        if (content != null && !content.isBlank()) params.put("content", content);
        return draft(toolContext, AiAgentActionService.DOMAIN_FORUM_POST_UPDATE, params, "编辑我的帖子");
    }

    @Tool(description = "生成【删除我自己发布的帖子】的待确认预览（逻辑删除，确认后不可恢复）")
    public String draftForumPostDelete(
            @ToolParam(description = "帖子ID，必须是当前用户自己发布的帖子") Long postId,
            ToolContext toolContext)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("postId", postId);
        return draft(toolContext, AiAgentActionService.DOMAIN_FORUM_POST_DELETE, params, "删除我的帖子");
    }

    @Tool(description = "生成【在帖子下发表评论】的待确认预览。可带 replyToCommentId 做层内回复")
    public String draftForumComment(
            @ToolParam(description = "帖子ID") Long postId,
            @ToolParam(description = "评论内容，1-1000 字") String content,
            @ToolParam(description = "被回复的评论ID，顶层评论传空") Long replyToCommentId,
            ToolContext toolContext)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("postId", postId);
        params.put("content", content);
        if (replyToCommentId != null) params.put("replyToCommentId", replyToCommentId);
        return draft(toolContext, AiAgentActionService.DOMAIN_FORUM_COMMENT_CREATE, params, "发表帖子评论");
    }

    @Tool(description = "生成【删除评论】的待确认预览。仅限当前用户的评论，或其本人帖子下的评论")
    public String draftForumCommentDelete(
            @ToolParam(description = "评论ID") Long commentId,
            ToolContext toolContext)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("commentId", commentId);
        return draft(toolContext, AiAgentActionService.DOMAIN_FORUM_COMMENT_DELETE, params, "删除评论");
    }

    @Tool(description = "生成【发送 IM 消息】的待确认预览。receiverId 必须先用 findImContacts 把姓名解析成用户ID；确认后消息以当前用户身份发出")
    public String draftImMessage(
            @ToolParam(description = "接收人用户ID") Long receiverId,
            @ToolParam(description = "消息内容，1-2000 字") String content,
            ToolContext toolContext)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("receiverId", receiverId);
        params.put("content", content);
        return draft(toolContext, AiAgentActionService.DOMAIN_IM_SEND, params, "发送 IM 消息");
    }

    @Tool(description = "生成【撤回我 2 分钟内发送的 IM 消息】的待确认预览。撤回窗口以实际执行时间为准")
    public String draftImRevoke(
            @ToolParam(description = "消息ID，必须是当前用户自己发送且未撤回的消息") Long messageId,
            ToolContext toolContext)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("messageId", messageId);
        return draft(toolContext, AiAgentActionService.DOMAIN_IM_REVOKE, params, "撤回 IM 消息");
    }

    /** 统一骨架：身份取 ToolContext → previewStructured 落 PENDING → 推确认卡 → 返回给模型的文本 */
    private String draft(ToolContext toolContext, String domain, Map<String, Object> params, String label)
    {
        Long userId = AiToolSupport.contextLong(toolContext, "userId");
        String username = AiToolSupport.contextString(toolContext, "username");
        Long sessionId = AiToolSupport.contextLong(toolContext, "sessionId");
        if (userId == null || sessionId == null)
        {
            return "会话身份缺失，无法生成" + label + "预览";
        }
        AiToolSupport.report(toolContext, "正在校验参数与归属权限，生成“" + label + "”待确认预览…");
        try
        {
            AgentActionView view = agentActionService.previewStructured(userId, username, sessionId, domain, params);
            AiToolSupport.pushAction(toolContext, view);
            return label + "预览已生成（2 分钟内有效）。请明确告知用户：核对确认卡片内容后点击“确认执行”才会真正"
                    + label + "，取消或超时均不会修改数据。在用户确认前不要声称已执行。";
        }
        catch (ServiceException e)
        {
            return "生成" + label + "预览失败：" + e.getMessage() + "。请把原因告知用户，不要反复重试。";
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] draft({}) 失败: {}", domain, e.getMessage());
            return "生成" + label + "预览暂时失败，请稍后重试。";
        }
    }
}
