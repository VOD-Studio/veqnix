package com.lxq.cloud.module.ai.service.impl;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.dto.ChatRequest;
import com.lxq.cloud.module.ai.dto.ChatAttachment;
import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.dto.AgentConfirmationRequest;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.service.IAiChatService;
import com.lxq.cloud.module.ai.service.AiGenerationOutput;
import com.lxq.cloud.module.ai.service.AiAttachmentService;
import com.lxq.cloud.module.ai.service.AiContextCompressor;
import com.lxq.cloud.module.ai.service.AiIntentFallbackService;
import com.lxq.cloud.module.ai.service.AiMessageService;
import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.ai.service.AiUsageService;
import com.lxq.cloud.module.ai.service.AiPromptBuilder;
import com.lxq.cloud.module.ai.service.AiSensitiveWordService;
import com.lxq.cloud.module.ai.service.AiSessionService;
import com.lxq.cloud.module.ai.service.AiSkillService;
import com.lxq.cloud.module.ai.service.AiUserStatService;
import com.lxq.cloud.module.ai.service.AiAgentActionService;
import com.lxq.cloud.module.ai.tool.AiDynamicToolProvider;
import com.lxq.cloud.module.ai.tool.DatabaseQueryTool;
import com.lxq.cloud.module.ai.knowledge.service.KnowledgeSearchService;
import com.lxq.cloud.module.ai.knowledge.tool.KnowledgeSearchTool;
import com.lxq.cloud.module.ai.tool.MusicReadTools;
import com.lxq.cloud.module.ai.tool.PortalReadTools;
import com.lxq.cloud.module.ai.tool.PortalWriteTools;
import com.lxq.cloud.module.ai.util.ThinkStreamFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * AI 对话编排核心（两阶段 + 多模态附件）：
 * 阶段A（命中数据意图）：同步 .call() 让模型完成工具调用（NL2SQL），禁止长篇输出；
 * 阶段B：把工具结果注入上下文，.stream() 真流式逐片推送给前端。
 * 多模态：图片附件转 Media 走视觉模型（visionChatClient，未启用视觉模型时降级文字作答）；
 * 文档附件服务端抽取文本注入当轮 prompt；历史轮次附件仅以占位符进上下文（控制 token）。
 * 深度思考：思考型模型的推理由两路汇入 reasoning 事件单独推送（不进正文气泡）——
 *   ① metadata["reasoningContent"]（独立字段型，spring-ai 已解析）；
 *   ② content 内联 <think> 块（ThinkStreamFilter 流式剥离，防 markdown 吞标签后思考混入正文）；
 *   随 status 步骤流一起落库 ai_message(reasoning_content/steps_json)，历史回放可重现思考面板。
 * 全程 SSE 事件：session / status / reasoning / message / action / done / error。
 *
 * @author lxq
 */
@Service
public class AiChatServiceImpl implements IAiChatService
{
    private static final Logger log = LoggerFactory.getLogger(AiChatServiceImpl.class);

    /** 数据查询意图关键词：命中则启用只读/全系统工具（管理员含 NL2SQL） */
    private static final Pattern DATA_INTENT = Pattern.compile(
            "统计|查询|查看|多少|几个|数量|汇总|总和|平均|排名|前[0-9一二三四五十百]+|趋势|占比|分布|对比|个人资料|我的资料|邮件|简历|分享|冷却|候选人|岗位|机会刊|最近|本月|上月|本周|上周|日报|周报|月报|订阅|七日|七天|近7天|使用情况|使用详情|活跃|概括|聊天记录|聊天|消息记录|会话记录|群聊|我的群|群里|群公告|群任务|群投票|群机器人|置顶|通知|未读|好友|备注|音乐|歌曲|歌词|歌单|歌手|听歌|网易云|专辑|每日推荐|推荐.{0,4}歌|论坛|帖子|系统|用户数|概况|状态");
    /** 写操作意图关键词：命中则挂全系统授权操作工具与写草稿工具 */
    private static final Pattern WRITE_INTENT = Pattern.compile(
            "帖|评论|回帖|回复帖|撤回|私信|留言|\\bIM\\b|发.{0,8}(消息|信息|投票|任务|公告)|写.{0,6}(消息|信息)|回.{0,6}(消息|信息)|通知|转告|告诉(他|她|TA|ta)|捎|发起|发布|创建|新建|修改|更改|更新|删除|解除|取消|关闭|开启|启用|停用|设置|置顶|确认|完结|截止|改名|改昵称|备注|已读|冷却|密码|分享|机器人");
    /** 确认/取消的口语变体（精确匹配，避免误吞“发布/发送”这类指令词本身） */
    private static final Pattern CONFIRM_TEXT = Pattern.compile("^(确认执行|确认|执行|确认发布|确认发送|确认删除|确认修改|确认评论)$");
    private static final Pattern CANCEL_TEXT = Pattern.compile("^(取消|取消操作|拒绝)$");
    private static final Pattern SECRET_WRITE = Pattern.compile(
            "(?i)(smtp|邮箱|邮件).{0,12}(密码|授权码).{0,8}(修改为|改为|设置为|是|为|：|:)");

    private static final long SSE_TIMEOUT_MS = 300_000L;

    /** spring-ai 把流式 delta 的 reasoning_content 解析进 AssistantMessage.metadata 的键名 */
    private static final String REASONING_META_KEY = "reasoningContent";

