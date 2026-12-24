package com.lxq.cloud.module.game.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameUserStat;
import com.lxq.cloud.module.game.vo.DdzLeaderboardItemVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 游戏战绩统计 Mapper（排行榜/后台分页；胜率 = win_games/total_games，MySQL "/" 为小数除法）。
 *
 * @author lxq
 */
public interface GameUserStatMapper extends BaseMapper<GameUserStat>
{
    /** 累计一局到当周战绩 */
    @Insert("""
            INSERT INTO game_user_stat_week
                   (week_start, game_type, user_id, total_games, win_games, lose_games, spring_games)
            VALUES (#{weekStart}, #{gameType}, #{userId}, 1, #{win}, #{lose}, #{spring})
            ON DUPLICATE KEY UPDATE total_games = total_games + 1,
                                    win_games = win_games + #{win},
                                    lose_games = lose_games + #{lose},
                                    spring_games = spring_games + #{spring}
            """)
    int addWeekOutcome(@Param("weekStart") LocalDate weekStart, @Param("gameType") String gameType,
            @Param("userId") Long userId, @Param("win") int win, @Param("lose") int lose, @Param("spring") int spring);

    /** 排行榜 Top-N（weekStart 为空时取累计战绩，否则取该周；minGames 最低场次门槛；sortBy: winRate 默认 / winGames / totalGames） */
    @Select("""
            <script>
            SELECT s.user_id, u.user_name, u.nick_name, u.avatar,
                   s.total_games, s.win_games, s.lose_games, s.spring_games,
                   ROUND(IFNULL(s.win_games / NULLIF(s.total_games, 0), 0), 4) AS win_rate
              FROM <choose><when test="weekStart != null">game_user_stat_week</when><otherwise>game_user_stat</otherwise></choose> s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE s.game_type = #{gameType}
               <if test="weekStart != null">AND s.week_start = #{weekStart}</if>
               AND s.total_games &gt;= #{minGames}
             <choose>
               <when test='"winGames".equals(sortBy)'>ORDER BY s.win_games DESC, s.total_games DESC</when>
               <when test='"totalGames".equals(sortBy)'>ORDER BY s.total_games DESC, s.win_games DESC</when>
               <otherwise>ORDER BY IFNULL(s.win_games / NULLIF(s.total_games, 0), 0) DESC, s.win_games DESC</otherwise>
             </choose>
             LIMIT #{limit}
            </script>
            """)
    List<DdzLeaderboardItemVO> selectLeaderboard(@Param("gameType") String gameType,
            @Param("weekStart") LocalDate weekStart, @Param("minGames") int minGames,
            @Param("sortBy") String sortBy, @Param("limit") int limit);

    /** 我的胜率名次（胜率高于我的条数 + 1；未达门槛场景由 service 判空）。纯文本块 > 直接写 */
    @Select("""
            SELECT COUNT(*) + 1
              FROM game_user_stat s
             WHERE s.game_type = #{gameType}
               AND s.total_games >= #{minGames}
               AND IFNULL(s.win_games / NULLIF(s.total_games, 0), 0) >
                   (SELECT IFNULL(win_games / NULLIF(total_games, 0), 0)
                      FROM game_user_stat
                     WHERE user_id = #{userId} AND game_type = #{gameType})
            """)
    Long selectWinRateRank(@Param("userId") Long userId, @Param("gameType") String gameType,
            @Param("minGames") int minGames);

    /** 后台战绩分页（全用户；gameType 为空时跨游戏聚合（GROUP BY 用户，一人一行不重复），否则按单游戏一行） */
    @Select("""
            <script>
            SELECT s.user_id, u.user_name, u.nick_name, u.avatar,
                   SUM(s.total_games) AS total_games, SUM(s.win_games) AS win_games,
                   SUM(s.lose_games) AS lose_games, SUM(s.spring_games) AS spring_games,
                   GROUP_CONCAT(s.game_type) AS game_types,
                   ROUND(IFNULL(SUM(s.win_games) / NULLIF(SUM(s.total_games), 0), 0), 4) AS win_rate
              FROM game_user_stat s
              LEFT JOIN `sys_user` u ON u.user_id = s.user_id
             WHERE 1 = 1
               <if test="gameType != null and gameType != ''">AND s.game_type = #{gameType}</if>
               <if test="keyword != null and keyword != ''">
                 AND (u.nick_name LIKE CONCAT('%', #{keyword}, '%')
                   OR u.user_name LIKE CONCAT('%', #{keyword}, '%'))
               </if>
             GROUP BY s.user_id, u.user_name, u.nick_name, u.avatar
             <choose>
               <when test='"winGames".equals(sortBy)'>ORDER BY SUM(s.win_games) DESC, SUM(s.total_games) DESC</when>
               <when test='"totalGames".equals(sortBy)'>ORDER BY SUM(s.total_games) DESC, SUM(s.win_games) DESC</when>
               <otherwise>ORDER BY IFNULL(SUM(s.win_games) / NULLIF(SUM(s.total_games), 0), 0) DESC, SUM(s.win_games) DESC</otherwise>
             </choose>
            </script>
            """)
    Page<DdzLeaderboardItemVO> selectAdminPage(Page<?> page, @Param("gameType") String gameType,
            @Param("keyword") String keyword, @Param("sortBy") String sortBy);
}
