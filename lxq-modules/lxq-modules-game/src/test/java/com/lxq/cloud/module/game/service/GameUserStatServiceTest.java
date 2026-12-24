package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.mapper.GameUserStatMapper;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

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

    private boolean isThisMonday(LocalDate date)
    {
        LocalDate today = LocalDate.now();
        return date != null && date.getDayOfWeek() == DayOfWeek.MONDAY && !date.isAfter(today) && date.isAfter(today.minusDays(7));
    }
}
