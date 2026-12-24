package com.lxq.cloud.module.game.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 后台对局详情（记录行 + 最终棋盘结构化 + 完整落子记录，按步回放由前端顺序应用）。
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class GameRecordDetailVO extends GameRecordVO
{
    /** 原始最终棋盘 JSON（后台"查看原始数据"用） */
    private String finalBoardJson;

    /** 结构化最终棋盘（0 空 1 黑 2 白，可直接渲染） */
    private List<List<Integer>> finalBoard;

    /** 落子记录（按步数升序） */
    private List<GameMoveVO> moves;
}
