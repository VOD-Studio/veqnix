package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameMahjongRoom;
import com.lxq.cloud.module.game.vo.GameMatchVO;
import com.lxq.cloud.module.game.vo.MahjongAdminRecordVO;
import com.lxq.cloud.module.game.vo.MahjongRoomItemVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 红中麻将房间 Mapper。
 *
 * <p>并发双保险（与斗地主/牛马杀同款约定）：房间条带锁串行化同房间动作，条件 UPDATE
 * （WHERE status=? AND state_version=?）保证动作原子推进——超时定时器/机器人/用户动作
 * 竞争时只有一方 affected=1。纯文本块不解析 XML，&lt; 直接写。
 *
 * @author lxq
 */
public interface GameMahjongRoomMapper extends BaseMapper<GameMahjongRoom>
{
    /**
     * 动作路径固化：快照/阶段/座位/deadline/版本一次推进（唯一写入口）。
     */
    @Update("""
            UPDATE game_mahjong_room
               SET status = #{status},
                   turn_no = #{turnNo},
                   phase = #{phase},
                   current_seat = #{currentSeat},
                   deadline = #{deadline},
                   state_version = #{expectedVersion} + 1,
                   state_json = #{stateJson},
                   move_count = #{moveCount},
                   result = COALESCE(#{result}, result),
                   winner_seat = COALESCE(#{winnerSeat}, winner_seat),
                   end_time = COALESCE(#{endTime}, end_time),
                   start_time = COALESCE(start_time, #{startTime}),
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = #{expectedStatus}
               AND state_version = #{expectedVersion}
            """)
    int commitState(@Param("roomId") Long roomId,
            @Param("expectedStatus") String expectedStatus,
            @Param("expectedVersion") int expectedVersion,
            @Param("status") String status,
            @Param("turnNo") int turnNo,
            @Param("phase") String phase,
            @Param("currentSeat") Integer currentSeat,
            @Param("deadline") LocalDateTime deadline,
            @Param("stateJson") String stateJson,
            @Param("moveCount") int moveCount,
            @Param("result") String result,
            @Param("winnerSeat") Integer winnerSeat,
            @Param("endTime") LocalDateTime endTime,
            @Param("startTime") LocalDateTime startTime);

    /** 结算固化（PLAYING→SETTLED）：result/winner_seat/end_time（快照另行 commitState 写入） */
    @Update("""
            UPDATE game_mahjong_room
               SET status = 'SETTLED',
                   result = #{result},
                   winner_seat = #{winnerSeat},
                   end_time = #{endTime},
                   current_seat = NULL,
                   deadline = NULL,
                   phase = NULL,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = #{expectedStatus}
               AND state_version = #{expectedVersion}
            """)
    int settleRoom(@Param("roomId") Long roomId,
            @Param("expectedStatus") String expectedStatus,
            @Param("expectedVersion") int expectedVersion,
            @Param("result") String result,
            @Param("winnerSeat") Integer winnerSeat,
            @Param("endTime") LocalDateTime endTime);

    /** 大厅开放房间（WAITING 且未满 4 人，最新 20 间；seats 由 service 批量装配） */
    @Select("""
            SELECT r.id AS room_id, r.room_no, r.access_mode, r.match_rounds, r.match_round, r.status, r.include_honors, r.turn_no, r.rule_json, r.create_time
              FROM game_mahjong_room r
             WHERE r.status = 'WAITING'
               AND (SELECT COUNT(*) FROM game_mahjong_seat s WHERE s.room_id = r.id) < 4
            """ + GameRoomAccessMapper.VISIBLE + """
             ORDER BY r.create_time DESC
             LIMIT 20
            """)
    List<MahjongRoomItemVO> selectOpenRooms(@Param("userId") Long userId);

    /** 我参与的未结束房间（大厅"进行中"）。
     *  ⚠️ DISTINCT 查询的 ORDER BY 列必须在 SELECT 列表内（生产 MySQL 8.4 严格模式 error 3065） */
    @Select("""
            SELECT DISTINCT r.id AS room_id, r.room_no, r.access_mode, r.match_rounds, r.match_round, r.status, r.include_honors, r.turn_no, r.rule_json,
                   r.result, r.winner_seat, r.start_time, r.end_time, r.create_time
              FROM game_mahjong_room r
              JOIN game_mahjong_seat s ON s.room_id = r.id
             WHERE s.user_id = #{userId}
               AND r.status IN ('WAITING', 'PLAYING')
             ORDER BY r.create_time DESC
            """)
    List<MahjongRoomItemVO> selectActiveByUser(@Param("userId") Long userId);

