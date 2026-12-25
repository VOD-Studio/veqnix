package com.lxq.cloud.module.im.collab.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.collab.entity.ImGroupTaskItem;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** IM 群任务清单 Mapper。 */
public interface ImGroupTaskItemMapper extends BaseMapper<ImGroupTaskItem>
{
    @Select("SELECT * FROM im_group_task_item WHERE task_id = #{taskId} ORDER BY sort_no")
    List<ImGroupTaskItem> selectItems(@Param("taskId") Long taskId);

    /** doneBy 为空表示改回未完成 */
    @Update("""
            UPDATE im_group_task_item
               SET done_by = #{doneBy}, done_time = IF(#{doneBy} IS NULL, NULL, CURRENT_TIMESTAMP(3))
             WHERE id = #{itemId}
            """)
    int updateDone(@Param("itemId") Long itemId, @Param("doneBy") Long doneBy);
}
