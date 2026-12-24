package com.lxq.cloud.module.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.forum.entity.ForumComment;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 论坛评论 Mapper（两层结构：楼层按楼层号升序，层内回复按时间升序挂在所属楼层下）。
 *
 * @author lxq
 */
public interface ForumCommentMapper extends BaseMapper<ForumComment>
{
    /** 顶层（楼层）评论分页；层内回复由 selectRepliesByRootIds 批量补充 */
    @Select("""
            SELECT c.comment_id, c.post_id, c.user_id, u.user_name, u.nick_name, u.avatar,
                   c.floor, c.root_comment_id, c.reply_to_comment_id, c.reply_to_user_id,
                   rc.floor AS reply_to_floor,
                   ru.nick_name AS reply_to_nick_name,
                   c.content, c.attachments AS attachments_json, c.create_time
              FROM forum_comment c
              JOIN `sys_user` u
                ON u.user_id = c.user_id
              LEFT JOIN forum_comment rc
                ON rc.comment_id = c.reply_to_comment_id
              LEFT JOIN `sys_user` ru
                ON ru.user_id = c.reply_to_user_id
             WHERE c.post_id = #{postId}
               AND c.del_flag = '0'
               AND c.root_comment_id IS NULL
               AND u.del_flag = '0'
             ORDER BY c.floor ASC
            """)
    Page<ForumCommentVO> selectCommentPage(Page<?> page, @Param("postId") Long postId);

    /** 一批楼层评论的层内回复（按根分组、时间升序；service 端挂回各楼层） */
    @Select("""
            <script>
            SELECT c.comment_id, c.post_id, c.user_id, u.user_name, u.nick_name, u.avatar,
                   c.floor, c.root_comment_id, c.reply_to_comment_id, c.reply_to_user_id,
                   rc.floor AS reply_to_floor,
                   ru.nick_name AS reply_to_nick_name,
                   c.content, c.attachments AS attachments_json, c.create_time
              FROM forum_comment c
              JOIN `sys_user` u
                ON u.user_id = c.user_id
              LEFT JOIN forum_comment rc
                ON rc.comment_id = c.reply_to_comment_id
              LEFT JOIN `sys_user` ru
                ON ru.user_id = c.reply_to_user_id
             WHERE c.del_flag = '0'
               AND u.del_flag = '0'
               AND c.root_comment_id IN
               <foreach collection="rootIds" item="id" open="(" separator="," close=")">#{id}</foreach>
             ORDER BY c.create_time ASC, c.comment_id ASC
            </script>
            """)
    List<ForumCommentVO> selectRepliesByRootIds(@Param("rootIds") List<Long> rootIds);

    /** 单条评论（发布后回显用） */
    @Select("""
            SELECT c.comment_id, c.post_id, c.user_id, u.user_name, u.nick_name, u.avatar,
                   c.floor, c.root_comment_id, c.reply_to_comment_id, c.reply_to_user_id,
                   rc.floor AS reply_to_floor,
                   ru.nick_name AS reply_to_nick_name,
                   c.content, c.attachments AS attachments_json, c.create_time
              FROM forum_comment c
              JOIN `sys_user` u
                ON u.user_id = c.user_id
              LEFT JOIN forum_comment rc
                ON rc.comment_id = c.reply_to_comment_id
              LEFT JOIN `sys_user` ru
                ON ru.user_id = c.reply_to_user_id
             WHERE c.comment_id = #{commentId}
               AND c.del_flag = '0'
               AND u.del_flag = '0'
             LIMIT 1
            """)
    ForumCommentVO selectCommentById(@Param("commentId") Long commentId);

    /** 当前最大楼层（调用前必须先执行过帖子行 UPDATE 持锁，避免并发取重；仅顶层评论占楼） */
    @Select("SELECT COALESCE(MAX(floor), 0) FROM forum_comment WHERE post_id = #{postId} AND floor IS NOT NULL")
    int selectMaxFloor(@Param("postId") Long postId);

    /** 逻辑删除单条评论 */
    @Update("""
            UPDATE forum_comment
               SET del_flag = '2', update_time = CURRENT_TIMESTAMP(3)
             WHERE comment_id = #{commentId}
               AND del_flag = '0'
            """)
    int markDeleted(@Param("commentId") Long commentId);

    /** 删楼层时级联逻辑删除其下全部层内回复 */
    @Update("""
            UPDATE forum_comment
               SET del_flag = '2', update_time = CURRENT_TIMESTAMP(3)
             WHERE root_comment_id = #{rootCommentId}
               AND del_flag = '0'
            """)
    int markDeletedByRoot(@Param("rootCommentId") Long rootCommentId);

}
