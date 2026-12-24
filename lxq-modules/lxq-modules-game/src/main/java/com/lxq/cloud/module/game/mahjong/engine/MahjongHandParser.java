package com.lxq.cloud.module.game.mahjong.engine;

import com.lxq.cloud.module.game.mahjong.enums.MahjongFan;
import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;

import java.util.ArrayList;
import java.util.List;

/**
 * 胡牌判定与番型（纯静态；红中为赖子时可替代任意牌）。
 *
 * <p>算法：手牌转 34 维计数向量，先把赖子剥离得到 wild 张；标准型枚举将牌（可用 0/1/2 张真牌 +
 * 赖子补齐），剩余牌拆成面子所需的最少赖子数 ≤ 剩余赖子即胡（{@link #minWilds} 对每个下标只尝试
 * "刻子"与"顺子起点"两种消费方式，指数级但 14 张内极小）；七对按单张数与赖子奇偶判定。
 *
 * <p>番型：形状番（平胡/碰碰胡/七对）恰取番值最高者，清一色叠加，杠上开花/海底捞月按情境叠加；
 * 番值全部来自 {@link MahjongRuleConfig#fan(MahjongFan)}。
 *
 * @author lxq
 */
public final class MahjongHandParser
{
    private static final int INF = 99;

    private MahjongHandParser()
    {
    }

    // ==================== 胡牌判定 ====================

    /** 胡牌判定：手牌张数必须恰为 14-3×面子数（摸牌/补牌后的 14 张态） */
    public static boolean canHu(List<String> hand, List<MahjongMeld> melds, String wild)
    {
        int meldCount = meldCount(melds);
        if (hand == null || meldCount > 4 || hand.size() != 14 - 3 * meldCount)
        {
            return false;
        }
        int[] counts = MahjongTiles.counts(hand);
        int wilds = stripWild(counts, wild);
        return standardHu(counts, wilds, true) || sevenPairs(counts, wilds, meldCount);
    }

    /** 可胡的形状番（番值最高者）；不可胡返回 null */
    public static MahjongFan shape(List<String> hand, List<MahjongMeld> melds, String wild, MahjongRuleConfig rule)
    {
        int meldCount = meldCount(melds);
        if (hand == null || meldCount > 4 || hand.size() != 14 - 3 * meldCount)
        {
            return null;
        }
        int[] counts = MahjongTiles.counts(hand);
        int wilds = stripWild(counts, wild);
        MahjongFan best = null;
        if (standardHu(counts, wilds, true))
        {
            best = MahjongFan.PING_HU;
            if ((melds == null || melds.stream().noneMatch(m -> m.getKind() == MahjongMeldKind.CHI))
                    && standardHu(counts.clone(), wilds, false) && rule.fan(MahjongFan.PENG_PENG) > rule.fan(best))
            {
                best = MahjongFan.PENG_PENG;
            }
        }
        if (sevenPairs(counts, wilds, meldCount)
                && (best == null || rule.fan(MahjongFan.QI_DUI) > rule.fan(best)))
        {
            best = MahjongFan.QI_DUI;
        }
        return best;
    }

    /** 清一色：手牌与副露中的非赖子牌同为一种数牌花色（其余字牌破色） */
    public static boolean isQingYiSe(List<String> hand, List<MahjongMeld> melds, String wild)
    {
        String suit = null;
        for (String tile : hand)
        {
            if (tile.equals(wild))
            {
                continue;
            }
            String current = MahjongTiles.suitOf(tile);
            if (current == null)
            {
                return false;
            }
            if (suit == null)
            {
                suit = current;
            }
            else if (!suit.equals(current))
            {
                return false;
            }
        }
        if (melds != null)
        {
            for (MahjongMeld meld : melds)
            {
                if (meld.getTile() == null || meld.getTile().equals(wild))
                {
                    continue;
                }
                String current = MahjongTiles.suitOf(meld.getTile());
                if (current == null || (suit != null && !suit.equals(current)))
                {
                    return false;
                }
                suit = current;
            }
        }
        return true;
    }

    /** 番型拆解（不可胡返回空表；afterKong=杠后补牌即胡，lastTile=摸走最后一张即胡） */
    public static List<MahjongFanItem> fans(List<String> hand, List<MahjongMeld> melds, MahjongRuleConfig rule,
            boolean afterKong, boolean lastTile)
    {
        List<MahjongFanItem> items = new ArrayList<>();
        String wild = wildOf(rule);
        MahjongFan shape = shape(hand, melds, wild, rule);
        if (shape == null)
        {
            return items;
        }
        items.add(item(shape, rule));
        if (isQingYiSe(hand, melds, wild))
        {
            items.add(item(MahjongFan.QING_YI_SE, rule));
        }
        if (afterKong)
        {
            items.add(item(MahjongFan.GANG_SHANG_KAI, rule));
        }
        if (lastTile)
        {
            items.add(item(MahjongFan.HAI_DI_LAO_YUE, rule));
        }
        return items;
    }

