package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/** 多局对战的进度和累计得分，单局房间不返回。 */
@Data
public class GameMatchVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 多局标识（首局房间ID） */
    private Long matchId;

    /** 约定总局数 */
    private Integer rounds;

    /** 本房间是第几局，从 1 开始 */
    private Integer round;

    /** 约定的局数是否已打完 */
    private Boolean finished;

    /** 下一局的房间ID，尚未开始时为空 */
    private Long nextRoomId;

    /** 各座位截至本局的累计得分 */
    private List<Score> scores;

    @Data
    public static class Score implements Serializable
    {
        private static final long serialVersionUID = 1L;

        private Integer seatNo;

        private Integer score;
    }
}
