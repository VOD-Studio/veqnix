package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.mapper.GameUserStatMapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.SqlSource;
import org.apache.ibatis.scripting.xmltags.XMLLanguageDriver;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class GameUserStatServiceTest
{
    private final GameUserStatMapper mapper = mock(GameUserStatMapper.class);
    private final GameUserStatService service = new GameUserStatService(mapper);

    @Test
    void everyOutcomeIsAlsoCountedInTheCurrentWeek()
    {
        service.recordOutcomes("ddz", List.of(
                new GameUserStatService.SeatOutcome(1L, true, false, true),
                new GameUserStatService.SeatOutcome(2L, false, false, false),
                new GameUserStatService.SeatOutcome(3L, false, true, false)));

        verify(mapper).addWeekOutcome(argThat(this::isThisMonday), eq("ddz"), eq(1L), eq(1), eq(0), eq(1));
        verify(mapper).addWeekOutcome(argThat(this::isThisMonday), eq("ddz"), eq(2L), eq(0), eq(1), eq(0));
        // 平局只计场次
        verify(mapper).addWeekOutcome(argThat(this::isThisMonday), eq("ddz"), eq(3L), eq(0), eq(0), eq(0));
    }

    @Test
    void weeklyBoardIsLimitedToThisWeekAndDefaultStaysCumulative()
    {
        service.leaderboard("ddz", "winRate", 10, "week");
        verify(mapper).selectLeaderboard(eq("ddz"), argThat(this::isThisMonday), eq(1), eq("winRate"), eq(10));
        service.leaderboard("ddz", "winRate", 10, "all");
        verify(mapper).selectLeaderboard(eq("ddz"), isNull(), eq(1), eq("winRate"), eq(10));
    }

    @Test
    void leaderboardDynamicSqlBuildsValidQueriesForAllAndWeekPeriods() throws Exception
    {
        Method method = GameUserStatMapper.class.getMethod(
                "selectLeaderboard", String.class, LocalDate.class, int.class, String.class, int.class);
        String script = String.join("\n", method.getAnnotation(Select.class).value());
        SqlSource sqlSource = new XMLLanguageDriver().createSqlSource(new Configuration(), script, Map.class);

        Map<String, Object> allParams = new HashMap<>();
        allParams.put("gameType", "mahjong");
        allParams.put("weekStart", null);
        allParams.put("minGames", 1);
        allParams.put("sortBy", "winRate");
        allParams.put("limit", 10);
        BoundSql allSql = sqlSource.getBoundSql(allParams);
        String normalizedAllSql = allSql.getSql().replaceAll("\\s+", " ");
        assertTrue(normalizedAllSql.contains("FROM game_user_stat s"), normalizedAllSql);
        assertFalse(normalizedAllSql.contains("week_start"), normalizedAllSql);

        Map<String, Object> weekParams = new HashMap<>(allParams);
        weekParams.put("weekStart", LocalDate.of(2026, 12, 21));
        weekParams.put("sortBy", "winGames");
        BoundSql weekSql = sqlSource.getBoundSql(weekParams);
        String normalizedWeekSql = weekSql.getSql().replaceAll("\\s+", " ");
        assertTrue(normalizedWeekSql.contains("FROM game_user_stat_week s"), normalizedWeekSql);
        assertTrue(normalizedWeekSql.contains("s.week_start = ?"), normalizedWeekSql);
        assertTrue(normalizedWeekSql.contains("ORDER BY s.win_games DESC"), normalizedWeekSql);
    }

    private boolean isThisMonday(LocalDate date)
    {
        LocalDate today = LocalDate.now();
        return date != null && date.getDayOfWeek() == DayOfWeek.MONDAY && !date.isAfter(today) && date.isAfter(today.minusDays(7));
    }
}
