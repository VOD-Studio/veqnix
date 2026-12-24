package com.lxq.cloud.module.game.rule;

import com.lxq.cloud.module.game.enums.GameRuleColors;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 五子棋规则测试：四方向连五判定、非法落子、满盘平局、重放一致性。
 */
class GomokuRuleServiceTest
{
    private final GomokuRuleService rule = new GomokuRuleService();

    @Test
    void horizontalFiveWins()
    {
        String board = rule.initBoardJson();
        board = placeLine(board, 3, 7, 1, 0, GameRuleColors.BLACK, 4);
        PlaceOutcome outcome = rule.place(board, 7, 7, GameRuleColors.BLACK);
        assertThat(outcome.win()).isTrue();
        assertThat(outcome.draw()).isFalse();
    }

    @Test
    void verticalFiveWins()
    {
        String board = rule.initBoardJson();
        board = placeLine(board, 7, 3, 0, 1, GameRuleColors.WHITE, 4);
        PlaceOutcome outcome = rule.place(board, 7, 7, GameRuleColors.WHITE);
        assertThat(outcome.win()).isTrue();
    }

    @Test
    void diagonalDownWins()
    {
        String board = rule.initBoardJson();
        board = placeLine(board, 3, 3, 1, 1, GameRuleColors.BLACK, 4);
        PlaceOutcome outcome = rule.place(board, 7, 7, GameRuleColors.BLACK);
        assertThat(outcome.win()).isTrue();
    }

    @Test
    void diagonalUpWins()
    {
        String board = rule.initBoardJson();
        board = placeLine(board, 3, 11, 1, -1, GameRuleColors.BLACK, 4);
        PlaceOutcome outcome = rule.place(board, 7, 7, GameRuleColors.BLACK);
        assertThat(outcome.win()).isTrue();
    }

    @Test
    void fourInRowNotWin()
    {
        // (3,7)~(6,7) 连 4，落子到别的行不构成五连
        String board = rule.initBoardJson();
        board = placeLine(board, 3, 7, 1, 0, GameRuleColors.BLACK, 4);
        PlaceOutcome outcome = rule.place(board, 10, 7, GameRuleColors.BLACK);
        assertThat(outcome.win()).isFalse();
        assertThat(outcome.draw()).isFalse();
    }

    @Test
    void sixInRowStillWins()
    {
        // 无禁手：长连（≥5）同样判胜
        String board = rule.initBoardJson();
        board = placeLine(board, 3, 7, 1, 0, GameRuleColors.BLACK, 5);
        PlaceOutcome outcome = rule.place(board, 8, 7, GameRuleColors.BLACK);
        assertThat(outcome.win()).isTrue();
    }

    @Test
    void occupiedCellRejected()
    {
        String board = rule.place(rule.initBoardJson(), 7, 7, GameRuleColors.BLACK).boardJson();
        assertThatThrownBy(() -> rule.place(board, 7, 7, GameRuleColors.WHITE))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("已有棋子");
    }

    @Test
    void outOfBoundsRejected()
    {
        String board = rule.initBoardJson();
        assertThatThrownBy(() -> rule.place(board, 15, 0, GameRuleColors.BLACK))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("超出棋盘范围");
        assertThatThrownBy(() -> rule.place(board, -1, 3, GameRuleColors.BLACK))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("超出棋盘范围");
    }

    @Test
    void invalidColorRejected()
    {
        String board = rule.initBoardJson();
        assertThatThrownBy(() -> rule.place(board, 7, 7, 3))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("颜色不合法");
    }

    @Test
    void fullBoardDraw()
    {
        // mod-5 染色 (x+2y)%5<2 为黑：四个方向任意 5 连格都混色（棋盘格模式对角同色会误判胜，不可用），
        // 挖掉 (7,7)（该格染色本为黑）后补最后一颗黑子 → 满盘且无五连 → 平局
        List<SimpleMove> moves = new ArrayList<>();
        for (int y = 0; y < 15; y++)
        {
            for (int x = 0; x < 15; x++)
            {
                if (x == 7 && y == 7)
                {
                    continue;
                }
                int color = (x + 2 * y) % 5 < 2 ? GameRuleColors.BLACK : GameRuleColors.WHITE;
                moves.add(new SimpleMove(x, y, color));
            }
        }
        String board = rule.replayBoardJson(moves);
        PlaceOutcome outcome = rule.place(board, 7, 7, GameRuleColors.BLACK);
        assertThat(outcome.draw()).isTrue();
        assertThat(outcome.win()).isFalse();
    }

    @Test
    void replayMatchesSequentialPlace()
    {
        List<SimpleMove> moves = new ArrayList<>();
        String board = rule.initBoardJson();
        int[][] coords = {{7, 7}, {8, 8}, {6, 7}, {9, 9}, {5, 7}};
        for (int i = 0; i < coords.length; i++)
        {
            int color = i % 2 == 0 ? GameRuleColors.BLACK : GameRuleColors.WHITE;
            board = rule.place(board, coords[i][0], coords[i][1], color).boardJson();
            moves.add(new SimpleMove(coords[i][0], coords[i][1], color));
        }
        assertThat(rule.replayBoardJson(moves)).isEqualTo(board);
    }

    @Test
    void replayRejectsDuplicateCoordinate()
    {
        List<SimpleMove> moves = List.of(
                new SimpleMove(7, 7, GameRuleColors.BLACK),
                new SimpleMove(7, 7, GameRuleColors.WHITE));
        assertThatThrownBy(() -> rule.replayBoardJson(moves))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("重复坐标");
    }

    @Test
    void emptyOrNullBoardTreatedAsEmpty()
    {
        assertThat(rule.parseBoard(null).length).isEqualTo(15);
        assertThat(rule.parseBoard("").length).isEqualTo(15);
        assertThat(rule.replayBoardJson(List.of())).isEqualTo(rule.initBoardJson());
    }

    /** 从 (x,y) 起按 (dx,dy) 步进连放 count 子 */
    private String placeLine(String boardJson, int x, int y, int dx, int dy, int color, int count)
    {
        String board = boardJson;
        for (int i = 0; i < count; i++)
        {
            board = rule.place(board, x + dx * i, y + dy * i, color).boardJson();
        }
        return board;
    }
}