    private final AiUsageService usageService;
    private final ChatClient chatClient;
    private final ChatClient visionChatClient;
    private final ThreadPoolTaskExecutor executor;
    private final AiProperties properties;
    private final AiModelManager modelManager;
    private final AiAttachmentService attachmentService;
    private final AiPromptBuilder promptBuilder;
    private final AiSessionService sessionService;
    private final AiMessageService messageService;
    private final AiSensitiveWordService sensitiveWordService;
    private final AiSkillService skillService;
    private final AiUserStatService userStatService;
    private final AiContextCompressor compressor;
    private final DatabaseQueryTool databaseQueryTool;
    private final AiAgentActionService agentActionService;
    private final PortalReadTools portalReadTools;
    private final PortalWriteTools portalWriteTools;
    private final MusicReadTools musicReadTools;
    private final KnowledgeSearchService knowledgeSearchService;
    private final KnowledgeSearchTool knowledgeSearchTool;
    private final AiIntentFallbackService intentFallbackService;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private List<AiDynamicToolProvider> dynamicToolProviders;

    public AiChatServiceImpl(@Qualifier("kimiChatClient") ChatClient chatClient,
                             @Qualifier("visionChatClient") ChatClient visionChatClient,
                             @Qualifier("aiChatExecutor") ThreadPoolTaskExecutor executor,
                             AiProperties properties,
                             AiModelManager modelManager,
                             AiAttachmentService attachmentService,
                             AiPromptBuilder promptBuilder,
                             AiSessionService sessionService,
                             AiMessageService messageService,
                             AiSensitiveWordService sensitiveWordService,
                             AiSkillService skillService,
                             AiUserStatService userStatService,
                             AiContextCompressor compressor,
                             DatabaseQueryTool databaseQueryTool,
                             AiAgentActionService agentActionService,
                             PortalReadTools portalReadTools,
                             PortalWriteTools portalWriteTools,
                             MusicReadTools musicReadTools,
                             KnowledgeSearchService knowledgeSearchService,
                             KnowledgeSearchTool knowledgeSearchTool,
                             AiIntentFallbackService intentFallbackService,
                             AiUsageService usageService,
                             ObjectMapper objectMapper)
    {
        this.usageService = usageService;
        this.chatClient = chatClient;
        this.visionChatClient = visionChatClient;
        this.executor = executor;
        this.properties = properties;
        this.modelManager = modelManager;
        this.attachmentService = attachmentService;
        this.promptBuilder = promptBuilder;
        this.sessionService = sessionService;
        this.messageService = messageService;
        this.sensitiveWordService = sensitiveWordService;
        this.skillService = skillService;
        this.userStatService = userStatService;
        this.compressor = compressor;
        this.databaseQueryTool = databaseQueryTool;
        this.agentActionService = agentActionService;
        this.portalReadTools = portalReadTools;
        this.portalWriteTools = portalWriteTools;
        this.musicReadTools = musicReadTools;
        this.knowledgeSearchService = knowledgeSearchService;
        this.knowledgeSearchTool = knowledgeSearchTool;
        this.intentFallbackService = intentFallbackService;
        this.objectMapper = objectMapper;
    }

    private static final String SECRET_REFUSAL = "为避免凭据进入会话记录，我不会接收明文 SMTP 密码或授权码。"
            + "生活订阅只需填写收件邮箱即可，发信通道由平台统一维护；如需调整发件配置请联系管理员。";
    private static final String CONTENT_REFUSAL = "您的提问包含违规内容，请修改后重新提问。";

    public record PreparedChat(String question, List<ChatAttachment> attachments, String datasource)
    {
    }

    /** 任务创建前校验。 */
    public PreparedChat prepare(ChatRequest request)
    {
        PreparedChat prepared = normalize(request);
        String refusal = refusal(prepared.question());
        if (refusal != null)
        {
            throw new ServiceException(refusal);
        }
        return prepared;
    }

    private PreparedChat normalize(ChatRequest request)
    {
        List<ChatAttachment> attachments = attachmentService.sanitize(request.getAttachments());
        String question = request.getQuestion() == null ? "" : request.getQuestion().trim();
        if (question.isEmpty())
        {
            if (attachments.isEmpty())
            {
                throw new ServiceException("问题不能为空");
            }
            question = "请结合附件内容回答";
        }
        return new PreparedChat(question, attachments, request.getDatasource());
    }

    private String refusal(String question)
    {
        if (SECRET_WRITE.matcher(question).find())
        {
            return SECRET_REFUSAL;
        }
        return sensitiveWordService.match(question) == null ? null : CONTENT_REFUSAL;
    }

