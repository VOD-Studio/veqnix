package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameInvite;
import com.lxq.cloud.module.game.vo.GameInviteVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 对战邀请 Mapper。
 *
 * <p>受邀人昵称/头像 JOIN sys_user（同库不建外键，与 forum/im 同款）。
 *
 * @author lxq
 */
public interface GameInviteMapper extends BaseMapper<GameInvite>
{
    /** 我收到的待响应邀请（未过期；过期项由 expireStaleInvites 先行惰性关闭） */
    @Select("""
            SELECT i.id, i.room_id, r.room_no, i.game_type, i.status, i.expire_time, i.create_time,
                   i.inviter_id, u.user_name AS inviter_user_name, u.nick_name AS inviter_nick_name,
                   u.avatar AS inviter_avatar
              FROM game_invite i
              JOIN `sys_user` u ON u.user_id = i.inviter_id
              JOIN game_room r ON r.id = i.room_id
             WHERE i.invitee_id = #{userId}
               AND i.status = 'PENDING'
               AND i.expire_time > CURRENT_TIMESTAMP(3)
             ORDER BY i.create_time DESC
            """)
    List<GameInviteVO> selectPendingByInvitee(@Param("userId") Long userId);

    /** 房间内最新待响应邀请（兼容旧调用方；房间现在允许同时邀请多人） */
    @Select("""
            SELECT id, room_id, game_type, inviter_id, invitee_id, status, expire_time, create_time
              FROM game_invite
             WHERE room_id = #{roomId}
               AND status = 'PENDING'
             ORDER BY id DESC
             LIMIT 1
            """)
    GameInvite selectPendingByRoom(@Param("roomId") Long roomId);

    /** 房间内指定用户的待响应邀请，避免多人邀请时误取其他人的卡片。 */
    @Select("""
            SELECT id, room_id, game_type, inviter_id, invitee_id, status, expire_time, create_time
              FROM game_invite
             WHERE room_id = #{roomId}
               AND invitee_id = #{inviteeId}
               AND status = 'PENDING'
             ORDER BY id DESC
             LIMIT 1
            """)
    GameInvite selectPendingByRoomAndInvitee(@Param("roomId") Long roomId, @Param("inviteeId") Long inviteeId);

    @Select("""
            SELECT COUNT(1) FROM game_invite
             WHERE room_id = #{roomId} AND status = 'PENDING'
            """)
    int countPendingByRoom(@Param("roomId") Long roomId);

    /** 惰性过期：把已过期的 PENDING 置 EXPIRED（被邀人列表/接受前校验都会先调它） */
    @Update("""
            UPDATE game_invite
               SET status = 'EXPIRED', update_time = CURRENT_TIMESTAMP(3)
             WHERE status = 'PENDING'
               AND expire_time <= CURRENT_TIMESTAMP(3)
            """)
    int expireStaleInvites();

    /** 房间关闭时同步关闭待响应邀请 */
    @Update("""
            UPDATE game_invite
               SET status = 'CANCELED', update_time = CURRENT_TIMESTAMP(3)
             WHERE room_id = #{roomId}
               AND status = 'PENDING'
            """)
    int cancelPendingByRoom(@Param("roomId") Long roomId, @Param("now") LocalDateTime now);
}
