package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameMove;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 落子记录 Mapper。
 *
 * @author lxq
 */
public interface GameMoveMapper extends BaseMapper<GameMove>
{
    /** 房间内全部落子按步数升序（回放与棋盘重放的事实来源） */
    @Select("""
            SELECT id, room_id, player_id, color, x, y, move_no, create_time
              FROM game_move
             WHERE room_id = #{roomId}
             ORDER BY move_no ASC
            """)
    List<GameMove> selectByRoomAsc(@Param("roomId") Long roomId);

    /** 批量查询列表棋盘重放所需的落子数据。 */
    @Select("""
            <script>
            SELECT room_id, color, x, y
              FROM game_move
             WHERE room_id IN
               <foreach collection="roomIds" item="roomId" open="(" separator="," close=")">
                   #{roomId}
               </foreach>
             ORDER BY room_id, move_no
            </script>
            """)
    List<GameMove> selectBoardMovesByRooms(@Param("roomIds") List<Long> roomIds);
}
