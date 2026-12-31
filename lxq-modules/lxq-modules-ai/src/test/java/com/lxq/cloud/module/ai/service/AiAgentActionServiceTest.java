package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.dto.AgentConfirmationRequest;
import com.lxq.cloud.module.ai.entity.AiAgentAction;
import com.lxq.cloud.module.ai.entity.AiAuditLog;
import com.lxq.cloud.module.ai.mapper.AiAgentActionMapper;
import com.lxq.cloud.module.ai.mapper.AiAuditLogMapper;
import com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest;
import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.lxq.cloud.module.ai.service.AiAgentActionService.DOMAIN_GROUP_TASK_CREATE;
import static com.lxq.cloud.module.ai.service.AiAgentActionService.DOMAIN_GROUP_VOTE_CREATE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiAgentActionServiceTest
{
    private static final long USER = 41L, SESSION = 9L, GROUP = 72L;
    private final AiAgentActionMapper actions = mock(AiAgentActionMapper.class);
    private final AiAuditLogMapper audits = mock(AiAuditLogMapper.class);
    private final AiSessionService sessions = mock(AiSessionService.class);
    private final AiSensitiveWordService words = mock(AiSensitiveWordService.class);
    private final ImGroupService groups = mock(ImGroupService.class);
    private final ImGroupVoteService votes = mock(ImGroupVoteService.class);
    private final ImGroupTaskService tasks = mock(ImGroupTaskService.class);
    private final ImGroupMember member = new ImGroupMember();
    private final ImGroupVO group = new ImGroupVO();
    private final AiAgentActionService service = new AiAgentActionService(null, actions, audits, sessions,
            null, null, null, new ObjectMapper(), words, null, null, null, null);
    private AiAgentAction pending;

    @BeforeEach
    void setup()
    {
        service.setGroupServices(groups, votes, tasks);
        member.setGroupId(GROUP);
        member.setUserId(USER);
        member.setRole(ImGroupMember.ROLE_MEMBER);
        group.setGroupId(GROUP);
        group.setGroupName("星桥项目群");
        when(groups.requireActiveMember(GROUP, USER)).thenReturn(member);
        when(groups.getGroup(USER, GROUP)).thenReturn(group);
        when(actions.insert(any(AiAgentAction.class))).thenAnswer(c -> {
            pending = c.getArgument(0);
            return 1;
        });
        when(actions.selectOne(any())).thenAnswer(c -> pending);
        when(actions.claimForExecution(anyString(), eq(USER), eq("BUTTON"))).thenReturn(1);
        when(actions.updateById(any(AiAgentAction.class))).thenReturn(1);
    }

    private AgentActionView confirm()
    {
        var request = new AgentConfirmationRequest();
        request.setConfirmation("确认执行");
        return service.confirm(USER, "member", false, pending.getActionToken(), request, "BUTTON");
    }

    private AgentActionView task()
    {
        return service.previewStructured(USER, "member", SESSION, DOMAIN_GROUP_TASK_CREATE,
                Map.of("groupId", GROUP, "title", "核对路线", "description", "复查路线及路况"));
    }

    @Test void voteUsesOnlyStoredOptionsOnceAfterConfirmation()
    {
        var options = new ArrayList<>(List.of("松涛谷", "白鹭堤"));
        var end = LocalDateTime.now().plusHours(2).withSecond(0).withNano(0);
        var view = service.previewStructured(USER, "member", SESSION, DOMAIN_GROUP_VOTE_CREATE,
                Map.of("groupId", GROUP, "title", "青岚路线", "mode", 2, "options", options, "endTime", end.toString()));
        assertEquals("PENDING", view.getStatus());
        assertEquals(USER, view.getTargetUserId());
        assertEquals(SESSION, view.getSessionId());
        assertTrue(view.getChanges().stream().anyMatch(c -> "星桥项目群".equals(c.getNewValue())));
        verify(sessions).getOwnedForUpdate(USER, SESSION);
        verifyNoInteractions(votes, tasks);
        options.set(0, "被替换的选项");
        var result = new ImGroupVoteVO();
        result.setVoteId(184L);
        result.setTitle("青岚路线");
        when(votes.create(eq(USER), eq(GROUP), any())).thenReturn(result);
        assertEquals("EXECUTED", confirm().getStatus());
        assertTrue(pending.getAfterJson().contains("184"));
        assertThrows(ServiceException.class, this::confirm);
        var capture = ArgumentCaptor.forClass(CreateGroupVoteRequest.class);
        verify(votes, times(1)).create(eq(USER), eq(GROUP), capture.capture());
        assertEquals("青岚路线", capture.getValue().getTitle());
        assertEquals(List.of("松涛谷", "白鹭堤"), capture.getValue().getOptions());
        assertEquals(end, capture.getValue().getEndTime());
        assertEquals(2, capture.getValue().getMode());
        assertFalse(capture.getValue().isFederated());
        verify(groups, times(2)).requireActiveMember(GROUP, USER);
        verify(actions).claimForExecution(view.getActionToken(), USER, "BUTTON");
        var audit = ArgumentCaptor.forClass(AiAuditLog.class);
        verify(audits, times(3)).insert(audit.capture());
        assertEquals(List.of("PENDING", "EXECUTING", "SUCCESS"),
                audit.getAllValues().stream().map(AiAuditLog::getResultStatus).toList());
    }

    @Test void taskKeepsDescriptionAndReminderAndDoesNotAddChecklist()
    {
        var time = LocalDateTime.now().plusDays(1).withSecond(0).withNano(0);
        service.previewStructured(USER, "member", SESSION, DOMAIN_GROUP_TASK_CREATE, Map.of("groupId", GROUP,
                "title", "交接", "description", "核对昨晚的清单", "remindTime", time.toString().replace('T',' ')));
        verifyNoInteractions(tasks, votes);
        var result = new ImGroupTaskVO();
        result.setTaskId(99L);
        result.setTitle("交接");
        when(tasks.create(eq(USER), eq(GROUP), any())).thenReturn(result);
        assertEquals("EXECUTED", confirm().getStatus());
        var request = ArgumentCaptor.forClass(CreateGroupTaskRequest.class);
        verify(tasks).create(eq(USER), eq(GROUP), request.capture());
        assertEquals("交接", request.getValue().getTitle());
        assertEquals("核对昨晚的清单", request.getValue().getDescription());
        assertEquals(time, request.getValue().getRemindTime());
        assertNull(request.getValue().getItems());
        assertFalse(request.getValue().isFederated());
    }

    @Test void rejectsInvalidTimeOptionsSecretsOrUnapprovedFieldsBeforeSaving()
    {
        when(words.match("敏感选项")).thenReturn("敏感选项");
        for (var invalid : List.<Map<String,Object>>of(
                Map.of("options", List.of("敏感选项", "乙")),
                Map.of("options", List.of("甲", "甲 ")),
                Map.of("options", List.of("甲", "密码是测试文本")),
                Map.of("options", List.of("甲", "乙"), "mode", 3),
                Map.of("options", List.of("甲", "乙"), "endTime", "2100-02-29 13:00"),
                Map.of("options", List.of("甲", "乙"), "endTime", "2000-01-01 00:00"),
                Map.of("options", List.of("甲", "乙"), "federated", true)))
        {
            var args = new java.util.LinkedHashMap<>(invalid);
            args.put("groupId", GROUP);
            args.put("title", "路线");
            assertThrows(ServiceException.class, () ->
                    service.previewStructured(USER, "member", SESSION, DOMAIN_GROUP_VOTE_CREATE, args));
        }
        assertThrows(ServiceException.class, () -> service.previewStructured(USER, "member", SESSION,
                DOMAIN_GROUP_TASK_CREATE, Map.of("groupId", GROUP, "title", "长".repeat(61))));
        assertThrows(ServiceException.class, () -> service.previewStructured(USER, "member", SESSION,
                DOMAIN_GROUP_TASK_CREATE, Map.of("groupId", GROUP, "title", "验收", "remindTime", "不确定")));
        assertNull(pending);
        verifyNoInteractions(votes, tasks);
    }

    @Test void membershipAndVisibilityRecheckedAtConfirmation()
    {
        task();
        member.setMuted(true);
        assertThrows(ServiceException.class, this::confirm);
        assertEquals("FAILED", pending.getActionStatus());
        assertThrows(ServiceException.class, this::task);
        member.setMuted(false);
        task();
        group.setGroupName("另一名称");
        assertThrows(ServiceException.class, this::confirm);
        task();
        when(groups.requireActiveMember(GROUP, USER)).thenThrow(new ServiceException("已退群"));
        assertThrows(ServiceException.class, this::confirm);
        verifyNoInteractions(votes, tasks);
    }

    @Test void sensitivePolicyChangesAndFailedClaimsPreventExecution()
    {
        task();
        when(words.match("复查路线及路况")).thenReturn("路况");
        assertThrows(ServiceException.class, this::confirm);
        when(words.match("复查路线及路况")).thenReturn(null);
        task();
        when(actions.claimForExecution(pending.getActionToken(), USER, "BUTTON")).thenReturn(0);
        assertThrows(ServiceException.class, this::confirm);
        verifyNoInteractions(votes, tasks);
    }

    @Test void temporarySchedulesAreValidBusinessContent()
    {
        var vote = service.previewStructured(USER, "member", SESSION, DOMAIN_GROUP_VOTE_CREATE, Map.of(
                "groupId", GROUP, "title", "今晚临时碰头", "options", List.of("今天晚上", "明天一早")));
        assertEquals("PENDING", vote.getStatus());
        var task = service.previewStructured(USER, "member", SESSION, DOMAIN_GROUP_TASK_CREATE, Map.of(
                "groupId", GROUP, "title", "本周交接", "description", "明天临时调整排班，检查昨晚的值班记录。"));
        assertEquals("PENDING", task.getStatus());
        verifyNoInteractions(votes, tasks);
    }

    @Test void committedTaskIsNotRecordedAsFailedIfSavingTheResultThrows()
    {
        when(actions.updateById(any(AiAgentAction.class))).thenThrow(new IllegalStateException("模拟回写中断"));
        verifyCompletedTaskNotReplayed("EXECUTING");
    }

    @Test void zeroUpdatedRowsAlsoLeaveTheClaimInPlace()
    {
        when(actions.updateById(any(AiAgentAction.class))).thenReturn(0);
        verifyCompletedTaskNotReplayed("EXECUTING");
    }

    @Test void brokenViewCannotUndoPersistedSuccess()
    {
        when(actions.updateById(any(AiAgentAction.class))).thenAnswer(c -> {
            pending.setChangesJson("{"); // 已执行、回写已成功，此后转为卡片时解析失败。
            return 1;
        });
        verifyCompletedTaskNotReplayed("EXECUTED");
    }

    private void verifyCompletedTaskNotReplayed(String status)
    {
        var view = task();
        var result = new ImGroupTaskVO();
        result.setTaskId(108L);
        result.setTitle("核对路线");
        when(tasks.create(eq(USER), eq(GROUP), any())).thenReturn(result);
        var error = assertThrows(ServiceException.class, this::confirm);
        assertTrue(error.getMessage().contains("勿重复发起"), error::getMessage);
        assertEquals(status, pending.getActionStatus());
        assertThrows(ServiceException.class, this::confirm);
        verify(actions).claimForExecution(view.getActionToken(), USER, "BUTTON");
        verify(actions).updateById(any(AiAgentAction.class));
        verify(tasks).create(eq(USER), eq(GROUP), any());
        var auditsWritten = ArgumentCaptor.forClass(AiAuditLog.class);
        verify(audits, times(3)).insert(auditsWritten.capture());
        assertEquals("SUCCESS", auditsWritten.getValue().getResultStatus());
        assertTrue(auditsWritten.getValue().getAfterJson().contains("108"));
    }
}
