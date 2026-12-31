package com.lxq.monomer.local;

import com.lxq.cloud.module.ai.tool.AiDynamicToolProvider;
import com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest;
import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.dto.ImProfileUpdateRequest;
import com.lxq.cloud.module.im.group.bot.capabilities.ListGroupCollabCapability;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupBotRequest;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.cloud.module.im.group.dto.UpdateGroupIdentityRequest;
import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.service.ImGroupPinService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupBotVO;
import com.lxq.cloud.module.im.group.vo.ImGroupConversationVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.notify.service.ImNotifyService;
import com.lxq.cloud.module.im.notify.vo.ImNotifyVO;
import com.lxq.cloud.module.im.service.ImUserService;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.JobPosition;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import com.lxq.cloud.module.resume.service.ResumeShareService;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 当前登录者的动态工具。查询按只读清单挂载，论坛和私信写入统一由 PortalWriteTools 生成确认草稿。
 *
 * <p>安全铁律：所有工具的 userId / username / admin 一律绑定自服务端鉴权后的 {@link UserToolScope}，
 * 绝不信任大模型参数传入的用户身份；各领域服务内部再次执行归属、群角色和管理员校验。</p>
 */
@Component
public class FullSystemAiToolProvider implements AiDynamicToolProvider
{
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Set<String> READ_TOOLS = Set.of(
            "list_my_groups", "get_group_bot", "read_group_messages", "list_group_collab", "get_group_task_detail",
            "list_my_resumes", "list_my_notifications", "list_open_job_positions", "admin_system_overview");

    private final ImGroupService imGroupService;
    private final ImGroupMessageService imGroupMessageService;
    private final ImGroupPinService imGroupPinService;
    private final ImGroupBotService imGroupBotService;
    private final ImGroupVoteService imGroupVoteService;
    private final ImGroupTaskService imGroupTaskService;
    private final ListGroupCollabCapability collaboration;
    private final ImUserService imUserService;
    private final ImNotifyService imNotifyService;
    private final CandidateRepository candidateRepository;
    private final ResumeShareService resumeShareService;
    private final JobPositionRepository jobPositionRepository;

    public FullSystemAiToolProvider(ImGroupService imGroupService,
                                    ImGroupMessageService imGroupMessageService,
                                    ImGroupPinService imGroupPinService,
                                    ImGroupBotService imGroupBotService,
                                    ImGroupVoteService imGroupVoteService,
                                    ImGroupTaskService imGroupTaskService,
                                    ListGroupCollabCapability collaboration,
                                    ImUserService imUserService,
                                    ImNotifyService imNotifyService,
                                    CandidateRepository candidateRepository,
                                    ResumeShareService resumeShareService,
                                    JobPositionRepository jobPositionRepository)
    {
        this.imGroupService = imGroupService;
        this.imGroupMessageService = imGroupMessageService;
        this.imGroupPinService = imGroupPinService;
        this.imGroupBotService = imGroupBotService;
        this.imGroupVoteService = imGroupVoteService;
        this.imGroupTaskService = imGroupTaskService;
        this.collaboration = collaboration;
        this.imUserService = imUserService;
        this.imNotifyService = imNotifyService;
        this.candidateRepository = candidateRepository;
        this.resumeShareService = resumeShareService;
        this.jobPositionRepository = jobPositionRepository;
    }

    @Override
    public List<ToolCallback> toolsFor(UserToolScope scope)
    {
        return toolsFor(scope, false);
    }

    @Override
    public List<ToolCallback> toolsFor(UserToolScope scope, boolean writeIntent)
    {
        List<ToolCallback> list = new ArrayList<>(Arrays.asList(ToolCallbacks.from(new UserAuthorizedToolbox(scope, writeIntent))));
        if (scope.admin())
        {
            list.addAll(Arrays.asList(ToolCallbacks.from(new AdminAuthorizedToolbox(scope))));
        }
        if (!writeIntent)
        {
            list.removeIf(tool -> !isReadOnly(tool.getToolDefinition().name()));
        }
        return list;
    }

