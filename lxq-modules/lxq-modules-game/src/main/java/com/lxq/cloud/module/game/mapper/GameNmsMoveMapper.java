package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameNmsMove;
import com.lxq.cloud.module.game.vo.NmsMoveVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 牛马杀动作审计 Mapper。
 *
 * @author lxq
 */
public interface GameNmsMoveMapper extends BaseMapper<GameNmsMove>
{
    @Select("""
            SELECT m.id, m.room_id, m.round_no, m.move_no, m.seat_no, m.user_id, m.action,
                   m.detail_json, m.auto_flag, m.create_time
              FROM game_nms_move m
             WHERE m.room_id = #{roomId}
             ORDER BY m.move_no
            """)
    List<NmsMoveVO> selectByRoomAsc(@Param("roomId") Long roomId);

    @Select("SELECT COALESCE(MAX(move_no), 0) FROM game_nms_move WHERE room_id = #{roomId}")
    int maxMoveNo(@Param("roomId") Long roomId);
}
