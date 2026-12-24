package com.lxq.monomer.local;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxq.cloud.module.ai.tool.AiDynamicToolProvider;
import com.lxq.cloud.module.forum.dto.ForumCommentCreateRequest;
import com.lxq.cloud.module.forum.dto.ForumPostCreateRequest;
import com.lxq.cloud.module.forum.service.ForumCommentService;
import com.lxq.cloud.module.forum.service.ForumPostService;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest;
import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.dto.ImProfileUpdateRequest;
import com.lxq.cloud.module.im.dto.SendMessageRequest;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupBotRequest;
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
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.service.ImUserService;
import com.lxq.cloud.module.im.vo.ImMessageVO;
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
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 全系统当前登录者权限内 AI 工具集：
 * 只要当前登录者在系统内拥有相应权限，其 AI 助手均可直接代为查询、查看和执行。
 *
 * <p>安全铁律：所有工具的 userId / username / admin 一律绑定自服务端鉴权后的 {@link UserToolScope}，
 * 绝不信任大模型参数传入的用户身份；各领域服务内部再次执行归属、群角色和管理员校验。</p>
 */
@Component
public class FullSystemAiToolProvider implements AiDynamicToolProvider
{
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ImGroupService imGroupService;
    private final ImGroupMessageService imGroupMessageService;
    private final ImGroupPinService imGroupPinService;
    private final ImGroupBotService imGroupBotService;
    private final ImGroupVoteService imGroupVoteService;
    private final ImGroupTaskService imGroupTaskService;
    private final ImGroupTaskMapper imGroupTaskMapper;
    private final ImGroupVoteMapper imGroupVoteMapper;
    private final ImMessageService imMessageService;
    private final ImUserService imUserService;
    private final ImNotifyService imNotifyService;
    private final CandidateRepository candidateRepository;
    private final ResumeShareService resumeShareService;
    private final JobPositionRepository jobPositionRepository;
    private final ForumPostService forumPostService;
    private final ForumCommentService forumCommentService;

    public FullSystemAiToolProvider(ImGroupService imGroupService,
                                    ImGroupMessageService imGroupMessageService,
                                    ImGroupPinService imGroupPinService,
                                    ImGroupBotService imGroupBotService,
                                    ImGroupVoteService imGroupVoteService,
                                    ImGroupTaskService imGroupTaskService,
                                    ImGroupTaskMapper imGroupTaskMapper,
                                    ImGroupVoteMapper imGroupVoteMapper,
                                    ImMessageService imMessageService,
                                    ImUserService imUserService,
                                    ImNotifyService imNotifyService,
                                    CandidateRepository candidateRepository,
                                    ResumeShareService resumeShareService,
                                    JobPositionRepository jobPositionRepository,
                                    ForumPostService forumPostService,
                                    ForumCommentService forumCommentService)
    {
        this.imGroupService = imGroupService;
        this.imGroupMessageService = imGroupMessageService;
        this.imGroupPinService = imGroupPinService;
        this.imGroupBotService = imGroupBotService;
        this.imGroupVoteService = imGroupVoteService;
        this.imGroupTaskService = imGroupTaskService;
        this.imGroupTaskMapper = imGroupTaskMapper;
        this.imGroupVoteMapper = imGroupVoteMapper;
        this.imMessageService = imMessageService;
        this.imUserService = imUserService;
        this.imNotifyService = imNotifyService;
        this.candidateRepository = candidateRepository;
        this.resumeShareService = resumeShareService;
        this.jobPositionRepository = jobPositionRepository;
        this.forumPostService = forumPostService;
        this.forumCommentService = forumCommentService;
    }

    @Override
    public List<ToolCallback> toolsFor(UserToolScope scope)
    {
        List<ToolCallback> list = new ArrayList<>();
        list.addAll(Arrays.asList(ToolCallbacks.from(new UserAuthorizedToolbox(scope))));
        if (scope.admin())
        {
            list.addAll(Arrays.asList(ToolCallbacks.from(new AdminAuthorizedToolbox(scope))));
        }
        return list;
    }

