package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.game.entity.GameNmsSeat;
import com.lxq.cloud.module.game.vo.NmsSeatVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 牛马杀座位 Mapper（LEFT JOIN sys_user：机器人补位为负数虚拟 ID 无平台账号，昵称服务端生成）。
 *
 * @author lxq
 */
public interface GameNmsSeatMapper extends BaseMapper<GameNmsSeat>
{
    default LambdaQueryWrapper<GameNmsSeat> seatQuery(Long roomId, Long userId)
    {
        LambdaQueryWrapper<GameNmsSeat> wrapper = new LambdaQueryWrapper<GameNmsSeat>()
                .eq(GameNmsSeat::getRoomId, roomId);
        if (userId != null)
        {
            wrapper.eq(GameNmsSeat::getUserId, userId);
        }
        return wrapper;
    }

    /** 房间成员（带昵称头像；机器人昵称由 service 覆写） */
    @Select("""
            SELECT s.seat_no, s.user_id, s.is_bot, s.bot_level, s.role, s.alive, s.hp, s.money,
                   s.is_winner, s.rematch, s.create_time,
                   u.nick_name, u.user_name, u.avatar
              FROM game_nms_seat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.room_id = #{roomId}
             ORDER BY s.seat_no
            """)
    List<NmsSeatVO> selectSeatsWithUser(@Param("roomId") Long roomId);

    /** 批量装配多个房间的成员（大厅卡片） */
    @Select("""
            <script>
            SELECT s.room_id, s.seat_no, s.user_id, s.is_bot, s.role, s.alive,
                   u.nick_name, u.user_name, u.avatar
              FROM game_nms_seat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.room_id IN
               <foreach collection="roomIds" item="rid" open="(" separator="," close=")">#{rid}</foreach>
             ORDER BY s.seat_no
            </script>
            """)
    List<NmsSeatVO> selectSeatsWithUserBatch(@Param("roomIds") List<Long> roomIds);
}
