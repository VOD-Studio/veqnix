package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfLog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 我的可用行动（按当前阶段由引擎合法动作推导；前端按钮只按此渲染，规则判定全在服务端）。
 *
 * @author lxq
 */
@Data
public class WerewolfOptionsVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 当前阶段是否轮到我行动 */
    private Boolean canAct;

    /** 可用动作类型（WerewolfActionType 枚举名） */
    private List<String> actions = new ArrayList<>();

    /** 可选目标座位（守护/击杀/查验/毒药/投票/开枪） */
    private List<Integer> targets = new ArrayList<>();

    /** 女巫专用：今夜被袭击者座位（null=无人被袭击/非女巫） */
    private Integer witchKnownVictim;

    /** 女巫专用：解药/毒药是否已用 */
    private Boolean witchSaveUsed;

    private Boolean witchPoisonUsed;

    /** 守卫专用：上一夜守护的座位（-1=空守；该座位今晚不可再守） */
    private Integer guardBlockedSeat;

    /** 预言家专用：累计查验记录（座位 → 是否狼人） */
    private Map<Integer, Boolean> seerChecks = new LinkedHashMap<>();

    /** 狼人专用：同伴座位（互见；不含自己） */
    private List<Integer> wolfMates = new ArrayList<>();
    /** 狼人专用：夜晚狼频道私聊（ WerewolfLog.no=序号,seat=发言座位,text=内容） */
    private List<WerewolfLog> wolfChats = new ArrayList<>();

    /** 投票阶段是否已表态 */
    private Boolean voted;

    /** 文本输入上限（发言/狼频道 200） */
    private Integer textMax = 200;
}
