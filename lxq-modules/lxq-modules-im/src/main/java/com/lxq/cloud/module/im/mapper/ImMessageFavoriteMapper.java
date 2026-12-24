package com.lxq.cloud.module.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.entity.ImMessageFavorite;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface ImMessageFavoriteMapper extends BaseMapper<ImMessageFavorite>
{
    @Select("SELECT user_id FROM sys_user WHERE user_id = #{userId} AND del_flag = '0' AND status = '0' FOR UPDATE")
    Long lockAccount(@Param("userId") Long userId);

    String BY_SOURCE = """
            SELECT * FROM im_message_favorite
             WHERE user_id = #{userId} AND source_type = #{sourceType} AND message_id = #{messageId}
            """;

    @Select(BY_SOURCE)
    ImMessageFavorite selectBySource(@Param("userId") Long userId, @Param("sourceType") int sourceType,
                                     @Param("messageId") Long messageId);

    /** 重复键恢复须读当前行，不能使用事务早先建立的快照。 */
    @Select(BY_SOURCE + " FOR UPDATE")
    ImMessageFavorite selectCurrentBySource(@Param("userId") Long userId, @Param("sourceType") int sourceType,
                                            @Param("messageId") Long messageId);

    @Select("SELECT COUNT(*) FROM im_message_favorite WHERE user_id = #{userId}")
    long countByUser(@Param("userId") Long userId);

    @Select("""
            SELECT CASE WHEN user_a_id = #{userId} THEN user_b_id ELSE user_a_id END
              FROM im_conversation
             WHERE id = #{conversationId} AND status = '0' AND del_flag = '0'
               AND ((user_a_id = #{userId} AND user_a_hidden = 0)
                 OR (user_b_id = #{userId} AND user_b_hidden = 0))
            """)
    Long selectVisiblePeer(@Param("userId") Long userId, @Param("conversationId") Long conversationId);

    @Select("""
            <script>
            SELECT * FROM im_message_favorite
             WHERE user_id = #{userId}
               <if test="sourceType != null">AND source_type = #{sourceType}</if>
               <if test="keyword != null">
                 AND (content LIKE CONCAT('%', #{keyword}, '%') ESCAPE '!'
                   OR sender_name LIKE CONCAT('%', #{keyword}, '%') ESCAPE '!'
                   OR conversation_name LIKE CONCAT('%', #{keyword}, '%') ESCAPE '!')
               </if>
             ORDER BY create_time DESC, id DESC
            </script>
            """)
    Page<ImMessageFavorite> selectFavoritePage(Page<ImMessageFavorite> page, @Param("userId") Long userId,
            @Param("keyword") String keyword, @Param("sourceType") Integer sourceType);

    @Delete("DELETE FROM im_message_favorite WHERE user_id = #{userId} AND id = #{id}")
    int deleteOwned(@Param("userId") Long userId, @Param("id") Long id);
}