    @Override
    public SseEmitter chat(Long userId, String username, boolean admin, ChatRequest request)
    {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean connected = new AtomicBoolean(true);
        emitter.onTimeout(() -> {
            connected.set(false);
            emitter.complete();
        });
        emitter.onCompletion(() -> connected.set(false));
        emitter.onError(error -> connected.set(false));

        PreparedChat prepared;
        try
        {
            prepared = normalize(request);
        }
        catch (ServiceException e)
        {
            send(emitter, "error", e.getMessage());
            emitter.complete();
            return emitter;
        }
        String refusal = refusal(prepared.question());
        if (refusal != null)
        {
            if (CONTENT_REFUSAL.equals(refusal))
            {
                send(emitter, "status", "内容安全检查未通过");
            }
            send(emitter, "message", refusal);
            send(emitter, "done", "{\"tokenUsage\":0}");
            emitter.complete();
            return emitter;
        }

        AiSession session = legacySession(userId, request.getSessionId(), prepared.question());
        sendJson(emitter, "session", Map.of(
                "sessionId", session.getId(),
                "sessionName", session.getSessionName() == null ? "新会话" : session.getSessionName()));
        AiMessage userMessage = new AiMessage();
        userMessage.setSessionId(session.getId());
        userMessage.setUserId(userId);
        userMessage.setRole("user");
        userMessage.setContent(prepared.question());
        userMessage.setAttachments(attachmentService.toJson(prepared.attachments()));
        messageService.save(userMessage);

        executor.execute(() -> runLegacyChat(userId, username, admin, session, prepared, emitter, connected));
        return emitter;
    }

    private AiSession legacySession(Long userId, Long sessionId, String question)
    {
        if (sessionId != null)
        {
            try
            {
                return sessionService.getOwned(userId, sessionId);
            }
            catch (ServiceException ignored)
            {
                // 兼容旧客户端引用已失效的会话。
            }
        }
        return sessionService.create(userId, question);
    }

    private void runLegacyChat(Long userId, String username, boolean admin, AiSession session,
                               PreparedChat prepared, SseEmitter emitter, AtomicBoolean connected)
    {
        StringBuilder answer = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        List<Map<String, Object>> steps = new ArrayList<>();
        AiGenerationOutput output = new AiGenerationOutput()
        {
            @Override
            public void status(String text)
            {
                steps.add(Map.of("seq", steps.size() + 1, "text", text, "ts", System.currentTimeMillis()));
                publish("status", text);
            }

            @Override
            public void reasoning(String chunk)
            {
                reasoning.append(chunk);
                publish("reasoning", chunk);
            }

            @Override
            public void content(String chunk)
            {
                answer.append(chunk);
                publish("message", chunk);
            }

            @Override
            public void action(AgentActionView view)
            {
                if (connected.get())
                {
                    sendJson(emitter, "action", view);
                }
            }

            @Override
            public void checkActive()
            {
                // 兼容入口的生成独立于连接。
            }

            private void publish(String event, String data)
            {
                if (connected.get())
                {
                    send(emitter, event, data);
                }
            }
        };

        try
        {
            int tokens = generate(userId, username, admin, session, null, prepared, output);
            AiMessage assistantMessage = new AiMessage();
            assistantMessage.setSessionId(session.getId());
            assistantMessage.setUserId(userId);
            assistantMessage.setRole("assistant");
            assistantMessage.setContent(answer.toString());
            String reasoningText = reasoning.toString().strip();
            assistantMessage.setReasoningContent(reasoningText.isEmpty() ? null : reasoningText);
            assistantMessage.setStepsJson(objectMapper.writeValueAsString(steps));
            assistantMessage.setTokenUsage(tokens);
            messageService.save(assistantMessage);
            sessionService.increaseMessageCount(session.getId(), 2);
            if (connected.get())
            {
                send(emitter, "done", "{\"tokenUsage\":" + tokens + "}");
                emitter.complete();
            }
            recordCompleted(userId, session, prepared.question(), tokens);
        }
        catch (Exception e)
        {
            log.error("[AI-Chat] 编排失败 userId={}", userId, e);
            if (connected.get())
            {
                send(emitter, "error", e instanceof ServiceException
                        ? e.getMessage() : "生成暂时失败，请稍后重试");
                emitter.complete();
            }
        }
    }

    /** 在任务线程运行模型编排，任务状态及持久化由输出端负责。 */
    public int generate(Long userId, String username, boolean admin, AiSession session, Long userMessageId,
                        PreparedChat request, AiGenerationOutput output)
    {
        List<String> words = sensitiveWordService.enabledWordsCached();
        SensitiveTextBuffer reasoning = new SensitiveTextBuffer(words, output::reasoning);
        try
        {
            return generateResponse(userId, username, admin, session, userMessageId, request, output, reasoning, words);
        }
        catch (SensitiveOutputException e)
        {
            output.checkActive();
            output.status("检测到违规内容，已停止生成并拦截后续输出。");
            output.content("\n\n⚠️ 回答中包含违规内容，已终止生成，请注意文明提问。");
            return 0;
        }
    }

