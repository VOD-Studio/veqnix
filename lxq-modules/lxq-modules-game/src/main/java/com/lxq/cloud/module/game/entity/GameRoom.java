package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 对局房间实体（对局的唯一事实来源：状态/回合/结果/最终棋盘都在本行）。
 *
 * <p>当前棋盘不落列：由 game_move 顺序重放（GameRuleService.replayBoardJson），
 * final_board_json 仅终局时固化一份用于快速展示与校验——单一事实来源避免增量更新失步。
 *
 * @author lxq
 */
@Data
@TableName("game_room")
public class GameRoom implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 房间号（G+日期+随机，对用户展示与后台检索用） */
    private String roomNo;

    /** 游戏类型编码（game_type.type_code） */
    private String gameType;

    /** 房主用户ID（建房人；首期房主执黑先行） */
    private Long ownerId;

    /** 黑方用户ID（接受邀请时落定） */
    private Long blackPlayerId;

    /** 白方用户ID（接受邀请时落定） */
    private Long whitePlayerId;

    /** 状态（GameRoomStatus.code：WAITING/INVITING/PLAYING/FINISHED/CANCELED/EXPIRED） */
    private String status;

    /** 结果（GameResult.code，终局时写入） */
    private String result;

    /** 胜者用户ID（平局/流局为 null） */
    private Long winnerId;

    /** 棋盘边长（15） */
    private Integer boardSize;

    /** 当前回合颜色（1 黑 2 白；PLAYING 时非空） */
    private Integer currentTurn;

    /** 已落子步数（与 game_move 行数一致，终局时固化） */
    private Integer moveCount;

    /** 最终棋盘 JSON（二维数组 0 空 1 黑 2 白，终局时固化） */
    private String finalBoardJson;

    /** 再来一局意愿：黑方已确认（1 是） */
    private Integer rematchBlack;

    /** 再来一局意愿：白方已确认（1 是）；双方确认后自动建新房（黑白互换） */
    private Integer rematchWhite;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
