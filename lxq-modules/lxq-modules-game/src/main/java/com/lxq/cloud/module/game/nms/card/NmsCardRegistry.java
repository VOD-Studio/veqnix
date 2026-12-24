package com.lxq.cloud.module.game.nms.card;

import com.lxq.cloud.module.game.nms.enums.NmsCardType;
import com.lxq.cloud.module.game.nms.enums.NmsEquipSlot;
import com.lxq.cloud.module.game.nms.enums.NmsSuit;
import lombok.extern.slf4j.Slf4j;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 牛马杀标准牌库注册表（108 张：基本 50 / 及时锦囊 30 / 延时锦囊 8 / 装备 20）。
 *
 * <p>静态不可变：定义在类加载时固化；{@link #validate()} 由 Spring 装配后调用，
 * 总数或编码冲突在启动期报错（对齐"数量不对应用启动报错"的验收口径）。
 * 花色/点数按定义顺序确定性分配（同一张牌每局一致），洗牌由引擎用 SecureRandom 完成。
 *
 * @author lxq
 */
@Slf4j
public final class NmsCardRegistry
{
    // ==================== 基本牌（50） ====================

    /** 攻击牌：对距离内一名目标造成 1 点伤害，可被【无所d谓】抵消；每回合默认限 1 张 */
    public static final String SHANG_QIANG = "SHANG_QIANG";

    /** 防御牌：抵消【上强度】/【出来单挑】/【今晚加班】的效果 */
    public static final String WU_SUO = "WU_SUO";

    /** 自回 1 点体力（不超上限；出牌阶段） */
    public static final String MO_YU = "MO_YU";

    /** 回血/濒死救助：他人濒死时打出救回 1 点体力；救助老板强制获公账 1000 元 */
    public static final String QING_JIA = "QING_JIA";

    // ==================== 及时锦囊（30） ====================

    /** 与一名目标轮流打出【无所d谓】，先不出者受 1 点伤害 */
    public static final String CHU_LAI_DAN_TIAO = "CHU_LAI_DAN_TIAO";

    /** 所有其他存活玩家依次打出【无所d谓】，否则受 1 点伤害（可被【已读不回】抵消） */
    public static final String JIN_WAN_JIA_BAN = "JIN_WAN_JIA_BAN";

    /** 所有其他存活玩家各摸 1 张牌（可被【已读不回】抵消） */
    public static final String GONG_ZUO_BU_BAO_HE = "GONG_ZUO_BU_BAO_HE";

    /** 你摸 2 张牌（可被【已读不回】抵消） */
    public static final String HUA_DA_BING = "HUA_DA_BING";

    /** 距离 1 内一名玩家：夺取 1 张手牌（随机）或 1 件装备 */
    public static final String QIANG_GONG = "QIANG_GONG";

    /** 弃置任意一名玩家区域里的一张牌（手牌随机/装备/判定），无距离限制 */
    public static final String SHUAI_GUO = "SHUAI_GUO";

    /** 距离内装备武器的目标：对其来源指定的玩家打出【上强度】，否则将武器交给来源 */
    public static final String JIE_DAO_SHA_REN = "JIE_DAO_SHA_REN";

    /** 抵消一张及时锦囊的效果（响应牌，非出牌阶段也可打） */
    public static final String YI_DU_BU_HUI = "YI_DU_BU_HUI";

    /** 出牌阶段对自己使用：立即结束出牌阶段并摸 2 张，直到你的下回合开始免疫所有目标类卡牌 */
    public static final String DAI_XIN_LA_SHI = "DAI_XIN_LA_SHI";

    /** 你与目标各选 1 张手牌拼点，点数小者弃 1 张牌并罚 500 元（转入老板公账；平点无事） */
    public static final String HUI_YI_DUI_QI = "HUI_YI_DUI_QI";

    // ==================== 延时锦囊（8） ====================

    /** 置于目标判定区：其判定阶段翻牌，非红桃则跳过本回合出牌阶段 */
    public static final String TIAO_XIU = "TIAO_XIU";

    /** 置于目标判定区：其判定阶段翻牌，非梅花则跳过本回合摸牌阶段 */
    public static final String BO_HUI_SHEN_PI = "BO_HUI_SHEN_PI";

    /** 置于目标判定区：判定阶段翻牌，黑桃 A~5 则扣 2 点体力（无来源）；无论结果转移至下家判定区 */
    public static final String BEI_GUO = "BEI_GUO";

    // ==================== 武器（8，各 1 张） ====================

    /** 距离 2：你被【无所d谓】抵消攻击时，目标须额外弃 1 张手牌 */
    public static final String DING_DING = "DING_DING";

    /** 距离 3：你的【上强度】无视目标防具 */
    public static final String QIYE_WEI_XIN = "QIYE_WEI_XIN";

    /** 距离 4：你的【上强度】命中后，双方各摸 1 张牌 */
    public static final String FEI_SHU = "FEI_SHU";

    /** 距离 2：你的【上强度】命中后，目标须将 1 张手牌置于牌堆顶 */
    public static final String ZHOU_BAO = "ZHOU_BAO";

    /** 距离 3：你的【上强度】被【无所d谓】抵消时，可追加使用 1 张【上强度】（不计次数） */
    public static final String OKR = "OKR";

    /** 距离 3：你的【上强度】被抵消时，弃置目标 1 张牌 */
    public static final String KPI = "KPI";

    /** 距离 2：你的【上强度】命中后，你回复 1 点体力 */
    public static final String JIU_9_6 = "JIU_9_6";

    /** 距离 2：你的【上强度】命中后，目标下回合摸牌阶段被封锁 */
    public static final String JING_YE_XIE_YI = "JING_YE_XIE_YI";

    // ==================== 防具（6）/ 坐骑（6） ====================

    /** 每次受到伤害时翻判定牌：红色花色则防止该伤害（企业微信无视防具） */
    public static final String GONG_WEI_GE_BAN = "GONG_WEI_GE_BAN";

    /** 每次受到伤害时可弃 1 张手牌防止该伤害（无手牌则失效） */
    public static final String MO_YU_HU_DUN = "MO_YU_HU_DUN";

    /** 黑桃【上强度】对你无效（打出时直接失效，仍计入次数） */
    public static final String LI_ZHI_ZHENG_MING = "LI_ZHI_ZHENG_MING";

    /** 防御坐骑（3 张）：其他玩家计算与你的距离 +1 */
    public static final String BBA = "BBA";

    /** 进攻坐骑（3 张）：你计算与其他玩家的距离 -1 */
    public static final String DI_TIE = "DI_TIE";

    // ==================== 注册表 ====================

    private static final Map<String, NmsCardDef> DEFS = new LinkedHashMap<>();

    private static void put(NmsCardDef def)
    {
        if (DEFS.putIfAbsent(def.code(), def) != null)
        {
            throw new IllegalStateException("牛马杀卡牌编码重复：" + def.code());
        }
    }

    static
    {
        // ---- 基本牌 50 ----
        put(new NmsCardDef(SHANG_QIANG, "上强度", NmsCardType.BASIC, null, 0, 24,
                "对攻击范围内一名玩家造成 1 点伤害，其可打出【无所d谓】抵消；每回合限使用 1 张（基础攻击范围 1）"));
        put(new NmsCardDef(WU_SUO, "无所d谓", NmsCardType.BASIC, null, 0, 16,
                "抵消一次【上强度】/【出来单挑】/【今晚加班】对你的效果"));
        put(new NmsCardDef(MO_YU, "摸鱼", NmsCardType.BASIC, null, 0, 6, "出牌阶段对自己使用，回复 1 点体力（不超上限）"));
        put(new NmsCardDef(QING_JIA, "请假", NmsCardType.BASIC, null, 0, 4,
                "出牌阶段回复 1 点体力；也可在任意玩家濒死时打出救回其 1 点体力（救老板强制获公账 1000 元）"));

        // ---- 及时锦囊 30 ----
        put(new NmsCardDef(CHU_LAI_DAN_TIAO, "出来单挑", NmsCardType.INSTANT, null, 0, 2,
                "与目标轮流打出【无所d谓】，先不出者受到 1 点伤害（由你先出）"));
        put(new NmsCardDef(JIN_WAN_JIA_BAN, "今晚加班", NmsCardType.INSTANT, null, 0, 3,
                "所有其他存活玩家按行动顺位依次打出【无所d谓】，否则受到 1 点伤害"));
        put(new NmsCardDef(GONG_ZUO_BU_BAO_HE, "工作不饱和", NmsCardType.INSTANT, null, 0, 3,
                "所有其他存活玩家各摸 1 张牌（出牌者自己不摸）"));
        put(new NmsCardDef(HUA_DA_BING, "画大饼", NmsCardType.INSTANT, null, 0, 4, "你摸 2 张牌"));
        put(new NmsCardDef(QIANG_GONG, "抢功", NmsCardType.INSTANT, null, 0, 4,
                "对距离 1 以内的一名玩家：夺取其 1 张随机手牌或指定 1 件装备"));
        put(new NmsCardDef(SHUAI_GUO, "甩锅", NmsCardType.INSTANT, null, 0, 4,
                "弃置任意一名玩家区域里的 1 张牌（手牌随机/装备/判定区），无距离限制"));
        put(new NmsCardDef(JIE_DAO_SHA_REN, "借刀杀人", NmsCardType.INSTANT, null, 0, 2,
                "对攻击范围内装备武器的目标：令其对另一名指定玩家使用【上强度】，否则将武器交给你"));
        put(new NmsCardDef(YI_DU_BU_HUI, "已读不回", NmsCardType.INSTANT, null, 0, 3,
                "抵消一张正在结算的及时锦囊（响应打出；不消耗出牌次数）"));
        put(new NmsCardDef(DAI_XIN_LA_SHI, "带薪拉屎", NmsCardType.INSTANT, null, 0, 3,
                "对自己使用：立即结束出牌阶段并摸 2 张牌，直到你的下回合开始免疫所有以你为目标的卡牌"));
        put(new NmsCardDef(HUI_YI_DUI_QI, "会议对齐", NmsCardType.INSTANT, null, 0, 2,
                "你与一名目标各选 1 张手牌拼点，点数小者弃 1 张牌并罚 500 元转入老板公账；平点无事"));

        // ---- 延时锦囊 8 ----
        put(new NmsCardDef(TIAO_XIU, "调休", NmsCardType.DELAY, null, 0, 3,
                "置于目标判定区：其判定阶段翻牌，非红桃则本回合跳过出牌阶段"));
        put(new NmsCardDef(BO_HUI_SHEN_PI, "驳回审批", NmsCardType.DELAY, null, 0, 3,
                "置于目标判定区：其判定阶段翻牌，非梅花则本回合跳过摸牌阶段"));
        put(new NmsCardDef(BEI_GUO, "背锅", NmsCardType.DELAY, null, 0, 2,
                "置于目标判定区：其判定阶段翻牌，黑桃 A~5 则扣 2 点体力（无来源）；无论结果都转移至下家判定区"));

        // ---- 武器 8（各 1 张） ----
        put(new NmsCardDef(DING_DING, "钉钉", NmsCardType.EQUIPMENT, NmsEquipSlot.WEAPON, 2, 1,
                "攻击范围 2：你的【上强度】被【无所d谓】抵消时，目标须额外弃 1 张手牌"));
        put(new NmsCardDef(QIYE_WEI_XIN, "企业微信", NmsCardType.EQUIPMENT, NmsEquipSlot.WEAPON, 3, 1,
                "攻击范围 3：你的【上强度】无视目标防具"));
        put(new NmsCardDef(FEI_SHU, "飞书", NmsCardType.EQUIPMENT, NmsEquipSlot.WEAPON, 4, 1,
                "攻击范围 4：你的【上强度】命中后，双方各摸 1 张牌"));
        put(new NmsCardDef(ZHOU_BAO, "周报", NmsCardType.EQUIPMENT, NmsEquipSlot.WEAPON, 2, 1,
                "攻击范围 2：你的【上强度】命中后，目标须将 1 张随机手牌置于牌堆顶"));
        put(new NmsCardDef(OKR, "OKR", NmsCardType.EQUIPMENT, NmsEquipSlot.WEAPON, 3, 1,
                "攻击范围 3：你的【上强度】被抵消时，可从手牌追加 1 张【上强度】继续攻击（不计次数）"));
        put(new NmsCardDef(KPI, "KPI", NmsCardType.EQUIPMENT, NmsEquipSlot.WEAPON, 3, 1,
                "攻击范围 3：你的【上强度】被抵消时，弃置目标 1 张牌"));
        put(new NmsCardDef(JIU_9_6, "996", NmsCardType.EQUIPMENT, NmsEquipSlot.WEAPON, 2, 1,
                "攻击范围 2：你的【上强度】命中后，你回复 1 点体力"));
        put(new NmsCardDef(JING_YE_XIE_YI, "竞业协议", NmsCardType.EQUIPMENT, NmsEquipSlot.WEAPON, 2, 1,
                "攻击范围 2：你的【上强度】命中后，目标下回合摸牌阶段被封锁"));

        // ---- 防具 6 / 坐骑 6（各 2 张） ----
        put(new NmsCardDef(GONG_WEI_GE_BAN, "工位隔板", NmsCardType.EQUIPMENT, NmsEquipSlot.ARMOR, 0, 2,
                "你每次受到伤害时翻 1 张判定牌：红色花色则防止该伤害（企业微信攻击无视防具）"));
        put(new NmsCardDef(MO_YU_HU_DUN, "摸鱼护盾", NmsCardType.EQUIPMENT, NmsEquipSlot.ARMOR, 0, 2,
                "你每次受到伤害时可弃 1 张手牌防止该伤害"));
        put(new NmsCardDef(LI_ZHI_ZHENG_MING, "离职证明", NmsCardType.EQUIPMENT, NmsEquipSlot.ARMOR, 0, 2,
                "黑桃【上强度】对你无效"));
        put(new NmsCardDef(BBA, "BBA", NmsCardType.EQUIPMENT, NmsEquipSlot.HORSE_DEF, 0, 3,
                "防御坐骑：其他玩家计算与你的距离 +1"));
        put(new NmsCardDef(DI_TIE, "地铁", NmsCardType.EQUIPMENT, NmsEquipSlot.HORSE_ATK, 0, 3,
                "进攻坐骑：你计算与其他玩家的距离 -1"));
    }

    private NmsCardRegistry()
    {
    }

    public static NmsCardDef def(String code)
    {
        NmsCardDef def = DEFS.get(code);
        if (def == null)
        {
            throw new IllegalStateException("未知卡牌编码：" + code);
        }
        return def;
    }

    public static boolean contains(String code)
    {
        return DEFS.containsKey(code);
    }

    public static List<NmsCardDef> all()
    {
        return List.copyOf(DEFS.values());
    }

    /** 注册表编码数（验收口径：卡牌名种类数） */
    public static int defCount()
    {
        return DEFS.size();
    }

    /**
     * 构建一局的标准 108 张牌堆（未洗牌；花色/点数确定性分配，洗牌由引擎完成）。
     * uid 从 1 起连续编号，局内唯一。
     */
    public static List<NmsCard> buildDeck()
    {
        List<NmsCard> deck = new ArrayList<>(108);
        NmsSuit[] suits = NmsSuit.values();
        long uid = 0;
        int defIndex = 0;
        for (NmsCardDef def : DEFS.values())
        {
            for (int i = 0; i < def.count(); i++)
            {
                uid++;
                NmsSuit suit = suits[(i + defIndex) % suits.length];
                int rank = 1 + ((i * 5 + defIndex * 3) % 13);
                deck.add(new NmsCard(uid, def.code(), suit, rank));
            }
            defIndex++;
        }
        return deck;
    }

    /** 洗牌（SecureRandom 由引擎注入，保证服务端权威随机） */
    public static void shuffle(List<NmsCard> deck, SecureRandom random)
    {
        Collections.shuffle(deck, random);
    }

    /** 启动期校验：总数必须恰为 108 且基本/锦囊/装备结构正确（装配后调用） */
    public static void validate()
    {
        int total = 0;
        int basic = 0;
        int instant = 0;
        int delay = 0;
        int equipment = 0;
        for (NmsCardDef def : DEFS.values())
        {
            if (def.count() <= 0)
            {
                throw new IllegalStateException("卡牌张数非法：" + def.code());
            }
            total += def.count();
            switch (def.type())
            {
                case BASIC -> basic += def.count();
                case INSTANT -> instant += def.count();
                case DELAY -> delay += def.count();
                case EQUIPMENT -> {
                    equipment += def.count();
                    if (def.isWeapon() == (def.range() <= 0))
                    {
                        throw new IllegalStateException("武器攻击范围配置非法：" + def.code());
                    }
                }
            }
        }
        if (total != 108 || basic != 50 || instant != 30 || delay != 8 || equipment != 20)
        {
            throw new IllegalStateException(String.format(
                    "牛马杀牌库数量校验失败：total=%d(须108) basic=%d(须50) instant=%d(须30) delay=%d(须8) equipment=%d(须20)",
                    total, basic, instant, delay, equipment));
        }
        log.info("牛马杀牌库校验通过：{} 种 {} 张（基本{} 锦囊{} 延时{} 装备{}）",
                DEFS.size(), total, basic, instant, delay, equipment);
    }
}
