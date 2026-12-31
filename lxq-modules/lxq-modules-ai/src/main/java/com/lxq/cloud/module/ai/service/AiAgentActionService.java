package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.dto.AgentConfirmationRequest;
import com.lxq.cloud.module.ai.entity.AiAgentAction;
import com.lxq.cloud.module.ai.entity.AiAuditLog;
import com.lxq.cloud.module.ai.mapper.AiAgentActionMapper;
import com.lxq.cloud.module.ai.mapper.AiAuditLogMapper;
import com.lxq.cloud.module.ai.remote.RemoteAgentMailService;
import com.lxq.cloud.module.ai.remote.RemoteAgentResumeService;
import com.lxq.cloud.module.ai.remote.RemoteAgentSystemService;
import com.lxq.cloud.module.forum.dto.ForumCommentCreateRequest;
import com.lxq.cloud.module.forum.dto.ForumPostCreateRequest;
import com.lxq.cloud.module.forum.service.ForumCommentService;
import com.lxq.cloud.module.forum.service.ForumPostService;
import com.lxq.cloud.module.forum.vo.ForumAttachment;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.cloud.module.im.bot.service.BotMemorySafety;
import com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest;
import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.dto.SendMessageRequest;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.service.ImUserService;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.utils.ip.IpUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** AI Agent 两阶段变更编排：预览 -> 明确确认 -> 原子抢占 -> 业务服务写入 -> 审计。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiAgentActionService
{
    public static final long CONFIRM_TIMEOUT_MS = 120_000L;

    /** 2026-09-09 新增工具草稿域（forum/im 不开放跨用户写，targetUserId 恒等于 actor） */
    public static final String DOMAIN_FORUM_POST_CREATE = "FORUM_POST_CREATE";
    public static final String DOMAIN_FORUM_POST_UPDATE = "FORUM_POST_UPDATE";
    public static final String DOMAIN_FORUM_POST_DELETE = "FORUM_POST_DELETE";
    public static final String DOMAIN_FORUM_COMMENT_CREATE = "FORUM_COMMENT_CREATE";
    public static final String DOMAIN_FORUM_COMMENT_DELETE = "FORUM_COMMENT_DELETE";
    public static final String DOMAIN_IM_SEND = "IM_SEND";
    public static final String DOMAIN_IM_REVOKE = "IM_REVOKE";
    public static final String DOMAIN_GROUP_VOTE_CREATE = "GROUP_VOTE_CREATE";
    public static final String DOMAIN_GROUP_TASK_CREATE = "GROUP_TASK_CREATE";

    /** 与 ImMessageService 撤回窗口一致（分钟）；预览与执行双重校验 */
    private static final long IM_REVOKE_WINDOW_MINUTES = 2;

    private final AgentIntentParser intentParser;
    private final AiAgentActionMapper actionMapper;
    private final AiAuditLogMapper auditMapper;
    private final AiSessionService sessionService;
    private final RemoteAgentSystemService systemService;
    private final RemoteAgentMailService mailService;
    private final RemoteAgentResumeService resumeService;
    private final ObjectMapper objectMapper;
    private final AiSensitiveWordService sensitiveWordService;
    private final ForumPostService forumPostService;
    private final ForumCommentService forumCommentService;
    private final ImMessageService imMessageService;
    private final ImUserService imUserService;
    private ImGroupService groupService;
    private ImGroupVoteService groupVotes;
    private ImGroupTaskService groupTasks;

    @Autowired
    public void setGroupServices(ImGroupService groups, ImGroupVoteService votes, ImGroupTaskService tasks)
    {
        this.groupService = groups;
        this.groupVotes = votes;
        this.groupTasks = tasks;
    }

    public boolean isModificationCommand(String question)
    {
        return intentParser.isModificationCommand(question);
    }

    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public Optional<AgentActionView> preview(Long actorUserId, String actorUsername, boolean admin,
                                             Long sessionId, String question)
    {
        Optional<AgentIntentParser.Intent> parsed = intentParser.parse(question, actorUserId);
        if (parsed.isEmpty()) return Optional.empty();
        AgentIntentParser.Intent intent = parsed.get();
        Long targetUserId = intent.targetUserId();
        if (!Objects.equals(actorUserId, targetUserId) && !admin)
            throw new ServiceException("权限不足：普通用户只能修改自己的数据");

        LoadedTarget loaded = loadTarget(intent.domain(), targetUserId, intent.resourceId(),
                internalHeaders(actorUserId, actorUsername));
        Map<String, Object> effectiveChanges = differentValues(intent.changes(), loaded.before());
        if (effectiveChanges.isEmpty())
            throw new ServiceException("新值与当前值相同，无需执行修改");

        if (sessionId == null) throw new ServiceException("Agent 修改必须绑定有效会话");
        sessionService.getOwnedForUpdate(actorUserId, sessionId);

        AgentActionView view = insertPending(actorUserId, sessionId, intent.domain(), targetUserId,
                loaded.resourceId(), effectiveChanges, loaded.before(), !Objects.equals(actorUserId, targetUserId));
        return Optional.of(view);
    }

    /**
     * 工具草稿入口：大模型经 Function Calling 提取结构化参数后调用（不走 AgentIntentParser 正则）。
     * 只允许当前用户以本人身份操作论坛内容、IM 消息与群协作（targetUserId=actor）；
     * 创建型操作 before 为空（发帖/发消息没有原值，差异比对模型不适用）。
     */
    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public AgentActionView previewStructured(Long actorUserId, String actorUsername, Long sessionId,
                                             String domain, Map<String, Object> params)
    {
        if (sessionId == null) throw new ServiceException("操作必须绑定有效会话");
        sessionService.getOwnedForUpdate(actorUserId, sessionId);
        if (params == null) throw new ServiceException("缺少待确认的操作内容");
        if (DOMAIN_GROUP_VOTE_CREATE.equals(domain) || DOMAIN_GROUP_TASK_CREATE.equals(domain))
        {
            var draft = groupDraft(actorUserId, domain, params);
            return insertPending(actorUserId, sessionId, domain, actorUserId, draft.groupId(),
                    draft.changes(), Map.of(), false);
        }

        // 内容安全：所有文本参数过敏感词预检（与提问入口同一词库；附件列表跳过）
        StringBuilder joined = new StringBuilder();
        params.forEach((key, value) -> joined.append(value == null || value instanceof List ? "" : value).append(' '));
        String sensitiveHit = sensitiveWordService.match(joined.toString());
        if (sensitiveHit != null)
            throw new ServiceException("内容包含敏感词：“" + sensitiveHit + "”，请修改后重试");

        Draft draft = switch (domain == null ? "" : domain)
        {
            case DOMAIN_FORUM_POST_CREATE -> buildForumPostCreate(params);
            case DOMAIN_FORUM_POST_UPDATE -> buildForumPostUpdate(actorUserId, params);
            case DOMAIN_FORUM_POST_DELETE -> buildForumPostDelete(actorUserId, params);
            case DOMAIN_FORUM_COMMENT_CREATE -> buildForumCommentCreate(actorUserId, params);
            case DOMAIN_FORUM_COMMENT_DELETE -> buildForumCommentDelete(actorUserId, params);
            case DOMAIN_IM_SEND -> buildImSend(params);
            case DOMAIN_IM_REVOKE -> buildImRevoke(actorUserId, params);
            default -> throw new ServiceException("不支持的草稿操作类型：" + domain);
        };
        return insertPending(actorUserId, sessionId, domain, actorUserId, draft.resourceId(),
                draft.changes(), draft.before(), false);
    }

    private record Draft(Long resourceId, Map<String, Object> changes, Map<String, Object> before) { }

    /** 预览与确认从同一份白名单参数生成请求。群名从业务服务读取，模型不能指定发布身份、跨站同步或额外动作。 */
    private record GroupDraft(Long groupId, Map<String, Object> changes,
                              CreateGroupVoteRequest vote, CreateGroupTaskRequest task) { }

    private GroupDraft groupDraft(Long actor, String domain, Map<String,Object> params)
    {
        if (actor == null || actor <= 0 || ImFederationStore.isShadowId(actor))
            throw new ServiceException("请以本站成员身份操作");
        boolean vote = DOMAIN_GROUP_VOTE_CREATE.equals(domain);
        Set<String> fields = vote ? Set.of("groupId", "title", "options", "mode", "endTime")
                                  : Set.of("groupId", "title", "description", "remindTime");
        if (!fields.containsAll(params.keySet())) throw new ServiceException("群协作参数中有不支持的字段");
        Long groupId = positiveLong(params, "groupId", "群ID");
        var member = groupService.requireActiveMember(groupId, actor);
        if (member == null || !actor.equals(member.getUserId()) || Boolean.TRUE.equals(member.getMuted()))
            throw new ServiceException("当前无法在此群发布协作卡片，请核对成员身份与禁言状态");
        groupService.requireLocalGroupManagement(groupId);
        var group = groupService.getGroup(actor, groupId);
        if (group == null || !groupId.equals(group.getGroupId()) || group.getGroupName() == null)
            throw new ServiceException("无法核对群信息");
        String title = groupText(params.get("title"), "标题", 60);
        Map<String,Object> changes = summary("groupName", group.getGroupName(), "groupId", groupId.toString(), "title", title);
        if (vote)
        {
            if (!(params.get("options") instanceof List<?> raw) || raw.size() < 2 || raw.size() > 10)
                throw new ServiceException("请提供 2 至 10 个投票选项");
            var options = raw.stream().map(option -> groupText(option, "投票选项", 60)).toList();
            if (options.stream().distinct().count() != options.size()) throw new ServiceException("投票选项不能重复");
            int mode = switch (str(params.get("mode")))
            {
                case "", "1" -> ImGroupVote.MODE_SINGLE;
                case "2" -> ImGroupVote.MODE_MULTI;
                default -> throw new ServiceException("请指定单选或多选");
            };
            var request = new CreateGroupVoteRequest();
            request.setTitle(title);
            request.setOptions(options);
            request.setMode(mode);
            changes.put("mode", mode);
            changes.put("options", options);
            request.setEndTime(groupTime(params, changes, "endTime", "截止时间"));
            return new GroupDraft(groupId, changes, request, null);
        }
        var request = new CreateGroupTaskRequest();
        request.setTitle(title);
        String description = str(params.get("description")).isBlank() ? ""
                : groupText(params.get("description"), "任务说明", 500);
        request.setDescription(description);
        if (!description.isEmpty()) changes.put("description", description);
        request.setRemindTime(groupTime(params, changes, "remindTime", "提醒时间"));
        return new GroupDraft(groupId, changes, null, request);
    }

    private String groupText(Object raw, String label, int limit)
    {
        if (!(raw instanceof String input) || input.isBlank() || input.strip().length() > limit || input.indexOf('\0') >= 0)
            throw new ServiceException(label + "须为 1 到 " + limit + " 个有效字符");
        String value = input.strip();
        // safe 只筛隐私与越权指令。投票与任务允许“今晚”“临时”等信息，不使用长期记忆的时效筛选。
        if (sensitiveWordService.match(value) != null || !BotMemorySafety.safe(value))
            throw new ServiceException(label + "包含敏感信息，请调整后重试");
        return value;
    }

    private LocalDateTime groupTime(Map<String,Object> params, Map<String,Object> changes, String field, String label)
    {
        String raw = str(params.get(field)).strip();
        if (raw.isEmpty()) return null;
        try
        {
            var value = LocalDateTime.parse(raw.replace(' ', 'T'));
            if (!value.isAfter(LocalDateTime.now())) throw new ServiceException(label + "必须晚于当前时间");
            changes.put(field, value.toString().replace('T', ' '));
            return value;
        }
        catch (DateTimeParseException invalid) { throw new ServiceException(label + "应使用 yyyy-MM-dd HH:mm 格式"); }
    }

    private ExecutionResult executeGroup(AiAgentAction action, Map<String,Object> changes)
    {
        Long actor = action.getActorUserId();
        requireOwner(action.getTargetUserId(), actor, "不能代其他账号发布群协作卡片");
        var params = new LinkedHashMap<>(changes);
        params.remove("groupName");
        var draft = groupDraft(actor, action.getDomainType(), params);
        if (!draft.groupId().equals(action.getResourceId()) || !draft.changes().equals(changes))
            throw new ServiceException("群信息或待确认内容已变化，请重新预览");
        if (draft.vote() != null)
        {
            var created = groupVotes.create(actor, draft.groupId(), draft.vote());
            return new ExecutionResult(Map.of(), summary("groupId", draft.groupId(),
                    "voteId", created.getVoteId(), "title", created.getTitle()));
        }
        var created = groupTasks.create(actor, draft.groupId(), draft.task());
        return new ExecutionResult(Map.of(), summary("groupId", draft.groupId(),
                "taskId", created.getTaskId(), "title", created.getTitle()));
    }

    private Draft buildForumPostCreate(Map<String, Object> params)
    {
        String title = text(params, "title", 150);
        if (title == null || title.isBlank()) throw new ServiceException("帖子标题不能为空");
        String content = text(params, "content", 2000);
        List<ForumAttachment> attachments = attachmentsOf(params);
        if ((content == null || content.isBlank()) && attachments.isEmpty())
            throw new ServiceException("帖子正文不能为空（或至少附带一张图片）");
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("title", title);
        changes.put("content", content == null ? "" : content);
        if (!attachments.isEmpty())
        {
            // 存 JSON 字符串：卡片按原文展示附件清单，执行时再还原为附件对象
            changes.put("attachments", json(attachments));
        }
        return new Draft(null, changes, new LinkedHashMap<>());
    }

    /** 草稿参数中的图片附件（本轮上传、已限 /statics/ 相对路径），上限与帖子图片一致（9 张） */
    private List<ForumAttachment> attachmentsOf(Map<String, Object> params)
    {
        Object value = params.get("attachments");
        if (!(value instanceof List<?> list))
        {
            return List.of();
        }
        List<ForumAttachment> result = new ArrayList<>();
        for (Object item : list)
        {
            if (item instanceof ForumAttachment attachment
                    && "image".equals(attachment.getKind())
                    && attachment.getUrl() != null && attachment.getUrl().startsWith("/statics/"))
            {
                result.add(attachment);
            }
        }
        return result.size() > 9 ? new ArrayList<>(result.subList(0, 9)) : result;
    }

    /** 执行时从 changes 还原图片附件（JSON 字符串或列表两种形态） */
    private List<ForumAttachment> parseAttachments(Object value)
    {
        if (value == null)
        {
            return List.of();
        }
        try
        {
            if (value instanceof String text)
            {
                if (text.isBlank()) return List.of();
                return objectMapper.readValue(text, objectMapper.getTypeFactory()
                        .constructCollectionType(List.class, ForumAttachment.class));
            }
            if (value instanceof List<?> list)
            {
                return list.stream().filter(ForumAttachment.class::isInstance)
                        .map(ForumAttachment.class::cast).toList();
            }
        }
        catch (Exception e)
        {
            throw new ServiceException("帖子附件数据损坏，请重新生成预览");
        }
        return List.of();
    }

    private Draft buildForumPostUpdate(Long actorUserId, Map<String, Object> params)
    {
        Long postId = positiveLong(params, "postId", "帖子ID");
        ForumPostVO post = forumPostService.detail(postId);
        requireOwner(post.getUserId(), actorUserId, "只能编辑自己发布的帖子");
        String oldTitle = str(post.getTitle());
        String oldContent = str(post.getContent());
        String newTitle = text(params, "title", 150);
        String newContent = text(params, "content", 2000);
        String mergedTitle = newTitle == null ? oldTitle : newTitle;
        String mergedContent = newContent == null ? oldContent : newContent;
        if (mergedTitle.isBlank()) throw new ServiceException("帖子标题不能为空");
        if (mergedContent.isBlank()) throw new ServiceException("帖子正文不能为空（原帖为纯附件帖，AI 暂不支持编辑）");
        Map<String, Object> changes = new LinkedHashMap<>();
        Map<String, Object> before = new LinkedHashMap<>();
        if (newTitle != null && !Objects.equals(normalize(oldTitle), normalize(newTitle)))
        {
            changes.put("title", newTitle);
            before.put("title", oldTitle);
        }
        if (newContent != null && !Objects.equals(normalize(oldContent), normalize(newContent)))
        {
            changes.put("content", newContent);
            before.put("content", oldContent);
        }
        if (changes.isEmpty()) throw new ServiceException("新内容与当前帖子相同，无需执行修改");
        return new Draft(postId, changes, before);
    }

    private Draft buildForumPostDelete(Long actorUserId, Map<String, Object> params)
    {
        Long postId = positiveLong(params, "postId", "帖子ID");
        ForumPostVO post = forumPostService.detail(postId);
        requireOwner(post.getUserId(), actorUserId, "只能删除自己发布的帖子");
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("title", post.getTitle());
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("deleted", Boolean.TRUE);
        return new Draft(postId, changes, before);
    }

    private Draft buildForumCommentCreate(Long actorUserId, Map<String, Object> params)
    {
        Long postId = positiveLong(params, "postId", "帖子ID");
        forumPostService.detail(postId);
        String content = text(params, "content", 1000);
        if (content == null || content.isBlank()) throw new ServiceException("评论内容不能为空");
        Long replyToCommentId = params.get("replyToCommentId") == null ? null
                : positiveLong(params, "replyToCommentId", "回复目标评论ID");
        if (replyToCommentId != null)
        {
            ForumCommentVO target = forumCommentService.detail(replyToCommentId);
            if (!Objects.equals(target.getPostId(), postId))
                throw new ServiceException("回复的评论不属于该帖子");
        }
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("postId", postId);
        changes.put("content", content);
        if (replyToCommentId != null) changes.put("replyToCommentId", replyToCommentId);
        return new Draft(null, changes, new LinkedHashMap<>());
    }

    private Draft buildForumCommentDelete(Long actorUserId, Map<String, Object> params)
    {
        Long commentId = positiveLong(params, "commentId", "评论ID");
        ForumCommentVO comment = forumCommentService.detail(commentId);
        ForumPostVO post = forumPostService.detail(comment.getPostId());
        boolean commentAuthor = Objects.equals(comment.getUserId(), actorUserId);
        boolean postAuthor = Objects.equals(post.getUserId(), actorUserId);
        if (!commentAuthor && !postAuthor)
            throw new ServiceException("只有评论作者或帖子作者可以删除该评论");
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("content", brief(str(comment.getContent()), 100));
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("postId", comment.getPostId());
        changes.put("commentId", commentId);
        return new Draft(commentId, changes, before);
    }

    private Draft buildImSend(Map<String, Object> params)
    {
        Long receiverId = positiveLong(params, "receiverId", "接收人用户ID");
        ImUserVO receiver = imUserService.getAvailableUser(receiverId);
        String content = text(params, "content", 2000);
        if (content == null || content.isBlank()) throw new ServiceException("消息内容不能为空");
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("receiverId", receiverId);
        changes.put("receiverName", receiver.getNickName() == null ? receiver.getUserName() : receiver.getNickName());
        changes.put("content", content);
        return new Draft(null, changes, new LinkedHashMap<>());
    }

    private Draft buildImRevoke(Long actorUserId, Map<String, Object> params)
    {
        Long messageId = positiveLong(params, "messageId", "消息ID");
        ImMessageVO message = imMessageService.getMessage(messageId);
        if (!Objects.equals(message.getSenderId(), actorUserId))
            throw new ServiceException("只能撤回自己发送的消息");
        if (message.getMsgType() != null && message.getMsgType() == 4)
            throw new ServiceException("消息已被撤回");
        if (message.getSendTime() == null
                || message.getSendTime().isBefore(LocalDateTime.now().minusMinutes(IM_REVOKE_WINDOW_MINUTES)))
            throw new ServiceException("发送超过 2 分钟的消息不能撤回，请确认消息发送时间");
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("content", brief(str(message.getContent()), 100));
        before.put("sendTime", str(message.getSendTime()));
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("revoked", Boolean.TRUE);
        return new Draft(messageId, changes, before);
    }

    private void requireOwner(Long ownerUserId, Long actorUserId, String message)
    {
        if (!Objects.equals(ownerUserId, actorUserId)) throw new ServiceException(message);
    }

    /** 参数文本：超长直接拒绝（长度校验前置到预览阶段，避免确认后才失败） */
    private String text(Map<String, Object> params, String key, int maxLength)
    {
        Object value = params.get(key);
        if (value == null) return null;
        String text = String.valueOf(value).strip();
        if (text.isEmpty()) return null;
        if (text.length() > maxLength)
            throw new ServiceException(key + "长度不能超过 " + maxLength + " 个字符");
        return text;
    }

    private Long positiveLong(Map<String, Object> params, String key, String label)
    {
        Long value = longValue(params.get(key));
        if (value == null || value <= 0) throw new ServiceException(label + "不合法");
        return value;
    }

    private String str(Object value)
    {
        return value == null ? "" : String.valueOf(value);
    }

    private String brief(String text, int max)
    {
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    /** 落一条 PENDING 操作并写预览审计（正则 preview 与工具 previewStructured 共用） */
    private AgentActionView insertPending(Long actorUserId, Long sessionId, String domain,
                                          Long targetUserId, Long resourceId,
                                          Map<String, Object> changes, Map<String, Object> before,
                                          boolean adminVerificationRequired)
    {
        AiAgentAction action = new AiAgentAction();
        action.setActionToken(UUID.randomUUID().toString().replace("-", ""));
        action.setSessionId(sessionId);
        action.setActorUserId(actorUserId);
        action.setTargetUserId(targetUserId);
        action.setDomainType(domain);
        action.setResourceId(resourceId);
        action.setActionStatus("PENDING");
        action.setChangesJson(json(changes));
        action.setBeforeJson(json(before));
        action.setAdminVerificationRequired(adminVerificationRequired);
        action.setExpiresAt(new Date(System.currentTimeMillis() + CONFIRM_TIMEOUT_MS));
        action.setStatus("0");
        action.setDelFlag("0");
        actionMapper.insert(action);
        writeAudit(action, "PREVIEW", "PENDING", "已生成变更预览，等待用户确认", null);
        return toView(action);
    }

    public AgentActionView confirm(Long actorUserId, String actorUsername, boolean admin, String token,
                                   AgentConfirmationRequest request, String method)
    {
        if (request == null || !("确认执行".equals(request.getConfirmation())
                || "CONFIRM".equalsIgnoreCase(request.getConfirmation())))
            throw new ServiceException("请明确确认后再执行");
        AiAgentAction action = requireOwned(actorUserId, token);
        expireIfNeeded(action);
        if (!"PENDING".equals(action.getActionStatus()))
            throw new ServiceException(statusMessage(action.getActionStatus()));

        if (Boolean.TRUE.equals(action.getAdminVerificationRequired()))
        {
            if (!admin) throw new ServiceException("管理员身份已失效，请重新登录");
            R<Boolean> verified = systemService.verifyAdmin(
                    Map.of("password", request.getAdminPassword() == null ? "" : request.getAdminPassword()),
                    internalHeaders(actorUserId, actorUsername));
            if (verified == null || R.isError(verified) || !Boolean.TRUE.equals(verified.getData()))
            {
                writeAudit(action, "CONFIRM", "DENIED", "管理员二次身份校验失败", method);
                throw new ServiceException("管理员二次身份校验失败");
            }
        }

        if (actionMapper.claimForExecution(token, actorUserId, method) != 1)
            throw new ServiceException("操作已被处理或确认已超时");
        action.setActionStatus("EXECUTING");
        action.setConfirmationMethod(method);
        action.setConfirmedAt(new Date());

        // 先持久化确认事实，再调用跨服务写接口；审计不可用时安全失败，不执行业务修改。
        try
        {
            writeAudit(action, "CONFIRM", "EXECUTING", "用户已明确确认，准备执行修改", method);
        }
        catch (Exception auditError)
        {
            action.setActionStatus("FAILED");
            action.setErrorMessage("审计服务不可用，已阻止业务修改");
            action.setExecutedAt(new Date());
            actionMapper.updateById(action);
            throw new ServiceException(action.getErrorMessage());
        }

        ExecutionResult execution;
        try
        {
            execution = execute(action, actorUsername, internalHeaders(actorUserId, actorUsername));
        }
        catch (Exception e)
        {
            action.setActionStatus("FAILED");
            action.setErrorMessage(shortText(e.getMessage(), 500));
            action.setExecutedAt(new Date());
            actionMapper.updateById(action);
            try { writeAudit(action, "UPDATE", "FAILED", action.getErrorMessage(), method); }
            catch (Exception auditError) { log.error("[AI-Agent] 失败审计写入异常 actionId={}", action.getId(), auditError); }
            throw e instanceof ServiceException ? (ServiceException) e : new ServiceException("执行失败：" + e.getMessage());
        }

        // 业务服务已提交。状态落库、审计和卡片展示均不能将成功写入改报为失败，更不能重放操作。
        try
        {
            action.setBeforeJson(json(execution.before()));
            action.setAfterJson(json(execution.after()));
            action.setActionStatus("EXECUTED");
            action.setExecutedAt(new Date());
            if (actionMapper.updateById(action) != 1) throw new IllegalStateException("操作状态未写回");
        }
        catch (Exception stateError)
        {
            // 保留抢占时的 EXECUTING。数据库可能已提交后才断开连接，不再覆盖终态。
            action.setActionStatus("EXECUTING");
            log.error("[AI-Agent] 业务已提交但状态写回未获确认 actionId={} cause={}",
                    action.getId(), stateError.getClass().getSimpleName());
            String notice = "业务已提交，操作状态未能同步，请核实实际结果，勿重复发起。";
            auditCompleted(action, method, notice);
            throw new ServiceException(notice);
        }
        auditCompleted(action, method, "修改已执行");
        try { return toView(action); }
        catch (Exception viewError)
        {
            log.error("[AI-Agent] 业务已执行但确认卡片展示异常 actionId={} cause={}",
                    action.getId(), viewError.getClass().getSimpleName());
            throw new ServiceException("操作已执行，结果卡片暂时无法展示，请核实实际结果，勿重复发起。");
        }
    }

    private void auditCompleted(AiAgentAction action, String method, String message)
    {
        try { writeAudit(action, "UPDATE", "SUCCESS", message, method); }
        catch (Exception auditError)
        {
            log.error("[AI-Agent] 业务修改成功但完成审计写入失败 actionId={}", action.getId(), auditError);
        }
    }

    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public AgentActionView cancel(Long actorUserId, String token, String method)
    {
        AiAgentAction action = requireOwned(actorUserId, token);
        expireIfNeeded(action);
        if (actionMapper.cancelPending(token, actorUserId, method) != 1)
            throw new ServiceException(statusMessage(action.getActionStatus()));
        action.setActionStatus("CANCELLED");
        action.setConfirmationMethod(method);
        writeAudit(action, "CANCEL", "CANCELLED", "用户取消操作，未写入业务数据", method);
        return toView(action);
    }

    /** 删除会话前取消该会话内全部待确认操作，避免孤立令牌在会话删除后仍可执行。 */
    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public void cancelPendingForSession(Long actorUserId, Long sessionId, String method)
    {
        List<AiAgentAction> pending = actionMapper.selectList(new LambdaQueryWrapper<AiAgentAction>()
                .eq(AiAgentAction::getActorUserId, actorUserId)
                .eq(AiAgentAction::getSessionId, sessionId)
                .eq(AiAgentAction::getActionStatus, "PENDING")
                .eq(AiAgentAction::getDelFlag, "0")
                .orderByAsc(AiAgentAction::getId));
        for (AiAgentAction action : pending)
        {
            if (actionMapper.cancelPending(action.getActionToken(), actorUserId, method) == 1)
            {
                action.setActionStatus("CANCELLED");
                action.setConfirmationMethod(method);
                writeAudit(action, "CANCEL", "CANCELLED", "会话已删除，待确认操作自动取消", method);
            }
        }
    }

    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public Optional<AiAgentAction> latestPending(Long actorUserId, Long sessionId)
    {
        AiAgentAction action = actionMapper.selectOne(new LambdaQueryWrapper<AiAgentAction>()
                .eq(AiAgentAction::getActorUserId, actorUserId)
                .eq(AiAgentAction::getSessionId, sessionId)
                .eq(AiAgentAction::getActionStatus, "PENDING")
                .eq(AiAgentAction::getDelFlag, "0")
                .orderByDesc(AiAgentAction::getId)
                .last("LIMIT 1"));
        if (action != null) expireIfNeeded(action);
        return action != null && "PENDING".equals(action.getActionStatus()) ? Optional.of(action) : Optional.empty();
    }

    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public Optional<AgentActionView> latestPendingView(Long actorUserId, Long sessionId)
    {
        return latestPending(actorUserId, sessionId).map(this::toView);
    }

    /**
     * 会话内全部 Agent 操作（含 PENDING / EXECUTED / CANCELLED / EXPIRED / FAILED 终态），
     * 按 id 正序返回，供前端历史会话回放确认卡片；读取时顺手把超时的 PENDING 置为 EXPIRED。
     */
    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public List<AgentActionView> listSessionViews(Long actorUserId, Long sessionId)
    {
        return listSessionViews(actorUserId != null
                ? new LambdaQueryWrapper<AiAgentAction>().eq(AiAgentAction::getActorUserId, actorUserId)
                : new LambdaQueryWrapper<AiAgentAction>(), sessionId);
    }

    /** 管理端总览用：按会话查全部操作（不限操作人），越权由控制器的 @RequiresPermissions 把关 */
    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public List<AgentActionView> listSessionViewsForSession(Long sessionId)
    {
        return listSessionViews(new LambdaQueryWrapper<AiAgentAction>(), sessionId);
    }

    private List<AgentActionView> listSessionViews(LambdaQueryWrapper<AiAgentAction> prefix, Long sessionId)
    {
        List<AiAgentAction> actions = actionMapper.selectList(prefix
                .eq(AiAgentAction::getSessionId, sessionId)
                .eq(AiAgentAction::getDelFlag, "0")
                .orderByAsc(AiAgentAction::getId));
        List<AgentActionView> views = new ArrayList<>();
        for (AiAgentAction action : actions)
        {
            expireIfNeeded(action);
            views.add(toView(action));
        }
        return views;
    }

    /** 无人停留在确认页面时也会自动取消超时操作并写审计，避免永久 PENDING。 */
    @Scheduled(fixedDelayString = "${ai.agent.expiry-sweep-ms:30000}")
    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public void expirePendingActions()
    {
        List<AiAgentAction> expired = actionMapper.selectList(new LambdaQueryWrapper<AiAgentAction>()
                .eq(AiAgentAction::getActionStatus, "PENDING")
                .eq(AiAgentAction::getDelFlag, "0")
                .lt(AiAgentAction::getExpiresAt, new Date())
                .orderByAsc(AiAgentAction::getExpiresAt)
                .last("LIMIT 200"));
        for (AiAgentAction action : expired) expireIfNeeded(action);
    }

    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public AgentActionView view(Long actorUserId, String token)
    {
        AiAgentAction action = requireOwned(actorUserId, token);
        expireIfNeeded(action);
        return toView(action);
    }

    private LoadedTarget loadTarget(String domain, Long targetUserId, Long requestedResourceId,
                                    Map<String, String> headers)
    {
        return switch (domain)
        {
            case "PROFILE" -> new LoadedTarget(requireData(systemService.profile(targetUserId, headers)), null);
            case "MAIL" -> new LoadedTarget(requireData(mailService.config(targetUserId, headers)), null);
            case "RESUME" -> loadResume(targetUserId, requestedResourceId, headers);
            default -> throw new ServiceException("不支持的修改类型");
        };
    }

    private LoadedTarget loadResume(Long targetUserId, Long requestedResourceId, Map<String, String> headers)
    {
        Map<String, Object> profile = requireData(systemService.profile(targetUserId, headers));
        String email = verifiedEmail(profile);
        List<Map<String, Object>> resumes = requireData(resumeService.resumes(targetUserId, email, headers));
        if (resumes == null || resumes.isEmpty()) throw new ServiceException("没有找到该账号拥有的简历");
        Map<String, Object> selected;
        if (requestedResourceId == null)
        {
            if (resumes.size() > 1) throw new ServiceException("找到多份简历，请在指令中写明简历ID");
            selected = resumes.get(0);
        }
        else
        {
            selected = resumes.stream()
                    .filter(row -> Objects.equals(longValue(row.get("candidateId")), requestedResourceId))
                    .findFirst().orElseThrow(() -> new ServiceException("指定简历不存在或不属于目标账号"));
        }
        return new LoadedTarget(selected, longValue(selected.get("candidateId")));
    }

    private static String verifiedEmail(Map<String, Object> profile)
    {
        return Boolean.TRUE.equals(profile.get("emailVerified")) ? Objects.toString(profile.get("email"), "") : "";
    }

    private ExecutionResult execute(AiAgentAction action, String actorUsername, Map<String, String> headers)
    {
        Map<String, Object> changes = map(action.getChangesJson());
        String username = actorUsername == null || actorUsername.isBlank() ? "ai-agent" : actorUsername;
        switch (action.getDomainType())
        {
            case DOMAIN_GROUP_VOTE_CREATE, DOMAIN_GROUP_TASK_CREATE -> { return executeGroup(action, changes); }
            case DOMAIN_FORUM_POST_CREATE ->
            {
                ForumPostCreateRequest req = new ForumPostCreateRequest();
                req.setTitle(str(changes.get("title")));
                req.setContent(str(changes.get("content")));
                req.setAttachments(parseAttachments(changes.get("attachments")));
                ForumPostVO vo = forumPostService.create(action.getActorUserId(), username, req);
                return new ExecutionResult(new LinkedHashMap<>(), summary("postId", vo.getPostId(), "title", vo.getTitle()));
            }
            case DOMAIN_FORUM_POST_UPDATE ->
            {
                // 编辑为全量替换：未变更字段回填原值；原帖附件原样带回（AI 只改文字，不能清掉用户的图）
                Map<String, Object> before = map(action.getBeforeJson());
                ForumPostVO current = forumPostService.detail(action.getResourceId());
                ForumPostCreateRequest req = new ForumPostCreateRequest();
                req.setTitle(str(changes.getOrDefault("title", before.get("title"))));
                req.setContent(str(changes.getOrDefault("content", before.get("content"))));
                req.setAttachments(current.getAttachments());
                ForumPostVO vo = forumPostService.update(action.getActorUserId(), action.getResourceId(), req);
                return new ExecutionResult(before, summary("postId", vo.getPostId(), "title", vo.getTitle()));
            }
            case DOMAIN_FORUM_POST_DELETE ->
            {
                forumPostService.delete(action.getActorUserId(), action.getResourceId());
                return new ExecutionResult(map(action.getBeforeJson()),
                        summary("postId", action.getResourceId(), "deleted", Boolean.TRUE));
            }
            case DOMAIN_FORUM_COMMENT_CREATE ->
            {
                ForumCommentCreateRequest req = new ForumCommentCreateRequest();
                req.setContent(str(changes.get("content")));
                req.setReplyToCommentId(longValue(changes.get("replyToCommentId")));
                ForumCommentVO vo = forumCommentService.create(action.getActorUserId(), username,
                        longValue(changes.get("postId")), req);
                return new ExecutionResult(new LinkedHashMap<>(),
                        summary("commentId", vo.getCommentId(), "postId", vo.getPostId()));
            }
            case DOMAIN_FORUM_COMMENT_DELETE ->
            {
                forumCommentService.delete(action.getActorUserId(), longValue(changes.get("postId")),
                        longValue(changes.get("commentId")));
                return new ExecutionResult(map(action.getBeforeJson()),
                        summary("commentId", longValue(changes.get("commentId")), "deleted", Boolean.TRUE));
            }
            case DOMAIN_IM_SEND ->
            {
                SendMessageRequest req = new SendMessageRequest();
                req.setReceiverId(longValue(changes.get("receiverId")));
                req.setContent(str(changes.get("content")));
                req.setMsgType(1);
                // 幂等键由后端生成（32 位 hex 满足 ^[A-Za-z0-9][A-Za-z0-9._:-]{7,63}$）
                req.setClientMsgId(UUID.randomUUID().toString().replace("-", ""));
                ImMessageVO vo = imMessageService.send(action.getActorUserId(), req);
                return new ExecutionResult(new LinkedHashMap<>(),
                        summary("msgId", vo.getMsgId(), "receiverId", req.getReceiverId()));
            }
            case DOMAIN_IM_REVOKE ->
            {
                ImMessageVO vo = imMessageService.revoke(action.getActorUserId(), action.getResourceId());
                return new ExecutionResult(map(action.getBeforeJson()),
                        summary("msgId", vo.getMsgId(), "revoked", Boolean.TRUE));
            }
            default -> { }
        }
        // 既有三域（PROFILE/MAIL/RESUME）仍走 RemoteAgent*，返回 R<Map> 统一解包
        R<Map<String, Object>> result;
        switch (action.getDomainType())
        {
            case "PROFILE" -> result = systemService.updateProfile(action.getTargetUserId(), changes, headers);
            case "MAIL" ->
            {
                Map<String, Object> merged = map(action.getBeforeJson());
                merged.remove("userId");
                merged.remove("hasSmtpPassword");
                merged.putAll(changes);
                result = mailService.updateConfig(action.getTargetUserId(), merged, headers);
            }
            case "RESUME" ->
            {
                Map<String, Object> profile = requireData(systemService.profile(action.getTargetUserId(), headers));
                String email = verifiedEmail(profile);
                result = resumeService.updateResume(action.getTargetUserId(), action.getResourceId(), email,
                        changes, headers);
            }
            default -> throw new ServiceException("不支持的修改类型");
        }
        Map<String, Object> payload = requireData(result);
        Object before = payload.get("before");
        Object after = payload.get("after");
        Map<String, Object> actualBefore = before instanceof Map<?, ?>
                ? castMap((Map<?, ?>) before) : map(action.getBeforeJson());
        Map<String, Object> actualAfter = after instanceof Map<?, ?> ? castMap((Map<?, ?>) after) : payload;
        return new ExecutionResult(actualBefore, actualAfter);
    }

    /** 构建执行结果摘要（新域 after_json） */
    private Map<String, Object> summary(Object... keyValue)
    {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValue.length; i += 2)
        {
            map.put(String.valueOf(keyValue[i]), keyValue[i + 1]);
        }
        return map;
    }

    private void expireIfNeeded(AiAgentAction action)
    {
        if ("PENDING".equals(action.getActionStatus()) && action.getExpiresAt() != null
                && action.getExpiresAt().before(new Date()))
        {
            if (actionMapper.expirePending(action.getActionToken(), action.getActorUserId()) == 1)
            {
                action.setActionStatus("EXPIRED");
                writeAudit(action, "EXPIRE", "EXPIRED", "2分钟内未确认，操作自动取消", null);
            }
        }
    }

    private AiAgentAction requireOwned(Long actorUserId, String token)
    {
        if (token == null || token.isBlank()) throw new ServiceException("操作令牌不能为空");
        AiAgentAction action = actionMapper.selectOne(new LambdaQueryWrapper<AiAgentAction>()
                .eq(AiAgentAction::getActionToken, token)
                .eq(AiAgentAction::getActorUserId, actorUserId)
                .eq(AiAgentAction::getDelFlag, "0")
                .last("LIMIT 1"));
        if (action == null) throw new ServiceException("操作不存在或无权访问");
        sessionService.getOwned(actorUserId, action.getSessionId());
        return action;
    }

    private AgentActionView toView(AiAgentAction action)
    {
        Map<String, Object> before = map(action.getBeforeJson());
        Map<String, Object> changes = map(action.getChangesJson());
        AgentActionView view = new AgentActionView();
        view.setActionToken(action.getActionToken());
        view.setSessionId(action.getSessionId());
        view.setTargetUserId(action.getTargetUserId());
        view.setDomain(action.getDomainType());
        view.setTitle(title(action.getDomainType(), action.getTargetUserId()));
        view.setStatus(action.getActionStatus());
        view.setAdminVerificationRequired(Boolean.TRUE.equals(action.getAdminVerificationRequired()));
        view.setExpiresAt(action.getExpiresAt());
        view.setCreatedAt(action.getCreateTime());
        view.setExecutedAt(action.getExecutedAt());
        view.setErrorMessage(action.getErrorMessage());
        List<AgentActionView.ChangeItem> items = new ArrayList<>();
        changes.forEach((field, newValue) -> {
            AgentActionView.ChangeItem item = new AgentActionView.ChangeItem();
            item.setField(field);
            item.setLabel(label(field));
            item.setOldValue(before.get(field));
            item.setNewValue(newValue);
            items.add(item);
        });
        view.setChanges(items);
        return view;
    }

    private Map<String, Object> differentValues(Map<String, Object> changes, Map<String, Object> before)
    {
        Map<String, Object> result = new LinkedHashMap<>();
        changes.forEach((key, value) -> {
            if (!Objects.equals(normalize(before.get(key)), normalize(value))) result.put(key, value);
        });
        return result;
    }

    private Object normalize(Object value) { return value == null ? "" : String.valueOf(value).trim(); }

    private <T> T requireData(R<T> result)
    {
        if (result == null) throw new ServiceException("业务服务暂不可用");
        if (R.isError(result)) throw new ServiceException(result.getMsg() == null ? "业务服务拒绝操作" : result.getMsg());
        if (result.getData() == null) throw new ServiceException("业务服务返回空数据");
        return result.getData();
    }

    private void writeAudit(AiAgentAction action, String operation, String result, String message, String method)
    {
        AiAuditLog audit = new AiAuditLog();
        audit.setActionId(action.getId());
        audit.setActorUserId(action.getActorUserId());
        audit.setTargetUserId(action.getTargetUserId());
        audit.setDomainType(action.getDomainType());
        audit.setOperationType(operation);
        audit.setBeforeJson(action.getBeforeJson());
        audit.setAfterJson(action.getAfterJson() == null ? action.getChangesJson() : action.getAfterJson());
        audit.setConfirmationMethod(method);
        audit.setResultStatus(result);
        audit.setResultMessage(shortText(message, 500));
        audit.setClientIp(shortText(IpUtils.getIpAddr(), 64));
        audit.setStatus("0");
        audit.setDelFlag("0");
        auditMapper.insert(audit);
    }

    private String title(String domain, Long targetUserId)
    {
        String target = "用户 #" + targetUserId;
        return switch (domain)
        {
            case "PROFILE" -> "更新" + target + "的个人资料";
            case "MAIL" -> "更新" + target + "的邮件配置";
            case "RESUME" -> "更新" + target + "的个人简历";
            case DOMAIN_FORUM_POST_CREATE -> "发布论坛帖子";
            case DOMAIN_FORUM_POST_UPDATE -> "编辑我的帖子";
            case DOMAIN_FORUM_POST_DELETE -> "删除我的帖子";
            case DOMAIN_FORUM_COMMENT_CREATE -> "发表帖子评论";
            case DOMAIN_FORUM_COMMENT_DELETE -> "删除评论";
            case DOMAIN_IM_SEND -> "发送 IM 消息";
            case DOMAIN_IM_REVOKE -> "撤回 IM 消息";
            case DOMAIN_GROUP_VOTE_CREATE -> "发起群投票";
            case DOMAIN_GROUP_TASK_CREATE -> "发布群任务";
            default -> "待确认操作";
        };
    }

    private String label(String field)
    {
        return Map.ofEntries(
                Map.entry("nickName", "姓名"), Map.entry("name", "姓名"),
                Map.entry("phonenumber", "手机号"), Map.entry("phone", "联系电话"),
                Map.entry("department", "部门"), Map.entry("deptId", "部门ID"),
                Map.entry("email", "邮箱"), Map.entry("smtpHost", "SMTP 主机"),
                Map.entry("smtpPort", "SMTP 端口"), Map.entry("smtpUsername", "SMTP 用户名"),
                Map.entry("smtpSsl", "SSL/TLS"), Map.entry("receiveRules", "收发规则"),
                Map.entry("templatePreference", "模板偏好"), Map.entry("workExperience", "工作经历"),
                Map.entry("projectExperience", "项目经验"), Map.entry("techStack", "技能栈"),
                Map.entry("targetPosition", "目标岗位"),
                Map.entry("title", "标题"), Map.entry("content", "内容"),
                Map.entry("groupName", "群名称"), Map.entry("groupId", "群ID"),
                Map.entry("mode", "投票模式（1 单选，2 多选）"), Map.entry("options", "投票选项"),
                Map.entry("endTime", "截止时间"), Map.entry("description", "任务说明"), Map.entry("remindTime", "提醒时间"),
                Map.entry("postId", "帖子ID"), Map.entry("commentId", "评论ID"),
                Map.entry("receiverId", "接收人ID"), Map.entry("receiverName", "接收人"),
                Map.entry("replyToCommentId", "回复目标评论ID"),
                Map.entry("messageId", "消息ID"), Map.entry("msgId", "消息ID"),
                Map.entry("deleted", "删除"), Map.entry("revoked", "撤回"),
                Map.entry("attachments", "图片附件"), Map.entry("sendTime", "发送时间")
        ).getOrDefault(field, field);
    }

    private String statusMessage(String status)
    {
        return switch (status == null ? "" : status)
        {
            case "EXECUTING" -> "操作已受理，请核实实际结果，勿重复发起。";
            case "EXECUTED" -> "该操作已经执行";
            case "CANCELLED" -> "该操作已经取消";
            case "EXPIRED" -> "确认已超时，操作已自动取消";
            case "FAILED" -> "该操作执行失败，不能重复执行";
            default -> "操作当前不可执行";
        };
    }

    private String json(Object value)
    {
        try { return objectMapper.writeValueAsString(value); }
        catch (Exception e) { throw new ServiceException("无法创建变更预览"); }
    }

    private Map<String, Object> map(String json)
    {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try { return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() { }); }
        catch (Exception e) { throw new ServiceException("变更数据格式损坏"); }
    }

    private Map<String, Object> castMap(Map<?, ?> source)
    {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private Long longValue(Object value)
    {
        try { return value == null ? null : Long.valueOf(String.valueOf(value)); }
        catch (NumberFormatException e) { return null; }
    }

    private String shortText(String text, int max)
    {
        if (text == null) return null;
        return text.length() > max ? text.substring(0, max) : text;
    }

    private Map<String, String> internalHeaders(Long actorUserId, String actorUsername)
    {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(SecurityConstants.FROM_SOURCE, SecurityConstants.INNER);
        headers.put(SecurityConstants.DETAILS_USER_ID, String.valueOf(actorUserId));
        headers.put(SecurityConstants.DETAILS_USERNAME,
                actorUsername == null || actorUsername.isBlank() ? "portal-user" : actorUsername);
        return headers;
    }

    private record LoadedTarget(Map<String, Object> before, Long resourceId) { }
    private record ExecutionResult(Map<String, Object> before, Map<String, Object> after) { }
}
