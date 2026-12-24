package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 牛马杀按人脱敏快照（主推送帧 nms.state / REST 详情同构）。
 * 手牌只发本人；他人身份 MASKED（老板/出局者除外）；经济流水只发本人与公账条目。
 *
 * @author lxq
 */
@Data
public class NmsStateVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    private String gameType;

    private Integer playerMode;

    /** SIMPLE/NORMAL/HARD */
    private String botLevel;

    /** WAITING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED */
    private String status;

    private Integer round;

    /** 当前阶段（ PICK/PREPARE/JUDGE/DRAW/PLAY/DISCARD/END/VOTE/SETTLE；终局 null） */
    private String phase;

    /** 当前待动作座位（出牌者/被询问者/收集中为首个未提交者） */
    private Integer currentSeat;

    /** 截止时间（epoch 毫秒） */
    private Long deadline;

    /** 服务器时间（前端时钟校准） */
    private Long serverTime;

    /** 状态版本 */
    private Integer version;

    private Integer mySeat;

    /** 是否轮到我动作/应答 */
    private Boolean myTurn;

    /** 我的身份（本人必得；WAITING 期为 null） */
    private String myRole;

    /** 我的手牌（仅本人） */
    private List<NmsCardVO> myHand;

    /** 我的体力/存款 */
    private Integer myHp;

    private Integer myMoney;

    private Boolean myInDebt;

    /** 我的常驻技能 */
    private List<NmsSkillVO> mySkills;

    /** 我的待办提示（null=无） */
    private NmsPromptVO prompt;

    /** 全桌座位视图（已按我脱敏） */
    private List<NmsSeatVO> seats;

    /** 老板座位（明牌） */
    private Integer bossSeat;

    /** 公司公账（公开） */
    private Integer companyMoney;

    /** 当前公司事件 */
    private String companyEvent;

    private String companyEventName;

    private String companyEventDescription;

    private Integer companyEventRound;

    /** 绩效投票进度（收集期：已提交座位） */
    private List<Integer> voteSubmitted;

    private Integer voteTotal;

    /** 摸牌堆/弃牌堆数量（公开） */
    private Integer drawPileCount;

    private Integer discardCount;

    /** 公开日志（最近 80 条） */
    private List<NmsLogVO> logs;

    /** 桌面出牌记录（公开，最近 16 条：谁打出了哪些牌） */
    private List<NmsTablePlayVO> recentPlays;

    /** 我的经济流水 + 公账流水（仅本人可见） */
    private List<NmsEcoVO> ecoLogs;

    /** 可玩性提示：handCardUid → 合法目标座位列表（展示高亮用；服务端仍全量校验） */
    private Map<Long, List<Integer>> playTargets;

    /** 结算明细（终局填充） */
    private NmsOverVO over;

    /** 房主 ID */
    private Long ownerId;
}
