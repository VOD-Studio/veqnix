package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameDdzRoom;
import com.lxq.cloud.module.game.vo.DdzAdminRecordVO;
import com.lxq.cloud.module.game.vo.DdzRoomItemVO;
import com.lxq.cloud.module.game.vo.GameMatchVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 斗地主房间 Mapper。
 *
 * <p>并发双保险（与 game_room 同款约定）：服务端条带锁串行化同房间动作，
 * 条件 UPDATE（WHERE status=? AND current_seat=? AND move_count=?）保证动作原子推进——
 * 超时定时器与用户动作竞争时只有一方 affected=1。纯文本块不解析 XML，&lt; 直接写。
 *
 * @author lxq
 */
public interface GameDdzRoomMapper extends BaseMapper<GameDdzRoom>
{
    /**
     * 动作推进（BID/PLAY/PASS 之后）：下一动作座位 + 新截止时间。
     * expectedStatus=BIDDING（叫分）或 PLAYING（出牌）。
     */
    @Update("""
            UPDATE game_ddz_room
               SET current_seat = #{nextSeat},
                   deadline = #{deadline},
                   move_count = #{nextMoveCount},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = #{status}
               AND current_seat = #{expectedSeat}
               AND move_count = #{expectedMoveCount}
            """)
    int advanceAction(@Param("roomId") Long roomId, @Param("status") String status,
            @Param("expectedSeat") int expectedSeat, @Param("expectedMoveCount") int expectedMoveCount,
            @Param("nextSeat") int nextSeat, @Param("deadline") LocalDateTime deadline,
            @Param("nextMoveCount") int nextMoveCount);

    /**
     * 发牌开局（首次 WAITING→BIDDING；全不叫重发 BIDDING→BIDDING）：
     * 重置终局字段，随机先叫座位，登记 deadline。
     */
    @Update("""
            UPDATE game_ddz_room
               SET status = 'BIDDING',
                   round_no = #{roundNo},
                   current_seat = #{firstSeat},
                   deadline = #{deadline},
                   move_count = #{nextMoveCount},
                   landlord_seat = NULL,
                   bid_score = NULL,
                   multiplier = NULL,
                   spring_flag = 0,
                   result = NULL,
                   start_time = COALESCE(start_time, #{startTime}),
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = #{expectedStatus}
               AND move_count = #{expectedMoveCount}
            """)
    int startBidding(@Param("roomId") Long roomId, @Param("expectedStatus") String expectedStatus,
            @Param("expectedMoveCount") int expectedMoveCount,
            @Param("roundNo") int roundNo, @Param("firstSeat") int firstSeat,
            @Param("deadline") LocalDateTime deadline, @Param("nextMoveCount") int nextMoveCount,
            @Param("startTime") LocalDateTime startTime);

    /** 叫分结束进入出牌轮（BIDDING→PLAYING）：落定地主/叫分，地主先出 */
    @Update("""
            UPDATE game_ddz_room
               SET status = 'PLAYING',
                   landlord_seat = #{landlordSeat},
                   bid_score = #{bidScore},
                   current_seat = #{landlordSeat},
                   deadline = #{deadline},
                   move_count = #{nextMoveCount},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = 'BIDDING'
               AND current_seat = #{expectedSeat}
               AND move_count = #{expectedMoveCount}
            """)
    int startPlaying(@Param("roomId") Long roomId, @Param("expectedSeat") int expectedSeat,
            @Param("expectedMoveCount") int expectedMoveCount, @Param("landlordSeat") int landlordSeat,
            @Param("bidScore") int bidScore, @Param("deadline") LocalDateTime deadline,
            @Param("nextMoveCount") int nextMoveCount);

    /** 结算固化（PLAYING→SETTLED；认输路径不受当前座位约束） */
    @Update("""
            UPDATE game_ddz_room
               SET status = 'SETTLED',
                   result = #{result},
                   multiplier = #{multiplier},
                   spring_flag = #{springFlag},
                   end_time = #{endTime},
                   current_seat = NULL,
                   deadline = NULL,
                   move_count = #{nextMoveCount},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = 'PLAYING'
               AND move_count = #{expectedMoveCount}
            """)
    int settleRoom(@Param("roomId") Long roomId, @Param("expectedMoveCount") int expectedMoveCount,
            @Param("result") String result, @Param("multiplier") int multiplier,
            @Param("springFlag") int springFlag, @Param("endTime") LocalDateTime endTime,
            @Param("nextMoveCount") int nextMoveCount);

    /** 叫分期整房流局（成员退出；不计战绩） */
    @Update("""
            UPDATE game_ddz_room
               SET status = 'ABORTED',
                   end_time = #{endTime},
                   current_seat = NULL,
                   deadline = NULL,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = 'BIDDING'
            """)
    int abortFromBidding(@Param("roomId") Long roomId, @Param("endTime") LocalDateTime endTime);

    /** 惰性过期：长期未开局的房间（创建超 cutoff 仍 WAITING）置 EXPIRED */
    @Update("""
            UPDATE game_ddz_room
               SET status = 'EXPIRED', update_time = CURRENT_TIMESTAMP(3)
             WHERE status = 'WAITING'
               AND create_time < #{cutoff}
            """)
    int expireStaleRooms(@Param("cutoff") LocalDateTime cutoff);

