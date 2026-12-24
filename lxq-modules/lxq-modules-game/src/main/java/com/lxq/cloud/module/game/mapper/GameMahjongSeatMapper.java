package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameMahjongSeat;
import com.lxq.cloud.module.game.vo.MahjongSeatVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 红中麻将座位 Mapper。
 *
 * @author lxq
 */
public interface GameMahjongSeatMapper extends BaseMapper<GameMahjongSeat>
{
    default LambdaQueryWrapper<GameMahjongSeat> seatQuery(Long roomId, Long userId)
    {
        LambdaQueryWrapper<GameMahjongSeat> wrapper = new LambdaQueryWrapper<GameMahjongSeat>()
                .eq(GameMahjongSeat::getRoomId, roomId);
        if (userId != null)
        {
            wrapper.eq(GameMahjongSeat::getUserId, userId);
        }
        return wrapper;
    }

    /** 房间成员（带昵称头像；机器人昵称由服务层覆写） */
    @Select("""
            SELECT s.room_id, s.seat_no, s.user_id, s.is_bot, s.ready, s.score, s.fan_total, s.is_winner,
                   s.is_dealer, s.rematch, s.create_time,
                   u.nick_name, u.user_name, u.avatar
              FROM game_mahjong_seat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.room_id = #{roomId}
             ORDER BY s.seat_no
            """)
    List<MahjongSeatVO> selectSeatsWithUser(@Param("roomId") Long roomId);

    /** 批量装配多个房间的成员（大厅卡片） */
    @Select("""
            <script>
            SELECT s.room_id, s.seat_no, s.user_id, s.is_bot, s.ready, s.score, s.is_winner,
                   u.nick_name, u.user_name, u.avatar
              FROM game_mahjong_seat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.room_id IN
               <foreach collection="roomIds" item="rid" open="(" separator="," close=")">#{rid}</foreach>
             ORDER BY s.seat_no
            </script>
            """)
    List<MahjongSeatVO> selectSeatsWithUserBatch(@Param("roomIds") List<Long> roomIds);
}
