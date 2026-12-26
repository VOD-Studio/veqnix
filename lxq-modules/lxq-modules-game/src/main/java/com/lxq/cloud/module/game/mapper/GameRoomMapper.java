package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameRoom;
import com.lxq.cloud.module.game.vo.GameRecordDetailVO;
import com.lxq.cloud.module.game.vo.GameRecordVO;
import com.lxq.cloud.module.game.vo.GameRoomVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 对局房间 Mapper。
 *
 * <p>玩家昵称/头像双 JOIN sys_user（black/white 各一次，同库不建外键）。
 * 走子用条件 UPDATE（WHERE status='PLAYING' AND current_turn=…）保证回合原子推进——
 * 双端并发出手时只有一人成功，配合服务端重放棋盘校验构成双保险。
 *
 * @author lxq
 */
public interface GameRoomMapper extends BaseMapper<GameRoom>
{
    /** 房间详情（双方玩家信息齐备；WAITING/INVITING 时白方为 NULL → LEFT JOIN） */
    @Select("""
            SELECT r.id AS room_id, r.room_no, r.game_type, r.status, r.result, r.winner_id,
                   r.board_size, r.current_turn, r.move_count, r.final_board_json AS final_board_json,
                   r.rematch_black, r.rematch_white, r.start_time, r.end_time, r.create_time,
                   r.owner_id, ob.nick_name AS owner_nick_name,
                   r.black_player_id, ub.user_name AS black_user_name, ub.nick_name AS black_nick_name, ub.avatar AS black_avatar,
                   r.white_player_id, uw.user_name AS white_user_name, uw.nick_name AS white_nick_name, uw.avatar AS white_avatar
              FROM game_room r
              LEFT JOIN `sys_user` ob ON ob.user_id = r.owner_id
              LEFT JOIN `sys_user` ub ON ub.user_id = r.black_player_id
              LEFT JOIN `sys_user` uw ON uw.user_id = r.white_player_id
             WHERE r.id = #{roomId}
             LIMIT 1
            """)
    GameRoomVO selectRoomDetail(@Param("roomId") Long roomId);

    /** 我的历史对局（已终局，按结束时间倒序；typeCode 可选过滤） */
    @Select("""
            <script>
            SELECT r.id AS room_id, r.room_no, r.game_type, r.status, r.result, r.winner_id,
                   r.board_size, r.current_turn, r.move_count, r.final_board_json AS final_board_json,
                   r.rematch_black, r.rematch_white, r.start_time, r.end_time, r.create_time,
                   r.owner_id, ob.nick_name AS owner_nick_name,
                   r.black_player_id, ub.user_name AS black_user_name, ub.nick_name AS black_nick_name, ub.avatar AS black_avatar,
                   r.white_player_id, uw.user_name AS white_user_name, uw.nick_name AS white_nick_name, uw.avatar AS white_avatar
              FROM game_room r
              LEFT JOIN `sys_user` ob ON ob.user_id = r.owner_id
              LEFT JOIN `sys_user` ub ON ub.user_id = r.black_player_id
              LEFT JOIN `sys_user` uw ON uw.user_id = r.white_player_id
             WHERE r.status = 'FINISHED'
               AND (r.black_player_id = #{userId} OR r.white_player_id = #{userId})
               <if test="typeCode != null and typeCode != ''">AND r.game_type = #{typeCode}</if>
             ORDER BY r.end_time DESC, r.id DESC
            </script>
            """)
    Page<GameRoomVO> selectHistoryPage(Page<?> page, @Param("userId") Long userId,
            @Param("typeCode") String typeCode);

