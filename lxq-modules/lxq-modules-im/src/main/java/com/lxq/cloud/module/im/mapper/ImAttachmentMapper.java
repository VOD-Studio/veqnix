package com.lxq.cloud.module.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.attachment.ImAttachment;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

public interface ImAttachmentMapper extends BaseMapper<ImAttachment>
{
    @Update("""
            UPDATE im_attachment
            SET direct_message_id = #{directMessageId}, group_message_id = #{groupMessageId}
            WHERE id = #{id} AND owner_id = #{ownerId}
              AND direct_message_id IS NULL AND group_message_id IS NULL
            """)
    int bind(@Param("id") String id, @Param("ownerId") Long ownerId,
            @Param("directMessageId") Long directMessageId, @Param("groupMessageId") Long groupMessageId);

    @Delete("""
            DELETE FROM im_attachment
            WHERE id = #{id} AND owner_id = #{ownerId}
              AND direct_message_id IS NULL AND group_message_id IS NULL
            """)
    int deleteUnbound(@Param("id") String id, @Param("ownerId") Long ownerId);

    @Select("""
            SELECT id FROM im_attachment
            WHERE direct_message_id IS NULL AND group_message_id IS NULL AND created_at < #{cutoff}
            ORDER BY created_at LIMIT 200
            """)
    List<String> findExpired(@Param("cutoff") LocalDateTime cutoff);

    @Delete("""
            DELETE FROM im_attachment
            WHERE id = #{id} AND created_at < #{cutoff}
              AND direct_message_id IS NULL AND group_message_id IS NULL
            """)
    int deleteExpired(@Param("id") String id, @Param("cutoff") LocalDateTime cutoff);
}
