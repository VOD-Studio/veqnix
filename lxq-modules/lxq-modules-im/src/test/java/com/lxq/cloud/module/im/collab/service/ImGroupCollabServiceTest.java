package com.lxq.cloud.module.im.collab.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.collab.dto.CastVoteRequest;
import com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest;
import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.entity.ImGroupVoteOption;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskConfirmMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteBallotMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteOptionMapper;
import com.lxq.cloud.module.im.collab.vo.ImCollabEventVO;
import com.lxq.cloud.module.im.federation.ImFederationPolls;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.service.ImGroupPinService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.realtime.ImMessageEventListener;
import com.lxq.cloud.module.im.realtime.ImRealtimePublisher;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImGroupCollabServiceTest
{
    private static final long GROUP_ID = 7L;
    private static final long USER_ID = 42L;
    private static final long COLLAB_ID = 13L;
    private static final long MESSAGE_ID = 100L;

    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final DataSource dataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);

    private final ImGroupMapper groups = registerMock(ImGroupMapper.class);
    private final ImGroupMemberMapper members = registerMock(ImGroupMemberMapper.class);
    private final ImGroupMessageMapper messages = registerMock(ImGroupMessageMapper.class);
    private final ImGroupService groupService = registerMock(ImGroupService.class);
    private final ImGroupTaskMapper tasks = registerMock(ImGroupTaskMapper.class);
    private final ImGroupTaskConfirmMapper confirms = registerMock(ImGroupTaskConfirmMapper.class);
    private final ImGroupVoteMapper votes = registerMock(ImGroupVoteMapper.class);
    private final ImGroupVoteOptionMapper options = registerMock(ImGroupVoteOptionMapper.class);
    private final ImGroupVoteBallotMapper ballots = registerMock(ImGroupVoteBallotMapper.class);
    private final ImRealtimePublisher realtime = registerMock(ImRealtimePublisher.class);

    private ImGroupTaskService taskService;
    private ImGroupVoteService voteService;

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Transactions
    {
    }

    @BeforeEach
    void startContext() throws SQLException
    {
        registerMock(ImAttachmentService.class);
        registerMock(ImFederationStore.class);
        registerMock(ImFederationPolls.class);
        registerMock(ImGroupPinService.class);
        registerMock(ImUserMapper.class);
        context.register(Transactions.class, ImGroupMessageService.class, ImGroupTaskService.class,
                ImGroupVoteService.class, ImMessageEventListener.class, ImMessageContentValidator.class);
        context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
        context.registerBean("imTransactionManager", DataSourceTransactionManager.class,
                () -> new DataSourceTransactionManager(dataSource));
        when(dataSource.getConnection()).thenReturn(connection, mock(Connection.class));
        context.refresh();
        taskService = context.getBean(ImGroupTaskService.class);
        voteService = context.getBean(ImGroupVoteService.class);

        ImGroup group = new ImGroup();
        group.setId(GROUP_ID);
        group.setStatus(ImGroup.STATUS_NORMAL);
        group.setDelFlag("0");
        when(groups.selectById(GROUP_ID)).thenReturn(group);
    }

    @AfterEach
    void closeContext()
    {
        context.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void cardAndCollaborationEventsArePublishedAfterOneCommit(boolean task) throws SQLException
    {
        prepareCreation(task);

        createCollaboration(task);

        verify(dataSource).getConnection();
        InOrder order = inOrder(connection, realtime);
        order.verify(connection).commit();
        order.verify(realtime).publishGroupMessage(eq(USER_ID), argThat(message ->
                message.getMsgId() == MESSAGE_ID && message.getMsgType() ==
                        (task ? ImMessageContentValidator.TASK_MESSAGE_TYPE : ImMessageContentValidator.VOTE_MESSAGE_TYPE)));
        order.verify(realtime).publishCollab(eq(USER_ID), argThat(event -> task
                ? ImCollabEventVO.EVENT_TASK_CREATED.equals(event.getEvent())
                : ImCollabEventVO.EVENT_VOTE_CREATED.equals(event.getEvent())));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void failureAfterCardInsertRollsBackAndProducesNoPush(boolean task) throws SQLException
    {
        prepareCreation(task);
        IllegalStateException failure = new IllegalStateException("detail read failed");
        if (task)
        {
            when(confirms.selectTaskConfirms(COLLAB_ID)).thenThrow(failure);
        }
        else
        {
            when(votes.selectVoteTally(COLLAB_ID)).thenThrow(failure);
        }

        assertThatThrownBy(() -> createCollaboration(task)).isSameAs(failure);

        verify(dataSource).getConnection();
        verify(messages).insertIdempotently(any());
        verify(connection).rollback();
        verifyNoInteractions(realtime);
    }

    @Test
    void rejectsLateBallotsBeforeTheSchedulerClosesTheVote()
    {
        ImGroupVote vote = openVote();
        vote.setEndTime(LocalDateTime.now().minusMinutes(1));
        when(votes.selectById(COLLAB_ID)).thenReturn(vote);
        ImGroupVoteOption option = new ImGroupVoteOption();
        option.setId(1L);
        when(options.selectList(any())).thenReturn(List.of(option));
        CastVoteRequest ballot = new CastVoteRequest();
        ballot.setOptionIds(List.of(1L));

        assertThatThrownBy(() -> voteService.cast(USER_ID, GROUP_ID, COLLAB_ID, ballot))
                .isInstanceOf(ServiceException.class).hasMessage("投票已截止");

        InOrder order = inOrder(groups, votes);
        order.verify(groups).lockGroup(GROUP_ID);
        order.verify(votes).selectById(COLLAB_ID);
        verifyNoInteractions(ballots, realtime);
    }

    @Test
    void checksFinishedTaskAfterAcquiringGroupLock()
    {
        ImGroupTask task = new ImGroupTask();
        task.setGroupId(GROUP_ID);
        task.setStatus(ImGroupTask.STATUS_FINISHED);
        task.setDelFlag("0");
        when(tasks.selectById(COLLAB_ID)).thenReturn(task);

        assertThatThrownBy(() -> taskService.confirm(USER_ID, GROUP_ID, COLLAB_ID))
                .isInstanceOf(ServiceException.class).hasMessage("任务已结束");

        InOrder order = inOrder(groups, tasks);
        order.verify(groups).lockGroup(GROUP_ID);
        order.verify(tasks).selectById(COLLAB_ID);
        verifyNoInteractions(confirms, realtime);
    }

    @Test
    void scheduledCloseUsesGroupLockAndSkipsDuplicateCloseEvent()
    {
        when(votes.selectById(COLLAB_ID)).thenReturn(openVote());

        assertThat(voteService.fireDueClose(GROUP_ID, COLLAB_ID)).isFalse();

        InOrder order = inOrder(groups, votes);
        order.verify(groups).lockGroup(GROUP_ID);
        order.verify(votes).closeVote(COLLAB_ID, true);
        verifyNoInteractions(realtime);
    }

    private void prepareCreation(boolean task)
    {
        when(groups.lockGroup(GROUP_ID)).thenAnswer(invocation -> {
            assertThat(DataSourceUtils.getConnection(dataSource)).isSameAs(connection);
            return GROUP_ID;
        });
        when(groupService.activeMemberIds(GROUP_ID)).thenReturn(List.of(USER_ID));
        when(members.selectActiveMemberIds(GROUP_ID)).thenReturn(List.of(USER_ID));
        when(messages.insertIdempotently(any())).thenAnswer(invocation -> {
            assertThat(DataSourceUtils.getConnection(dataSource)).isSameAs(connection);
            verifyNoInteractions(realtime);
            invocation.<ImGroupMessage>getArgument(0).setId(MESSAGE_ID);
            return 1;
        });
        when(groups.updateAfterMessage(eq(GROUP_ID), eq(MESSAGE_ID), any())).thenReturn(1);
        if (task)
        {
            when(tasks.insert(any(ImGroupTask.class))).thenAnswer(invocation -> {
                invocation.<ImGroupTask>getArgument(0).setId(COLLAB_ID);
                return 1;
            });
        }
        else
        {
            when(votes.insert(any(ImGroupVote.class))).thenAnswer(invocation -> {
                invocation.<ImGroupVote>getArgument(0).setId(COLLAB_ID);
                return 1;
            });
        }
    }

    private void createCollaboration(boolean task)
    {
        if (task)
        {
            CreateGroupTaskRequest request = new CreateGroupTaskRequest();
            request.setTitle("联调");
            taskService.create(USER_ID, GROUP_ID, request);
        }
        else
        {
            CreateGroupVoteRequest request = new CreateGroupVoteRequest();
            request.setTitle("联调时间");
            request.setOptions(List.of("周三", "周五"));
            voteService.create(USER_ID, GROUP_ID, request);
        }
    }

    private ImGroupVote openVote()
    {
        ImGroupVote vote = new ImGroupVote();
        vote.setId(COLLAB_ID);
        vote.setGroupId(GROUP_ID);
        vote.setStatus(ImGroupVote.STATUS_OPEN);
        vote.setMode(ImGroupVote.MODE_SINGLE);
        vote.setDelFlag("0");
        return vote;
    }

    private <T> T registerMock(Class<T> type)
    {
        T bean = mock(type);
        context.registerBean(type, () -> bean);
        return bean;
    }
}