    @Override
    public boolean isReadOnly(String name)
    {
        return name != null && READ_TOOLS.contains(name);
    }

    @Override
    public String promptSummary(boolean admin)
    {
        return promptSummary(admin, false);
    }

    @Override
    public String promptSummary(boolean admin, boolean writeIntent)
    {
        StringBuilder summary = new StringBuilder("""
                - 查询本人加入的群聊、群机器人配置与本人能否管理、可见群消息、近期投票和任务。用 list_group_collab 定位任务，再用 get_group_task_detail 查清单和负责人，区分人员确认和事项完成。
                - 查看本人简历与分享状态、站内通知、公开在招岗位。
                """);
        if (writeIntent)
        {
            summary.append("""
                    - 按明确请求直接发送群消息，发起或截止投票，发布、确认或完结任务，管理群公告、置顶、群机器人和本人群昵称。
                    - 按明确请求调整本人简历分享和密码冷却、个性签名、拍一拍后缀，或将全部通知标为已读。
                    """);
        }
        if (admin)
        {
            summary.append("- 管理员可查看简历与岗位总数、在招岗位数和本人所在群数量。");
            if (writeIntent) summary.append("可启停指定招聘岗位。");
        }
        return summary.toString().trim();
    }

    private LocalDateTime parseDateTime(String raw)
    {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim();
        for (DateTimeFormatter f : List.of(
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        {
            try { return LocalDateTime.parse(s, f); } catch (Exception ignored) {}
        }
        return null;
    }

    /** 面向所有登录用户的全系统权限工具箱（服务端严格绑定 scope.userId()） */
    public final class UserAuthorizedToolbox
    {
        private final UserToolScope scope;

        private final boolean writing;

        private UserAuthorizedToolbox(UserToolScope scope, boolean writing)
        {
            this.scope = scope;
            this.writing = writing;
        }

        // =================== IM 群聊 ===================

        @Tool(name = "list_my_groups", description = "查看当前登录用户加入的群聊目录（含 groupId、群名、我的角色。只读时还可查看公告摘要）")
        public String listMyGroups()
        {
            scope.report("正在查询你加入的群聊列表…");
            List<ImGroupConversationVO> groups = imGroupService.groupContacts(scope.userId());
            if (groups == null || groups.isEmpty())
            {
                return "你目前还没有加入任何群聊。";
            }
            StringBuilder sb = new StringBuilder();
            for (ImGroupConversationVO g : groups)
            {
                String role = Objects.equals(g.getMyRole(), 1) ? "群主"
                        : (Objects.equals(g.getMyRole(), 2) ? "管理员" : "成员");
                sb.append("- groupId=").append(g.getGroupId())
                        .append(" 群名：「").append(Objects.toString(g.getGroupName(), "").replaceAll("\\R", " ")).append("」")
                        .append(" 角色：").append(role)
                        .append(" 成员数：").append(g.getMemberCount())
                        .append(" 未读：").append(g.getUnreadCount() == null ? 0 : g.getUnreadCount());
                if (!writing && g.getAnnouncementPreview() != null && !g.getAnnouncementPreview().isBlank())
                {
                    sb.append(" 公告：").append(g.getAnnouncementPreview());
                }
                sb.append('\n');
            }
            return sb.toString().trim();
        }

        @Tool(name = "read_group_messages", description = "查看或搜索当前用户所在群聊的可见历史消息（groupId 可先调用 list_my_groups 获取）")
        public String readGroupMessages(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(required = false, description = "可选搜索关键词，留空则返回最新历史消息") String keyword,
                @ToolParam(required = false, description = "返回条数，1~25，默认12") Integer limit)
        {
            scope.report("正在读取群聊可见消息…");
            int safeLimit = Math.min(25, Math.max(1, limit == null ? 12 : limit));
            try
            {
                ImPageResult<ImGroupMessageVO> page = (keyword != null && !keyword.isBlank())
                        ? imGroupMessageService.search(scope.userId(), groupId, keyword.trim(), "all", 1, safeLimit)
                        : imGroupMessageService.history(scope.userId(), groupId, 1, safeLimit);
                List<ImGroupMessageVO> list = page == null || page.getRecords() == null ? List.of() : page.getRecords();
                if (list.isEmpty())
                {
                    return "该群暂无匹配的可见聊天记录。";
                }
                StringBuilder sb = new StringBuilder();
                for (ImGroupMessageVO m : list)
                {
                    String t = m.getSendTime() == null ? "" : FMT.format(m.getSendTime());
                    sb.append("[msgId=").append(m.getMsgId()).append(" ").append(t)
                            .append(" groupId=").append(groupId).append(" senderId=").append(m.getSenderId()).append("] ");
                    if (m.getSenderDisplayName() != null && !m.getSenderDisplayName().isBlank())
                        sb.append(m.getSenderDisplayName().replaceAll("\\R", " ")).append("：");
                    sb.append(Objects.toString(m.getContent(), "").replaceAll("\\R", "\n  ")).append('\n');
                }
                return sb.toString().trim();
            }
            catch (ServiceException ex)
            {
                return "读取群消息失败：" + ex.getMessage();
            }
        }

        @Tool(name = "send_group_message", description = "以当前登录用户身份向所在群聊发送一条文本消息")
        public String sendGroupMessage(
                @ToolParam(description = "目标群ID") Long groupId,
                @ToolParam(description = "消息内容（1~2000字）") String content)
        {
            scope.report("正在向群聊发送消息…");
            try
            {
                SendGroupMessageRequest req = new SendGroupMessageRequest();
                req.setGroupId(groupId);
                req.setMsgType(1);
                req.setContent(content);
                req.setClientMsgId("ai-grp-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
                ImGroupMessageVO sent = imGroupMessageService.send(scope.userId(), req);
                return "已发送群消息「" + sent.getContent() + "」。";
            }
            catch (ServiceException ex)
            {
                return "发送群消息失败：" + ex.getMessage();
            }
        }

        private void checkPublisher(Long groupId)
        {
            var member = imGroupService.requireActiveMember(groupId, scope.userId());
            if (member == null || !Objects.equals(scope.userId(), member.getUserId()) || Boolean.TRUE.equals(member.getMuted()))
                throw new ServiceException("当前群身份或禁言状态不允许发布协作卡片");
        }

        @Tool(name = "create_group_vote", description = "在当前用户所在的群聊中发起群投票，涉及外部资料时生成待确认预览")
        public String createGroupVote(
                @ToolParam(description = "群ID（可先调用 list_my_groups 查询）") Long groupId,
                @ToolParam(description = "投票标题（1~60字）") String title,
                @ToolParam(description = "投票选项列表（2~10项）") List<String> options,
                @ToolParam(required = false, description = "模式：1=单选（默认），2=多选") Integer mode,
                @ToolParam(required = false, description = "可选截止时间 yyyy-MM-dd HH:mm，未指定时省略，发起人可手动截止") String endTime)
        {
            scope.report("正在群里创建投票卡片…");
            try
            {
                checkPublisher(groupId);
                CreateGroupVoteRequest req = new CreateGroupVoteRequest();
                req.setTitle(title);
                req.setMode(mode != null && mode == 2 ? ImGroupVote.MODE_MULTI : ImGroupVote.MODE_SINGLE);
                req.setOptions(options);
                LocalDateTime end = parseDateTime(endTime);
                if (end != null && end.isAfter(LocalDateTime.now())) req.setEndTime(end);
                ImGroupVoteVO vo = imGroupVoteService.create(scope.userId(), groupId, req);
                return "已在群里发起投票「" + vo.getTitle() + "」。";
            }
            catch (ServiceException ex)
            {
                return "发起群投票失败：" + ex.getMessage();
            }
        }

        @Tool(name = "close_group_vote", description = "手动截止当前用户发起的群投票")
        public String closeGroupVote(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "投票ID") Long voteId)
        {
            scope.report("正在截止群投票…");
            try
            {
                ImGroupVoteVO vo = imGroupVoteService.close(scope.userId(), groupId, voteId);
                return "群投票「" + vo.getTitle() + "」已成功截止。";
            }
            catch (ServiceException ex)
            {
                return "截止群投票失败：" + ex.getMessage();
            }
        }

        @Tool(name = "create_group_task", description = "在当前用户所在的群聊中发布群任务，涉及外部资料时生成待确认预览")
        public String createGroupTask(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "任务标题（1~60字）") String title,
                @ToolParam(required = false, description = "可选任务说明（最多500字）") String description,
                @ToolParam(required = false, description = "可选定时提醒时间 yyyy-MM-dd HH:mm，未指定时省略") String remindTime)
        {
            scope.report("正在群里发布群任务卡片…");
            try
            {
                checkPublisher(groupId);
                CreateGroupTaskRequest req = new CreateGroupTaskRequest();
                req.setTitle(title);
                req.setDescription(description == null ? "" : description);
                LocalDateTime remind = parseDateTime(remindTime);
                if (remind != null && remind.isAfter(LocalDateTime.now())) req.setRemindTime(remind);
                ImGroupTaskVO vo = imGroupTaskService.create(scope.userId(), groupId, req);
                return "群任务发布成功！标题：「" + vo.getTitle()
                        + "」，待确认人数：" + vo.getTotal() + " 人。";
            }
            catch (ServiceException ex)
            {
                return "发布群任务失败：" + ex.getMessage();
            }
        }

        @Tool(name = "confirm_group_task", description = "帮当前登录用户确认某个群任务")
        public String confirmGroupTask(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "任务ID") Long taskId)
        {
            scope.report("正在为你确认群任务…");
            try
            {
                ImGroupTaskVO vo = imGroupTaskService.confirm(scope.userId(), groupId, taskId);
                return "已确认群任务「" + vo.getTitle() + "」（当前确认进度 " + vo.getConfirmedCount() + "/" + vo.getTotal() + "）。";
            }
            catch (ServiceException ex)
            {
                return "确认群任务失败：" + ex.getMessage();
            }
        }

        @Tool(name = "finish_group_task", description = "完结或取消当前用户创建的群任务")
        public String finishGroupTask(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "任务ID") Long taskId,
                @ToolParam(description = "false=完结（默认），true=取消") Boolean cancel)
        {
            scope.report("正在更新群任务状态…");
            try
            {
                boolean isCancel = Boolean.TRUE.equals(cancel);
                ImGroupTaskVO vo = imGroupTaskService.finish(scope.userId(), groupId, taskId, isCancel);
                return "群任务「" + vo.getTitle() + "」已" + (isCancel ? "取消" : "完结") + "。";
            }
            catch (ServiceException ex)
            {
                return "操作群任务失败：" + ex.getMessage();
            }
        }