    private int generateResponse(Long userId, String username, boolean admin, AiSession session, Long userMessageId,
                                 PreparedChat request, AiGenerationOutput output, SensitiveTextBuffer reasoning,
                                 List<String> words)
    {
        output.checkActive();
        String question = request.question();
        List<ChatAttachment> attachments = request.attachments();
        String datasource = request.datasource();
        boolean dataIntentHint = DATA_INTENT.matcher(question).find();
        boolean writeIntentRegexHit = WRITE_INTENT.matcher(question).find();
        boolean hasImage = attachments.stream().anyMatch(a -> "image".equals(a.getKind()));
        boolean writeIntentOverride = false;
        Consumer<String> pushStatus = text -> {
            output.checkActive();
            output.status(text);
        };
        Consumer<String> pushReasoning = reasoning::accept;

        // 文本确认、取消及已保存的预览不需要调用模型。
        boolean confirm = CONFIRM_TEXT.matcher(question).matches();
        boolean cancel = CANCEL_TEXT.matcher(question).matches();
        String actionToken = output.actionToken();
        if (confirm || cancel)
        {
            return handleTextAction(userId, username, admin, session, confirm, actionToken, output);
        }
        if (actionToken != null)
        {
            return describeAction(output, agentActionService.view(userId, actionToken));
        }
        if (attachments.isEmpty() && AiUsageService.matches(question))
        {
            return finish(output, usageService.answer(question, admin), 0);
        }
        if (agentActionService.isModificationCommand(question))
        {
            output.checkActive();
            var preview = agentActionService.preview(userId, username, admin,
                    session.getId(), question);
            if (preview.isPresent())
            {
                pushStatus.accept("已完成权限校验与原值读取，等待你确认变更…");
                output.action(preview.get());
                String text = "我已生成变更预览。请核对原值与新值；2 分钟内点击“确认执行”才会写入，取消或超时均不会修改数据。";
                return finish(output, text, 0);
            }
            // 正则未命中安全字段：不再终止，转入模型工具路径（如“把我的帖子标题改成X”由草稿工具接管）
            writeIntentOverride = true;
            pushStatus.accept("内置修改指令未匹配到资料/邮件/简历字段，正在通过工具理解你的操作意图…");
        }

        // 5. 组装上下文（意图分析 → 匹配技能偏好 → 加载表结构）
        pushStatus.accept("正在理解你的问题…我会先分析意图，判断这是常规问答还是需要查询数据，然后再决定回答路径。");
        String skillHint = skillService.matchSkills(question);

        // 意图兜底（2026-11-15）：关键词层（DATA_INTENT / WRITE_INTENT / 老三域修改正则）全部未命中时，
        // 让模型自己分析一次意图，避免“用户明确表达了查询/操作意图却因措辞不在关键词表内而没有反应”。
        // 分类只决定挂哪些工具：数据边界仍在工具内服务端强制（只读按用户过滤、写只生成待确认预览）；
        // 老三域（资料/邮件/简历）改写句仍走 AgentIntentParser 确定性解析，字段白名单/权限校验不变。
        boolean dataIntent = dataIntentHint;
        boolean writeIntentHint = writeIntentRegexHit;
        if (properties.getIntentFallback().isEnabled() && !dataIntent && !writeIntentHint)
        {
            pushStatus.accept("关键词未直接命中，我正在自行分析这句话是想查询数据还是要执行操作…");
            AiIntentFallbackService.Result fallback = intentFallbackService.classify(session.getId(), question, userMessageId);
            if (fallback.write())
            {
                if (fallback.hasRewrite() && !fallback.rewrite().equals(question))
                {
                    // 模型只负责把口语改写成规范句式（值原样保留），解析与校验仍走确定性正则旁路；
                    // 覆盖“正则认出修改动词但字段没解析出来”（writeIntentOverride）与完全未命中两种情况
                    try
                    {
                        output.checkActive();
                        var rewritePreview = agentActionService.preview(userId, username, admin,
                                session.getId(), fallback.rewrite());
                        if (rewritePreview.isPresent())
                        {
                            pushStatus.accept("已按规范化指令完成权限校验与原值读取，等待你确认变更…");
                            output.action(rewritePreview.get());
                            String text = "我理解你想执行以下修改，已生成变更预览。请核对卡片上的原值与新值；"
                                    + "2 分钟内点击“确认执行”才会写入，取消或超时均不会修改数据。";
                            return finish(output, text, 0);
                        }
                    }
                    catch (ServiceException e)
                    {
                        // 规范化后的指令被业务规则拒绝（值相同/权限不足/找不到简历等）：把原因如实告知
                        pushStatus.accept("指令已理解，但平台拒绝了该修改。");
                        return finish(output, e.getMessage(), 0);
                    }
                }
                writeIntentHint = true;
                pushStatus.accept("分析判断这是一个操作类请求。我会先检查还缺哪些信息，缺了就直接问你；"
                        + "生成待确认预览后，你在卡片上确认才会真正执行。");
            }
            else if (fallback.data() && !hasImage)
            {
                // 带图轮仍走视觉链路不挂查询工具，DATA 只对纯文本轮生效
                dataIntent = true;
                pushStatus.accept("分析判断这是一个数据查询请求…我会挂载只读工具获取真实数据"
                        + (admin ? "（管理员含 NL2SQL）" : "") + "。");
            }
            else if (fallback.failed())
            {
                pushStatus.accept("意图分析服务暂时不可用，本轮按常规问答处理。");
            }
        }

        // 工具门控（提前到构建系统提示词之前：提示词必须如实告知本轮有没有工具，
        // 否则模型会在无工具轮次于正文里模拟工具调用 JSON/SQL）：
        // 管理员 NL2SQL 条件逐字保留（admin && dataIntent && !hasImage）；
        // 门户只读/写草稿工具面向所有登录用户（个人数据由工具内服务端强制过滤）。
        // 写意图带图（发帖附图）仍挂工具：图片作为帖子素材经 toolContext 传入草稿，不走视觉识别
        final boolean nl2sql = admin && dataIntent && !hasImage;
        final boolean writeIntent = writeIntentHint || writeIntentOverride;
        final boolean hasDynamicProviders = dynamicToolProviders != null && !dynamicToolProviders.isEmpty();
        final boolean portalTools = (dataIntent && !hasImage) || writeIntent || (hasDynamicProviders && !hasImage && question.length() >= 4);
        // 知识库门控：每轮一次本地廉价判断（FULLTEXT + 二元组覆盖率），命中才挂 searchKnowledge；
        // 带图/写意图轮不检索（前者走视觉、后者走草稿工具）；后台「MCP 工具」禁用则回调为空
        org.springframework.ai.tool.ToolCallback[] knowledgeTools = new org.springframework.ai.tool.ToolCallback[0];
        if (!hasImage && !writeIntent && knowledgeSearchService.shouldMount(question))
        {
            knowledgeTools = knowledgeSearchTool.enabledCallbacks();
        }
        final boolean knowledge = knowledgeTools.length > 0;
        final boolean useTools = nl2sql || portalTools || knowledge;
        String dynamicSummary = collectDynamicPromptSummary(admin);
        String systemPrompt = promptBuilder.buildSystemPrompt(skillHint, admin, useTools, nl2sql, dynamicSummary);
        List<Message> history = buildHistory(session, question, userMessageId);

        // 5.1 多模态附件预处理：文档抽文本注入当轮 prompt；图片读盘转 Media 走视觉模型
        StringBuilder docContext = new StringBuilder();
        List<Media> imageMedia = List.of();
        boolean hasFileAttachment = attachments.stream().anyMatch(a -> "file".equals(a.getKind()));
        if (hasFileAttachment)
        {
            pushStatus.accept("正在解析上传的文档附件…内容会作为本轮回答的参考资料。");
            for (ChatAttachment item : attachments)
            {
                if (!"file".equals(item.getKind()))
                {
                    continue;
                }
                String text = attachmentService.extractFileText(item);
                docContext.append("\n\n[用户上传文件：").append(item.getName()).append("]\n")
                        .append(text.isEmpty() ? "（未能解析出文本内容）" : text);
            }
        }
        if (hasImage)
        {
            pushStatus.accept("正在读取图片附件…识别后将结合图片内容回答。");
            imageMedia = attachmentService.buildImageMedia(attachments);
        }
        // 视觉路由：非写操作的图片轮且启用视觉模型 → 视觉链路；否则图片降级为占位说明、纯文字作答
        final boolean visionRoute = hasImage && !writeIntent && modelManager.hasVision();
        if (hasImage && !visionRoute && !writeIntent)
        {
            pushStatus.accept("平台尚未启用视觉模型，本轮将忽略图片内容，仅按文字回答。");
        }

        // 6. 阶段A：工具调用（同步，只让模型调工具拿数据/生成写草稿）
        if (useTools)
        {
            pushStatus.accept(writeIntent
                    ? "识别到操作类需求…我会调用对应工具校验权限并生成待确认预览（或检索所需数据）。"
                    : (knowledge && !portalTools
                    ? "识别到这是平台知识类问题…我会先检索知识库，再依据资料回答。"
                    : "识别到这是数据查询需求…我会调用只读工具获取真实数据（管理员可经 NL2SQL 查询业务库）。"));
            Map<String, Object> toolCtx = new HashMap<>();
            toolCtx.put("userId", userId);
            toolCtx.put("username", username);
            toolCtx.put("sessionId", session.getId());
            toolCtx.put("isAdmin", admin);
            // 进度回调：工具内部各环节（选库/SQL校验/执行/结果）借此逐步推送到思考过程面板
            toolCtx.put("progress", (Consumer<String>) pushStatus::accept);
            // 确认卡回调：写草稿工具落 PENDING 后立即推 action 事件（先于阶段B文本到达前端）
            toolCtx.put("actionCallback", (Consumer<AgentActionView>) view -> output.action(view));
            // 本轮附件（写意图的图片作为发帖素材传入草稿工具，服务端不识别内容）
            toolCtx.put("turnAttachments", attachments);
            if (datasource != null && !datasource.isBlank()
                    && properties.getDatasources().containsKey(datasource))
            {
                // ToolContext 不允许 null 值，未指定数据源时不放该键
                toolCtx.put("datasource", datasource);
            }
            try
            {
                ChatClient.ChatClientRequestSpec spec = chatClient.prompt()
                        .system(systemPrompt + "\n" + toolPhaseInstruction(nl2sql, writeIntent, knowledge))
                        .messages(history)
                        .user(question)
                        .tools(portalReadTools)
                        .toolContext(toolCtx);
                if (writeIntent)
                {
                    spec = spec.tools(portalWriteTools);
                }
                if (nl2sql)
                {
                    spec = spec.tools(databaseQueryTool);
                }
                // 音乐只读工具：服务接入且未在后台「MCP 工具」禁用的才挂
                org.springframework.ai.tool.ToolCallback[] musicTools = musicReadTools.enabledCallbacks();
                if (musicTools.length > 0)
                {
                    spec = spec.toolCallbacks(musicTools);
                }
                if (knowledge)
                {
                    spec = spec.toolCallbacks(knowledgeTools);
                }
                if (hasDynamicProviders)
                {
                    AiDynamicToolProvider.UserToolScope scope = new AiDynamicToolProvider.UserToolScope(
                            userId, username, admin, session.getId(), pushStatus);
                    List<org.springframework.ai.tool.ToolCallback> dynamicCallbacks = new ArrayList<>();
                    for (AiDynamicToolProvider provider : dynamicToolProviders)
                    {
                        List<org.springframework.ai.tool.ToolCallback> built = provider.toolsFor(scope);
                        if (built != null && !built.isEmpty())
                        {
                            dynamicCallbacks.addAll(built);
                        }
                    }
                    if (!dynamicCallbacks.isEmpty())
                    {
                        spec = spec.toolCallbacks(dynamicCallbacks);
                    }
                }
                output.checkActive();
                ChatResponse toolResponse = spec.call().chatResponse();
                output.checkActive();
                // 思考型模型的工具轮推理同样分离：独立字段走 metadata，内联 <think> 块从结果剥离
                String toolResult = null;
                if (toolResponse != null && toolResponse.getResult() != null
                        && toolResponse.getResult().getOutput() != null)
                {
                    Object meta = toolResponse.getResult().getOutput().getMetadata().get(REASONING_META_KEY);
                    if (meta instanceof String metaReasoning && !metaReasoning.isBlank())
                    {
                        pushReasoning.accept(metaReasoning);
                    }
                    toolResult = toolResponse.getResult().getOutput().getText();
                }
                if (toolResult != null && !toolResult.isBlank())
                {
                    String[] stripped = ThinkStreamFilter.strip(toolResult);
                    if (!stripped[0].isBlank())
                    {
                        pushReasoning.accept(stripped[0]);
                    }
                    // 注入上下文的只能是正文——思考文字留在上下文里会带偏后续轮次且白耗 token
                    history.add(new UserMessage("工具执行结果如下，请基于它回答（不要再调用工具）：\n" + stripped[1]));
                }
            }
            catch (CancellationException | SensitiveOutputException e)
            {
                throw e;
            }
            catch (Exception e)
            {
                output.checkActive();
                log.warn("[AI-Chat] 工具阶段失败，直接进入生成: {}", e.getMessage());
                pushStatus.accept("工具调用阶段出现问题，将基于已有信息尝试直接回答…");
            }
        }
        else
        {
            pushStatus.accept(hasImage && (dataIntent || writeIntent)
                    ? "本轮包含图片，视觉链路暂不执行数据查询，我将结合图片直接作答。"
                    : "这是常规问答，无需查询数据，我直接为你作答。");
        }

        // 7. 阶段B：流式生成（含图片且已启用视觉模型时切 visionChatClient）
        pushStatus.accept(useTools
                ? "工具结果已就绪，正在撰写回答…我会先给结论，再补数据表格和图表，内容逐字流式输出。"
                : (visionRoute ? "图片内容已就绪，正在结合图片撰写回答，内容将逐字流式输出，请稍候。"
                : "正在撰写回答，内容将逐字流式输出，请稍候。"));
        String streamQuestion = useTools ? "请根据工具结果完整回答用户的问题：" + question : question;
        // 文档附件解析结果并入当轮提示（仅本轮注入，历史轮次只有占位符）
        StringBuilder promptText = new StringBuilder(streamQuestion);
        if (docContext.length() > 0)
        {
            promptText.append("\n以下为用户上传文件的解析内容，仅作为参考资料使用：").append(docContext);
        }
        if (hasImage && !visionRoute && writeIntent)
        {
            promptText.append("\n[说明：用户本轮上传的图片已作为帖子素材自动附到待确认预览，无需识别图片内容，也不要讨论图片本身]");
        }
        else if (hasImage && !visionRoute)
        {
            String imageNames = attachments.stream()
                    .filter(a -> "image".equals(a.getKind()))
                    .map(ChatAttachment::getName)
                    .reduce((a, b) -> a + "、" + b)
                    .orElse("");
            promptText.append("\n[注意：用户本轮上传了图片（").append(imageNames)
                    .append("），系统未启用视觉模型，无法识别图片内容，请提示用户配置视觉模型后重试]");
        }
        ChatClient activeClient = visionRoute ? visionChatClient : chatClient;
        // 视觉轮：图片以 Media 挂在 UserMessage 上（OpenAI 兼容端点转 base64 image_url），不再用 .user()
        if (visionRoute)
        {
            history.add(UserMessage.builder().text(promptText.toString()).media(imageMedia).build());
        }
        ChatClient.ChatClientRequestSpec requestSpec = activeClient.prompt()
                .system(systemPrompt)
                .messages(history);
        if (!visionRoute)
        {
            requestSpec = requestSpec.user(promptText.toString());
        }
        // 内联标签型思考剥离器：content 里夹 <think> 块的模型（markdown 会吞标签留下思考文字）
        // 在此实时分流——思考走 reasoning 事件进思考框，正文走 message 事件进气泡
        ThinkStreamFilter thinkFilter = new ThinkStreamFilter();
        StringBuilder answer = new StringBuilder();
        SensitiveTextBuffer content = new SensitiveTextBuffer(words, text -> {
            answer.append(text);
            output.content(text);
        });
        boolean chartStart = false;
        boolean chartDone = false;
        int tokens = 0;

        // 在任务线程迭代，关闭或中断等待均会取消模型订阅。
        try (Stream<ChatResponse> responses = requestSpec.stream().chatResponse().toStream(8))
        {
            Iterator<ChatResponse> iterator = responses.iterator();
            while (iterator.hasNext())
            {
                output.checkStreamingActive();
                ChatResponse response = iterator.next();
                if (response.getResult() != null && response.getResult().getOutput() != null)
                {
                    AssistantMessage message = response.getResult().getOutput();
                    Object meta = message.getMetadata().get(REASONING_META_KEY);
                    if (meta instanceof String metaChunk)
                    {
                        reasoning.accept(metaChunk);
                    }
                    ThinkStreamFilter.Piece piece = thinkFilter.feed(message.getText());
                    reasoning.accept(piece.reasoning());
                    String visible = content.accept(piece.content());
                    if (visible.indexOf('`') >= 0)
                    {
                        int open = answer.indexOf("```echarts");
                        if (open >= 0 && !chartStart)
                        {
                            chartStart = true;
                            pushStatus.accept("检测到图表需求，正在生成图表配置（JSON 较长，请稍候）…");
                        }
                        if (chartStart && !chartDone && answer.indexOf("```", open + 10) >= 0)
                        {
                            chartDone = true;
                            pushStatus.accept("图表配置生成完毕，前端渲染图表后将继续输出剩余内容…");
                        }
                    }
                }
                if (response.getMetadata() != null && response.getMetadata().getUsage() != null)
                {
                    Integer usage = response.getMetadata().getUsage().getTotalTokens();
                    if (usage != null)
                    {
                        tokens = usage;
                    }
                }
            }
        }
        output.checkActive();
        ThinkStreamFilter.Piece tail = thinkFilter.end();
        reasoning.accept(tail.reasoning());
        content.accept(tail.content());
        reasoning.flush();
        content.flush();
        return finish(output, null, tokens);
    }

