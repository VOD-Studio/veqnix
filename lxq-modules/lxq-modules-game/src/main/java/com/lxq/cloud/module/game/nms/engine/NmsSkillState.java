package com.lxq.cloud.module.game.nms.engine;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 牛马杀常驻技能持有态（开局 2 选 1 / 第 4 轮高级卡 2 选 1 后挂到玩家身上）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NmsSkillState
{
    /** 技能编码（NmsSkillRegistry） */
    private String code;

    /** 档位：normal=开局发放 advanced=第 4 轮发放 */
    private String level;

    /** 本轮已用次数（轮级技能重置） */
    private int usedThisRound;

    /** 本局已用次数（局级技能） */
    private int usedThisGame;

    /** 附带记忆位（如精神股东记"老板存活"快照，"1"=开/"0"=关） */
    private String memo = "0";

    public static boolean flagOn(String memo)
    {
        return "1".equals(memo);
    }
}
