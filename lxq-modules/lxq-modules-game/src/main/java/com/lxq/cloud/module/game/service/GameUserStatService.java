package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameUserStat;
import com.lxq.cloud.module.game.mapper.GameUserStatMapper;
import com.lxq.cloud.module.game.vo.DdzLeaderboardItemVO;
import com.lxq.cloud.module.game.vo.DdzMyStatVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * 游戏战绩统计服务（game_user_stat：每用户每游戏一行，结算时累计；排行与后台共用）。
 *
 * <p>双写入入口：斗地主结算（DdzRoomService）与五子棋终局（GameRoomService.finishRoom）。
 * 仿 ai_user_stat 的"读改写累计"范式——单实例条带锁/条件 UPDATE 已串行化结算路径，
 * 无高并发写同一行的场景。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GameUserStatService
{
    /** 胜率排行的最低场次门槛（内部平台取 1=全员上榜；并列时按胜场、场次决胜） */
    public static final int MIN_GAMES_FOR_RATE_RANK = 1;

    private static final int MAX_PAGE_SIZE = 50;

    private final GameUserStatMapper statMapper;

    /**
     * 单座位结算结果。
     */
    public record SeatOutcome(Long userId, boolean win, boolean draw, boolean springWin)
    {
    }

    /** 结算累计（调用方须在游戏组事务内：斗地主 settle / 五子棋 finishRoom） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public void recordOutcomes(String gameType, List<SeatOutcome> outcomes)
    {
        LocalDate weekStart = currentWeekStart();
        for (SeatOutcome outcome : outcomes)
        {
            if (outcome == null || outcome.userId() == null)
            {
                continue;
            }
            statMapper.addWeekOutcome(weekStart, gameType, outcome.userId(), outcome.win() ? 1 : 0,
                    !outcome.win() && !outcome.draw() ? 1 : 0, outcome.springWin() ? 1 : 0);
            GameUserStat stat = statMapper.selectOne(new LambdaQueryWrapper<GameUserStat>()
                    .eq(GameUserStat::getUserId, outcome.userId())
                    .eq(GameUserStat::getGameType, gameType));
            if (stat == null)
            {
                stat = new GameUserStat();
                stat.setUserId(outcome.userId());
                stat.setGameType(gameType);
                stat.setTotalGames(1);
                stat.setWinGames(outcome.win() ? 1 : 0);
                stat.setLoseGames(!outcome.win() && !outcome.draw() ? 1 : 0);
                stat.setSpringGames(outcome.springWin() ? 1 : 0);
                statMapper.insert(stat);
                continue;
            }
            stat.setTotalGames(stat.getTotalGames() + 1);
            if (outcome.win())
            {
                stat.setWinGames(stat.getWinGames() + 1);
            }
            else if (!outcome.draw())
            {
                stat.setLoseGames(stat.getLoseGames() + 1);
            }
            if (outcome.springWin())
            {
                stat.setSpringGames(stat.getSpringGames() + 1);
            }
            statMapper.updateById(stat);
        }
    }

    /** 五子棋终局便捷入口（胜/负/平局；winnerId=null 视为平局） */
    public void recordGomokuOutcome(String gameType, Long blackId, Long whiteId, Long winnerId)
    {
        if (blackId == null || whiteId == null)
        {
            return;
        }
        List<SeatOutcome> outcomes = new ArrayList<>(2);
        if (winnerId == null)
        {
            outcomes.add(new SeatOutcome(blackId, false, true, false));
            outcomes.add(new SeatOutcome(whiteId, false, true, false));
        }
        else
        {
            outcomes.add(new SeatOutcome(blackId, winnerId.equals(blackId), false, false));
            outcomes.add(new SeatOutcome(whiteId, winnerId.equals(whiteId), false, false));
        }
        recordOutcomes(gameType, outcomes);
    }

    /** 排行榜 Top-N（sortBy：winRate 默认/winGames/totalGames；胜率榜带最低场次门槛；period=week 只看本周） */
    public List<DdzLeaderboardItemVO> leaderboard(String gameType, String sortBy, int limit, String period)
    {
        int safeLimit = Math.min(50, Math.max(1, limit));
        String safeSort = normalizeSort(sortBy);
        int minGames = "winRate".equals(safeSort) ? MIN_GAMES_FOR_RATE_RANK : 1;
        List<DdzLeaderboardItemVO> rows = statMapper.selectLeaderboard(gameType,
                "week".equals(period) ? currentWeekStart() : null, minGames, safeSort, safeLimit);
        for (int i = 0; i < rows.size(); i++)
        {
            rows.get(i).setRank((long) (i + 1));
        }
        return rows;
    }

    /** 我的战绩（含胜率名次；未达门槛/未参赛名次为 null） */
    public DdzMyStatVO myStat(Long userId, String gameType)
    {
        DdzMyStatVO vo = new DdzMyStatVO();
        vo.setUserId(userId);
        vo.setGameType(gameType);
        GameUserStat stat = statMapper.selectOne(new LambdaQueryWrapper<GameUserStat>()
                .eq(GameUserStat::getUserId, userId)
                .eq(GameUserStat::getGameType, gameType));
        if (stat == null)
        {
            vo.setTotalGames(0);
            vo.setWinGames(0);
            vo.setLoseGames(0);
            vo.setSpringGames(0);
            vo.setWinRate(0.0);
            return vo;
        }
        vo.setTotalGames(stat.getTotalGames());
        vo.setWinGames(stat.getWinGames());
        vo.setLoseGames(stat.getLoseGames());
        vo.setSpringGames(stat.getSpringGames());
        vo.setWinRate(stat.getTotalGames() == 0 ? 0.0
                : Math.round(stat.getWinGames() * 10000.0 / stat.getTotalGames()) / 10000.0);
        if (stat.getTotalGames() >= MIN_GAMES_FOR_RATE_RANK)
        {
            vo.setWinRateRank(statMapper.selectWinRateRank(userId, gameType, MIN_GAMES_FOR_RATE_RANK));
        }
        return vo;
    }

    /** 后台战绩分页（全用户，排序同排行榜） */
    public GamePageResult<DdzLeaderboardItemVO> adminStats(long pageNum, long pageSize, String gameType,
            String keyword, String sortBy)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<DdzLeaderboardItemVO> page = statMapper.selectAdminPage(new Page<>(safePageNum, safePageSize),
                normalize(gameType), normalize(keyword), normalizeSort(sortBy));
        List<DdzLeaderboardItemVO> records = new ArrayList<>(page.getRecords());
        for (int i = 0; i < records.size(); i++)
        {
            records.get(i).setRank((safePageNum - 1) * safePageSize + i + 1);
        }
        return new GamePageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 本周一，按应用时区 */
    private LocalDate currentWeekStart()
    {
        return LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private String normalizeSort(String sortBy)
    {
        if ("winGames".equals(sortBy) || "totalGames".equals(sortBy))
        {
            return sortBy;
        }
        return "winRate";
    }

    private String normalize(String value)
    {
        if (value == null)
        {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
