package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameMahjongMove;
import com.lxq.cloud.module.game.vo.MahjongMoveVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 红中麻将动作审计 Mapper。
 *
 * @author lxq
 */
public interface GameMahjongMoveMapper extends BaseMapper<GameMahjongMove>
{
    @Select("""
            SELECT m.id, m.room_id, m.turn_no, m.move_no, m.seat_no, m.user_id, m.action,
                   m.detail_json, m.auto_flag, m.create_time
              FROM game_mahjong_move m
             WHERE m.room_id = #{roomId}
             ORDER BY m.move_no
            """)
    List<MahjongMoveVO> selectByRoomAsc(@Param("roomId") Long roomId);
}
