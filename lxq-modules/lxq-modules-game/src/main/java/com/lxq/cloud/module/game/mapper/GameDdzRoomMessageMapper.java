package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameDdzRoomMessage;
import com.lxq.cloud.module.game.vo.DdzRoomMessageVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 斗地主房间聊天 Mapper（分页取最新页，service 反转为旧→新，与 game_room_message 同款）。
 *
 * @author lxq
 */
public interface GameDdzRoomMessageMapper extends BaseMapper<GameDdzRoomMessage>
{
    /** 房间消息分页（id 倒序取最新页，JOIN sys_user 带发送者昵称/头像） */
    @Select("""
            SELECT m.id, m.room_id, m.sender_id, m.content, m.create_time,
                   u.nick_name AS sender_nick_name, u.avatar AS sender_avatar
              FROM game_ddz_room_message m
              LEFT JOIN `sys_user` u ON u.user_id = m.sender_id
             WHERE m.room_id = #{roomId}
             ORDER BY m.id DESC
            """)
    Page<DdzRoomMessageVO> selectRoomPage(Page<?> page, @Param("roomId") Long roomId);
}
