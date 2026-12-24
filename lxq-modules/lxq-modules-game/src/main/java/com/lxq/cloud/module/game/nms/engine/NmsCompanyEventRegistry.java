package com.lxq.cloud.module.game.nms.engine;

import lombok.extern.slf4j.Slf4j;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 牛马杀公司事件注册表（每整圈结算时服务器随机抽 1 张立即生效）。
 *
 * <p>事件效果实现为引擎内的 EffectCode 分派（对核心玩法影响最小的落地释义，收录 RULES_ISSUES.md）。
 *
 * @author lxq
 */
@Slf4j
public final class NmsCompanyEventRegistry
{
    /** 全员(除老板)付 200 元入公账 */
    public static final String TEAM_BUILDING = "TEAM_BUILDING";

    /** 所有存活员工各 +300 元（公账支出，公账不足发到空） */
    public static final String PROJECT_BONUS = "PROJECT_BONUS";

    /** 老板公账 +500 元 */
    public static final String COST_DOWN = "COST_DOWN";

    /** 全员各随机弃 1 张手牌（无手牌跳过） */
    public static final String DECORATE = "DECORATE";

    /** 体力最低的 1 名存活员工摸 2 张牌 */
    public static final String SECRET_OVERTIME = "SECRET_OVERTIME";

    /** 所有存活员工各摸 1 张牌 */
    public static final String WINDFALL = "WINDFALL";

    /** 随机 1 名牛马员工 -1 体力（至少保留 1 点；2026-09-17 平衡性调整，原为全体牛马） */
    public static final String LAYOFF_RUMOR = "LAYOFF_RUMOR";

    /** 本圈绩效奖金翻倍（最高票 +3000 / 最低票 -3000） */
    public static final String YEAR_BEST = "YEAR_BEST";

    /** 无事发生（占位玩笑事件） */
    public static final String NOTHING = "NOTHING";

    /**
     * 事件定义。
     */
    public record NmsCompanyEvent(String code, String name, String description)
    {
    }

    private static final List<NmsCompanyEvent> EVENTS = List.of(
            new NmsCompanyEvent(TEAM_BUILDING, "团建聚餐", "所有员工（除老板）支付 200 元转入公司公账"),
            new NmsCompanyEvent(PROJECT_BONUS, "项目奖金", "所有存活员工各获得 300 元（公账支出，发到公账空为止）"),
            new NmsCompanyEvent(COST_DOWN, "降本增效", "老板公账增加 500 元"),
            new NmsCompanyEvent(DECORATE, "办公室装修", "所有存活玩家各随机弃 1 张手牌"),
            new NmsCompanyEvent(SECRET_OVERTIME, "神秘加班", "体力最低的 1 名存活员工摸 2 张牌"),
            new NmsCompanyEvent(WINDFALL, "行业风口", "所有存活员工各摸 1 张牌（老板作为资本方不参与，靠公账而非手牌）"),
            new NmsCompanyEvent(LAYOFF_RUMOR, "裁员传闻", "随机 1 名牛马员工体力 -1（至少保留 1 点）"),
            new NmsCompanyEvent(YEAR_BEST, "年终评优", "本圈绩效暗投奖金翻倍"),
            new NmsCompanyEvent(NOTHING, "无事发生", "什么都没有发生，继续上班"));

    private static final Map<String, NmsCompanyEvent> INDEX =
            EVENTS.stream().collect(Collectors.toMap(NmsCompanyEvent::code, Function.identity()));

    private NmsCompanyEventRegistry()
    {
    }

    public static NmsCompanyEvent def(String code)
    {
        NmsCompanyEvent event = INDEX.get(code);
        if (event == null)
        {
            throw new IllegalStateException("未知公司事件：" + code);
        }
        return event;
    }

    public static List<NmsCompanyEvent> all()
    {
        return EVENTS;
    }

    /** 随机抽 1 个事件（服务端权威随机） */
    public static NmsCompanyEvent roll(SecureRandom random)
    {
        return EVENTS.get(random.nextInt(EVENTS.size()));
    }

    /** 启动期校验（装配后调用） */
    public static void validate()
    {
        if (EVENTS.size() != INDEX.size())
        {
            throw new IllegalStateException("牛马杀公司事件编码重复");
        }
        log.info("牛马杀公司事件注册表校验通过：{} 个事件", EVENTS.size());
    }
}
