package com.lxq.cloud.module.im.collab.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * IM 群任务 Mapper。
 *
 * @author lxq
 */
public interface ImGroupTaskMapper extends BaseMapper<ImGroupTask>
{
    /** 两端任务主键不同，用卡片绑定本地任务，联邦事件 ID 用于跨站引用。 */
    default List<ImGroupTask> sharedBotTasks(long groupId, Long taskId)
    {
        return sharedBotTasksMatching(groupId, taskId, null);
    }

    @Select("""
            SELECT t.* FROM im_group_task t
              JOIN im_group_message m ON m.group_id=t.group_id AND m.sender_id=t.creator_id
                   AND m.client_msg_id=CONCAT('task-card-',t.id) AND m.msg_type=10 AND m.del_flag='0'
              JOIN im_federation_message f ON f.message_id=m.id AND f.group_id=t.group_id
             WHERE t.group_id=#{groupId} AND t.del_flag='0' AND f.seq IS NOT NULL
               AND f.event_type='x.info.lxq.task.create' AND (#{taskId} IS NULL OR t.id=#{taskId})
               AND (#{title} IS NULL OR t.title=#{title})
               AND m.id > (SELECT COALESCE(MAX(join_message_id),0) FROM im_group_member
                            WHERE group_id=#{groupId} AND status='0')
             ORDER BY t.id DESC LIMIT 8
            """)
    List<ImGroupTask> sharedBotTasksMatching(@Param("groupId") long groupId, @Param("taskId") Long taskId,
                                             @Param("title") String title);

    String HIDDEN = """
              FROM im_group_task t
              JOIN im_group_message m ON m.group_id=t.group_id AND m.sender_id=t.creator_id
                AND m.client_msg_id=CONCAT('task-card-',t.id)
              JOIN im_federation_message f ON f.message_id=m.id AND f.group_id=t.group_id
              JOIN im_group_member b ON b.group_id=t.group_id AND b.status='0'
             WHERE t.group_id=#{groupId} AND t.id=#{taskId} AND f.event_type='x.info.lxq.task.create'
               AND (m.msg_type<>10 OR m.del_flag<>'0' OR b.join_message_id>=m.id
                    OR (m.sender_id=b.user_id AND m.sender_hidden=1)
                    OR (m.sender_id<>b.user_id AND f.seq IS NULL)
                    OR EXISTS (SELECT 1 FROM im_group_message_hidden h WHERE h.message_id=m.id AND h.user_id=b.user_id))
            """;

    @Select("SELECT b.user_id " + HIDDEN)
    List<Long> hiddenRecipients(@Param("groupId") long groupId, @Param("taskId") long taskId);

    @Select("SELECT EXISTS(SELECT 1 " + HIDDEN + " AND b.user_id=#{userId})")
    boolean invisibleSharedCard(@Param("groupId") long groupId, @Param("taskId") long taskId,
                                @Param("userId") long userId);

    /** 到点未提醒的进行中任务（定时器轮询源）。 */
    @Select("""
            SELECT *
              FROM im_group_task
             WHERE remind_sent = 0
               AND remind_time IS NOT NULL
               AND remind_time <= CURRENT_TIMESTAMP(3)
               AND status = 0
               AND del_flag = '0'
             LIMIT 50
            """)
    List<ImGroupTask> selectDueReminders();

    /** 仅给到期且仍在进行的未提醒任务置位。 */
    @Update("""
            UPDATE im_group_task
               SET remind_sent = 1,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{taskId}
               AND remind_sent = 0
               AND remind_time <= CURRENT_TIMESTAMP(3)
               AND status = 0
               AND del_flag = '0'
            """)
    int markRemindSent(@Param("taskId") Long taskId);

    /** 本人在确认名单内的进行中任务，新任务在前。 */
    @Select("""
            SELECT t.*
              FROM im_group_task t
              JOIN im_group_task_confirm c ON c.task_id = t.id AND c.user_id = #{userId}
             WHERE t.group_id = #{groupId}
               AND t.status = 0
               AND t.del_flag = '0'
             ORDER BY t.id DESC
             LIMIT 50
            """)
    List<ImGroupTask> selectMyActiveTasks(@Param("groupId") Long groupId, @Param("userId") Long userId);

    /** 某群内有效任务数（创建上限用）。 */
    @Select("""
            SELECT COUNT(*)
              FROM im_group_task
             WHERE group_id = #{groupId}
               AND status = 0
               AND del_flag = '0'
            """)
    int countActiveTasks(@Param("groupId") Long groupId);
}
