package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lxq.cloud.module.ai.controller.AiAssistantController;
import com.lxq.cloud.module.ai.controller.AiOverviewController;
import com.lxq.cloud.module.ai.entity.AiAgentAction;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.mapper.AiAgentActionMapper;
import com.lxq.cloud.module.ai.mapper.AiGenerationJobMapper;
import com.lxq.cloud.module.ai.mapper.AiMessageMapper;
import com.lxq.cloud.module.ai.mapper.AiSessionMapper;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.core.exception.ServiceException;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiConversationVisibilityTest
{
    private static final long OWNER_ID = 31L;
    private static final long SESSION_ID = 72L;

    private final AiSessionMapper sessionMapper = mock(AiSessionMapper.class);
    private final AiMessageMapper messageMapper = mock(AiMessageMapper.class);
    private final AiAgentActionService actions = mock(AiAgentActionService.class);
    private final AiGenerationJobMapper jobs = mock(AiGenerationJobMapper.class);
    private final AiSessionService sessions = new AiSessionService(sessionMapper);
    private final AiMessageService messages = new AiMessageService(messageMapper, Map.of());
    private final AiConversationService conversations = new AiConversationService(sessions, actions, jobs);

    @BeforeAll
    static void registerTableInfo()
    {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AiSession.class);
        TableInfoHelper.initTableInfo(assistant, AiMessage.class);
    }

    @Test
    void historyAndSummaryExcludeBothSidesOfUnfinishedJobs()
    {
        when(messageMapper.selectList(any())).thenAnswer(call -> {
            Wrapper<AiMessage> query = call.getArgument(0);
            String sql = query.getSqlSegment();
            assertTrue(sql.contains("j.user_message_id = ai_message.id"));
            assertTrue(sql.contains("j.message_id = ai_message.id"));
            assertTrue(sql.contains("j.status <> 'completed'"));
            assertTrue(sql.contains("s.user_id = ai_message.user_id"));
            assertTrue(sql.contains("s.del_flag = '0'"));
            assertTrue(sql.contains("id < ") || sql.contains("id > "));
            return new java.util.ArrayList<AiMessage>();
        });
        messages.recentContext(SESSION_ID, 20, 123L);
        messages.contextBatch(SESSION_ID, 45L, 40);
        verify(messageMapper, org.mockito.Mockito.times(2)).selectList(any());
    }

    @Test
    void ownerDeletionMarksSessionUnderLockAndRetainsMessagesForOverview()
    {
        AiSession session = session("0");
        AiMessage message = new AiMessage();
        message.setDelFlag("0");
        message.setContent("保留的回答");
        when(sessionMapper.selectOne(any())).thenAnswer(call -> {
            Wrapper<AiSession> query = call.getArgument(0);
            assertTrue(query.getSqlSegment().contains("FOR UPDATE"));
            return session;
        });
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(session);
        when(sessionMapper.update(isNull(), any())).thenAnswer(call -> {
            LambdaUpdateWrapper<AiSession> update = call.getArgument(1);
            assertTrue(update.getSqlSet().startsWith("del_flag="));
            assertTrue(update.getSqlSegment().contains("id = "));
            assertTrue(update.getSqlSegment().contains("user_id = "));
            assertTrue(update.getParamNameValuePairs().containsValue("2"));
            session.setDelFlag("2");
            return 1;
        });
        when(messageMapper.selectList(any())).thenReturn(List.of(message));

        conversations.delete(OWNER_ID, SESSION_ID);

        verify(actions).cancelPendingForSession(OWNER_ID, SESSION_ID, "SESSION_DELETE");
        verifyNoInteractions(messageMapper);
        assertThrows(ServiceException.class, () -> sessions.getOwned(OWNER_ID, SESSION_ID));
        assertEquals(List.of(message), overview().messages(SESSION_ID).getData());
    }

    @Test
    void deletedSessionsAreExcludedForOwnerAndLegacyMessagesRemainAvailableToOverview()
    {
        AiSession hidden = session("2");
        AiMessage legacyMessage = new AiMessage();
        legacyMessage.setDelFlag("2");
        legacyMessage.setContent("此前被标记删除的消息");
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(hidden);
        when(sessionMapper.selectList(any())).thenAnswer(call -> filteredRows(call.getArgument(0), hidden));
        when(messageMapper.selectList(any())).thenAnswer(call -> filteredRows(call.getArgument(0), legacyMessage));
        AiAssistantController assistant = new AiAssistantController(null, sessions, messages,
                actions, conversations, null, null);
        SecurityContextHolder.setUserId(Long.toString(OWNER_ID));
        try
        {
            assertEquals(List.of(), assistant.sessions().getData());
            assertThrows(ServiceException.class, () -> assistant.messages(SESSION_ID));
            assertThrows(ServiceException.class, () -> assistant.rename(SESSION_ID, Map.of("name", "新名称")));
            verifyNoInteractions(messageMapper);
        }
        finally
        {
            SecurityContextHolder.remove();
        }

        assertEquals(List.of(hidden), overview().sessions(OWNER_ID).getData());
        assertEquals(List.of(legacyMessage), overview().messages(SESSION_ID).getData());
    }

    @Test
    void anotherUserCannotDeleteSession()
    {
        when(sessionMapper.selectOne(any())).thenReturn(session("0"));

        assertThrows(ServiceException.class, () -> conversations.delete(OWNER_ID + 1, SESSION_ID));

        verifyNoInteractions(actions, jobs);
    }

    @Test
    void tokenCannotReadAnAgentActionFromDeletedSession()
    {
        AiAgentActionMapper actionMapper = mock(AiAgentActionMapper.class);
        AiAgentAction action = new AiAgentAction();
        action.setSessionId(SESSION_ID);
        when(actionMapper.selectOne(any())).thenReturn(action);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(session("2"));
        AiAgentActionService actionService = new AiAgentActionService(null, actionMapper, null,
                sessions, null, null, null, null, null, null, null, null, null);

        assertThrows(ServiceException.class, () -> actionService.view(OWNER_ID, "previous-token"));
    }

    private AiOverviewController overview()
    {
        return new AiOverviewController(null, sessions, messages, actions, jobs);
    }

    private static AiSession session(String deletionFlag)
    {
        AiSession session = new AiSession();
        session.setId(SESSION_ID);
        session.setUserId(OWNER_ID);
        session.setDelFlag(deletionFlag);
        return session;
    }

    private static <T> List<T> filteredRows(Wrapper<T> query, T deletedRow)
    {
        return query.getSqlSegment().contains("del_flag") ? List.of() : List.of(deletedRow);
    }
}