    /** 我的历史对局（已结算，按结束时间倒序分页） */
    @Select("""
            SELECT DISTINCT r.id AS room_id, r.room_no, r.access_mode, r.match_rounds, r.match_round, r.status, r.include_honors, r.turn_no, r.rule_json,
                   r.result, r.winner_seat, r.start_time, r.end_time, r.create_time
              FROM game_mahjong_room r
              JOIN game_mahjong_seat s ON s.room_id = r.id
             WHERE s.user_id = #{userId}
               AND r.status = 'SETTLED'
             ORDER BY r.end_time DESC, r.id DESC
            """)
    Page<MahjongRoomItemVO> selectHistoryPage(Page<?> page, @Param("userId") Long userId);

    /** 我参与的未结束房间数（防刷房上限） */
    @Select("""
            SELECT COUNT(DISTINCT s.room_id)
              FROM game_mahjong_seat s
              JOIN game_mahjong_room r ON r.id = s.room_id
             WHERE s.user_id = #{userId}
               AND r.status IN ('WAITING', 'PLAYING')
            """)
    long countActiveByUser(@Param("userId") Long userId);

    /** 服务器重启恢复扫描：进行中（PLAYING）的麻将房间（重挂超时定时器） */
    @Select("""
            SELECT id, status, current_seat, deadline, state_version, move_count
              FROM game_mahjong_room
             WHERE status = 'PLAYING'
            """)
    List<GameMahjongRoom> selectRunningRooms();

    /** 惰性过期：长期未开局的房间（创建超 cutoff 仍 WAITING）置 EXPIRED */
    @Update("""
            UPDATE game_mahjong_room
               SET status = 'EXPIRED', update_time = CURRENT_TIMESTAMP(3)
             WHERE status = 'WAITING'
               AND create_time < #{cutoff}
            """)
    int expireStaleRooms(@Param("cutoff") LocalDateTime cutoff);

    /** 后台对局记录分页（全部状态；筛选：状态/结果/是否含字牌/玩家关键词/时间范围） */
    @Select("""
            <script>
            SELECT r.id AS room_id, r.room_no, r.access_mode, r.status, r.result, r.winner_seat, r.include_honors,
                   r.turn_no, r.move_count, r.start_time, r.end_time, r.create_time
              FROM game_mahjong_room r
             WHERE 1 = 1
               <if test="status != null and status != ''">AND r.status = #{status}</if>
               <if test="result != null and result != ''">AND r.result = #{result}</if>
               <if test="includeHonors != null">AND r.include_honors = #{includeHonors}</if>
               <if test="playerKeyword != null and playerKeyword != ''">
                 AND EXISTS (SELECT 1 FROM game_mahjong_seat s
                        JOIN `sys_user` u ON u.user_id = s.user_id
                       WHERE s.room_id = r.id
                         AND (u.nick_name LIKE CONCAT('%', #{playerKeyword}, '%')
                           OR u.user_name LIKE CONCAT('%', #{playerKeyword}, '%')))
               </if>
               <if test="beginTime != null">AND r.create_time &gt;= #{beginTime}</if>
               <if test="endTime != null">AND r.create_time &lt;= #{endTime}</if>
             ORDER BY r.create_time DESC, r.id DESC
            </script>
            """)
    Page<MahjongAdminRecordVO> selectRecordPage(Page<?> page, @Param("status") String status,
            @Param("result") String result, @Param("includeHonors") Integer includeHonors,
            @Param("playerKeyword") String playerKeyword, @Param("beginTime") LocalDateTime beginTime,
            @Param("endTime") LocalDateTime endTime);

    /** 同一桌下一局的房间 */
    @Select("""
            SELECT id FROM game_mahjong_room
             WHERE match_id = #{matchId} AND match_round = #{round} + 1
            """)
    Long selectNextRoundRoomId(@Param("matchId") Long matchId, @Param("round") int round);

    /** 同一桌截至某一局的累计得分（未结算的局没有得分，按 0 计） */
    @Select("""
            SELECT s.seat_no, COALESCE(SUM(s.score), 0) AS score
              FROM game_mahjong_room r
              JOIN game_mahjong_seat s ON s.room_id = r.id
             WHERE r.match_id = #{matchId} AND r.match_round <= #{round}
             GROUP BY s.seat_no
             ORDER BY s.seat_no
            """)
    List<GameMatchVO.Score> selectMatchScores(@Param("matchId") Long matchId, @Param("round") int round);
}
