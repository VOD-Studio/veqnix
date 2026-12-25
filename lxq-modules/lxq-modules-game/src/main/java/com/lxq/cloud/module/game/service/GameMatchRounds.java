package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.vo.GameMatchVO;
import com.lxq.common.core.exception.ServiceException;

import java.util.List;
import java.util.Set;

/** 多局对战的局数规则，麻将和斗地主共用。 */
public final class GameMatchRounds
{
    private static final Set<Integer> ALLOWED = Set.of(4, 8, 16);

    private GameMatchRounds()
    {
    }

    /** 不传或传 1 表示只打一局，返回 null。 */
    public static Integer normalize(Integer rounds)
    {
        if (rounds == null || rounds == 1)
        {
            return null;
        }
        if (!ALLOWED.contains(rounds))
        {
            throw new ServiceException("局数只能是 4、8 或 16");
        }
        return rounds;
    }

    /** 本局之后是否还有下一局。 */
    public static boolean hasNext(Long matchId, Integer rounds, Integer round)
    {
        return matchId != null && rounds != null && round != null && round < rounds;
    }

    public static GameMatchVO view(Long matchId, Integer rounds, Integer round, boolean settled,
            Long nextRoomId, List<GameMatchVO.Score> scores)
    {
        GameMatchVO vo = new GameMatchVO();
        vo.setMatchId(matchId);
        vo.setRounds(rounds);
        vo.setRound(round);
        vo.setFinished(settled && !hasNext(matchId, rounds, round));
        vo.setNextRoomId(nextRoomId);
        vo.setScores(scores);
        return vo;
    }
}
