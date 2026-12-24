package com.lxq.cloud.module.im.collab.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.vo.ImVoteOptionVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * IM 群投票 Mapper。
 *
 * @author lxq
 */
public interface ImGroupVoteMapper extends BaseMapper<ImGroupVote>
{
    /** 只向跨站对话返回已确认、在全体现有成员入群后发布的投票。 */
    @Select("""
            SELECT v.* FROM im_group_vote v
              JOIN im_federation_poll p ON p.vote_id=v.id
              JOIN im_federation_message fm ON fm.message_id=p.message_id AND fm.group_id=v.group_id
              JOIN im_group_message m ON m.id=p.message_id AND m.group_id=v.group_id
             WHERE v.group_id=#{groupId} AND v.del_flag='0' AND fm.seq IS NOT NULL
               AND m.del_flag='0' AND m.msg_type=11
               AND (#{voteId} IS NULL OR v.id=#{voteId})
               AND p.message_id > (SELECT COALESCE(MAX(join_message_id),0) FROM im_group_member
                                   WHERE group_id=#{groupId} AND status='0')
             ORDER BY v.id DESC LIMIT 8
            """)
    List<ImGroupVote> sharedBotVotes(@Param("groupId") long groupId, @Param("voteId") Long voteId);

    /** 选项票数统计（GROUP BY 后 ORDER BY 列均在 SELECT 列表内，兼容 MySQL 8.4 严格模式）。 */
    @Select("""
            SELECT o.id AS option_id,
                   o.content,
                   o.sort_no,
                   COUNT(b.id) AS ballot_count
              FROM im_group_vote_option o
              LEFT JOIN im_group_vote_ballot b ON b.option_id = o.id
             WHERE o.vote_id = #{voteId}
             GROUP BY o.id, o.content, o.sort_no
             ORDER BY o.sort_no ASC, o.id ASC
            """)
    List<ImVoteOptionVO> selectVoteTally(@Param("voteId") Long voteId);

    /** 去重投票人数（一人在多选下投多票只计一次）。 */
    @Select("""
            SELECT COUNT(DISTINCT user_id)
              FROM im_group_vote_ballot
             WHERE vote_id = #{voteId}
            """)
    int countVoters(@Param("voteId") Long voteId);

    /** 手动或到期截止，同一投票只转换一次状态。 */
    @Update("""
            <script>
            UPDATE im_group_vote
               SET status = 1,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{voteId}
               AND status = 0
               AND del_flag = '0'
               <if test="dueOnly">
                 AND end_time &lt;= CURRENT_TIMESTAMP(3)
               </if>
            </script>
            """)
    int closeVote(@Param("voteId") Long voteId, @Param("dueOnly") boolean dueOnly);

    /** 到点未截止的投票（定时器轮询源）。 */
    @Select("""
            SELECT *
              FROM im_group_vote
             WHERE status = 0
               AND end_time IS NOT NULL
               AND end_time <= CURRENT_TIMESTAMP(3)
               AND del_flag = '0'
             LIMIT 50
            """)
    List<ImGroupVote> selectDueCloses();
}
