package com.lxq.cloud.module.im.collab.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.collab.entity.ImGroupTaskConfirm;
import com.lxq.cloud.module.im.collab.vo.ImTaskConfirmVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * IM 群任务确认 Mapper。
 *
 * @author lxq
 */
public interface ImGroupTaskConfirmMapper extends BaseMapper<ImGroupTaskConfirm>
{
    /**
     * 任务确认名单（建任务时按当期在群成员预插的快照行）：
     * 待确认排前（名单页一眼看到谁没确认），展示名优先群昵称。
     */
    @Select("""
            SELECT c.user_id,
                   c.confirmed,
                   c.confirm_time,
                   COALESCE(NULLIF(m.group_nickname, ''), NULLIF(u.nick_name, ''), u.user_name, s.display_name) AS display_name,
                   COALESCE(u.avatar, s.avatar_url) AS avatar
              FROM im_group_task_confirm c
              LEFT JOIN `sys_user` u ON u.user_id = c.user_id
              LEFT JOIN im_federation_shadow_user s ON s.user_id=c.user_id
              LEFT JOIN im_group_task t ON t.id = c.task_id
              LEFT JOIN im_group_member m
                ON m.group_id = t.group_id
               AND m.user_id = c.user_id
               AND m.status = '0'
             WHERE c.task_id = #{taskId}
             ORDER BY c.confirmed ASC, c.confirm_time ASC, c.id ASC
            """)
    List<ImTaskConfirmVO> selectTaskConfirms(@Param("taskId") Long taskId);
}
