package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 落子记录出参。
 *
 * @author lxq
 */
@Data
public class GameMoveVO
{
    private Long id;

    private Long roomId;

    private Long playerId;

    /** 棋子颜色（1 黑 2 白） */
    private Integer color;

    private Integer x;

    private Integer y;

    private Integer moveNo;

    private LocalDateTime createTime;

    public static GameMoveVO from(com.lxq.cloud.module.game.entity.GameMove move)
    {
        GameMoveVO vo = new GameMoveVO();
        vo.setId(move.getId());
        vo.setRoomId(move.getRoomId());
        vo.setPlayerId(move.getPlayerId());
        vo.setColor(move.getColor());
        vo.setX(move.getX());
        vo.setY(move.getY());
        vo.setMoveNo(move.getMoveNo());
        vo.setCreateTime(move.getCreateTime());
        return vo;
    }
}
