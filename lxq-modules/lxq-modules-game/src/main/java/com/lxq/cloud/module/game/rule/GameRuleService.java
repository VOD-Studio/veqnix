package com.lxq.cloud.module.game.rule;

import java.util.List;

/**
 * 游戏规则策略接口（多游戏扩展点）。
 *
 * <p>新增游戏 = 实现 本接口 + game_type 表插一行；房间/邀请/落子/历史/后台通用流程零改动。
 * 服务端权威：合法性校验、回合推进、胜负判定全部在实现内完成，前端只做展示。
 * 棋盘统一序列化为二维数组 JSON（0 空 1 黑 2 白），由实现自行解析/生成。
 *
 * @author lxq
 */
public interface GameRuleService
{
    /** 游戏类型编码（与 game_type.type_code 对应，如 gomoku） */
    String typeCode();

    /** 棋盘边长（正方形 N×N） */
    int boardSize();

    /** 先手颜色（1 黑 2 白） */
    default int firstMoveColor()
    {
        return com.lxq.cloud.module.game.enums.GameRuleColors.BLACK;
    }

    /** 序列化一张空棋盘 */
    String initBoardJson();

    /**
     * 校验并应用一步落子（含坐标合法性、空位校验、胜负与满盘判定）。
     * 非法落子（越界/已占用/颜色非法）抛 ServiceException，中文消息直达前端。
     *
     * @param boardJson 当前棋盘
     * @param x 横坐标 0~N-1
     * @param y 纵坐标 0~N-1
     * @param color 落子颜色（1 黑 2 白）
     * @return 新棋盘与胜负/平局标记
     */
    PlaceOutcome place(String boardJson, int x, int y, int color);

    /**
     * 按落子顺序重放棋盘（房间详情/后台展示/断线重连恢复；步数 ≤ N²，重放成本可忽略）。
     */
    String replayBoardJson(List<SimpleMove> moves);

    /** 解析棋盘 JSON 为二维数组（解析失败抛 ServiceException，视为脏数据） */
    int[][] parseBoard(String boardJson);
}
