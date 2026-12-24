package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameInvite;
import com.lxq.cloud.module.game.vo.WerewolfInviteVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 狼人杀邀请 Mapper（复用 game_invite 表的 werewolf 专属查询；一间房可并存多个 PENDING,
 * 与斗地主/牛马杀/红中麻将同语义,独立查询不共用 GameInviteMapper）。
 *
 * @author lxq
 */
public interface WerewolfInviteMapper extends BaseMapper<GameInvite>
{
    /** 我的待响应狼人杀邀请（未过期；seated_count 供前端显示"n/板子人数"） */
    @Select("""
            SELECT i.id, i.inviter_id, i.room_id, i.game_type, i.status, i.expire_time, i.create_time,
                   r.room_no, r.player_count,
                   (SELECT COUNT(*) FROM game_werewolf_seat s WHERE s.room_id = r.id) AS seated_count,
                   u.nick_name AS inviter_nick_name, u.avatar AS inviter_avatar
              FROM game_invite i
              JOIN game_werewolf_room r ON r.id = i.room_id
              LEFT JOIN `sys_user` u ON u.user_id = i.inviter_id
             WHERE i.invitee_id = #{userId}
               AND i.game_type = 'werewolf'
               AND i.status = 'PENDING'
               AND i.expire_time > CURRENT_TIMESTAMP(3)
             ORDER BY i.create_time DESC
            """)
    List<WerewolfInviteVO> selectWerewolfPendingByInvitee(@Param("userId") Long userId);

    /** 房间内对某人的待响应邀请（防重复邀请） */
    @Select("""
            SELECT id
              FROM game_invite
             WHERE room_id = #{roomId} AND invitee_id = #{inviteeId}
               AND status = 'PENDING' AND game_type = 'werewolf'
             LIMIT 1
            """)
    Long selectPendingId(@Param("roomId") Long roomId, @Param("inviteeId") Long inviteeId);

    /** 房间全部待响应狼人杀邀请置 CANCELED（取消房间/开局时） */
    @Update("""
            UPDATE game_invite
               SET status = 'CANCELED', update_time = CURRENT_TIMESTAMP(3)
             WHERE room_id = #{roomId}
               AND status = 'PENDING'
               AND game_type = 'werewolf'
            """)
    int cancelPendingByRoom(@Param("roomId") Long roomId);

    /** 房间全部待响应邀请的受邀人（取消前快照推送目标） */
    @Select("""
            SELECT invitee_id
              FROM game_invite
             WHERE room_id = #{roomId} AND status = 'PENDING' AND game_type = 'werewolf'
            """)
    List<Long> selectPendingInviteeIds(@Param("roomId") Long roomId);

    /** 校验受邀人是可用账号（del_flag=0 且 status=0；不可用返回 null） */
    @Select("""
            SELECT u.user_id
              FROM `sys_user` u
             WHERE u.user_id = #{userId}
               AND u.del_flag = '0'
               AND u.status = '0'
             LIMIT 1
            """)
    Long selectAvailableUserId(@Param("userId") Long userId);
}
