package com.lxq.cloud.module.game.nms.engine;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.enums.NmsRole;
import com.lxq.cloud.module.game.nms.enums.NmsSuit;
import lombok.Data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 牛马杀玩家状态（引擎内存态；敏感字段严禁在 VO 直出——快照按接收者脱敏）。
 *
 * @author lxq
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class NmsPlayerState
{
    /** 座位号（0 起环坐） */
    private int seat;

    /** 用户 ID（机器人补位为负数虚拟 ID） */
    private long userId;

    /** 展示昵称（开局由服务层写入：真人取 sys_user.nick_name，机器人取"AI·xx"；日志/提示一律用它，禁止 P 编号） */
    private String nickName;

    /** 是否机器人 */
    private boolean bot;

    /** 机器人难度（bot=true 时有效） */
    private String botLevel;

    /** 身份（老板明牌；他人 MASKED 直到出局翻牌） */
    private NmsRole role;

    /** 体力 */
    private int hp;

    /** 体力上限（老板 6 / 员工 4） */
    private int maxHp;

    /** 存款（老板恒 0，资金在公账） */
    private int money;

    /** 严重负债（生活成本扣至负数未补齐） */
    private boolean inDebt;

    /** 存活 */
    private boolean alive = true;

    /** 死因（结算展示） */
    private String deathReason;

    /** 击杀者座位（击杀奖惩审计） */
    private Integer killerSeat;

    // ---- 牌区 ----

    /** 手牌 */
    private List<NmsCard> hand = new ArrayList<>();

    /** 武器 */
    private NmsCard weapon;

    /** 防具 */
    private NmsCard armor;

    /** 防御坐骑（BBA） */
    private NmsCard horseDef;

    /** 进攻坐骑（地铁） */
    private NmsCard horseAtk;

    /** 判定区（延时锦囊，下标 0 为先判定） */
    private List<NmsCard> judgeArea = new ArrayList<>();

    /** 已持有常驻技能 */
    private List<NmsSkillState> skills = new ArrayList<>();

    // ---- 回合内临时标记（每回合清理） ----

    /** 本回合已使用【上强度】次数（默认限 1） */
    private int upperUsed;

    /** 本回合消费摸牌（1000 元换 1 张）次数（限 1） */
    private int buyDrawUsed;

    /** 本回合是否使用过攻击类牌（摸鱼圣手判定） */
    private boolean attackedThisTurn;

    /** 跳过出牌阶段（调休判定失败/带薪拉屎） */
    private boolean skipPlay;

    /** 跳过摸牌阶段（驳回审批判定失败） */
    private boolean skipDraw;

    /** 摸牌封锁（竞业协议命中，下个摸牌阶段消耗） */
    private boolean drawSealed;

    /** 免疫目标类卡牌（带薪拉屎，到下回合开始） */
    private boolean immuneTargets;

    /** 禁止上强度（老板误杀忠臣惩罚，到下回合结束） */
    private boolean forbidAttack;

    /** 跳过判定（无——预留） */
    private boolean skipJudge;

    /** 技能使用记账（code → 次数；区分局/轮级由技能定义解释） */
    private Map<String, Integer> skillUses = new HashMap<>();

    // ---- 便捷方法 ----

    @JsonIgnore
    public boolean isBoss()
    {
        return role == NmsRole.BOSS;
    }

    public NmsCard findByUid(long uid)
    {
        for (NmsCard card : hand)
        {
            if (card.uid() == uid)
            {
                return card;
            }
        }
        return null;
    }

    public NmsCard equipmentOf(String code)
    {
        if (weapon != null && weapon.code().equals(code))
        {
            return weapon;
        }
        if (armor != null && armor.code().equals(code))
        {
            return armor;
        }
        if (horseDef != null && horseDef.code().equals(code))
        {
            return horseDef;
        }
        if (horseAtk != null && horseAtk.code().equals(code))
        {
            return horseAtk;
        }
        return null;
    }

    public boolean hasWeapon(String code)
    {
        return weapon != null && weapon.code().equals(code);
    }

    public boolean hasArmor(String code)
    {
        return armor != null && armor.code().equals(code);
    }

    public boolean hasSkill(String code)
    {
        return skills.stream().anyMatch(s -> s.getCode().equals(code));
    }

    public NmsSkillState skill(String code)
    {
        return skills.stream().filter(s -> s.getCode().equals(code)).findFirst().orElse(null);
    }

    /** 红色手牌数（拼点等 UI 辅助；派生值不序列化） */
    @JsonIgnore
    public long countRedHand()
    {
        return hand.stream().filter(c -> c.suit() == NmsSuit.HEART || c.suit() == NmsSuit.DIAMOND).count();
    }
}
