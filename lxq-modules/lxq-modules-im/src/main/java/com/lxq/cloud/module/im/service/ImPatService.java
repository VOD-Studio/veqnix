package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.entity.ImConversation;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.mapper.ImConversationMapper;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImPatVO;
import com.lxq.cloud.module.im.vo.ImUserProfileVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 拍一拍（微信式即时提醒）：REST 校验关系后落一条 msgType=8 系统消息（持久化，
 * 2026-09-14 由瞬态 WS 帧改为落库——刷新不丢、历史可回、后查看者可见），
 * 走正常消息链路：单聊双方/群聊全员实时收 message 帧，离线者靠未读与历史兜底。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImPatService
{
    private final ImUserMapper userMapper;
    private final ImGroupMemberMapper groupMemberMapper;
    private final ImConversationMapper conversationMapper;
    private final ImMessageService messageService;
    private final ImGroupMessageService groupMessageService;
    private final ObjectMapper objectMapper;
    private final ImFederationStore federation;

    /**
     * 拍一拍：groupId（群聊）或 conversationId（单聊）二选一定位会话；
     * 群聊要求双方均在群，单聊要求会话两端恰为两人；返回发起方视角数据（前端拼"你拍了拍…"，
     * clientMsgId 与落库消息一致——本地乐观插行可被 WS 推送按幂等键去重合并）。
     */
    public ImPatVO pat(Long actorUserId, Long targetUserId, Long groupId, Long conversationId)
    {
        if (actorUserId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (targetUserId == null || targetUserId <= 0)
        {
            throw new ServiceException("用户ID不合法");
        }
        if (targetUserId.equals(actorUserId))
        {
            throw new ServiceException("不能拍自己");
        }
        boolean inGroup = groupId != null && groupId > 0;
        if (inGroup)
        {
            ImGroupMember actorMember = requireGroupMember(groupId, actorUserId, "你不在该群中，无法拍一拍");
            // 拍一拍会落一条全员可见的群系统消息：禁言者不能借此绕过禁言
            if (Boolean.TRUE.equals(actorMember.getMuted()))
            {
                throw new ServiceException("你已被禁言，无法拍一拍");
            }
            requireGroupMember(groupId, targetUserId, "对方已不在该群中");
        }
        else if (conversationId != null && conversationId > 0)
        {
            ImConversation conversation = conversationMapper.selectById(conversationId);
            if (conversation == null || !"0".equals(conversation.getDelFlag()))
            {
                throw new ServiceException("会话不存在");
            }
            Set<Long> participants = Set.of(conversation.getUserAId(), conversation.getUserBId());
            if (!participants.contains(actorUserId) || !participants.contains(targetUserId))
            {
                throw new ServiceException("只能拍一拍当前会话中的用户");
            }
        }
        else
        {
            throw new ServiceException("缺少会话定位参数");
        }
        ImUserVO actor = userMapper.selectAvailableUserById(actorUserId);
        if (actor == null)
        {
            throw new ServiceException("用户不存在或账号不可用");
        }
        String actorName = displayName(actor.getNickName(), actorUserId);
        String targetName;
        String suffix = "";
        if (inGroup && ImFederationStore.isShadowId(targetUserId))
        {
            ImGroupMemberVO target = new ImGroupMemberVO();
            target.setUserId(targetUserId);
            federation.decorateMember(target);
            if (target.getFederationId() == null) throw new ServiceException("远端成员不可用");
            targetName = displayName(target.getNickName(), targetUserId);
        }
        else
        {
            ImUserProfileVO target = userMapper.selectUserProfile(actorUserId, targetUserId);
            if (target == null) throw new ServiceException("用户不存在或账号不可用");
            targetName = displayName(target.getNickName(), targetUserId);
            suffix = target.getPatSuffix() == null ? "" : target.getPatSuffix().strip();
        }
        // content 快照：昵称/后缀落库时定格，成员后续改名不影响历史展示
        String content = writePatContent(actorUserId, actorName, targetUserId, targetName, suffix);
        String clientMsgId = "sys-pat-" + Long.toHexString(System.currentTimeMillis())
                + ThreadLocalRandom.current().nextInt(0x10000, 0xfffff);

        if (inGroup)
        {
            var message = groupMessageService.sendSystemMessage(actorUserId, groupId,
                    ImMessageContentValidator.PAT_MESSAGE_TYPE, content, clientMsgId);
            return new ImPatVO(groupId, null, actorUserId, actorName, targetUserId, targetName,
                    suffix, message.getSendTime(), message.getClientMsgId());
        }
        var message = messageService.sendSystemMessage(actorUserId, targetUserId,
                ImMessageContentValidator.PAT_MESSAGE_TYPE, content, clientMsgId);
        return new ImPatVO(null, conversationId, actorUserId, actorName, targetUserId, targetName,
                suffix, message.getSendTime(), message.getClientMsgId());
    }

    private String writePatContent(Long actorId, String actorName, Long targetId, String targetName, String suffix)
    {
        try
        {
            var node = objectMapper.createObjectNode();
            node.put("actorId", actorId);
            node.put("actorNickName", actorName);
            node.put("targetId", targetId);
            node.put("targetNickName", targetName);
            node.put("suffix", suffix);
            return objectMapper.writeValueAsString(node);
        }
        catch (Exception exception)
        {
            throw new ServiceException("拍一拍数据处理失败，请重试");
        }
    }

    private ImGroupMember requireGroupMember(Long groupId, Long userId, String message)
    {
        ImGroupMember member = groupMemberMapper.selectMember(groupId, userId);
        if (member == null || !"0".equals(member.getStatus()))
        {
            throw new ServiceException(message);
        }
        return member;
    }

    private String displayName(String nickName, Long userId)
    {
        return nickName != null && !nickName.isBlank() ? nickName : "用户" + userId;
    }
}
