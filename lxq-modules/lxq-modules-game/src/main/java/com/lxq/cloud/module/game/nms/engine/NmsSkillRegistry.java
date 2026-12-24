package com.lxq.cloud.module.game.nms.engine;

import com.lxq.cloud.module.game.nms.enums.NmsRole;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 牛马杀常驻技能注册表（开局普通卡 2 选 1；第 4 轮整圈结束高级卡 2 选 1）。
 *
 * <p>规则文档未给出技能细则（仅给出技能名），此处为对核心玩法影响最小的落地释义，
 * 全部收录 RULES_ISSUES.md；触发钩子在 NmsEngine 中按 code 生效。
 *
 * @author lxq
 */
@Slf4j
public final class NmsSkillRegistry
{
    /** 档位 */
    public static final String NORMAL = "normal";

    public static final String ADVANCED = "advanced";

    // ==================== 技能编码常量 ====================

    /** 老板：股权激励 */
    public static final String GU_QUAN = "GU_QUAN";

    /** 老板：铁腕管理 */
    public static final String TIE_WAN = "TIE_WAN";

    /** 老板：空降高管 */
    public static final String KONG_JIANG = "KONG_JIANG";

    /** 老板：优化名单 */
    public static final String YOU_HUA = "YOU_HUA";

    /** 员工：老油条 */
    public static final String LAO_YOU_TIAO = "LAO_YOU_TIAO";

    /** 员工：卷王 */
    public static final String JUAN_WANG = "JUAN_WANG";

    /** 员工：甩锅高手 */
    public static final String SHUAI_GUO_GAO_SHOU = "SHUAI_GUO_GAO_SHOU";

    /** 员工：摸鱼圣手 */
    public static final String MO_YU_SHENG_SHOU = "MO_YU_SHENG_SHOU";

    /** 员工：关系户 */
    public static final String GUAN_XI_HU = "GUAN_XI_HU";

    /** 员工：双面间谍 */
    public static final String SHUANG_MIAN = "SHUANG_MIAN";

    /** 高级：加薪谈判 */
    public static final String JIA_XIN = "JIA_XIN";

    /** 高级：越级上报 */
    public static final String YUE_JI = "YUE_JI";

    /** 高级：团队协作 */
    public static final String TUAN_DUI = "TUAN_DUI";

    /** 高级：数据造假 */
    public static final String SHU_JU = "SHU_JU";

    /** 高级：精神股东 */
    public static final String JING_SHEN_GU_DONG = "JING_SHEN_GU_DONG";

    /** 高级：离职威胁 */
    public static final String LI_ZHI_WEI_XIE = "LI_ZHI_WEI_XIE";

    /**
     * 技能定义。
     *
     * @param code        编码
     * @param name        名称
     * @param owner       归属身份（null=任意身份可选）
     * @param level       normal/advanced
     * @param passive     是否锁定技（无主动发动，自动生效）
     * @param budget      使用预算：0=锁定/被动，&gt;0=每局次数上限，-1=每轮 1 次
     * @param description 释义
     */
    public record NmsSkill(String code, String name, NmsRole owner, String level, boolean passive,
            int budget, String description)
    {
    }

    private static final Map<String, NmsSkill> SKILLS = new LinkedHashMap<>();

    private static void put(NmsSkill skill)
    {
        if (SKILLS.putIfAbsent(skill.code(), skill) != null)
        {
            throw new IllegalStateException("牛马杀技能编码重复：" + skill.code());
        }
    }

