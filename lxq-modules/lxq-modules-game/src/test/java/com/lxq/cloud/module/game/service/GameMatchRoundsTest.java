package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.vo.GameMatchVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GameMatchRoundsTest
{
    @Test
    void absentOrOneMeansSingleRound()
    {
        assertThat(GameMatchRounds.normalize(null)).isNull();
        assertThat(GameMatchRounds.normalize(1)).isNull();
        assertThat(GameMatchRounds.normalize(8)).isEqualTo(8);
    }

    @Test
    void otherCountsAreRejected()
    {
        for (int rounds : new int[] {-4, 0, 2, 5, 32})
        {
            assertThatThrownBy(() -> GameMatchRounds.normalize(rounds)).isInstanceOf(ServiceException.class);
        }
    }

    @Test
    void finishedOnlyAfterLastRoundSettles()
    {
        GameMatchVO middle = GameMatchRounds.view(9L, 4, 3, true, null, List.of());
        GameMatchVO playingLast = GameMatchRounds.view(9L, 4, 4, false, null, List.of());
        GameMatchVO settledLast = GameMatchRounds.view(9L, 4, 4, true, null, List.of());

        assertThat(middle.getFinished()).isFalse();
        assertThat(playingLast.getFinished()).isFalse();
        assertThat(settledLast.getFinished()).isTrue();
        assertThat(GameMatchRounds.hasNext(null, null, null)).isFalse();
    }
}
