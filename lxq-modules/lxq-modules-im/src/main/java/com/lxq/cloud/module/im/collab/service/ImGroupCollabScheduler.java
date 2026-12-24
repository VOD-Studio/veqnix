package com.lxq.cloud.module.im.collab.service;

import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 群协作定时轮询（2026-12-09）：任务提醒到点推送 + 投票截止时间到点自动截止。
 *
 * <p>每 30 秒扫一批（LIMIT 50）。群行锁与条件更新保证多个实例只处理一次。
 * 单条记录处理失败时继续本批，未提交的更新由下一轮重试。</p>
 *
 * @author lxq
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImGroupCollabScheduler
{
    private final ImGroupTaskMapper taskMapper;
    private final ImGroupVoteMapper voteMapper;
    private final ImGroupTaskService taskService;
    private final ImGroupVoteService voteService;

    /** 任务提醒：每 30 秒扫描到点未提醒的进行中任务。 */
    @Scheduled(fixedDelay = 30_000, initialDelay = 20_000)
    public void fireTaskReminders()
    {
        List<ImGroupTask> dueTasks = taskMapper.selectDueReminders();
        if (dueTasks.isEmpty())
        {
            return;
        }
        for (ImGroupTask task : dueTasks)
        {
            try
            {
                taskService.fireReminder(task.getGroupId(), task.getId());
            }
            catch (Exception exception)
            {
                log.error("群任务提醒处理失败，taskId={}", task.getId(), exception);
            }
        }
    }

    /** 投票截止：每 30 秒扫描到点未截止的投票。 */
    @Scheduled(fixedDelay = 30_000, initialDelay = 35_000)
    public void closeDueVotes()
    {
        List<ImGroupVote> dueVotes = voteMapper.selectDueCloses();
        if (dueVotes.isEmpty())
        {
            return;
        }
        for (ImGroupVote vote : dueVotes)
        {
            try
            {
                voteService.fireDueClose(vote.getGroupId(), vote.getId());
            }
            catch (Exception exception)
            {
                log.error("群投票自动截止失败，voteId={}", vote.getId(), exception);
            }
        }
    }
}