    static
    {
        // ---- 老板技能（4） ----
        put(new NmsSkill(GU_QUAN, "股权激励", NmsRole.BOSS, NORMAL, false, 2,
                "出牌阶段可发动（每局 2 次）：支付公账 1000 元，令一名存活玩家摸 2 张牌"));
        put(new NmsSkill(TIE_WAN, "铁腕管理", NmsRole.BOSS, NORMAL, false, -1,
                "你的【上强度】被【无所d谓】抵消时，可弃 1 张手牌令此攻击依然生效（每轮 1 次）"));
        put(new NmsSkill(KONG_JIANG, "空降高管", NmsRole.BOSS, NORMAL, false, 1,
                "出牌阶段可发动（每局 1 次）：弃 2 张手牌，视为对攻击范围内一名目标使用【上强度】（不计次数）"));
        put(new NmsSkill(YOU_HUA, "优化名单", NmsRole.BOSS, NORMAL, true, 3,
                "锁定技：每当一名其他玩家出局，你摸 2 张牌（每局至多 3 次）"));

        // ---- 员工技能（6） ----
        put(new NmsSkill(LAO_YOU_TIAO, "老油条", null, NORMAL, true, 0, "锁定技：你的手牌上限 +1"));
        put(new NmsSkill(JUAN_WANG, "卷王", null, NORMAL, true, 0, "锁定技：摸牌阶段你多摸 1 张牌"));
        put(new NmsSkill(SHUAI_GUO_GAO_SHOU, "甩锅高手", null, NORMAL, false, -1,
                "你受到伤害后，可弃 1 张手牌对伤害来源造成 1 点伤害（每轮 1 次；无来源则不可发动）"));
        put(new NmsSkill(MO_YU_SHENG_SHOU, "摸鱼圣手", null, NORMAL, true, 0,
                "锁定技：结束阶段，若你本回合未使用过攻击类牌，摸 1 张牌"));
        put(new NmsSkill(GUAN_XI_HU, "关系户", null, NORMAL, true, 0, "锁定技：其他玩家计算与你的距离 +1"));
        put(new NmsSkill(SHUANG_MIAN, "双面间谍", null, NORMAL, true, 0,
                "锁定技：每当一名其他玩家出局，你摸 1 张牌"));

        // ---- 高级常驻卡（6，第 4 轮整圈结束 2 选 1，任意身份） ----
        put(new NmsSkill(JIA_XIN, "加薪谈判", null, ADVANCED, false, 1,
                "出牌阶段可发动（每局 1 次）：与老板拼点（各选 1 张手牌），赢则从公账取 1000 元入私囊；老板不可选择"));
        put(new NmsSkill(YUE_JI, "越级上报", null, ADVANCED, true, 0, "锁定技：你的【甩锅】【抢功】无距离限制"));
        put(new NmsSkill(TUAN_DUI, "团队协作", null, ADVANCED, false, 2,
                "任意玩家濒死时（含你自己），你可弃 2 张手牌令其回复 1 点体力（每局 2 次）"));
        put(new NmsSkill(SHU_JU, "数据造假", null, ADVANCED, true, 0, "锁定技：你参与拼点时点数 +2"));
        put(new NmsSkill(JING_SHEN_GU_DONG, "精神股东", null, ADVANCED, true, 0,
                "锁定技：老板存活时，你的手牌上限 +1"));
        put(new NmsSkill(LI_ZHI_WEI_XIE, "离职威胁", null, ADVANCED, false, 1,
                "出牌阶段可发动（每局 1 次，你的体力 ≤2）：从公账夺取 1000 元（不足则全取）并摸 1 张牌"));
    }

    private NmsSkillRegistry()
    {
    }

    public static NmsSkill def(String code)
    {
        NmsSkill skill = SKILLS.get(code);
        if (skill == null)
        {
            throw new IllegalStateException("未知技能编码：" + code);
        }
        return skill;
    }

    public static boolean contains(String code)
    {
        return SKILLS.containsKey(code);
    }

    public static List<NmsSkill> all()
    {
        return List.copyOf(SKILLS.values());
    }

    /** 发放候选池（normal 按身份过滤；advanced 全量） */
    public static List<NmsSkill> pool(String level, NmsRole role)
    {
        List<NmsSkill> result = new ArrayList<>();
        for (NmsSkill skill : SKILLS.values())
        {
            if (!skill.level().equals(level))
            {
                continue;
            }
            if (NORMAL.equals(level) && skill.owner() != null && skill.owner() != role)
            {
                continue;
            }
            result.add(skill);
        }
        return result;
    }

    /** 随机抽 2 张不重复候选（发放 2 选 1） */
    public static List<NmsSkill> offerTwo(String level, NmsRole role, java.security.SecureRandom random)
    {
        List<NmsSkill> pool = new ArrayList<>(pool(level, role));
        Collections.shuffle(pool, random);
        return pool.subList(0, Math.min(2, pool.size()));
    }

    /** 启动期校验（装配后调用）：编码唯一（map 语义已保证）+ 至少 16 个技能 */
    public static void validate()
    {
        if (SKILLS.size() < 16)
        {
            throw new IllegalStateException("牛马杀技能注册表不完整：" + SKILLS.size());
        }
        log.info("牛马杀技能注册表校验通过：{} 个技能", SKILLS.size());
    }
}
