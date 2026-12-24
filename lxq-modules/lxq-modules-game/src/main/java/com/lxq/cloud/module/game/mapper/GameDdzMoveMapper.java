package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameDdzMove;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 斗地主动作日志 Mapper（局面重放的事实来源；(room_id,move_no) 唯一键兜底幂等）。
 *
 * @author lxq
 */
public interface GameDdzMoveMapper extends BaseMapper<GameDdzMove>
{
    /** 房间全部动作（按序号升序；重放推导与回放共用） */
    @Select("""
            SELECT id, room_id, round_no, move_no, seat_no, user_id, action, bid_score,
                   cards_json, combo_type, combo_rank, multiplier_after, auto_flag, create_time
              FROM game_ddz_move
             WHERE room_id = #{roomId}
             ORDER BY move_no ASC
            """)
    List<GameDdzMove> selectByRoomAsc(@Param("roomId") Long roomId);
}
