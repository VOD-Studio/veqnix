package com.lxq.cloud.module.game.werewolf.engine;

import com.lxq.cloud.module.game.werewolf.enums.WerewolfCamp;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 终局结算（胜方/原因/全员亮牌；服务层固化后 ViewBuilder 全量下发）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WerewolfSettlement implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 胜方阵营 */
    private WerewolfCamp winnerCamp;

    /** 胜负原因（如"狼人全部出局""狼人数量追平好人"） */
    private String reason;

    /** 结算明细（全员亮牌） */
    private List<Entry> entries = new ArrayList<>();

    /**
     * 单人结算条目。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Entry implements Serializable
    {
        private static final long serialVersionUID = 1L;

        private int seatNo;

        private long userId;

        private String nickName;

        private boolean bot;

        /** 最终身份（终局全亮） */
        private WerewolfRole role;

        private boolean alive;

        private boolean winner;
    }
}
