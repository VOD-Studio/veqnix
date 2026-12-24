package com.lxq.cloud.module.game.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 房间加入方式的查询条件，四款多人游戏共用。 */
public interface GameRoomAccessMapper
{
    /** 大厅可见条件：公开房间、自己开的房间，以及好友开的好友房。房间别名为 r，当前用户参数为 userId。 */
    String VISIBLE = """
               AND (r.access_mode = 'PUBLIC'
                    OR r.owner_id = #{userId}
                    OR (r.access_mode = 'FRIEND' AND EXISTS (
                        SELECT 1 FROM im_message f WHERE f.sender_id = r.owner_id AND f.receiver_id = #{userId}
                           AND f.msg_type != 7)))
            """;

    /** 平台没有好友关系表，房主给对方发过私聊消息即视为好友。对方单方面发来的消息和游戏邀请卡片（类型 7）不算。 */
    @Select("""
            SELECT EXISTS(SELECT 1 FROM im_message
                           WHERE sender_id = #{ownerId} AND receiver_id = #{userId} AND msg_type != 7)
            """)
    boolean isFriend(@Param("ownerId") Long ownerId, @Param("userId") Long userId);
}
