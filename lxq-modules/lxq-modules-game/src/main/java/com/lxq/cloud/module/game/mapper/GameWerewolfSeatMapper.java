package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameWerewolfSeat;
import com.lxq.cloud.module.game.vo.WerewolfSeatVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 狼人杀座位 Mapper（身份列不在查询里——进行中身份只活在 state_json,由 ViewBuilder 脱敏）。
 *
 * @author lxq
 */
public interface GameWerewolfSeatMapper extends BaseMapper<GameWerewolfSeat>
{
    default LambdaQueryWrapper<GameWerewolfSeat> seatQuery(Long roomId, Long userId)
    {
        LambdaQueryWrapper<GameWerewolfSeat> wrapper = new LambdaQueryWrapper<GameWerewolfSeat>()
                .eq(GameWerewolfSeat::getRoomId, roomId);
        if (userId != null)
        {
            wrapper.eq(GameWerewolfSeat::getUserId, userId);
        }
        return wrapper;
    }

    /** 房间成员（带昵称头像；机器人昵称由服务层覆写） */
    @Select("""
            SELECT s.room_id, s.seat_no, s.user_id, s.is_bot, s.ready, s.is_winner,
                   s.rematch, s.create_time,
                   u.nick_name, u.user_name, u.avatar
              FROM game_werewolf_seat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.room_id = #{roomId}
             ORDER BY s.seat_no
            """)
    List<WerewolfSeatVO> selectSeatsWithUser(@Param("roomId") Long roomId);

    /** 批量装配多个房间的成员（大厅卡片） */
    @Select("""
            <script>
            SELECT s.room_id, s.seat_no, s.user_id, s.is_bot, s.ready, s.is_winner,
                   u.nick_name, u.user_name, u.avatar
              FROM game_werewolf_seat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.room_id IN
               <foreach collection="roomIds" item="rid" open="(" separator="," close=")">#{rid}</foreach>
             ORDER BY s.seat_no
            </script>
            """)
    List<WerewolfSeatVO> selectSeatsWithUserBatch(@Param("roomIds") List<Long> roomIds);
}
