package com.lxq.cloud.module.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.forum.entity.ForumPost;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;
import java.util.List;

/**
 * 论坛帖子 Mapper。
 *
 * <p>作者昵称/头像与 IM 模块同款：JOIN `sys_user`（2026-09-10 库合并后同库），不建外键。
 *
 * @author lxq
 */
public interface ForumPostMapper extends BaseMapper<ForumPost>
{
    String POST_FILTERS = """
             WHERE u.del_flag = '0'
               <if test="!includeDeleted">AND p.del_flag = '0'</if>
               <if test="userId != null">AND p.user_id = #{userId}</if>
               <if test="kw != null">
                   AND (p.title LIKE CONCAT('%', #{kw}, '%') OR p.content LIKE CONCAT('%', #{kw}, '%'))
               </if>
            """;

    /**
     * 分页查询帖子（浏览全量/我的帖子/后台管理共用：userId 为空查全部，includeDeleted 供后台看已删帖）。
     * kw 匹配标题与完整正文，列表只返回正文前 2000 个字符。
     * 无筛选的公开列表按帖子时间索引顺序扫描，逐一验证作者状态，拿够当前页的可见帖子即停止。
     */
    @Select("""
            <script>
            SELECT p.post_id, p.user_id, u.user_name, u.nick_name, u.avatar,
                   p.title, LEFT(p.content, 2000) AS content, p.attachments AS attachments_json,
                   p.comment_count, p.like_count, p.create_time, p.update_time, p.del_flag
              FROM forum_post p
               <choose>
                   <when test="!includeDeleted and userId == null and kw == null">STRAIGHT_JOIN</when>
                   <otherwise>JOIN</otherwise>
               </choose>
               `sys_user` u ON u.user_id = p.user_id
            """ + POST_FILTERS + """
             ORDER BY p.create_time DESC, p.post_id DESC
             LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ForumPostVO> selectPostPage(@Param("userId") Long userId, @Param("kw") String kw,
            @Param("includeDeleted") boolean includeDeleted, @Param("limit") long limit, @Param("offset") long offset);

    @Select("""
            <script>
            SELECT COUNT(*)
              FROM forum_post p
              JOIN `sys_user` u ON u.user_id = p.user_id
            """ + POST_FILTERS + """
            </script>
            """)
    long countPosts(@Param("userId") Long userId, @Param("kw") String kw,
            @Param("includeDeleted") boolean includeDeleted);

    /** 论坛热度使用已有评论数，同评论数时新帖优先。只返回游客可读的帖子。 */
    @Select("""
            SELECT p.post_id, p.user_id, u.user_name, u.nick_name, u.avatar,
                   p.title, LEFT(p.content, 2000) AS content, p.attachments AS attachments_json,
                   p.comment_count, p.like_count, p.create_time
              FROM forum_post p
              STRAIGHT_JOIN `sys_user` u ON u.user_id = p.user_id
             WHERE p.del_flag = '0' AND u.del_flag = '0'
             ORDER BY p.comment_count DESC, p.create_time DESC, p.post_id DESC
             LIMIT 10
            """)
    List<ForumPostVO> selectHotPosts();

    /** 帖子详情（不存在或已删除返回 null） */
    @Select("""
            SELECT p.post_id, p.user_id, u.user_name, u.nick_name, u.avatar,
                   p.title, p.content, p.attachments AS attachments_json,
                   p.comment_count, p.like_count, p.create_time
              FROM forum_post p
              JOIN `sys_user` u
                ON u.user_id = p.user_id
             WHERE p.post_id = #{postId}
               AND p.del_flag = '0'
               AND u.del_flag = '0'
             LIMIT 1
            """)
    ForumPostVO selectPostDetail(@Param("postId") Long postId);

    /** 后台帖子详情：含已删帖，作者被删仍可见（LEFT JOIN） */
    @Select("""
            SELECT p.post_id, p.user_id, u.user_name, u.nick_name, u.avatar,
                   p.title, p.content, p.attachments AS attachments_json,
                   p.comment_count, p.like_count, p.create_time, p.update_time, p.del_flag
              FROM forum_post p
              LEFT JOIN `sys_user` u
                ON u.user_id = p.user_id
             WHERE p.post_id = #{postId}
             LIMIT 1
            """)
    ForumPostVO selectAdminPostDetail(@Param("postId") Long postId);

    /** 评论链路只需验证帖子存在且未删除。 */
    @Select("SELECT EXISTS(SELECT 1 FROM forum_post WHERE post_id = #{postId} AND del_flag = '0')")
    boolean existsActivePost(@Param("postId") Long postId);

    /** 逻辑删除帖子 */
    @Update("""
            UPDATE forum_post
               SET del_flag = '2', update_time = CURRENT_TIMESTAMP(3)
             WHERE post_id = #{postId}
               AND del_flag = '0'
            """)
    int markDeleted(@Param("postId") Long postId);

    /**
     * 评论计数增减，删除整个楼层时一次扣除楼层和实际删除的回复数。
     * 先于评论插入执行时，UPDATE 会在帖子行上持锁，串行化同帖并发评论的楼层分配。
     */
    @Update("""
            UPDATE forum_post
               SET comment_count = GREATEST(CAST(comment_count AS SIGNED) + #{delta}, 0),
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE post_id = #{postId}
               AND del_flag = '0'
            """)
    int changeCommentCount(@Param("postId") Long postId, @Param("delta") int delta);

    /** 重复点赞由主键忽略，返回实际新增条数 */
    @Insert("INSERT IGNORE INTO forum_post_like (post_id, user_id) VALUES (#{postId}, #{userId})")
    int insertLike(@Param("postId") Long postId, @Param("userId") Long userId);

    @Delete("DELETE FROM forum_post_like WHERE post_id = #{postId} AND user_id = #{userId}")
    int deleteLike(@Param("postId") Long postId, @Param("userId") Long userId);

    /** 点赞不算修改帖子，更新时间保持不变 */
    @Update("""
            UPDATE forum_post
               SET like_count = GREATEST(CAST(like_count AS SIGNED) + #{delta}, 0), update_time = update_time
             WHERE post_id = #{postId}
               AND del_flag = '0'
            """)
    int changeLikeCount(@Param("postId") Long postId, @Param("delta") int delta);

    @Select("SELECT like_count FROM forum_post WHERE post_id = #{postId} AND del_flag = '0'")
    Integer selectLikeCount(@Param("postId") Long postId);

    @Select("""
            <script>
            SELECT post_id FROM forum_post_like
             WHERE user_id = #{userId}
               AND post_id IN <foreach collection="postIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<Long> selectLikedPostIds(@Param("userId") Long userId, @Param("postIds") Collection<Long> postIds);
}