    /** 大厅开放房间（WAITING 且未满员，最新 20 间；seats 由 service 批量装配） */
    @Select("""
            SELECT r.id AS room_id, r.room_no, r.access_mode, r.match_rounds, r.match_round, r.player_mode, r.status, r.round_no, r.create_time
              FROM game_ddz_room r
             WHERE r.status = 'WAITING'
               AND (SELECT COUNT(*) FROM game_ddz_seat s WHERE s.room_id = r.id) < r.player_mode
            """ + GameRoomAccessMapper.VISIBLE + """
             ORDER BY r.create_time DESC
             LIMIT 20
            """)
    List<DdzRoomItemVO> selectOpenRooms(@Param("userId") Long userId);

    /** 我参与的未结束房间（大厅"进行中"）。
     *  ⚠️ DISTINCT 查询的 ORDER BY 列必须在 SELECT 列表内（生产 MySQL 8.4 严格模式 error 3065） */
    @Select("""
            SELECT DISTINCT r.id AS room_id, r.room_no, r.access_mode, r.match_rounds, r.match_round, r.player_mode, r.status, r.result,
                   r.multiplier, r.round_no, r.landlord_seat, r.start_time, r.end_time, r.create_time
              FROM game_ddz_room r
              JOIN game_ddz_seat s ON s.room_id = r.id
             WHERE s.user_id = #{userId}
               AND r.status IN ('WAITING', 'BIDDING', 'PLAYING')
             ORDER BY r.create_time DESC
            """)
    List<DdzRoomItemVO> selectActiveByUser(@Param("userId") Long userId);

    /** 我的历史对局（已结算，按结束时间倒序分页） */
    @Select("""
            SELECT DISTINCT r.id AS room_id, r.room_no, r.access_mode, r.match_rounds, r.match_round, r.player_mode, r.status, r.result,
                   r.multiplier, r.round_no, r.landlord_seat, r.start_time, r.end_time, r.create_time
              FROM game_ddz_room r
              JOIN game_ddz_seat s ON s.room_id = r.id
             WHERE s.user_id = #{userId}
               AND r.status = 'SETTLED'
             ORDER BY r.end_time DESC, r.id DESC
            """)
    Page<DdzRoomItemVO> selectHistoryPage(Page<?> page, @Param("userId") Long userId);

    /** 我参与的未结束房间数（防刷房上限） */
    @Select("""
            SELECT COUNT(DISTINCT s.room_id)
              FROM game_ddz_seat s
              JOIN game_ddz_room r ON r.id = s.room_id
             WHERE s.user_id = #{userId}
               AND r.status IN ('WAITING', 'BIDDING', 'PLAYING')
            """)
    long countActiveByUser(@Param("userId") Long userId);

    /** 服务器重启恢复扫描：进行中（BIDDING/PLAYING）的斗地主房间（重挂超时定时器） */
    @Select("""
            SELECT id, status, current_seat, deadline, move_count
              FROM game_ddz_room
             WHERE status IN ('BIDDING', 'PLAYING')
            """)
    List<GameDdzRoom> selectRunningRooms();

    /** 后台对局记录分页（全部状态；筛选：状态/结果/玩家关键词/人数/时间范围） */
    @Select("""
            <script>
            SELECT r.id AS room_id, r.room_no, r.access_mode, r.player_mode, r.status, r.result,
                   r.multiplier, r.spring_flag, r.round_no, r.move_count,
                   r.start_time, r.end_time, r.create_time
              FROM game_ddz_room r
             WHERE 1 = 1
               <if test="status != null and status != ''">AND r.status = #{status}</if>
               <if test="result != null and result != ''">AND r.result = #{result}</if>
               <if test="playerMode != null">AND r.player_mode = #{playerMode}</if>
               <if test="playerKeyword != null and playerKeyword != ''">
                 AND EXISTS (SELECT 1 FROM game_ddz_seat s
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
    Page<DdzAdminRecordVO> selectRecordPage(Page<?> page, @Param("status") String status,
            @Param("result") String result, @Param("playerKeyword") String playerKeyword,
            @Param("playerMode") Integer playerMode, @Param("beginTime") LocalDateTime beginTime,
            @Param("endTime") LocalDateTime endTime);

    /** 同一桌下一局的房间 */
    @Select("""
            SELECT id FROM game_ddz_room
             WHERE match_id = #{matchId} AND match_round = #{round} + 1
            """)
    Long selectNextRoundRoomId(@Param("matchId") Long matchId, @Param("round") int round);

    /** 同一桌截至某一局的累计得分（未结算的局没有得分，按 0 计） */
    @Select("""
            SELECT s.seat_no, COALESCE(SUM(s.score), 0) AS score
              FROM game_ddz_room r
              JOIN game_ddz_seat s ON s.room_id = r.id
             WHERE r.match_id = #{matchId} AND r.match_round <= #{round}
             GROUP BY s.seat_no
             ORDER BY s.seat_no
            """)
    List<GameMatchVO.Score> selectMatchScores(@Param("matchId") Long matchId, @Param("round") int round);
}
