package com.lxq.cloud.module.im.collab.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.collab.entity.ImGroupVoteBallot;
import com.lxq.cloud.module.im.collab.vo.ImVoterVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * IM 群投票票据 Mapper。
 *
 * @author lxq
 */
public interface ImGroupVoteBallotMapper extends BaseMapper<ImGroupVoteBallot>
{
    /** 各选项的投票人名单（展示名优先群昵称；供结果统计展开"谁投了这一项"）。 */
    @Select("""
            SELECT b.option_id,
                   b.user_id,
                   s.user_id IS NOT NULL AS federated,
                   COALESCE(s.avatar_url, u.avatar) AS avatar,
                   COALESCE(NULLIF(m.group_nickname, ''), NULLIF(s.display_name, ''),
                            NULLIF(u.nick_name, ''), u.user_name) AS display_name
              FROM im_group_vote_ballot b
              JOIN im_group_vote_option o ON o.id = b.option_id
              JOIN im_group_vote v ON v.id = b.vote_id
              LEFT JOIN `sys_user` u ON u.user_id = b.user_id
              LEFT JOIN im_federation_shadow_user s ON s.user_id = b.user_id
              LEFT JOIN im_group_member m
                ON m.group_id = v.group_id
               AND m.user_id = b.user_id
               AND m.status = '0'
             WHERE b.vote_id = #{voteId}
             ORDER BY b.option_id ASC, b.create_time ASC, b.id ASC
            """)
    List<ImVoterVO> selectVoteVoters(@Param("voteId") Long voteId);

    /** 清空本人在该投票下的全部票据（改票=整删重插）。 */
    @org.apache.ibatis.annotations.Delete("""
            DELETE FROM im_group_vote_ballot
             WHERE vote_id = #{voteId}
               AND user_id = #{userId}
            """)
    int deleteMyBallots(@Param("voteId") Long voteId, @Param("userId") Long userId);
}
