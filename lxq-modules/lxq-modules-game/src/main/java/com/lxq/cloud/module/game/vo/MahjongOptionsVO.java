package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 某座位当前合法动作与提示（引擎权威计算，前端只做展示；服务端仍对每个动作全量校验）。
 *
 * @author lxq
 */
@Data
public class MahjongOptionsVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 是否轮到我表态/出牌 */
    private Boolean myTurn = false;

    private Boolean canHu = false;

    /** 可暗杠的牌（DRAWN 期 4 张在手） */
    private List<String> anGang = new ArrayList<>();

    /** 可补杠的牌（DRAWN 期已有碰且手握第 4 张） */
    private List<String> buGang = new ArrayList<>();

    /** 吃牌时可选的顺子起牌 */
    private List<String> chiStarts = new ArrayList<>();

    private Boolean canPeng = false;

    private Boolean canMingGang = false;

    private Boolean canPass = false;

    /** 是否处于待出牌状态 */
    private Boolean mustDiscard = false;

    /** 合法可出的牌（去重有序；红中按规则排除） */
    private List<String> legalDiscards = new ArrayList<>();

    /** 听牌提示（打出某张后所听之牌；仅本人） */
    private List<MahjongTingVO> ting = new ArrayList<>();
}