    /** 我参与的未结束房间（大厅"进行中"展示） */
    @Select("""
            SELECT r.id AS room_id, r.room_no, r.game_type, r.status, r.result, r.winner_id,
                   r.board_size, r.current_turn, r.move_count, r.final_board_json AS final_board_json,
                   r.rematch_black, r.rematch_white, r.start_time, r.end_time, r.create_time,
                   r.owner_id, ob.nick_name AS owner_nick_name,
                   r.black_player_id, ub.user_name AS black_user_name, ub.nick_name AS black_nick_name, ub.avatar AS black_avatar,
                   r.white_player_id, uw.user_name AS white_user_name, uw.nick_name AS white_nick_name, uw.avatar AS white_avatar
              FROM game_room r
              LEFT JOIN `sys_user` ob ON ob.user_id = r.owner_id
              LEFT JOIN `sys_user` ub ON ub.user_id = r.black_player_id
              LEFT JOIN `sys_user` uw ON uw.user_id = r.white_player_id
             WHERE r.status IN ('WAITING', 'INVITING', 'PLAYING')
               AND (r.owner_id = #{userId} OR r.black_player_id = #{userId} OR r.white_player_id = #{userId})
             ORDER BY r.update_time DESC
            """)
    List<GameRoomVO> selectActiveByUser(@Param("userId") Long userId);

    /** 我名下未结束房间数（防刷房上限） */
    @Select("""
            SELECT COUNT(*)
              FROM game_room
             WHERE status IN ('WAITING', 'INVITING', 'PLAYING')
               AND (owner_id = #{userId} OR black_player_id = #{userId} OR white_player_id = #{userId})
            """)
    long countActiveByUser(@Param("userId") Long userId);

    /**
     * 回合条件推进（未终局时的正常落子路径）：
     * WHERE 带 status='PLAYING' AND current_turn=期望颜色——并发双出手只有一人 affected=1。
     */
    @Update("""
            UPDATE game_room
               SET current_turn = #{nextTurn},
                   move_count = #{nextMoveCount},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = 'PLAYING'
               AND current_turn = #{expectedTurn}
            """)
    int advanceTurn(@Param("roomId") Long roomId, @Param("expectedTurn") int expectedTurn,
            @Param("nextTurn") int nextTurn, @Param("nextMoveCount") int nextMoveCount);

    /** 终局固化（结果/胜者/结束时间/最终棋盘一步到位；status='PLAYING' 条件防重复终局） */
    @Update("""
            UPDATE game_room
               SET status = 'FINISHED', result = #{result}, winner_id = #{winnerId},
                   end_time = #{endTime}, final_board_json = #{finalBoardJson},
                   move_count = #{moveCount}, current_turn = NULL,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = 'PLAYING'
            """)
    int finishRoom(@Param("roomId") Long roomId, @Param("result") String result,
            @Param("winnerId") Long winnerId, @Param("endTime") LocalDateTime endTime,
            @Param("finalBoardJson") String finalBoardJson, @Param("moveCount") int moveCount);

    /** 惰性过期：长期无人响应的未开局房间（创建超 cutoff）置 EXPIRED。纯文本块不解析 XML，< 直接写 */
    @Update("""
            UPDATE game_room
               SET status = 'EXPIRED', update_time = CURRENT_TIMESTAMP(3)
             WHERE status IN ('WAITING', 'INVITING')
               AND create_time < #{cutoff}
            """)
    int expireStaleRooms(@Param("cutoff") LocalDateTime cutoff);

    /** 机器人空房间五分钟内无人进入即解散。 */
    @Update("""
            UPDATE game_room
               SET status = 'EXPIRED', update_time = CURRENT_TIMESTAMP(3)
             WHERE status = 'WAITING' AND owner_id = -2
               AND black_player_id IS NULL AND white_player_id IS NULL
               AND create_time < #{cutoff}
            """)
    int expireBotOpenRooms(@Param("cutoff") LocalDateTime cutoff);

    /** 再来一局意愿置位（终局房间；返回 0 表示房间已非 FINISHED 或参数异常） */
    @Update("""
            UPDATE game_room
               SET rematch_black = GREATEST(rematch_black, #{blackFlag}),
                   rematch_white = GREATEST(rematch_white, #{whiteFlag}),
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = 'FINISHED'
            """)
    int markRematch(@Param("roomId") Long roomId, @Param("blackFlag") int blackFlag,
            @Param("whiteFlag") int whiteFlag);