    private int finish(AiGenerationOutput output, String content, int tokens)
    {
        output.checkActive();
        if (content != null)
        {
            output.content(sensitiveWordService.filter(content));
        }
        output.status("回答生成完毕，本轮对话结束。");
        return tokens;
    }

    private int handleTextAction(Long userId, String username, boolean admin, AiSession session, boolean confirm,
                                 String token, AiGenerationOutput output)
    {
        if (token == null)
        {
            if (!output.canSelectAction())
            {
                return finish(output, "无法从本轮记录确定要处理的操作，请在对应的操作卡片上确认或取消。", 0);
            }
            var pending = agentActionService.latestPending(userId, session.getId());
            if (pending.isEmpty())
            {
                return finish(output, confirm ? "当前会话没有等待确认的操作。请先用自然语言描述要执行的操作。"
                        : "当前会话没有等待取消的操作。", 0);
            }
            token = pending.get().getActionToken();
            output.bindAction(token);
        }
        else
        {
            AgentActionView previous = agentActionService.view(userId, token);
            if (!"PENDING".equals(previous.getStatus()))
            {
                return describeAction(output, previous);
            }
        }

        output.status(confirm ? "识别到确认指令，正在执行待确认操作…" : "识别到取消指令，正在作废待确认操作…");
        output.checkActive();
        AgentActionView view;
        if (confirm)
        {
            AgentConfirmationRequest confirmation = new AgentConfirmationRequest();
            confirmation.setConfirmation("确认执行");
            view = agentActionService.confirm(userId, username, admin, token, confirmation, "TEXT");
        }
        else
        {
            view = agentActionService.cancel(userId, token, "TEXT");
        }
        return describeAction(output, view);
    }

