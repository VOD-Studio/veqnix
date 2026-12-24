package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameRoomMessage;
import com.lxq.cloud.module.game.vo.GameRoomMessageVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 对局内聊天消息 Mapper（发送者昵称/头像 JOIN sys_user，同库不建外键）。
 *
 * @author lxq
 */
public interface GameRoomMessageMapper extends BaseMapper<GameRoomMessage>
{
    /** 房间消息分页（按 id 倒序取最新页，service 侧反转为旧→新阅读顺序） */
    @Select("""
            SELECT m.id, m.room_id, m.sender_id, m.content, m.create_time,
                   u.user_name AS sender_user_name, u.nick_name AS sender_nick_name, u.avatar AS sender_avatar
              FROM game_room_message m
              JOIN `sys_user` u ON u.user_id = m.sender_id
             WHERE m.room_id = #{roomId}
             ORDER BY m.id DESC
            """)
    Page<GameRoomMessageVO> selectRoomPage(Page<?> page, @Param("roomId") Long roomId);
}
