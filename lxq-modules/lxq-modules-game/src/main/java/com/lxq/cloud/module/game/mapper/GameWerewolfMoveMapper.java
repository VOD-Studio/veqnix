package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameWerewolfMove;
import com.lxq.cloud.module.game.vo.WerewolfMoveVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 狼人杀动作审计 Mapper。
 *
 * @author lxq
 */
public interface GameWerewolfMoveMapper extends BaseMapper<GameWerewolfMove>
{
    @Select("""
            SELECT m.id, m.room_id, m.day_no, m.move_no, m.seat_no, m.user_id, m.action,
                   m.detail_json, m.auto_flag, m.create_time
              FROM game_werewolf_move m
             WHERE m.room_id = #{roomId}
             ORDER BY m.move_no
            """)
    List<WerewolfMoveVO> selectByRoomAsc(@Param("roomId") Long roomId);
}