    /** 后台对局列表（全部状态；筛选：类型/玩家关键词/结果/状态/时间范围） */
    @Select("""
            <script>
            SELECT r.id AS room_id, r.room_no, r.game_type, r.status, r.result, r.winner_id,
                   r.board_size, r.move_count, r.start_time, r.end_time, r.create_time,
                   r.black_player_id, ub.user_name AS black_user_name, ub.nick_name AS black_nick_name, ub.avatar AS black_avatar,
                   r.white_player_id, uw.user_name AS white_user_name, uw.nick_name AS white_nick_name, uw.avatar AS white_avatar
              FROM game_room r
              LEFT JOIN `sys_user` ub ON ub.user_id = r.black_player_id
              LEFT JOIN `sys_user` uw ON uw.user_id = r.white_player_id
             WHERE 1 = 1
               <if test="typeCode != null and typeCode != ''">AND r.game_type = #{typeCode}</if>
               <if test="status != null and status != ''">AND r.status = #{status}</if>
               <if test="result != null and result != ''">AND r.result = #{result}</if>
               <if test="playerKeyword != null and playerKeyword != ''">
                 AND (ub.nick_name LIKE CONCAT('%', #{playerKeyword}, '%')
                   OR ub.user_name LIKE CONCAT('%', #{playerKeyword}, '%')
                   OR uw.nick_name LIKE CONCAT('%', #{playerKeyword}, '%')
                   OR uw.user_name LIKE CONCAT('%', #{playerKeyword}, '%'))
               </if>
               <if test="beginTime != null">AND r.create_time &gt;= #{beginTime}</if>
               <if test="endTime != null">AND r.create_time &lt;= #{endTime}</if>
             ORDER BY r.create_time DESC, r.id DESC
            </script>
            """)
    Page<GameRecordVO> selectRecordPage(Page<?> page, @Param("typeCode") String typeCode,
            @Param("playerKeyword") String playerKeyword, @Param("result") String result,
            @Param("status") String status, @Param("beginTime") LocalDateTime beginTime,
            @Param("endTime") LocalDateTime endTime);

    /** 校验受邀人是可用账号（del_flag=0 且 status=0；不可用返回 null） */
    @Select("""
            SELECT u.user_id
              FROM `sys_user` u
             WHERE u.user_id = #{userId}
               AND u.del_flag = '0'
               AND u.status = '0'
             LIMIT 1
            """)
    Long selectAvailableUserId(@Param("userId") Long userId);

    /** 我参与的对局中房间（WS 上下线时向对手推 presence 用） */
    @Select("""
            SELECT id, room_no, game_type, black_player_id, white_player_id, status
              FROM game_room
             WHERE status = 'PLAYING'
               AND (black_player_id = #{userId} OR white_player_id = #{userId})
            """)
    List<GameRoom> selectPlayingByUser(@Param("userId") Long userId);

    /** 后台对局详情（单行，列表同款列 + 最终棋盘原始 JSON） */
    @Select("""
            SELECT r.id AS room_id, r.room_no, r.game_type, r.status, r.result, r.winner_id,
                   r.board_size, r.move_count, r.start_time, r.end_time, r.create_time,
                   r.final_board_json AS final_board_json,
                   r.black_player_id, ub.user_name AS black_user_name, ub.nick_name AS black_nick_name, ub.avatar AS black_avatar,
                   r.white_player_id, uw.user_name AS white_user_name, uw.nick_name AS white_nick_name, uw.avatar AS white_avatar
              FROM game_room r
              LEFT JOIN `sys_user` ub ON ub.user_id = r.black_player_id
              LEFT JOIN `sys_user` uw ON uw.user_id = r.white_player_id
             WHERE r.id = #{roomId}
             LIMIT 1
            """)
    GameRecordDetailVO selectRecordDetail(@Param("roomId") Long roomId);

