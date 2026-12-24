package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameDdzSeat;
import com.lxq.cloud.module.game.vo.DdzSeatVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 斗地主座位 Mapper（JOIN sys_user 同库不建外键；(room_id,user_id)/(room_id,seat_no) 双唯一兜底并发入座）。
 *
 * @author lxq
 */
public interface GameDdzSeatMapper extends BaseMapper<GameDdzSeat>
{
    /** 房间座位（含玩家昵称/头像，按座位号升序；快照/列表/详情通用） */
    @Select("""
            SELECT s.room_id, s.seat_no, s.user_id, s.role, s.bid_score, s.is_winner, s.rematch,
                   u.user_name, u.nick_name, u.avatar
              FROM game_ddz_seat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.room_id = #{roomId}
             ORDER BY s.seat_no ASC
            """)
    List<DdzSeatVO> selectSeatsWithUser(@Param("roomId") Long roomId);

    /** 批量座位（后台/大厅列表装配用） */
    @Select("""
            <script>
            SELECT s.room_id, s.seat_no, s.user_id, s.role, s.bid_score, s.is_winner, s.rematch,
                   u.user_name, u.nick_name, u.avatar
              FROM game_ddz_seat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.room_id IN
               <foreach collection="roomIds" item="id" open="(" separator="," close=")">#{id}</foreach>
             ORDER BY s.room_id, s.seat_no ASC
            </script>
            """)
    List<DdzSeatVO> selectSeatsWithUserBatch(@Param("roomIds") Collection<Long> roomIds);
}
