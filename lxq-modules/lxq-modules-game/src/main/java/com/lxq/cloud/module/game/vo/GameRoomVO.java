package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 对局房间出参（详情/大厅进行中/我的历史共用；玩家信息平铺，双 JOIN sys_user 别名直映）。
 *
 * <p>board 为服务端填充的当前棋盘（终局取 final_board_json，进行中由 game_move 重放）；
 * myColor 为当前请求者颜色（1 黑 2 白，旁观/未定 0）。
 *
 * @author lxq
 */
@Data
public class GameRoomVO
{
    private Long roomId;

    private String roomNo;

    private String gameType;

    private String status;

    private String result;

    private Long winnerId;

    private Integer boardSize;

    private Integer currentTurn;

    private Integer moveCount;

    /** 原始最终棋盘 JSON（终局才有；后台/校验用） */
    private String finalBoardJson;

    private Integer rematchBlack;

    private Integer rematchWhite;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private Long ownerId;

    private String ownerNickName;

    private Long blackPlayerId;

    private String blackUserName;

    private String blackNickName;

    private String blackAvatar;

    private Long whitePlayerId;

    private String whiteUserName;

    private String whiteNickName;

    private String whiteAvatar;

    /** 当前棋盘（服务端填充；0 空 1 黑 2 白） */
    private List<List<Integer>> board;

    /** 当前请求者的棋色（1 黑 2 白 0 未入座/观战） */
    private Integer myColor;

    /** 实时观战人数（仅观战大厅列表填充，按 WS 订阅连接计） */
    private Integer watcherCount;
}
