package com.lxq.cloud.module.game.werewolf.engine;

import com.lxq.cloud.module.game.werewolf.enums.WerewolfActionType;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfPhase;

import java.util.List;
import java.util.Random;

/**
 * 狼人杀机器人决策脑（纯静态；服务层经真人同款 {@link WerewolfEngine#act} 执行，
 * 严禁直改状态）。
 *
 * <p>决策一律先取 {@link WerewolfEngine#legalActions}/{@link WerewolfEngine#legalTargets}
 * （合法动作由引擎算好）再选择；信息边界与真人一致——机器人也不知道别人的身份。
 *
 * @author lxq
 */
public final class WerewolfBotBrain
{
    /** 机器人发言语料（白天公开发言；按座位与天数取值,稳定可回放） */
    private static final String[] SPEECH_LINES = {
            "我这边没有太多信息,先听大家的",
            "昨晚的情况大家都在盘,我先表个态",
            "请对跳身份的把逻辑讲清楚",
            "我先过,把时间留给有信息的人",
            "我的判断在后置位,先听后发言",
            "这一轮信息有限,投票请谨慎",
            "身份要理性判断,别误伤好人",
            "我把话筒交给下一位",
            "发言都听到了,等下投票见真章",
            "狼人要藏好,好人要敢说",
            "我再想想,先简单说这么多",
            "大家不要急,细节里一定有破绽"
    };

    private WerewolfBotBrain()
    {
    }

    /** 为 seat 决策一个当前阶段的合法动作（引擎 act 内会再权威校验一次） */
    public static WerewolfAction decide(WerewolfGameState s, int seat)
    {
        Random random = s.getRandom();
        List<Integer> targets = WerewolfEngine.legalTargets(s, seat);
        return switch (s.getPhase())
        {
            case GUARD -> {
                // 七成概率守人,三成空守(避免每夜满守,更接近真人节奏)
                if (!targets.isEmpty() && random.nextInt(10) < 7)
                {
                    yield WerewolfAction.guard(targets.get(random.nextInt(targets.size())));
                }
                yield WerewolfAction.guard(null);
            }
            case WOLF -> {
                // 优先刀神职线索没有,随机刀一个好人;偶发空刀
                if (!targets.isEmpty() && random.nextInt(10) < 9)
                {
                    yield WerewolfAction.wolfKill(targets.get(random.nextInt(targets.size())));
                }
                yield WerewolfAction.wolfKill(null);
            }
            case SEER -> {
                // 已验过的不重复(legalTargets 已排除? 未排除,这里自己过滤),全验过则跳过
                List<Integer> fresh = new java.util.ArrayList<>();
                for (Integer target : targets)
                {
                    if (!s.getSeerChecks().containsKey(target))
                    {
                        fresh.add(target);
                    }
                }
                if (!fresh.isEmpty())
                {
                    yield WerewolfAction.seerCheck(fresh.get(random.nextInt(fresh.size())));
                }
                yield WerewolfAction.seerSkip();
            }
            case WITCH -> decideWitch(s, seat, random);
            case SPEECH -> WerewolfAction.speechDone(
                    SPEECH_LINES[(seat * 5 + s.getDayNo() * 3) % SPEECH_LINES.length]);
            case VOTE -> {
                // 狼人协同推好人:随机投非狼;好人随机投(15% 弃票)
                if (s.player(seat).isWolf() && !targets.isEmpty())
                {
                    List<Integer> goods = new java.util.ArrayList<>();
                    for (Integer target : targets)
                    {
                        if (!s.player(target).isWolf())
                        {
                            goods.add(target);
                        }
                    }
                    if (!goods.isEmpty())
                    {
                        yield WerewolfAction.vote(goods.get(random.nextInt(goods.size())));
                    }
                }
                if (!targets.isEmpty() && random.nextInt(100) >= 15)
                {
                    yield WerewolfAction.vote(targets.get(random.nextInt(targets.size())));
                }
                yield WerewolfAction.voteAbstain();
            }
            case SHOT -> {
                if (!targets.isEmpty())
                {
                    yield WerewolfAction.hunterShot(targets.get(random.nextInt(targets.size())));
                }
                yield WerewolfAction.hunterSkip();
            }
        };
    }

    /** 女巫机器人:有救且救得(自救受规则约束)时七成救;第二天起两成概率毒人 */
    private static WerewolfAction decideWitch(WerewolfGameState s, int seat, Random random)
    {
        List<WerewolfActionType> actions = WerewolfEngine.legalActions(s, seat);
        WerewolfPlayerState player = s.player(seat);
        boolean saveLegal = actions.contains(WerewolfActionType.WITCH_SAVE);
        if (saveLegal && s.getNightVictim() != null && random.nextInt(10) < 7)
        {
            return WerewolfAction.witchSave();
        }
        if (!player.isWitchPoisonUsed() && s.getDayNo() >= 2 && random.nextInt(100) < 20)
        {
            List<Integer> targets = WerewolfEngine.legalTargets(s, seat);
            if (!targets.isEmpty())
            {
                return WerewolfAction.witchPoison(targets.get(random.nextInt(targets.size())));
            }
        }
        return WerewolfAction.witchSkip();
    }
}