    @Override
    public String promptSummary(boolean admin)
    {
        String base = """
                - IM 群聊与私聊：查看我加入的群聊列表、读取/搜索群聊可见历史、发送群消息、发送私聊消息、发起/截止群投票、发布/确认/完结群任务、查看群投票与群任务进度、修改群公告、置顶/取消置顶群消息、修改群机器人昵称与启停、修改本人群昵称。
                - 个人简历与分享：查看我的简历与分享链接/密码冷却状态、更新我的简历内容、开启/关闭简历分享、设置或清除访问密码、一键解除分享链接密码冷却限制。
                - 门户论坛：直接发布帖子、修改/删除我自己的帖子、发表帖子评论。
                - 个人资料与通知：修改本人昵称/个性签名/拍一拍后缀、查看站内通知、一键已读全部通知、查询公开在招岗位。
                """;
        if (admin)
        {
            return base + "- 管理员专属：查看全系统概览统计（简历数、在招岗位数、群与帖子概览）、创建或启停公开招聘岗位、执行 NL2SQL 全域只读统计。";
        }
        return base.trim();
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

        private UserAuthorizedToolbox(UserToolScope scope)
        {
            this.scope = scope;
        }

        // =================== IM 群聊与私聊 ===================

        @Tool(name = "list_my_groups", description = "查看当前登录用户加入的所有群聊列表（含 groupId、群名、我的角色、未读数、群公告摘要）")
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
                        .append(" 群名：「").append(g.getGroupName()).append("」")
                        .append(" 角色：").append(role)
                        .append(" 成员数：").append(g.getMemberCount())
                        .append(" 未读：").append(g.getUnreadCount() == null ? 0 : g.getUnreadCount());
                if (g.getAnnouncementPreview() != null && !g.getAnnouncementPreview().isBlank())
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
                @ToolParam(description = "可选搜索关键词，留空则返回最新历史消息") String keyword,
                @ToolParam(description = "返回条数，1~25，默认12") Integer limit)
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
                            .append(" senderId=").append(m.getSenderId()).append("] ")
                            .append(Objects.toString(m.getContent(), "")).append('\n');
                }
                return sb.toString().trim();
            }
            catch (Exception ex)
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
                return "群消息发送成功！msgId=" + sent.getMsgId() + "，群ID=" + groupId + "，内容：「" + sent.getContent() + "」";
            }
            catch (Exception ex)
            {
                return "发送群消息失败：" + ex.getMessage();
            }
        }

        @Tool(name = "send_direct_message", description = "以当前登录用户身份给指定同事/好友发送一条私聊文本消息（可先用 findImContacts 查 receiverId）")
        public String sendDirectMessage(
                @ToolParam(description = "接收人用户ID") Long receiverId,
                @ToolParam(description = "消息内容（1~2000字）") String content)
        {
            scope.report("正在发送私聊消息…");
            try
            {
                SendMessageRequest req = new SendMessageRequest();
                req.setReceiverId(receiverId);
                req.setMsgType(1);
                req.setContent(content);
                req.setClientMsgId("ai-dm-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
                ImMessageVO sent = imMessageService.send(scope.userId(), req);
                return "私聊消息发送成功！msgId=" + sent.getMsgId() + "，内容：「" + sent.getContent() + "」";
            }
            catch (Exception ex)
            {
                return "发送私聊消息失败：" + ex.getMessage();
            }
        }

        @Tool(name = "create_group_vote", description = "在当前用户所在的群聊中直接发起一个真实可交互的群投票卡片")
        public String createGroupVote(
                @ToolParam(description = "群ID（可先调用 list_my_groups 查询）") Long groupId,
                @ToolParam(description = "投票标题（1~60字）") String title,
                @ToolParam(description = "投票选项列表（2~10项）") List<String> options,
                @ToolParam(description = "模式：1=单选（默认），2=多选") Integer mode,
                @ToolParam(description = "可选截止时间 yyyy-MM-dd HH:mm") String endTime)
        {
            scope.report("正在群里创建投票卡片…");
            try
            {
                CreateGroupVoteRequest req = new CreateGroupVoteRequest();
                req.setTitle(title);
                req.setMode(mode != null && mode == 2 ? ImGroupVote.MODE_MULTI : ImGroupVote.MODE_SINGLE);
                req.setOptions(options);
                LocalDateTime end = parseDateTime(endTime);
                if (end != null && end.isAfter(LocalDateTime.now())) req.setEndTime(end);
                ImGroupVoteVO vo = imGroupVoteService.create(scope.userId(), groupId, req);
                return "群投票创建成功！voteId=" + vo.getVoteId() + "，标题：「" + vo.getTitle() + "」，已推送到群聊。";
            }
            catch (Exception ex)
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
            catch (Exception ex)
            {
                return "截止群投票失败：" + ex.getMessage();
            }
        }

        @Tool(name = "create_group_task", description = "在当前用户所在的群聊中直接发布一个真实可交互的群任务卡片（含全员确认跟踪）")
        public String createGroupTask(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "任务标题（1~60字）") String title,
                @ToolParam(description = "可选任务说明（最多500字）") String description,
                @ToolParam(description = "可选定时提醒时间 yyyy-MM-dd HH:mm") String remindTime)
        {
            scope.report("正在群里发布群任务卡片…");
            try
            {
                CreateGroupTaskRequest req = new CreateGroupTaskRequest();
                req.setTitle(title);
                req.setDescription(description == null ? "" : description);
                LocalDateTime remind = parseDateTime(remindTime);
                if (remind != null && remind.isAfter(LocalDateTime.now())) req.setRemindTime(remind);
                ImGroupTaskVO vo = imGroupTaskService.create(scope.userId(), groupId, req);
                return "群任务发布成功！taskId=" + vo.getTaskId() + "，标题：「" + vo.getTitle()
                        + "」，待确认人数：" + vo.getTotal() + " 人。";
            }
            catch (Exception ex)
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
            catch (Exception ex)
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
            catch (Exception ex)
            {
                return "操作群任务失败：" + ex.getMessage();
            }
        }

        @Tool(name = "list_group_collab", description = "查看指定群聊内最近的群任务确认进度和群投票票数统计")
        public String listGroupCollab(@ToolParam(description = "群ID") Long groupId)
        {
            scope.report("正在查询群任务与群投票进度…");
            StringBuilder sb = new StringBuilder();
            List<ImGroupTask> tasks = imGroupTaskMapper.selectList(new LambdaQueryWrapper<ImGroupTask>()
                    .eq(ImGroupTask::getGroupId, groupId).eq(ImGroupTask::getDelFlag, "0")
                    .orderByDesc(ImGroupTask::getId).last("LIMIT 6"));
            sb.append("【群任务】\n");
            if (tasks.isEmpty()) sb.append("暂无群任务\n");
            for (ImGroupTask t : tasks)
            {
                try
                {
                    ImGroupTaskVO d = imGroupTaskService.detail(scope.userId(), groupId, t.getId());
                    sb.append("- taskId=").append(d.getTaskId()).append(" 「").append(d.getTitle())
                            .append("」 确认 ").append(d.getConfirmedCount()).append("/").append(d.getTotal()).append('\n');
                }
                catch (Exception ignored) {}
            }
            List<ImGroupVote> votes = imGroupVoteMapper.selectList(new LambdaQueryWrapper<ImGroupVote>()
                    .eq(ImGroupVote::getGroupId, groupId).eq(ImGroupVote::getDelFlag, "0")
                    .orderByDesc(ImGroupVote::getId).last("LIMIT 6"));
            sb.append("【群投票】\n");
            if (votes.isEmpty()) sb.append("暂无群投票\n");
            for (ImGroupVote v : votes)
            {
                try
                {
                    ImGroupVoteVO d = imGroupVoteService.detail(scope.userId(), groupId, v.getId());
                    String stats = d.getOptions() == null ? "" : d.getOptions().stream()
                            .map(o -> o.getContent() + "(" + o.getBallotCount() + "票)")
                            .collect(Collectors.joining("，"));
                    sb.append("- voteId=").append(d.getVoteId()).append(" 「").append(d.getTitle())
                            .append("」 ").append(stats).append('\n');
                }
                catch (Exception ignored) {}
            }
            return sb.toString().trim();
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
            catch (Exception ex)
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
            catch (Exception ex)
            {
                return "群置顶操作失败：" + ex.getMessage();
            }
        }

        @Tool(name = "update_group_bot", description = "修改群机器人在本群的昵称或启停状态（仅群主和管理员可用）")
        public String updateGroupBot(
                @ToolParam(description = "群ID") Long groupId,
                @ToolParam(description = "新昵称，不修改可留空") String botName,
                @ToolParam(description = "是否启用，不修改可传空") Boolean enabled)
        {
            scope.report("正在更新群机器人设置…");
            try
            {
                UpdateGroupBotRequest req = new UpdateGroupBotRequest();
                if (botName != null && !botName.isBlank()) req.setBotName(botName.trim());
                if (enabled != null) req.setEnabled(enabled);
                ImGroupBotVO vo = imGroupBotService.updateBot(scope.userId(), groupId, req);
                return "群机器人设置已更新：昵称「" + vo.getBotName() + "」，状态=" + (Boolean.TRUE.equals(vo.getEnabled()) ? "已启用" : "已停用");
            }
            catch (Exception ex)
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
            catch (Exception ex)
            {
                return "修改群昵称失败：" + ex.getMessage();
            }
        }

        // =================== 个人简历与分享管理 ===================

        @Tool(name = "list_my_resumes", description = "查看当前登录用户自己的全部简历，以及每份简历的分享链接、密码保护和冷却状态")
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
                        .append("\n  分享状态：").append(Boolean.TRUE.equals(share.get("enabled")) ? "已开启" : "未开启")
                        .append("，链接：").append(share.get("shareToken") == null ? "无" : "/resume/share/" + share.get("shareToken"))
                        .append("，密码保护：").append(Boolean.TRUE.equals(share.get("hasPassword")) ? "是" : "否")
                        .append("，冷却中：").append(Boolean.TRUE.equals(share.get("cooldownActive"))
                                ? "是（剩余 " + share.get("cooldownSeconds") + " 秒）" : "否")
                        .append('\n');
            }
            return sb.toString().trim();
        }

        @Tool(name = "manage_my_resume_share", description = "管理当前用户自己简历的分享设置：开启/关闭分享、设置或清除访问密码、控制附件权限、或立即解除分享链接的密码错误冷却限制")
        public String manageMyResumeShare(
                @ToolParam(description = "简历 candidateId（可先调用 list_my_resumes 获取）") Long candidateId,
                @ToolParam(description = "是否开启分享，不改可传空") Boolean enabled,
                @ToolParam(description = "新访问密码（4~32位），不改留空") String password,
                @ToolParam(description = "是否清除密码，不改传false") Boolean clearPassword,
                @ToolParam(description = "是否允许访客查看原附件，不改传空") Boolean allowAttachment,
                @ToolParam(description = "是否立即解除该分享链接的密码错误冷却限制") Boolean clearCooldown)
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
                Map<String, Object> saved = resumeShareService.saveShareSettings(candidateId, body);
                if (Boolean.TRUE.equals(clearCooldown))
                {
                    saved = resumeShareService.clearShareCooldown(candidateId);
                }
                return "简历分享设置已保存！链接：/resume/share/" + saved.get("shareToken")
                        + "，状态：" + (Boolean.TRUE.equals(saved.get("enabled")) ? "开启" : "关闭")
                        + "，密码保护：" + (Boolean.TRUE.equals(saved.get("hasPassword")) ? "已启用" : "免密")
                        + "，冷却状态：正常。";
            }
            catch (Exception ex)
            {
                return "简历分享操作失败：" + ex.getMessage();
            }
        }

        // =================== 门户论坛 ===================

        @Tool(name = "publish_forum_post", description = "以当前登录用户身份直接在门户论坛发布一篇新帖子")
        public String publishForumPost(
                @ToolParam(description = "帖子标题（1~150字）") String title,
                @ToolParam(description = "帖子正文内容（1~2000字）") String content)
        {
            scope.report("正在门户论坛发布帖子…");
            try
            {
                ForumPostCreateRequest req = new ForumPostCreateRequest();
                req.setTitle(title);
                req.setContent(content);
                ForumPostVO post = forumPostService.create(scope.userId(), scope.username(), req);
                return "论坛帖子发布成功！postId=" + post.getPostId() + "，标题：《" + post.getTitle() + "》";
            }
            catch (Exception ex)
            {
                return "发帖失败：" + ex.getMessage();
            }
        }

        @Tool(name = "publish_forum_comment", description = "以当前登录用户身份在指定论坛帖子下发表评论")
        public String publishForumComment(
                @ToolParam(description = "帖子ID") Long postId,
                @ToolParam(description = "评论内容（1~1000字）") String content,
                @ToolParam(description = "可选，回复某条评论的ID") Long replyToCommentId)
        {
            scope.report("正在发表论坛评论…");
            try
            {
                ForumCommentCreateRequest req = new ForumCommentCreateRequest();
                req.setContent(content);
                if (replyToCommentId != null && replyToCommentId > 0) req.setReplyToCommentId(replyToCommentId);
                ForumCommentVO vo = forumCommentService.create(scope.userId(), scope.username(), postId, req);
                return "评论发表成功！commentId=" + vo.getCommentId();
            }
            catch (Exception ex)
            {
                return "评论失败：" + ex.getMessage();
            }
        }

        @Tool(name = "delete_my_forum_post", description = "删除当前登录用户自己发布的论坛帖子（管理员可删除违规帖）")
        public String deleteMyForumPost(@ToolParam(description = "帖子ID") Long postId)
        {
            scope.report("正在删除帖子…");
            try
            {
                if (scope.admin())
                {
                    forumPostService.adminDelete(scope.userId(), postId);
                }
                else
                {
                    forumPostService.delete(scope.userId(), postId);
                }
                return "帖子（postId=" + postId + "）已删除。";
            }
            catch (Exception ex)
            {
                return "删除帖子失败：" + ex.getMessage();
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
            catch (Exception ex)
            {
                return "更新个人资料失败：" + ex.getMessage();
            }
        }

        @Tool(name = "list_my_notifications", description = "查看当前登录用户的站内通知与未读数")
        public String listMyNotifications(@ToolParam(description = "查看条数，1~20，默认10") Integer limit)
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

        @Tool(name = "list_open_job_positions", description = "查看平台机会刊当前公开在招的所有岗位列表")
        public String listOpenJobPositions(@ToolParam(description = "可选岗位名或技能关键词") String keyword)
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

        @Tool(name = "admin_system_overview", description = "【管理员】快速查看系统当前简历总数、公开在招岗位总数与自身管理群概览")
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
