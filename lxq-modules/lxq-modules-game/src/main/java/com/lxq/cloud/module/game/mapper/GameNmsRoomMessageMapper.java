package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameNmsRoomMessage;
import com.lxq.cloud.module.game.vo.NmsRoomMessageVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 牛马杀房间聊天 Mapper（LEFT JOIN：终局后查看者也可能非成员，无成员校验）。
 *
 * @author lxq
 */
public interface GameNmsRoomMessageMapper extends BaseMapper<GameNmsRoomMessage>
{
    @Select("""
            SELECT m.id, m.room_id, m.sender_id, m.content, m.create_time,
                   COALESCE(u.nick_name, u.user_name, CONCAT('玩家', m.sender_id)) AS sender_nick_name,
                   u.avatar AS sender_avatar
              FROM game_nms_room_message m
              LEFT JOIN `sys_user` u ON u.user_id = m.sender_id
             WHERE m.room_id = #{roomId}
             ORDER BY m.id DESC
            """)
    Page<NmsRoomMessageVO> selectRoomPage(Page<?> page, @Param("roomId") Long roomId);
}
