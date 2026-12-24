package com.lxq.cloud.module.game.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.enums.GameRuleColors;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 五子棋规则实现（15×15，黑先，横/竖/两斜任一方向连五获胜）。
 *
 * <p>首期无禁手（自由五连即胜，长连也计胜）；如需禁手后续按 game_type 配置开关扩展。
 * 棋盘为 int[N][N]（0 空 1 黑 2 白），Jackson 序列化为二维数组 JSON。
 *
 * @author lxq
 */
@Component
public class GomokuRuleService implements GameRuleService
{
    public static final String TYPE_CODE = "gomoku";

    private static final int BOARD_SIZE = 15;

    /** 连五判定的四个方向：横、竖、左斜（\）、右斜（/） */
    private static final int[][] DIRECTIONS = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public String typeCode()
    {
        return TYPE_CODE;
    }

    @Override
    public int boardSize()
    {
        return BOARD_SIZE;
    }

    @Override
    public String initBoardJson()
    {
        int[][] board = emptyBoard();
        return writeBoard(board);
    }

    @Override
    public PlaceOutcome place(String boardJson, int x, int y, int color)
    {
        int[][] board = parseBoard(boardJson);
        if (color != GameRuleColors.BLACK && color != GameRuleColors.WHITE)
        {
            throw new ServiceException("棋子颜色不合法");
        }
        if (!inside(x, y))
        {
            throw new ServiceException("落子坐标超出棋盘范围");
        }
        if (board[y][x] != GameRuleColors.EMPTY)
        {
            throw new ServiceException("该位置已有棋子");
        }
        board[y][x] = color;
        boolean win = checkWin(board, x, y, color);
        boolean draw = !win && countStones(board) == BOARD_SIZE * BOARD_SIZE;
        return new PlaceOutcome(writeBoard(board), win, draw);
    }

    @Override
    public String replayBoardJson(List<SimpleMove> moves)
    {
        int[][] board = emptyBoard();
        if (moves != null)
        {
            for (SimpleMove move : moves)
            {
                if (move == null || !inside(move.x(), move.y()))
                {
                    throw new ServiceException("落子记录包含非法坐标");
                }
                if (board[move.y()][move.x()] != GameRuleColors.EMPTY)
                {
                    throw new ServiceException("落子记录存在重复坐标");
                }
                board[move.y()][move.x()] = move.color();
            }
        }
        return writeBoard(board);
    }

    @Override
    public int[][] parseBoard(String boardJson)
    {
        if (boardJson == null || boardJson.isBlank())
        {
            return emptyBoard();
        }
        int[][] board;
        try
        {
            board = objectMapper.readValue(boardJson, int[][].class);
        }
        catch (Exception exception)
        {
            throw new ServiceException("棋盘数据损坏，请刷新重试");
        }
        if (board.length != BOARD_SIZE)
        {
            throw new ServiceException("棋盘尺寸不合法");
        }
        return board;
    }

    /** 以 (x,y) 为中心沿正反两向数同色连子，任一方向 ≥5 判胜 */
    private boolean checkWin(int[][] board, int x, int y, int color)
    {
        for (int[] direction : DIRECTIONS)
        {
            int count = 1;
            count += countDirection(board, x, y, color, direction[0], direction[1]);
            count += countDirection(board, x, y, color, -direction[0], -direction[1]);
            if (count >= 5)
            {
                return true;
            }
        }
        return false;
    }

    private int countDirection(int[][] board, int x, int y, int color, int dx, int dy)
    {
        int count = 0;
        int cx = x + dx;
        int cy = y + dy;
        while (inside(cx, cy) && board[cy][cx] == color)
        {
            count++;
            cx += dx;
            cy += dy;
        }
        return count;
    }

    private boolean inside(int x, int y)
    {
        return x >= 0 && x < BOARD_SIZE && y >= 0 && y < BOARD_SIZE;
    }

    private int countStones(int[][] board)
    {
        int count = 0;
        for (int[] row : board)
        {
            for (int cell : row)
            {
                if (cell != GameRuleColors.EMPTY)
                {
                    count++;
                }
            }
        }
        return count;
    }

    private int[][] emptyBoard()
    {
        return new int[BOARD_SIZE][BOARD_SIZE];
    }

    private String writeBoard(int[][] board)
    {
        try
        {
            return objectMapper.writeValueAsString(board);
        }
        catch (Exception exception)
        {
            throw new ServiceException("棋盘数据处理失败，请重试");
        }
    }
}
