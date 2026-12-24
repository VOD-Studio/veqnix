package com.lxq.cloud.module.game.mahjong.engine;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 弃牌应答窗口，按距离出牌者的座次记录候选人和表态。
 *
 * @author lxq
 */
@Data
public class MahjongClaim implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String RESPOND_HU = "HU";

    public static final String RESPOND_CHI = "CHI";

    /** 只有下家能吃，记录所选顺子的起牌。 */
    private String chiStart;

    public static final String RESPOND_PENG = "PENG";

    public static final String RESPOND_GANG = "GANG";

    public static final String RESPOND_PASS = "PASS";

    private int discardSeat;

    private String tile;

    /** 可表态座位（已按离出牌者的座位序排列） */
    private List<Integer> pending = new ArrayList<>();

    private Map<Integer, String> responses = new LinkedHashMap<>();

    /** 截止时间（epoch 毫秒） */
    private long deadline;

    public boolean resolved()
    {
        for (Integer seat : pending)
        {
            if (!responses.containsKey(seat))
            {
                return false;
            }
        }
        return true;
    }
}