        @Tool(name = "list_group_collab", description = "查看指定群聊最近的群任务确认、清单进度和投票统计。按 taskId 调用 get_group_task_detail 查看具体事项。")
        public String listGroupCollab(@ToolParam(description = "群ID") Long groupId,
                @ToolParam(required = false, description = "查重时可填完整群任务标题，核对同名任务，包括较早记录。查最近列表时省略") String taskTitle)
        {
            scope.report("正在查询群任务与群投票进度…");
            if (taskTitle != null && !taskTitle.isBlank())
                return collaboration.matchingTasksForUser(scope.userId(), groupId, taskTitle);
            return collaboration.recentForUser(scope.userId(), groupId);
        }

        @Tool(name = "get_group_task_detail", description = "读取指定群任务的说明、提醒时间、确认进度和各清单项的负责人及完成状态。先通过 list_group_collab 获取任务ID。")
        public String getGroupTaskDetail(@ToolParam(description = "群ID") Long groupId,
                                         @ToolParam(description = "任务ID") Long taskId)
        {
            scope.report("正在核对群任务的清单和实际完成情况…");
            return collaboration.taskDetailForUser(scope.userId(), groupId, taskId);
        }

        @Tool(name = "update_group_announcement", description = "修改或清空群公告（仅群主和管理员可用）")
        public String updateGroupAnnouncement(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "新群公告内容，传空串表示清空") String content)
        {
            scope.report("正在更新群公告…");
            try
            {
                imGroupService.updateAnnouncement(scope.userId(), groupId, content == null ? "" : content);
                return "群公告更新成功，已实时推送给群成员。";
            }
            catch (ServiceException ex)
            {
                return "修改群公告失败：" + ex.getMessage();
            }
        }

        @Tool(name = "pin_or_unpin_group_message", description = "置顶或取消置顶群内某条消息（仅群主和管理员可用）")
        public String pinOrUnpinGroupMessage(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "目标消息ID") Long messageId,
                @ToolParam(description = "false=置顶（默认），true=取消置顶") Boolean unpin)
        {
            scope.report("正在更新群置顶状态…");
            try
            {
                if (Boolean.TRUE.equals(unpin))
                {
                    imGroupPinService.unpin(scope.userId(), groupId, messageId);
                    return "已取消该消息的群置顶。";
                }
                imGroupPinService.pin(scope.userId(), groupId, messageId);
                return "已将该消息设为群置顶。";
            }
            catch (ServiceException ex)
            {
                return "群置顶操作失败：" + ex.getMessage();
            }
        }

        @Tool(name = "get_group_bot", description = "按本人的群成员身份核实指定群机器人的昵称、开关和编辑权限，咨询如何修改或排查机器人不回复时使用")
        public String getGroupBot(@ToolParam(description = "本人所在群的群ID，先用 list_my_groups 定位") Long groupId)
        {
            scope.report("正在查询群机器人配置和编辑权限…");
            try
            {
                var bot = imGroupBotService.getBot(scope.userId(), groupId);
                return "群机器人昵称「" + bot.getBotName() + "」，" + (Boolean.TRUE.equals(bot.getEnabled()) ? "已启用" : "已停用")
                        + (Boolean.TRUE.equals(bot.getCanEdit()) ? "。你可以在群管理 → 群机器人，点击昵称旁的编辑按钮，输入新昵称并保存。开关可单独调整。"
                        : "。你在本群没有机器人编辑权限，可联系本群有编辑权限的群主或管理员。");
            }
            catch (ServiceException ex)
            {
                return "群机器人查询失败：" + ex.getMessage();
            }
        }

        @Tool(name = "update_group_bot", description = "修改群机器人在本群的昵称或启停状态（仅群主和管理员可用）")
        public String updateGroupBot(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(required = false, description = "新昵称，不修改时省略") String botName,
                @ToolParam(required = false, description = "仅当明确要求开关时传入，只改昵称时省略") Boolean enabled)
        {
            scope.report("正在更新群机器人设置…");
            try
            {
                UpdateGroupBotRequest req = new UpdateGroupBotRequest();
                if (botName != null && !botName.isBlank()) req.setBotName(botName.trim());
                String command = scope.question();
                if (command != null && !command.isBlank())
                {
                    // 相同群名不能靠模型挑选。只接受当前成员列表中能唯一定位的群，或用户明确给出的群 ID。
                    List<ImGroupConversationVO> mine = imGroupService.groupContacts(scope.userId());
                    var target = mine.stream().filter(g -> Objects.equals(groupId, g.getGroupId())).findFirst();
                    if (target.isEmpty()) return "没有在你加入的群里找到指定群，未修改。";
                    String name = target.get().getGroupName();
                    boolean byId = Pattern.compile("(?i)(?:群(?:号|\\s*ID)|groupId)\\s*[：:=]?\\s*" + groupId + "(?![0-9])")
                            .matcher(command).find();
                    if (!byId && mine.stream().filter(g -> Objects.equals(g.getGroupName(), name)).count() > 1)
                        return "你加入了多个同名的「" + name + "」。请指定群 ID 后再修改，本次未执行。";
                    boolean rename = command.matches("(?s).*(昵称|改名|名称|名字|改叫|换名).*");
                    boolean toggle = command.matches("(?s).*(启用|停用|开启|关闭|关掉|打开|禁用).*")
                            && !command.matches("(?s).*(保持.{0,10}不变|仅.{0,6}昵称|只.{0,6}昵称|不(?:要|用)?(?:动|改).{0,4}开关).*");
                    if (!toggle) enabled = null;
                    if (!rename && toggle) req.setBotName(null);
                }
                if (enabled != null) req.setEnabled(enabled);
                if (req.getEnabled() == null && req.getBotName() == null) return "缺少机器人新昵称或要调整的开关状态，未修改。";
                ImGroupBotVO vo = imGroupBotService.updateBot(scope.userId(), groupId, req);
                return "群机器人设置已更新：昵称「" + vo.getBotName() + "」，状态=" + (Boolean.TRUE.equals(vo.getEnabled()) ? "已启用" : "已停用");
            }
            catch (ServiceException ex)
            {
                return "修改群机器人失败：" + ex.getMessage();
            }
        }

        @Tool(name = "update_my_group_nickname", description = "修改当前用户在指定群聊中的群昵称")
        public String updateMyGroupNickname(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "新的群昵称，留空恢复默认昵称") String nickname)
        {
            scope.report("正在更新你的群昵称…");
            try
            {
                UpdateGroupIdentityRequest req = new UpdateGroupIdentityRequest();
                req.setGroupNickname(nickname == null ? "" : nickname.trim());
                imGroupService.updateMyIdentity(scope.userId(), groupId, req);
                return "你在该群的群昵称已更新为「" + (req.getGroupNickname().isEmpty() ? "默认昵称" : req.getGroupNickname()) + "」。";
            }
            catch (ServiceException ex)
            {
                return "修改群昵称失败：" + ex.getMessage();
            }
        }

        // =================== 个人简历与分享管理 ===================

        @Tool(name = "list_my_resumes", description = "查看当前登录用户自己的简历摘要、分享开关、密码保护和冷却状态，不返回访问密码或分享令牌")
        public String listMyResumes()
        {
            scope.report("正在读取你的个人简历与分享状态…");
            List<Candidate> mine = candidateRepository.findByOwnerUserId(scope.userId());
            if (mine == null || mine.isEmpty())
            {
                return "你当前还没有创建个人简历。";
            }
            StringBuilder sb = new StringBuilder();
            for (Candidate c : mine)
            {
                Map<String, Object> share = resumeShareService.getShareSettings(c.getId());
                sb.append("- candidateId=").append(c.getId())
                        .append(" 姓名：").append(c.getName())
                        .append(" 意向岗位：").append(Objects.toString(c.getTargetPosition(), "未填"))
                        .append(" 技能：").append(Objects.toString(c.getTechStack(), "未填"))
                        .append("\n  ").append(shareStatus(share))
                        .append('\n');
            }
            return sb.toString().trim();
        }

        private String shareStatus(Map<String, Object> settings)
        {
            return "分享状态：" + (Boolean.TRUE.equals(settings.get("enabled")) ? "已开启" : "未开启")
                    + "，密码保护：" + (Boolean.TRUE.equals(settings.get("hasPassword")) ? "是" : "否")
                    + "，附件访问：" + (Boolean.TRUE.equals(settings.get("allowAttachment")) ? "允许" : "不允许")
                    + "，冷却中：" + (Boolean.TRUE.equals(settings.get("cooldownActive"))
                    ? "是（剩余 " + settings.get("cooldownSeconds") + " 秒）" : "否");
        }

        @Tool(name = "manage_my_resume_share", description = "管理当前用户自己简历的分享设置：开启/关闭分享、设置或清除访问密码、控制附件权限、或立即解除分享链接的密码错误冷却限制")
        public String manageMyResumeShare(
                @ToolParam(description = "简历 candidateId（可先调用 list_my_resumes 获取）") Long candidateId,
                @ToolParam(required = false, description = "是否开启分享，不改则省略") Boolean enabled,
                @ToolParam(required = false, description = "新访问密码（4~32位），不改则省略") String password,
                @ToolParam(required = false, description = "是否清除密码，不改则省略") Boolean clearPassword,
                @ToolParam(required = false, description = "是否允许访客查看原附件，不改则省略") Boolean allowAttachment,
                @ToolParam(required = false, description = "是否立即解除该分享链接的密码错误冷却限制") Boolean clearCooldown)
        {
            scope.report("正在更新你的简历分享设置…");
            Candidate candidate = candidateRepository.findById(candidateId).orElse(null);
            if (candidate == null || (!Objects.equals(candidate.getOwnerUserId(), scope.userId()) && !scope.admin()))
            {
                return "操作失败：简历不存在或无权操作他人简历。";
            }
            try
            {
                if (Boolean.TRUE.equals(clearCooldown)
                        && enabled == null && (password == null || password.isBlank())
                        && !Boolean.TRUE.equals(clearPassword) && allowAttachment == null)
                {
                    resumeShareService.clearShareCooldown(candidateId);
                    return "已成功解除简历「" + candidate.getName() + "」分享链接的密码错误冷却限制！";
                }
                Map<String, Object> body = new LinkedHashMap<>();
                if (enabled != null) body.put("enabled", enabled);
                if (allowAttachment != null) body.put("allowAttachment", allowAttachment);
                if (Boolean.TRUE.equals(clearPassword)) body.put("clearPassword", true);
                else if (password != null && !password.isBlank()) body.put("password", password.trim());
                if (body.isEmpty()) return "操作未执行：请指定要调整的分享设置。";
                Map<String, Object> saved = resumeShareService.saveShareSettings(candidateId, body);
                if (Boolean.TRUE.equals(clearCooldown))
                {
                    saved = resumeShareService.clearShareCooldown(candidateId);
                }
                return "简历分享设置已保存。" + shareStatus(saved);
            }
            catch (Exception ex)
            {
                return "简历分享操作失败：请核实原有分享设置，密码长度需为 4 至 32 位。";
            }
        }

        // =================== 个人资料、通知与公开信息 ===================

        @Tool(name = "update_my_im_profile", description = "修改当前登录用户自己的个性签名或拍一拍后缀")
        public String updateMyImProfile(
                @ToolParam(description = "新的个性签名，不改留空") String signature,
                @ToolParam(description = "新的拍一拍后缀（如“的肩膀”），不改留空") String patSuffix)
        {
            scope.report("正在更新你的个人签名与拍一拍设置…");
            try
            {
                ImProfileUpdateRequest req = new ImProfileUpdateRequest();
                if (signature != null) req.setSignature(signature);
                if (patSuffix != null) req.setPatSuffix(patSuffix);
                imUserService.updateMyProfile(scope.userId(), req);
                return "你的个性签名/拍一拍设置已更新！";
            }
            catch (ServiceException ex)
            {
                return "更新个人资料失败：" + ex.getMessage();
            }
        }

        @Tool(name = "list_my_notifications", description = "查看当前登录用户的站内通知与未读数")
        public String listMyNotifications(@ToolParam(required = false, description = "查看条数，1~20，默认10") Integer limit)
        {
            scope.report("正在查询你的站内通知…");
            int unread = imNotifyService.unreadCount(scope.userId()).getTotal();
            ImPageResult<ImNotifyVO> page = imNotifyService.page(scope.userId(), 1, Math.min(20, Math.max(1, limit == null ? 10 : limit)));
            StringBuilder sb = new StringBuilder("当前未读通知：").append(unread).append(" 条\n");
            for (ImNotifyVO n : page.getRecords())
            {
                sb.append("- [").append(n.isRead() ? "已读" : "未读").append("] ")
                        .append(n.getTitle()).append("：").append(n.getContent()).append('\n');
            }
            return sb.toString().trim();
        }

        @Tool(name = "mark_all_notifications_read", description = "将当前登录用户的全部未读站内通知一键标记为已读")
        public String markAllNotificationsRead()
        {
            scope.report("正在标记全部通知为已读…");
            int count = imNotifyService.markAllRead(scope.userId());
            return "已为你将 " + count + " 条未读通知标记为已读。";
        }

        @Tool(name = "list_open_job_positions", description = "查看平台机会刊当前公开在招的岗位，最多返回20条")
        public String listOpenJobPositions(@ToolParam(required = false, description = "可选岗位名或技能关键词") String keyword)
        {
            scope.report("正在查询公开在招岗位…");
            String kw = keyword == null ? "" : keyword.trim().toLowerCase();
            List<JobPosition> positions = jobPositionRepository.findAll().stream()
                    .filter(p -> Boolean.TRUE.equals(p.getEnabled()))
                    .filter(p -> kw.isEmpty()
                            || Objects.toString(p.getName(), "").toLowerCase().contains(kw)
                            || Objects.toString(p.getRequiredSkills(), "").toLowerCase().contains(kw))
                    .limit(20)
                    .toList();
            if (positions.isEmpty()) return "当前没有匹配的在招岗位。";
            StringBuilder sb = new StringBuilder();
            for (JobPosition p : positions)
            {
                sb.append("- [id=").append(p.getId()).append("] ").append(p.getName())
                        .append("（").append(Objects.toString(p.getSalaryRange(), "薪资面议"))
                        .append("，招 ").append(p.getHeadcount()).append(" 人，技能：")
                        .append(Objects.toString(p.getRequiredSkills(), "无")).append("）\n");
            }
            return sb.toString().trim();
        }
    }

    /** 管理员专属扩展工具箱（仅当 scope.admin() == true 时才会挂载） */
    public final class AdminAuthorizedToolbox
    {
        private final UserToolScope scope;

        private AdminAuthorizedToolbox(UserToolScope scope)
        {
            this.scope = scope;
        }

        @Tool(name = "admin_system_overview", description = "【管理员】查看简历与岗位总数、公开在招岗位数与本人所在群数量")
        public String adminSystemOverview()
        {
            scope.report("正在汇总全系统数据概览…");
            long totalCandidates = candidateRepository.count();
            long totalPositions = jobPositionRepository.count();
            long openPositions = jobPositionRepository.findAll().stream()
                    .filter(p -> Boolean.TRUE.equals(p.getEnabled())).count();
            int myGroups = imGroupService.groupContacts(scope.userId()).size();
            return "系统核心概览：\n"
                    + "- 简历档案总数：" + totalCandidates + " 份\n"
                    + "- 招聘岗位总数：" + totalPositions + " 个（其中公开在招 " + openPositions + " 个）\n"
                    + "- 你当前所在群聊：" + myGroups + " 个";
        }

        @Tool(name = "admin_toggle_job_position", description = "【管理员】开启或下线指定招聘岗位（仅管理员可用）")
        public String adminToggleJobPosition(
                @ToolParam(description = "岗位ID") Long positionId,
                @ToolParam(description = "true=开启招聘，false=关闭下线") Boolean enabled)
        {
            scope.report("正在更新招聘岗位状态…");
            JobPosition pos = jobPositionRepository.findById(positionId).orElse(null);
            if (pos == null) return "未找到岗位 ID=" + positionId;
            pos.setEnabled(Boolean.TRUE.equals(enabled));
            jobPositionRepository.save(pos);
            return "岗位「" + pos.getName() + "」已" + (Boolean.TRUE.equals(enabled) ? "开启招聘" : "关闭下线") + "。";
        }
    }
}