    /** 听牌：13-3×面子数 张手牌再摸哪些牌可胡（按牌池牌种；赖子本身恒可为听张） */
    public static List<String> waits(List<String> hand, List<MahjongMeld> melds, MahjongRuleConfig rule)
    {
        List<String> result = new ArrayList<>();
        int meldCount = meldCount(melds);
        if (hand == null || hand.size() != 13 - 3 * meldCount)
        {
            return result;
        }
        String wild = wildOf(rule);
        List<String> probe = new ArrayList<>(hand);
        for (String code : rule.poolKinds())
        {
            probe.add(code);
            if (canHu(probe, melds, wild))
            {
                result.add(code);
            }
            probe.remove(probe.size() - 1);
        }
        return result;
    }

    /** 标准型（4 面子 + 1 将）判定；counts 中赖子须已剥离 */
    static boolean standardHu(int[] counts, int wilds, boolean allowSequences)
    {
        for (int pair = 0; pair < MahjongTiles.KINDS; pair++)
        {
            int real = Math.min(counts[pair], 2);
            int needWild = 2 - real;
            if (needWild > wilds)
            {
                continue;
            }
            counts[pair] -= real;
            int need = minWilds(counts, allowSequences, 0, wilds - needWild);
            counts[pair] += real;
            if (need <= wilds - needWild)
            {
                return true;
            }
        }
        return false;
    }

    /** 七对判定（4 张相同算 2 对；不可有副露）；counts 中赖子须已剥离 */
    static boolean sevenPairs(int[] counts, int wilds, int meldCount)
    {
        if (meldCount != 0)
        {
            return false;
        }
        int singles = 0;
        for (int count : counts)
        {
            singles += count & 1;
        }
        return singles <= wilds && ((wilds - singles) & 1) == 0;
    }

    /**
     * 把 counts 中从 from 起的全部牌拆成面子所需的最少赖子数（超过 budget 的分支直接剪掉，返回 INF）。
     * 最低非零下标 index 的牌只能被"index 刻子"或"含 index 的顺子"消费；顺子起点可在 index-2..index
     * （起点早于 index 时中间缺的牌用赖子补——例如手里 8s9s 无 7s，顺子 7s8s9s 必须从 7s 起算）。
     */
    static int minWilds(int[] counts, boolean allowSequences, int from, int budget)
    {
        int index = from;
        while (index < MahjongTiles.KINDS && counts[index] == 0)
        {
            index++;
        }
        if (index == MahjongTiles.KINDS)
        {
            return 0;
        }
        int best = INF;
        int triplet = Math.min(counts[index], 3);
        int tripletCost = 3 - triplet;
        if (tripletCost <= budget)
        {
            counts[index] -= triplet;
            best = Math.min(best, tripletCost + minWilds(counts, allowSequences, index, budget - tripletCost));
            counts[index] += triplet;
        }
        if (allowSequences && index < MahjongTiles.HONOR_START)
        {
            int suitStart = index / 9 * 9;
            for (int start = Math.max(suitStart, index - 2); start <= index; start++)
            {
                if (start % 9 > 6)
                {
                    continue;
                }
                int left = Math.min(counts[start], 1);
                int middle = Math.min(counts[start + 1], 1);
                int right = Math.min(counts[start + 2], 1);
                int cost = (1 - left) + (1 - middle) + (1 - right);
                if (cost > budget)
                {
                    continue;
                }
                counts[start] -= left;
                counts[start + 1] -= middle;
                counts[start + 2] -= right;
                best = Math.min(best, cost + minWilds(counts, allowSequences, index, budget - cost));
                counts[start] += left;
                counts[start + 1] += middle;
                counts[start + 2] += right;
            }
        }
        return best;
    }

    /** 剥离赖子计数并返回赖子张数 */
    static int stripWild(int[] counts, String wild)
    {
        if (wild == null)
        {
            return 0;
        }
        int index = MahjongTiles.indexOf(wild);
        if (index < 0)
        {
            return 0;
        }
        int wilds = counts[index];
        counts[index] = 0;
        return wilds;
    }

    static String wildOf(MahjongRuleConfig rule)
    {
        return rule != null && rule.isZhongAsWild() ? MahjongTiles.ZHONG : null;
    }

    private static int meldCount(List<MahjongMeld> melds)
    {
        return melds == null ? 0 : melds.size();
    }

    private static MahjongFanItem item(MahjongFan fan, MahjongRuleConfig rule)
    {
        return new MahjongFanItem(fan.name(), fan.getLabel(), rule.fan(fan));
    }
}
