package com.lxq.cloud.module.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.entity.ImMessageReaction;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

public interface ImMessageReactionMapper extends BaseMapper<ImMessageReaction>
{
    /** 重复回应返回 0，调用方据此跳过推送。 */
    @Insert("""
            INSERT IGNORE INTO im_message_reaction (source_type, message_id, user_id, emoji)
            VALUES (#{sourceType}, #{messageId}, #{userId}, #{emoji})
            """)
    int add(@Param("sourceType") int sourceType, @Param("messageId") Long messageId,
            @Param("userId") Long userId, @Param("emoji") String emoji);

    @Delete("""
            DELETE FROM im_message_reaction
             WHERE source_type = #{sourceType} AND message_id = #{messageId}
               AND user_id = #{userId} AND emoji = #{emoji}
            """)
    int remove(@Param("sourceType") int sourceType, @Param("messageId") Long messageId,
               @Param("userId") Long userId, @Param("emoji") String emoji);

    @Select("""
            SELECT COUNT(*) FROM im_message_reaction
             WHERE source_type = #{sourceType} AND message_id = #{messageId} AND user_id = #{userId}
            """)
    int countByUser(@Param("sourceType") int sourceType, @Param("messageId") Long messageId,
                    @Param("userId") Long userId);

    /** 按回应先后返回，整页消息一次查完。 */
    @Select("""
            <script>
            SELECT * FROM im_message_reaction
             WHERE source_type = #{sourceType}
               AND message_id IN
               <foreach collection="messageIds" item="id" open="(" separator="," close=")">#{id}</foreach>
             ORDER BY id
            </script>
            """)
    List<ImMessageReaction> selectByMessages(@Param("sourceType") int sourceType,
                                             @Param("messageIds") Collection<Long> messageIds);
}
