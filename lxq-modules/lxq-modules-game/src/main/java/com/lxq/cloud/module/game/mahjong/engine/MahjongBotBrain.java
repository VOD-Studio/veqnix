package com.lxq.cloud.module.game.mahjong.engine;

import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;
import com.lxq.cloud.module.game.vo.MahjongOptionsVO;
import com.lxq.cloud.module.game.vo.MahjongTingVO;

import java.util.ArrayList;
import java.util.List;

/**
 * 麻将机器人决策脑（纯静态；决策结果经与真人完全相同的 engine.act 入口执行，严禁直改状态）。
 * 也为真人出牌超时提供"系统代打"选牌（{@link #pickDiscard}）。
 *
 * <p>策略：能胡则胡；能杠则杠（牌墙非空）；碰用简单启发（字牌/边张/该花色残缺才碰）；
 * 出牌保听优先（听张最多者），否则打"最无用"的牌（与手中其余牌关联度最低的孤张，红中永不打出）。
 *
 * @author lxq
 */
public final class MahjongBotBrain
{
    private MahjongBotBrain()
    {
    }

    /** DRAWN 期决策：胡 &gt; 杠 &gt; 出牌 */
    public static MahjongAction decideTurn(MahjongGameState s, int seat)
    {
        MahjongOptionsVO options = MahjongEngine.options(s, seat);
        if (Boolean.TRUE.equals(options.getCanHu()))
        {
            return MahjongAction.hu();
        }
        if (!s.getWall().isEmpty())
        {
            if (!options.getAnGang().isEmpty())
            {
                return MahjongAction.gang(options.getAnGang().get(0), MahjongMeldKind.AN_GANG);
            }
            if (!options.getBuGang().isEmpty())
            {
                return MahjongAction.gang(options.getBuGang().get(0), MahjongMeldKind.BU_GANG);
            }
        }
        return MahjongAction.discard(pickDiscard(s, seat));
    }

    /** CLAIM 期决策：胡 &gt; 杠 &gt; 碰（按启发）&gt; 过 */
    public static MahjongAction decideClaim(MahjongGameState s, int seat)
    {
        MahjongOptionsVO options = MahjongEngine.options(s, seat);
        String tile = s.getClaim() == null ? null : s.getClaim().getTile();
        if (tile == null)
        {
            return MahjongAction.pass();
        }
        if (Boolean.TRUE.equals(options.getCanHu()))
        {
            return MahjongAction.hu();
        }
        if (Boolean.TRUE.equals(options.getCanMingGang()) && !s.getWall().isEmpty())
        {
            return MahjongAction.gang(tile, MahjongMeldKind.MING_GANG);
        }
        if (Boolean.TRUE.equals(options.getCanPeng()) && wantsPeng(s, seat))
        {
            return MahjongAction.peng(tile);
        }
        return MahjongAction.pass();
    }

    /** 出牌选择：保听优先（听张最多，并列取下标小者），否则打关联度最低的孤张 */
    public static String pickDiscard(MahjongGameState s, int seat)
    {
        MahjongOptionsVO options = MahjongEngine.options(s, seat);
        List<String> legal = options.getLegalDiscards();
        MahjongPlayerState p = s.player(seat);
        if (legal.isEmpty())
        {
            // 四副露后若只剩一对红中，调用方应走自摸。
            return null;
        }
        if (!options.getTing().isEmpty())
        {
            MahjongTingVO best = options.getTing().get(0);
            for (MahjongTingVO item : options.getTing())
            {
                if (item.getWaits().size() > best.getWaits().size())
                {
                    best = item;
                }
            }
            return best.getDiscard();
        }
        String best = null;
        int bestScore = Integer.MAX_VALUE;
        for (String tile : legal)
        {
            int score = usefulness(p.getHand(), tile, s.wildTile());
            if (score < bestScore)
            {
                bestScore = score;
                best = tile;
            }
        }
        return best;
    }

    /** 碰的启发：字牌与边张碰掉不亏；数牌仅当该花色在手牌中已残缺（≤3 张）才碰，避免拆顺子 */
    static boolean wantsPeng(MahjongGameState s, int seat)
    {
        String tile = s.getClaim().getTile();
        MahjongPlayerState p = s.player(seat);
        if (MahjongTiles.isHonor(tile))
        {
            return true;
        }
        int number = MahjongTiles.numberOf(tile);
        if (number == 1 || number == 9)
        {
            return true;
        }
        String suit = MahjongTiles.suitOf(tile);
        int suitCount = 0;
        for (String item : p.getHand())
        {
            if (suit.equals(MahjongTiles.suitOf(item)))
            {
                suitCount++;
            }
        }
        return suitCount <= 3;
    }

    /** 关联度：同牌 ×2、邻张(±1) ×2、隔张(±2) ×1、赖子 ×1；越低越"无用"（只跳过被评估的那一张） */
    static int usefulness(List<String> hand, String tile, String wild)
    {
        int score = 0;
        boolean skipped = false;
        for (String item : hand)
        {
            if (!skipped && item.equals(tile))
            {
                skipped = true;
                continue;
            }
            if (item.equals(wild))
            {
                score += 1;
            }
            else if (item.equals(tile))
            {
                score += 2;
            }
            else if (isNeighbor(tile, item, 1))
            {
                score += 2;
            }
            else if (isNeighbor(tile, item, 2))
            {
                score += 1;
            }
        }
        return score;
    }

    private static boolean isNeighbor(String a, String b, int distance)
    {
        String suit = MahjongTiles.suitOf(a);
        if (suit == null || !suit.equals(MahjongTiles.suitOf(b)))
        {
            return false;
        }
        return Math.abs(MahjongTiles.numberOf(a) - MahjongTiles.numberOf(b)) == distance;
    }
}
