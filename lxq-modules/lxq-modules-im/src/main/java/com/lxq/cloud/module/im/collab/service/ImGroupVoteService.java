package com.lxq.cloud.module.im.collab.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.collab.dto.CastVoteRequest;
import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.entity.ImGroupVoteBallot;
import com.lxq.cloud.module.im.collab.entity.ImGroupVoteOption;
import com.lxq.cloud.module.im.collab.event.ImCollabEvent;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteBallotMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteOptionMapper;
import com.lxq.cloud.module.im.collab.vo.ImCollabEventVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.collab.vo.ImVoteOptionVO;
import com.lxq.cloud.module.im.collab.vo.ImVoterVO;
import com.lxq.cloud.module.im.federation.ImFederationPolls;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * IM 群投票服务（创建/投票/统计/截止）：票据唯一键支持多选各投一票，
 * 改票整删重插；统计 = 选项票数 + 投票人名单展开；卡片经群系统消息（msgType=11）进聊天流。
 *
 * <p>截止时间到点由 {@link ImGroupCollabScheduler} 自动截止并推 vote_closed；
 * 实时事件经 ImCollabEvent（AFTER_COMMIT）→ Redis Pub/Sub 逐成员投递 collab_event 帧。</p>
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImGroupVoteService
{
    /** 选项数量边界 */
    private static final int MIN_OPTIONS = 2;
    private static final int MAX_OPTIONS = 10;

    private final ImGroupVoteMapper voteMapper;
    private final ImGroupVoteOptionMapper optionMapper;
    private final ImGroupVoteBallotMapper ballotMapper;
    private final ImGroupMapper groupMapper;
    private final ImGroupMemberMapper memberMapper;
    private final ImUserMapper userMapper;
    private final ImGroupService groupService;
    private final ImGroupMessageService groupMessageService;
    private final ImFederationStore federation;
    private final ImFederationPolls federationPolls;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    /**
     * 创建群投票：投票 + 选项 + 聊天流卡片一并落库，全员推 vote_created。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupVoteVO create(Long userId, Long groupId, CreateGroupVoteRequest request)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        ImFederationStore.Room room = groupService.requireLocalGroupManagement(groupId);
        if (request.isFederated() && (room == null || !room.isOwner() || room.archived()))
        {
            throw new ServiceException("只有归属站的跨站群可以发起跨站投票");
        }
        if (request.isFederated() && Boolean.TRUE.equals(member.getMuted()))
        {
            throw new ServiceException("你已被禁言，无法发起跨站投票");
        }
        ImGroup group = requireActiveGroup(groupId);

        String title = normalizeTitle(request.getTitle());
        int mode = request.getMode() == null ? ImGroupVote.MODE_SINGLE : request.getMode();
        if (mode != ImGroupVote.MODE_SINGLE && mode != ImGroupVote.MODE_MULTI)
        {
            throw new ServiceException("投票模式不合法");
        }
        List<String> options = normalizeOptions(request.getOptions());
        LocalDateTime endTime = normalizeEndTime(request.getEndTime());

        LocalDateTime now = LocalDateTime.now();
        ImGroupVote vote = new ImGroupVote();
        vote.setGroupId(groupId);
        vote.setCreatorId(userId);
        vote.setTitle(title);
        vote.setMode(mode);
        vote.setStatus(ImGroupVote.STATUS_OPEN);
        vote.setEndTime(endTime);
        vote.setDelFlag("0");
        vote.setCreateTime(now);
        vote.setUpdateTime(now);
        voteMapper.insert(vote);

        List<ImGroupVoteOption> choices = new ArrayList<>(options.size());
        for (int i = 0; i < options.size(); i++)
        {
            ImGroupVoteOption option = new ImGroupVoteOption();
            option.setVoteId(vote.getId());
            option.setContent(options.get(i));
            option.setSortNo(i);
            optionMapper.insert(option);
            choices.add(option);
        }

        // 聊天流投票卡片与投票及选项一起提交。
        String content = ImFederationPolls.cardContent(objectMapper, vote, options);
        if (request.isFederated())
        {
            groupMessageService.sendFederatedVoteCard(userId, groupId, content, vote.getId(),
                    federationPolls.payload(vote, choices));
        }
        else
        {
            groupMessageService.sendCollaborationCard(userId, groupId,
                    ImMessageContentValidator.VOTE_MESSAGE_TYPE, content, "vote-card-" + vote.getId());
        }

        publishVoteEvent(ImCollabEventVO.EVENT_VOTE_CREATED, group, vote, userId, null);
        return buildDetail(vote, userId);
    }

    /** 投票/改票：整删重插；单选必须恰好 1 项；统计随事件实时同步全员。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupVoteVO cast(Long userId, Long groupId, Long voteId, CastVoteRequest request)
    {
        // 与手动和定时截止共用群行锁，在读取投票状态之前取得锁。
        groupMapper.lockGroup(groupId);
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        ImFederationStore.Room room = groupService.requireLocalGroupManagement(groupId);
        ImGroupVote vote = requireVisibleVote(groupId, voteId);
        ImFederationPolls.State shared = sharedVote(vote, userId);
        if (shared != null && Boolean.TRUE.equals(member.getMuted()))
        {
            throw new ServiceException("你已被禁言，无法同步跨站投票");
        }
        if (vote.getStatus() != ImGroupVote.STATUS_OPEN)
        {
            throw new ServiceException("投票已截止");
        }
        ImGroup group = requireActiveGroup(groupId);

        List<Long> optionIds = request.getOptionIds() == null ? List.of()
                : request.getOptionIds().stream().distinct().toList();
        if (optionIds.isEmpty())
        {
            throw new ServiceException("请选择投票选项");
        }
        List<ImGroupVoteOption> options = optionMapper.selectList(new LambdaQueryWrapper<ImGroupVoteOption>()
                .eq(ImGroupVoteOption::getVoteId, voteId));
        Map<Long, ImGroupVoteOption> available = new HashMap<>();
        options.forEach(option -> available.put(option.getId(), option));
        if (optionIds.stream().anyMatch(optionId -> !available.containsKey(optionId)))
        {
            throw new ServiceException("所选选项不属于该投票");
        }
        if (vote.getMode() == ImGroupVote.MODE_SINGLE && optionIds.size() > 1)
        {
            throw new ServiceException("单选投票只能选择一个选项");
        }

        LocalDateTime now = LocalDateTime.now();
        if (hasReachedDeadline(vote, now))
        {
            throw new ServiceException("投票已截止");
        }
        ballotMapper.deleteMyBallots(voteId, userId);
        for (Long optionId : optionIds)
        {
            ImGroupVoteBallot ballot = new ImGroupVoteBallot();
            ballot.setVoteId(voteId);
            ballot.setOptionId(optionId);
            ballot.setUserId(userId);
            ballot.setCreateTime(now);
            ballotMapper.insert(ballot);
        }
        if (shared != null)
        {
            federation.appendPollBallot(groupId, userId, shareAddress(shared, room),
                    optionIds.stream().map(id -> federationPolls.optionAddress(available.get(id))).toList());
        }

        publishVoteEvent(ImCollabEventVO.EVENT_VOTE_UPDATED, group, vote, userId, null);
        return buildDetail(vote, userId);
    }

    /** 投票详情 + 统计结果：选项票数、投票人名单、本人所选。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class, readOnly = true)
    public ImGroupVoteVO detail(Long userId, Long groupId, Long voteId)
    {
        groupService.requireActiveMember(groupId, userId);
        ImGroupVote vote = requireVisibleVote(groupId, voteId);
        sharedVote(vote, userId);
        return buildDetail(vote, userId);
    }

    /** 手动截止：仅发起人。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupVoteVO close(Long userId, Long groupId, Long voteId)
    {
        groupMapper.lockGroup(groupId);
        groupService.requireActiveMember(groupId, userId);
        ImFederationStore.Room room = groupService.requireLocalGroupManagement(groupId);
        ImGroupVote vote = requireVisibleVote(groupId, voteId);
        ImFederationPolls.State shared = sharedVote(vote, userId);
        if (!Objects.equals(vote.getCreatorId(), userId))
        {
            throw new ServiceException("仅投票发起人可以截止投票");
        }
        ImGroup group = requireActiveGroup(groupId);
        if (voteMapper.closeVote(voteId, false) != 1)
        {
            throw new ServiceException("投票已截止");
        }
        if (shared != null)
        {
            federation.appendPollClose(groupId, userId, shareAddress(shared, room));
        }
        vote.setStatus(ImGroupVote.STATUS_CLOSED);
        publishVoteEvent(ImCollabEventVO.EVENT_VOTE_CLOSED, group, vote, userId, null);
        return buildDetail(vote, userId);
    }

    /** 截止时间到点：自动截止并推 vote_closed（scheduler 调用）。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public boolean fireDueClose(Long groupId, Long voteId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupVote vote = voteMapper.selectById(voteId);
        if (vote == null || !Objects.equals(vote.getGroupId(), groupId) || federationPolls.state(voteId) != null
                || voteMapper.closeVote(voteId, true) != 1)
        {
            return false;
        }
        ImGroup group = groupMapper.selectById(groupId);
        if (group == null || !"0".equals(group.getDelFlag()) || !ImGroup.STATUS_NORMAL.equals(group.getStatus()))
        {
            return false;
        }
        publishVoteEvent(ImCollabEventVO.EVENT_VOTE_CLOSED, group, vote, vote.getCreatorId(), null);
        return true;
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private ImGroupVote requireVisibleVote(Long groupId, Long voteId)
    {
        if (voteId == null || voteId <= 0)
        {
            throw new ServiceException("投票ID不合法");
        }
        ImGroupVote vote = voteMapper.selectById(voteId);
        if (vote == null || !Objects.equals(vote.getGroupId(), groupId) || !"0".equals(vote.getDelFlag()))
        {
            throw new ServiceException("投票不存在");
        }
        return vote;
    }

    private ImGroup requireActiveGroup(Long groupId)
    {
        ImGroup group = groupMapper.selectById(groupId);
        if (group == null || !"0".equals(group.getDelFlag()) || !ImGroup.STATUS_NORMAL.equals(group.getStatus()))
        {
            throw new ServiceException("群聊不存在或已解散");
        }
        return group;
    }

    private String normalizeTitle(String title)
    {
        if (title == null || title.strip().isEmpty())
        {
            throw new ServiceException("投票标题不能为空");
        }
        String value = title.strip();
        if (value.length() > 60)
        {
            throw new ServiceException("投票标题不能超过60个字符");
        }
        if (value.indexOf('\0') >= 0)
        {
            throw new ServiceException("投票标题包含非法字符");
        }
        return value;
    }

    /** 选项归一化：strip、去空、2~10 个、单项 ≤60 字符、去重保序。 */
    private List<String> normalizeOptions(List<String> options)
    {
        if (options == null)
        {
            throw new ServiceException("请至少填写2个选项");
        }
        List<String> distinct = new ArrayList<>();
        for (String option : options)
        {
            if (option == null)
            {
                throw new ServiceException("选项内容不能为空");
            }
            String value = option.strip();
            if (value.isEmpty())
            {
                throw new ServiceException("选项内容不能为空");
            }
            if (value.length() > 60)
            {
                throw new ServiceException("选项不能超过60个字符");
            }
            if (value.indexOf('\0') >= 0)
            {
                throw new ServiceException("选项包含非法字符");
            }
            if (!distinct.contains(value))
            {
                distinct.add(value);
            }
        }
        if (distinct.size() < MIN_OPTIONS || distinct.size() > MAX_OPTIONS)
        {
            throw new ServiceException("投票选项须为" + MIN_OPTIONS + "~" + MAX_OPTIONS + "个");
        }
        return distinct;
    }

    private LocalDateTime normalizeEndTime(LocalDateTime endTime)
    {
        if (endTime == null)
        {
            return null;
        }
        if (endTime.isBefore(LocalDateTime.now()))
        {
            throw new ServiceException("截止时间必须晚于当前时间");
        }
        return endTime;
    }

    private boolean hasReachedDeadline(ImGroupVote vote, LocalDateTime now)
    {
        return vote.getEndTime() != null && !vote.getEndTime().isAfter(now);
    }

    private ImFederationPolls.State sharedVote(ImGroupVote vote, Long userId)
    {
        ImFederationPolls.State shared = federationPolls.state(vote.getId());
        if (shared != null)
        {
            federation.requireVisiblePoll(vote.getGroupId(), shared.messageId(), userId);
        }
        return shared;
    }

    private static String shareAddress(ImFederationPolls.State shared, ImFederationStore.Room room)
    {
        if (room == null || room.archived()) throw new ServiceException("该投票已经退出跨站同步");
        if (shared.address() == null) throw new ServiceException("跨站投票正在同步，稍后可以投票");
        return shared.address();
    }

    private void publishVoteEvent(String event, ImGroup group, ImGroupVote vote, Long actorUserId,
                                  Object data)
    {
        ImCollabEventVO payload = new ImCollabEventVO();
        payload.setGroupId(group.getId());
        payload.setEvent(event);
        payload.setVoteId(vote.getId());
        payload.setActorUserId(actorUserId);
        payload.setData(data);
        List<Long> targets = memberMapper.selectActiveMemberIds(group.getId()).stream()
                .filter(id -> !ImFederationStore.isShadowId(id))
                .toList();
        eventPublisher.publishEvent(new ImCollabEvent(payload, targets));
    }

    /** 详情组装：选项票数 + 投票人名单展开 + 本人已投选项。 */
    private ImGroupVoteVO buildDetail(ImGroupVote vote, Long viewerId)
    {
        ImGroupVoteVO view = new ImGroupVoteVO();
        view.setVoteId(vote.getId());
        view.setGroupId(vote.getGroupId());
        view.setCreatorId(vote.getCreatorId());
        view.setCreatorName(resolveDisplayName(vote.getGroupId(), vote.getCreatorId()));
        view.setTitle(vote.getTitle());
        view.setMode(vote.getMode());
        view.setStatus(hasReachedDeadline(vote, LocalDateTime.now()) ? ImGroupVote.STATUS_CLOSED : vote.getStatus());
        view.setEndTime(vote.getEndTime());
        view.setCreateTime(vote.getCreateTime());

        ImFederationPolls.State shared = federationPolls.state(vote.getId());
        view.setFederated(shared != null);
        if (shared != null)
        {
            ImFederationStore.Room room = federation.findRoom(vote.getGroupId());
            if (room == null || room.archived()) view.setStatus(ImGroupVote.STATUS_CLOSED);
        }
        Map<Long, String> protocolIds = new HashMap<>();
        if (shared != null && !shared.tally().isEmpty())
        {
            optionMapper.selectList(new LambdaQueryWrapper<ImGroupVoteOption>()
                    .eq(ImGroupVoteOption::getVoteId, vote.getId())).forEach(
                    option -> protocolIds.put(option.getId(), federationPolls.optionAddress(option)));
        }
        List<ImVoteOptionVO> tally = voteMapper.selectVoteTally(vote.getId());
        Map<Long, List<ImVoterVO>> votersByOption = new HashMap<>();
        ballotMapper.selectVoteVoters(vote.getId()).forEach(voter ->
                votersByOption.computeIfAbsent(voter.getOptionId(), key -> new ArrayList<>()).add(voter));
        tally.forEach(option ->
        {
            List<ImVoterVO> voters = votersByOption.getOrDefault(option.getOptionId(), List.of());
            String protocolId = protocolIds.get(option.getOptionId());
            int remoteCount = protocolId == null ? 0 : shared.tally().getOrDefault(protocolId, 0);
            option.setBallotCount(Math.max(Math.max(option.getBallotCount(), voters.size()), remoteCount));
            option.setVoters(voters);
        });
        view.setOptions(tally);
        view.setTotalVoters(Math.max(voteMapper.countVoters(vote.getId()), shared == null ? 0 : shared.totalVoters()));

        view.setMyOptionIds(ballotMapper.selectList(new LambdaQueryWrapper<ImGroupVoteBallot>()
                        .eq(ImGroupVoteBallot::getVoteId, vote.getId())
                        .eq(ImGroupVoteBallot::getUserId, viewerId))
                .stream().map(ImGroupVoteBallot::getOptionId).toList());
        return view;
    }

    /** 群内展示名：群昵称优先，回退平台昵称/账号。 */
    public String resolveDisplayName(Long groupId, Long userId)
    {
        ImGroupMember member = memberMapper.selectMember(groupId, userId);
        if (member != null && member.getGroupNickname() != null && !member.getGroupNickname().isBlank())
        {
            return member.getGroupNickname();
        }
        if (ImFederationStore.isShadowId(userId))
        {
            ImGroupMemberVO remote = new ImGroupMemberVO();
            remote.setUserId(userId);
            federation.decorateMember(remote);
            if (remote.getNickName() != null) return remote.getNickName();
        }
        com.lxq.cloud.module.im.vo.ImUserVO user = userMapper.selectAvailableUserById(userId);
        return user != null && user.getNickName() != null && !user.getNickName().isBlank()
                ? user.getNickName() : "用户" + userId;
    }
}