    private int describeAction(AiGenerationOutput output, AgentActionView view)
    {
        output.action(view);
        String text = switch (view.getStatus())
        {
            case "PENDING" -> "已恢复本轮待确认的操作预览，请查看操作卡片。";
            case "EXECUTED" -> "✅ 已按确认内容完成操作，操作结果已写入审计日志。";
            case "CANCELLED" -> "已取消本次操作，业务数据没有发生变化。";
            case "EXECUTING" -> "该操作正在执行，请查看操作卡片的处理状态。";
            case "EXPIRED" -> "该操作已超时，请重新生成操作预览。";
            default -> "请查看操作卡片中的处理结果。";
        };
        return finish(output, text, 0);
    }

    /** 保留敏感词可能跨分片的尾部，检测通过后才持久化正文和思考。 */
    private static final class SensitiveTextBuffer
    {
        private final List<String> words;
        private final Consumer<String> downstream;
        private final int retainedLength;
        private String tail = "";

        private SensitiveTextBuffer(List<String> words, Consumer<String> downstream)
        {
            this.words = words;
            this.downstream = downstream;
            this.retainedLength = Math.max(0, words.stream().mapToInt(String::length).max().orElse(0) - 1);
        }

        private String accept(String chunk)
        {
            if (chunk == null || chunk.isEmpty())
            {
                return "";
            }
            String text = tail + chunk;
            for (String word : words)
            {
                if (!word.isEmpty() && text.contains(word))
                {
                    throw new SensitiveOutputException();
                }
            }
            int end = Math.max(0, text.length() - retainedLength);
            if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1)))
            {
                end--;
            }
            tail = text.substring(end);
            String visible = text.substring(0, end);
            if (!visible.isEmpty())
            {
                downstream.accept(visible);
            }
            return visible;
        }

        private void flush()
        {
            if (!tail.isEmpty())
            {
                downstream.accept(tail);
                tail = "";
            }
        }
    }

    private static final class SensitiveOutputException extends RuntimeException
    {
    }

    /** 阶段A附加指令：读场景只取数不答；写场景生成草稿预览并简短如实转述 */
    private String collectDynamicPromptSummary(boolean admin)
    {
        if (dynamicToolProviders == null || dynamicToolProviders.isEmpty())
        {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (AiDynamicToolProvider provider : dynamicToolProviders)
        {
            String summary = provider.promptSummary(admin);
            if (summary != null && !summary.isBlank())
            {
                if (!sb.isEmpty()) sb.append('\n');
                sb.append(summary.trim());
            }
        }
        return sb.toString();
    }

    private String toolPhaseInstruction(boolean nl2sql, boolean writeIntent, boolean knowledge)
    {
        StringBuilder sb = new StringBuilder("本轮请只调用工具，不要直接输出答案：");
        if (writeIntent)
        {
            sb.append("用户想发帖/评论、编辑或删除自己的帖子/评论、发送或撤回 IM 消息时，"
                    + "调用对应的 draft 工具生成待确认预览（发消息先用 findImContacts 解析接收人ID；"
                    + "用户以标题/内容指代帖子时先用 searchForumPosts 定位帖子ID；"
                    + "用户本轮上传的图片会自动作为帖子附件，不必要求用户另行提供）。"
                    + "缺少必要参数（标题/正文/接收人/帖子或评论ID等）时不要编造，直接在回复里向用户提问，"
                    + "等下一轮补充齐了再生成草稿；用户在补答里只给了一个名字或一段内容时，结合最近对话理解它补的是哪个参数。"
                    + "草稿生成后用两三句话简短转述预览结果（内容/收件人/帖子ID）与确认方式即可，"
                    + "不要长篇大论，不得虚构已执行；");
        }
        if (nl2sql)
        {
            sb.append("需要业务库统计数据时调用 queryDatabase；");
        }
        if (knowledge)
        {
            sb.append("用户询问平台功能怎么用、游戏玩法/规则/流程等说明类问题时，调用 searchKnowledge 检索知识库；");
            sb.append("检索结果里带图片地址的片段是文档配图，与回答相关时在正文中用 Markdown 图片语法原样嵌入（![](地址)）；");
        }
        sb.append("其余数据需求调用只读工具获取真实数据，不得凭记忆编造。");
        return sb.toString();
    }

    /** 组装历史上下文：摘要 + 最近 N 条；历史轮次附件仅以占位符进上下文（图片/全文不重复送，控制 token） */
    private List<Message> buildHistory(AiSession session, String question, Long userMessageId)
    {
        List<Message> messages = new ArrayList<>();
        int window = properties.getKimi().getContextWindow();
        List<AiMessage> recent = userMessageId == null
                ? messageService.recentContext(session.getId(), window)
                : messageService.recentContext(session.getId(), window, userMessageId);
        for (AiMessage m : recent)
        {
            if (m.getContent() == null || AiUsageService.isReport(m.getContent()) || (userMessageId == null && m.getContent().equals(question)))
            {
                continue;
            }
            String content = m.getContent();
            if ("user".equals(m.getRole()))
            {
                String placeholder = attachmentService.describeAttachments(m.getAttachments());
                if (!placeholder.isEmpty())
                {
                    content = placeholder + "\n" + content;
                }
                messages.add(new UserMessage(content));
            }
            else
            {
                messages.add(new AssistantMessage(content));
            }
        }
        return messages;
    }

    /** 消息落库后的统计、技能与上下文摘要。 */
    public void recordCompleted(Long userId, AiSession session, String question, int tokens)
    {
        try
        {
            userStatService.recordCall(userId, tokens);
            // 账单查询留在站内，不触发技能学习或付费摘要。
            if (AiUsageService.matches(question)) return;
            skillService.evolveAsync(userId, question);

            // 超阈值触发上下文压缩
            AiSession latest = sessionService.getById(session.getId());
            if (latest != null && latest.getMessageCount() != null
                    && latest.getMessageCount() >= properties.getKimi().getSummaryThreshold())
            {
                int window = properties.getKimi().getContextWindow();
                List<String> old = new ArrayList<>();
                List<AiMessage> all = messageService.listBySession(session.getId());
                int keep = Math.min(all.size(), window);
                for (int i = 0; i < all.size() - keep; i++)
                {
                    String content = all.get(i).getContent();
                    if (!AiUsageService.isReport(content)) old.add(content);
                }
                if (!old.isEmpty())
                {
                    String summary = compressor.compress(latest.getContextSummary(), old);
                    sessionService.updateSummary(session.getId(), summary);
                }
            }
        }
        catch (Exception e)
        {
            log.warn("[AI-Chat] 统计或摘要更新失败 userId={}", userId, e);
        }
    }

    private void send(SseEmitter emitter, String event, String data)
    {
        try
        {
            emitter.send(SseEmitter.event().name(event).data(data == null ? "" : data));
        }
        catch (IOException | IllegalStateException e)
        {
            log.debug("[AI-Chat] SSE 发送失败(客户端可能已断开): {}", e.getMessage());
            emitter.completeWithError(e);
        }
    }

    private void sendJson(SseEmitter emitter, String event, Object data)
    {
        try
        {
            send(emitter, event, objectMapper.writeValueAsString(data));
        }
        catch (Exception e)
        {
            send(emitter, "error", "响应序列化失败");
        }
    }
}
