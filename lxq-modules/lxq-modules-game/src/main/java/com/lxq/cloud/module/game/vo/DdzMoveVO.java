package com.lxq.cloud.module.game.vo;

import com.lxq.cloud.module.game.entity.GameDdzMove;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 斗地主动作视图（回放时间线；进行中房间 DEAL 的手牌按接收者脱敏，见 service）。
 *
 * @author lxq
 */
@Data
public class DdzMoveVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Integer moveNo;

    private Integer roundNo;

    private Integer seatNo;

    private Long userId;

    private String nickName;

    /** 动作（DEAL/BID/PLAY/PASS/SETTLE） */
    private String action;

    private Integer bidScore;

    /** 牌（PLAY=出牌；DEAL=进行中脱敏只给本人手牌；SETTLE=null） */
    private List<Integer> cards;

    /** DEAL 终局亮牌：座位 → 手牌（仅 SETTLED 后填充） */
    private Map<Integer, List<Integer>> dealHands;

    private String comboType;

    private Integer multiplierAfter;

    /** 超时自动动作 */
    private Boolean auto;

    private LocalDateTime createTime;

    public static DdzMoveVO from(GameDdzMove move)
    {
        DdzMoveVO vo = new DdzMoveVO();
        vo.setMoveNo(move.getMoveNo());
        vo.setRoundNo(move.getRoundNo());
        vo.setSeatNo(move.getSeatNo());
        vo.setUserId(move.getUserId());
        vo.setAction(move.getAction());
        vo.setBidScore(move.getBidScore());
        vo.setComboType(move.getComboType());
        vo.setMultiplierAfter(move.getMultiplierAfter());
        vo.setAuto(move.getAutoFlag() != null && move.getAutoFlag() == 1);
        vo.setCreateTime(move.getCreateTime());
        return vo;
    }
}
