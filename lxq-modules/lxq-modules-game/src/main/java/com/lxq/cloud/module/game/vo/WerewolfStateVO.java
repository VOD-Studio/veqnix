package com.lxq.cloud.module.game.vo;

import com.lxq.cloud.module.game.werewolf.engine.WerewolfLog;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfRuleConfig;
import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 狼人杀按人脱敏快照（主推送帧 werewolf.state / REST 详情同构）。
 *
 * <p>脱敏红线：他人 role 恒 null（狼人同伴互见/终局全员亮牌除外）；夜晚行动阶段
 * currentSeat 只对行动者本人透出；投票内容进行中不公开（只给已表态人数）；公开日志
 * 不含任何夜晚行动内容。
 *
 * @author lxq
 */
@Data
public class WerewolfStateVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    private String gameType;

    /** WAITING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED */
    private String status;

    /** 板子配置（开局后不变,如实展示） */
    private WerewolfRuleConfig rule;

    private String ruleSummary;

    /** 天数（第一夜=1） */
    private Integer dayNo;

    /** GUARD/WOLF/SEER/WITCH/SPEECH/VOTE/SHOT；等待/终局 null */
    private String phase;

    /** 阶段文案（按查看者视角:夜晚行动只对行动者显示具体步骤,他人只见"天黑请闭眼"） */
    private String phaseName;

    /** 当前待动作座位（脱敏见类注释） */
    private Integer currentSeat;

    /** 截止时间（epoch 毫秒） */
    private Long deadline;

    /** 服务器时间（前端时钟校准） */
    private Long serverTime;

    private Integer version;

    private Integer mySeat;

    /** 我的身份（ spectator 为 null） */
    private String myRole;

    private String myCamp;

    private WerewolfOptionsVO myOptions;

    /** 当前白天发言顺序（夜晚/等待期空） */
    private List<Integer> speechOrder = new ArrayList<>();

    /** 今日已完成发言座位 */
    private List<Integer> spokenSeats = new ArrayList<>();

    /** 投票阶段已表态人数（不公开内容） */
    private Integer voteCommitted;

    /** 存活人数 */
    private Integer aliveCount;

    private List<WerewolfSeatVO> seats = new ArrayList<>();

    /** 公开日志（最近 80 条；只含白天公告与公开发言） */
    private List<WerewolfLog> logs = new ArrayList<>();

    /** 结算明细（终局填充） */
    private WerewolfOverVO over;

    private Long ownerId;
}