    /** 接受邀请即开局：黑=房主 白=受邀，条件 UPDATE（status='INVITING'）防重复开局 */
    @Update("""
            UPDATE game_room
               SET status = 'PLAYING', black_player_id = #{blackPlayerId}, white_player_id = #{whitePlayerId},
                   current_turn = #{firstTurn}, start_time = #{startTime}, update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = 'INVITING'
            """)
    int acceptStart(@Param("roomId") Long roomId, @Param("blackPlayerId") Long blackPlayerId,
            @Param("whitePlayerId") Long whitePlayerId, @Param("firstTurn") int firstTurn,
            @Param("startTime") LocalDateTime startTime);

    /** 邀请被拒：房间回到 WAITING（房主可再邀他人） */
    @Update("""
            UPDATE game_room
               SET status = 'WAITING', update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status = 'INVITING'
            """)
    int backToWaiting(@Param("roomId") Long roomId);

    /** 机器人代开房间清空原创建者席位，-2 仅作为虚拟占位房主标识。 */
    @Update("""
            UPDATE game_room
               SET owner_id = -2, black_player_id = NULL, white_player_id = NULL,
                   status = 'WAITING', update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId} AND status = 'WAITING'
            """)
    int clearForBotOpen(@Param("roomId") Long roomId);

    /** 开放链接首个进入者接管房主和黑方席位。 */
    @Update("""
            UPDATE game_room
               SET owner_id = #{userId}, black_player_id = #{userId},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId} AND status = 'WAITING'
               AND owner_id = -2 AND black_player_id IS NULL AND white_player_id IS NULL
            """)
    int claimBotOpenRoom(@Param("roomId") Long roomId, @Param("userId") Long userId);

    /** 开放链接补齐白方并直接开局，适用于普通等待房和机器人空房的第二位进入者。 */
    @Update("""
            UPDATE game_room
               SET black_player_id = COALESCE(black_player_id, owner_id),
                   white_player_id = #{userId}, status = 'PLAYING',
                   current_turn = #{firstTurn}, start_time = #{startTime},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{roomId}
               AND status IN ('WAITING', 'INVITING')
               AND white_player_id IS NULL
               AND owner_id > 0
               AND (black_player_id IS NULL OR black_player_id <> #{userId})
            """)
    int joinOpenRoom(@Param("roomId") Long roomId, @Param("userId") Long userId,
                     @Param("firstTurn") int firstTurn, @Param("startTime") LocalDateTime startTime);

    /** 按用户 ID 集合查昵称/头像（观战名单；JOIN sys_user 同库不建外键） */
    @Select("""
            <script>
            SELECT u.user_id, u.user_name, u.nick_name, u.avatar
              FROM `sys_user` u
             WHERE u.del_flag = '0'
               AND u.user_id IN
               <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    java.util.List<com.lxq.cloud.module.game.vo.GameWatcherVO> selectWatcherUsers(
            @org.apache.ibatis.annotations.Param("ids") java.util.Collection<Long> ids);

    /** 观战大厅：全部进行中对局（按开局时间倒序；双方信息齐备供列表展示） */
    @Select("""
            SELECT r.id AS room_id, r.room_no, r.game_type, r.status, r.result, r.winner_id,
                   r.board_size, r.current_turn, r.move_count, r.final_board_json AS final_board_json,
                   r.rematch_black, r.rematch_white, r.start_time, r.end_time, r.create_time,
                   r.owner_id, ob.nick_name AS owner_nick_name,
                   r.black_player_id, ub.user_name AS black_user_name, ub.nick_name AS black_nick_name, ub.avatar AS black_avatar,
                   r.white_player_id, uw.user_name AS white_user_name, uw.nick_name AS white_nick_name, uw.avatar AS white_avatar
              FROM game_room r
              LEFT JOIN `sys_user` ob ON ob.user_id = r.owner_id
              LEFT JOIN `sys_user` ub ON ub.user_id = r.black_player_id
              LEFT JOIN `sys_user` uw ON uw.user_id = r.white_player_id
             WHERE r.status = 'PLAYING'
             ORDER BY r.start_time DESC, r.id DESC
            """)
    Page<GameRoomVO> selectLivePage(Page<?> page);
}
