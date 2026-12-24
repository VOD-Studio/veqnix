package com.lxq.cloud.module.game.rule;

import com.lxq.common.core.exception.ServiceException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 斗地主规则引擎（纯静态无状态：牌编码/发牌/牌型解析/压制判定/提示，服务端权威）。
 *
 * <p><b>牌编码</b>：整数 cardId = deck×54 + seq（deck 0/1；seq 0~51 为 3,4,…,A,2 四花色，
 * seq/4+3=rank；52=小王 rank16、53=大王 rank17）。rank：3~14=牌面 3~A，15=2，16=小王，17=大王。
 * 顺子/连对/飞机机身只允许 rank 3~14（2 与王不参与）。
 *
 * <p><b>多人适配</b>：3 人一副（17×3 + 3 底牌），4 人两副（25×4 + 8 底牌）；
 * 两副牌特有：同点 8 张=EIGHT_BOMB（压任意 4 张炸弹）、四王=ROCKET_SUPER（压一切）。
 *
 * <p><b>解析优先级</b>（歧义组合取先命中者，确定性保证审计可复核）：
 * 王炸组 → 同点纯组（1/2/3/4/8 张）→ 顺子 → 连对 → 纯飞机 → 飞机带翅（机身从长到短）→
 * 三带二 → 四带二单 → 四带两对。例：33334444 解析为飞机 333444 带单翅 3、4。
 *
 * @author lxq
 */
public final class DdzRuleEngine
{
    public static final int CARDS_PER_DECK = 54;

    /** 最大 rank（大王） */
    public static final int RANK_MAX = 17;

    /** 2 的 rank（可组对子/三张/炸弹，不进顺子与飞机机身） */
    public static final int RANK_2 = 15;

    public static final int RANK_SMALL_JOKER = 16;

    public static final int RANK_BIG_JOKER = 17;

    /** 顺子/连对/机身允许的最高 rank（A） */
    public static final int RANK_A = 14;

    private static final String[] RANK_NAMES = {null, null, null, "3", "4", "5", "6", "7", "8", "9", "10",
            "J", "Q", "K", "A", "2", "小王", "大王"};

    private static final char[] SUIT_CHARS = {'♦', '♣', '♥', '♠'};

    private DdzRuleEngine()
    {
    }

    // ==================== 牌编码与展示 ====================

    public static int rankOf(int card)
    {
        int seq = card % CARDS_PER_DECK;
        return seq < 52 ? seq / 4 + 3 : seq - 52 + RANK_SMALL_JOKER;
    }

    public static int deckOf(int card)
    {
        return card / CARDS_PER_DECK;
    }

    /** 花色（0♦ 1♣ 2♥ 3♠；王返回 -1） */
    public static int suitOf(int card)
    {
        int seq = card % CARDS_PER_DECK;
        return seq < 52 ? seq % 4 : -1;
    }

    public static String displayOf(int card)
    {
        int rank = rankOf(card);
        return rank >= RANK_SMALL_JOKER ? RANK_NAMES[rank]
                : String.valueOf(SUIT_CHARS[suitOf(card)]) + RANK_NAMES[rank];
    }

    /** 展示名列表（调试/审计日志用） */
    public static List<String> display(List<Integer> cards)
    {
        if (cards == null)
        {
            return List.of();
        }
        return cards.stream().map(DdzRuleEngine::displayOf).toList();
    }

    /** 手牌排序（rank 升序，同 rank 按 cardId 升序）——原地排序 */
    public static void sortHand(List<Integer> hand)
    {
        hand.sort((a, b) -> {
            int byRank = Integer.compare(rankOf(a), rankOf(b));
            return byRank != 0 ? byRank : Integer.compare(a, b);
        });
    }

    /** 牌是否属于给定人数模式的合法牌池（4 人两副 0~107，3 人一副 0~53） */
    public static boolean isValidCard(int card, int playerMode)
    {
        return card >= 0 && card < (playerMode == 4 ? 2 : 1) * CARDS_PER_DECK;
    }

    // ==================== 发牌 ====================

    /**
     * 发牌结果（hands 按座位索引；bottom 为底牌）。
     */
    public record DdzDeal(List<List<Integer>> hands, List<Integer> bottom)
    {
    }

    /** 洗牌发牌：3 人=54 张（17×3+3 底牌）；4 人=108 张（25×4+8 底牌） */
    public static DdzDeal deal(int playerMode)
    {
        int deckCount = playerMode == 4 ? 2 : 1;
        int bottomSize = playerMode == 4 ? 8 : 3;
        int perPlayer = playerMode == 4 ? 25 : 17;
        List<Integer> pool = new ArrayList<>(deckCount * CARDS_PER_DECK);
        for (int card = 0; card < deckCount * CARDS_PER_DECK; card++)
        {
            pool.add(card);
        }
        Collections.shuffle(pool, ThreadLocalRandom.current());
        List<Integer> bottom = new ArrayList<>(pool.subList(0, bottomSize));
        sortHand(bottom);
        List<List<Integer>> hands = new ArrayList<>(playerMode);
        int index = bottomSize;
        for (int seat = 0; seat < playerMode; seat++)
        {
            List<Integer> hand = new ArrayList<>(pool.subList(index, index + perPlayer));
            sortHand(hand);
            hands.add(hand);
            index += perPlayer;
        }
        return new DdzDeal(hands, bottom);
    }

    // ==================== 牌型解析 ====================

    /** 解析一手牌；不构成合法牌型抛 ServiceException */
    public static DdzCombo parse(List<Integer> cards, int playerMode)
    {
        if (cards == null || cards.isEmpty())
        {
            throw new ServiceException("请选择要出的牌");
        }
        for (int card : cards)
        {
            if (!isValidCard(card, playerMode))
            {
                throw new ServiceException("牌数据不合法");
            }
        }
        int[] count = countByRank(cards);
        int n = cards.size();

        // ---- 纯王组合：王炸（1+1）/ 超级王炸（2+2）；单王/对王走通用解析 ----
        long jokers = count[RANK_SMALL_JOKER] + count[RANK_BIG_JOKER];
        if (jokers == n && n >= 3)
        {
            if (n == 4 && count[RANK_SMALL_JOKER] == 2 && count[RANK_BIG_JOKER] == 2)
            {
                return new DdzCombo(DdzCardType.ROCKET_SUPER, RANK_BIG_JOKER, 1, cards);
            }
            throw new ServiceException("王炸只能是一小一大（或两副牌四王）");
        }
        if (n == 2 && count[RANK_SMALL_JOKER] == 1 && count[RANK_BIG_JOKER] == 1)
        {
            return new DdzCombo(DdzCardType.ROCKET, RANK_BIG_JOKER, 1, cards);
        }

        // ---- 同点纯组：单/对/三/炸弹/八张炸弹（含四个2炸弹、一对王） ----
        int singleRank = uniqueRank(count);
        if (singleRank >= 0)
        {
            return switch (n)
            {
                case 1 -> new DdzCombo(DdzCardType.SINGLE, singleRank, 1, cards);
                case 2 -> new DdzCombo(DdzCardType.PAIR, singleRank, 1, cards);
                case 3 -> new DdzCombo(DdzCardType.TRIO, singleRank, 1, cards);
                case 4 -> new DdzCombo(DdzCardType.BOMB, singleRank, 1, cards);
                case 8 -> new DdzCombo(DdzCardType.EIGHT_BOMB, singleRank, 1, cards);
                default -> throw new ServiceException("同点牌只能以单张/对子/三张/炸弹（4张、两副8张）出");
            };
        }

        if (n == 2)
        {
            throw new ServiceException("两张牌必须同点才是对子");
        }
        if (n == 4)
        {
            int trioRank = findRankWithCount(count, 3);
            if (trioRank >= 0)
            {
                return new DdzCombo(DdzCardType.TRIO_ONE, trioRank, 1, cards);
            }
            throw new ServiceException("4 张牌不是炸弹也不是三带一");
        }
        if (n == 5)
        {
            int trioRank = findRankWithCount(count, 3);
            int pairRank = findRankWithCount(count, 2);
            if (trioRank >= 0 && pairRank >= 0)
            {
                return new DdzCombo(DdzCardType.TRIO_PAIR, trioRank, 1, cards);
            }
            DdzCombo straight = tryStraight(count, n, cards);
            if (straight != null)
            {
                return straight;
            }
            throw new ServiceException("5 张牌不是顺子也不是三带二");
        }

        // ---- 通用序列牌型（顺子 → 连对 → 纯飞机 → 飞机带翅） ----
        DdzCombo straight = tryStraight(count, n, cards);
        if (straight != null)
        {
            return straight;
        }
        DdzCombo pairStraight = tryPairStraight(count, n, cards);
        if (pairStraight != null)
        {
            return pairStraight;
        }
        if (n % 3 == 0)
        {
            DdzCombo plane = tryPurePlane(count, n / 3, cards);
            if (plane != null)
            {
                return plane;
            }
        }
        DdzCombo planeWithWings = tryPlaneWithWings(count, n, cards);
        if (planeWithWings != null)
        {
            return planeWithWings;
        }

        // ---- 四带二（机身可为四个2；王不能作机身） ----
        if (n == 6)
        {
            int fourRank = findRankWithCountAtLeast(count, 4);
            if (fourRank >= 0)
            {
                return new DdzCombo(DdzCardType.FOUR_TWO_SINGLE, fourRank, 1, cards);
            }
            throw new ServiceException("6 张牌不是顺子/连对/飞机/四带二");
        }
        if (n == 8)
        {
            int fourRank = findRankWithCountAtLeast(count, 4);
            if (fourRank >= 0 && allEvenAfterTaking(count, fourRank, 4))
            {
                return new DdzCombo(DdzCardType.FOUR_TWO_PAIR, fourRank, 1, cards);
            }
            throw new ServiceException("8 张牌不是顺子/连对/飞机/四带两对/八张炸弹");
        }
        throw new ServiceException("所选牌不构成合法牌型");
    }

    // ==================== 压制判定 ====================

    /** candidate 是否压得过 last（同型同长比主 rank；炸弹族规则见类注释） */
    public static boolean beats(DdzCombo candidate, DdzCombo last)
    {
        if (candidate == null || last == null)
        {
            return false;
        }
        if (candidate.type() == DdzCardType.ROCKET_SUPER)
        {
            return true;
        }
        if (last.type() == DdzCardType.ROCKET_SUPER)
        {
            return false;
        }
        if (candidate.type() == DdzCardType.ROCKET)
        {
            return true;
        }
        if (last.type() == DdzCardType.ROCKET)
        {
            return false;
        }
        boolean candidateBomb = candidate.type().isBombFamily();
        boolean lastBomb = last.type().isBombFamily();
        if (candidateBomb && lastBomb)
        {
            if (candidate.type() == last.type())
            {
                return candidate.mainRank() > last.mainRank();
            }
            // 八张炸弹压任意四张炸弹（不看点数）
            return candidate.type() == DdzCardType.EIGHT_BOMB;
        }
        if (candidateBomb)
        {
            return true;
        }
        if (lastBomb)
        {
            return false;
        }
        if (candidate.type() != last.type() || candidate.bodyCount() != last.bodyCount())
        {
            return false;
        }
        return candidate.mainRank() > last.mainRank();
    }

    // ==================== 提示与可出判定 ====================

    /**
     * 提示一手可出的最小压制牌（前端"提示"按钮）。
     *
     * @param hand 当前手牌
     * @param last 当前轮待压制的最后一手（null=我首出，提示最小单张）
     * @return 可出的牌；无可压牌返回 null（前端据此自动勾选"不出"）
     */
    public static List<Integer> hint(List<Integer> hand, DdzCombo last)
    {
        if (hand == null || hand.isEmpty())
        {
            return null;
        }
        List<Integer> sorted = new ArrayList<>(hand);
        sortHand(sorted);
        if (last == null)
        {
            return List.of(sorted.get(0));
        }
        int[] count = countByRank(sorted);
        List<Integer> sameType = hintSameType(sorted, count, last);
        if (sameType != null)
        {
            return sameType;
        }
        // 炸弹兜底（同族比大小；八张炸弹压任意四张炸弹）
        if (!last.type().isBombFamily())
        {
            List<Integer> bomb = cardsOfRank(sorted, lowestRankAtLeast(count, 4, 0), 4);
            if (bomb == null)
            {
                bomb = cardsOfRank(sorted, lowestRankAtLeast(count, 8, 0), 8);
            }
            if (bomb != null)
            {
                return bomb;
            }
        }
        else if (last.type() == DdzCardType.BOMB)
        {
            List<Integer> bomb = cardsOfRank(sorted, lowestRankAtLeast(count, 4, last.mainRank() + 1), 4);
            if (bomb == null)
            {
                bomb = cardsOfRank(sorted, lowestRankAtLeast(count, 8, 0), 8);
            }
            if (bomb != null)
            {
                return bomb;
            }
        }
        else if (last.type() == DdzCardType.EIGHT_BOMB)
        {
            List<Integer> bomb = cardsOfRank(sorted, lowestRankAtLeast(count, 8, last.mainRank() + 1), 8);
            if (bomb != null)
            {
                return bomb;
            }
        }
        // 王炸兜底：普通王炸压非王炸族；超级王炸压一切
        if (last.type() != DdzCardType.ROCKET && last.type() != DdzCardType.ROCKET_SUPER
                && count[RANK_SMALL_JOKER] >= 1 && count[RANK_BIG_JOKER] >= 1)
        {
            return List.of(cardsOfRank(sorted, RANK_SMALL_JOKER, 1).get(0),
                    cardsOfRank(sorted, RANK_BIG_JOKER, 1).get(0));
        }
        if (count[RANK_SMALL_JOKER] >= 2 && count[RANK_BIG_JOKER] >= 2)
        {
            return concat(cardsOfRank(sorted, RANK_SMALL_JOKER, 2), cardsOfRank(sorted, RANK_BIG_JOKER, 2));
        }
        return null;
    }

    /** 是否存在任何可压牌（快照 canPlay 标记用；与 hint 同一判定） */
    public static boolean existsPlay(List<Integer> hand, DdzCombo last)
    {
        return hint(hand, last) != null;
    }

    /** 同型最小压制提示；无则 null */
    private static List<Integer> hintSameType(List<Integer> sorted, int[] count, DdzCombo last)
    {
        int len = last.bodyCount();
        return switch (last.type())
        {
            case SINGLE -> singleOfRankAbove(sorted, count, last.mainRank());
            case PAIR -> cardsOfRankAbove(sorted, count, last.mainRank(), 2);
            case TRIO -> cardsOfRankAbove(sorted, count, last.mainRank(), 3);
            case TRIO_ONE ->
            {
                List<Integer> trio = cardsOfRankAbove(sorted, count, last.mainRank(), 3);
                if (trio == null)
                {
                    yield null;
                }
                int[] rest = copy(count);
                decrement(rest, rankOf(trio.get(0)), 3);
                Integer wing = lowestCard(sorted, rest);
                yield wing == null ? null : concat(trio, List.of(wing));
            }
            case TRIO_PAIR ->
            {
                List<Integer> trio = cardsOfRankAbove(sorted, count, last.mainRank(), 3);
                if (trio == null)
                {
                    yield null;
                }
                int[] rest = copy(count);
                decrement(rest, rankOf(trio.get(0)), 3);
                List<Integer> wing = lowestPair(sorted, rest);
                yield wing == null ? null : concat(trio, wing);
            }
            case STRAIGHT -> straightWindow(sorted, count, len, last.mainRank(), 1);
            case PAIR_STRAIGHT -> straightWindow(sorted, count, len, last.mainRank(), 2);
            case PLANE -> planeHint(sorted, count, len, last.mainRank(), 0);
            case PLANE_ONE -> planeHint(sorted, count, len, last.mainRank(), 1);
            case PLANE_PAIR -> planeHint(sorted, count, len, last.mainRank(), 2);
            case FOUR_TWO_SINGLE ->
            {
                int rank = lowestRankAtLeast(count, 4, last.mainRank() + 1);
                if (rank < 0)
                {
                    yield null;
                }
                int[] rest = copy(count);
                decrement(rest, rank, 4);
                List<Integer> wings = lowestCards(sorted, rest, 2);
                yield wings == null ? null : concat(cardsOfRank(sorted, rank, 4), wings);
            }
            case FOUR_TWO_PAIR ->
            {
                int rank = lowestRankAtLeast(count, 4, last.mainRank() + 1);
                if (rank < 0)
                {
                    yield null;
                }
                int[] rest = copy(count);
                decrement(rest, rank, 4);
                List<Integer> wings = lowestPairs(sorted, rest, 2);
                yield wings == null ? null : concat(cardsOfRank(sorted, rank, 4), wings);
            }
            // 炸弹族在 hint 主体处理
            case BOMB, EIGHT_BOMB, ROCKET, ROCKET_SUPER -> null;
        };
    }

    /**
     * 飞机提示：len 组连续三张（最高点压过 lastHigh），wings=0 纯飞机 / 1 单翅 / 2 对翅。
     */
    private static List<Integer> planeHint(List<Integer> sorted, int[] count, int len, int lastHigh, int wings)
    {
        for (int start = 3; start + len - 1 <= RANK_A; start++)
        {
            int high = start + len - 1;
            if (high <= lastHigh || !runAvailableAtLeast(count, start, len, 3))
            {
                continue;
            }
            List<Integer> body = bodyCards(sorted, start, len);
            if (wings == 0)
            {
                return body;
            }
            int[] rest = copy(count);
            decrementRange(rest, start, len, 3);
            List<Integer> wingCards = wings == 1 ? lowestCards(sorted, rest, len) : lowestPairs(sorted, rest, len);
            if (wingCards != null)
            {
                return concat(body, wingCards);
            }
        }
        return null;
    }

    // ==================== 解析私有辅助 ====================

    private static int[] countByRank(List<Integer> cards)
    {
        int[] count = new int[RANK_MAX + 1];
        for (int card : cards)
        {
            count[rankOf(card)]++;
        }
        return count;
    }

    /** 只有一个非零 rank 时返回该 rank，否则 -1 */
    private static int uniqueRank(int[] count)
    {
        int rank = -1;
        for (int r = 0; r <= RANK_MAX; r++)
        {
            if (count[r] > 0)
            {
                if (rank >= 0)
                {
                    return -1;
                }
                rank = r;
            }
        }
        return rank;
    }

    private static int findRankWithCount(int[] count, int target)
    {
        for (int r = 0; r <= RANK_MAX; r++)
        {
            if (count[r] == target)
            {
                return r;
            }
        }
        return -1;
    }

    /** ≥target 张的最低非王 rank（3~15；王不能作四带二机身，但四个2可以） */
    private static int findRankWithCountAtLeast(int[] count, int target)
    {
        for (int r = 3; r <= RANK_2; r++)
        {
            if (count[r] >= target)
            {
                return r;
            }
        }
        return -1;
    }

    /** 顺子：每点恰 1 张、连续、全在 3~A、长度 ≥5 */
    private static DdzCombo tryStraight(int[] count, int n, List<Integer> cards)
    {
        if (n < 5)
        {
            return null;
        }
        int low = -1;
        int high = -1;
        int ranks = 0;
        for (int r = 3; r <= RANK_MAX; r++)
        {
            if (count[r] == 0)
            {
                continue;
            }
            if (count[r] != 1 || r > RANK_A)
            {
                return null;
            }
            if (low < 0)
            {
                low = r;
            }
            high = r;
            ranks++;
        }
        if (ranks == n && high - low + 1 == n)
        {
            return new DdzCombo(DdzCardType.STRAIGHT, high, n, cards);
        }
        return null;
    }

    /** 连对：每点恰 2 张、连续、全在 3~A、≥3 连对 */
    private static DdzCombo tryPairStraight(int[] count, int n, List<Integer> cards)
    {
        if (n < 6 || n % 2 != 0)
        {
            return null;
        }
        int pairs = n / 2;
        int low = -1;
        int high = -1;
        int rankCount = 0;
        for (int r = 3; r <= RANK_MAX; r++)
        {
            if (count[r] == 0)
            {
                continue;
            }
            if (count[r] != 2 || r > RANK_A)
            {
                return null;
            }
            if (low < 0)
            {
                low = r;
            }
            high = r;
            rankCount++;
        }
        if (rankCount == pairs && high - low + 1 == pairs)
        {
            return new DdzCombo(DdzCardType.PAIR_STRAIGHT, high, pairs, cards);
        }
        return null;
    }

    /** 纯飞机：len 个连续 rank 各恰 3 张、无其他牌 */
    private static DdzCombo tryPurePlane(int[] count, int len, List<Integer> cards)
    {
        if (len < 2)
        {
            return null;
        }
        int low = -1;
        int high = -1;
        int rankCount = 0;
        for (int r = 3; r <= RANK_MAX; r++)
        {
            if (count[r] == 0)
            {
                continue;
            }
            if (count[r] != 3 || r > RANK_A)
            {
                return null;
            }
            if (low < 0)
            {
                low = r;
            }
            high = r;
            rankCount++;
        }
        if (rankCount == len && high - low + 1 == len)
        {
            return new DdzCombo(DdzCardType.PLANE, high, len, cards);
        }
        return null;
    }

    /**
     * 飞机带翅：机身候选=3~A 中 count≥3 的连续段；机身从长到短、起点从低到高尝试，
     * 剩余牌数=机身组数 → 带单翅（翅膀任意）；=2×机身组数且余牌各点均为偶数 → 带对翅。
     */
    private static DdzCombo tryPlaneWithWings(int[] count, int n, List<Integer> cards)
    {
        int maxRun = 0;
        for (int r = 3; r <= RANK_A; r++)
        {
            if (count[r] >= 3)
            {
                int run = 1;
                while (r + run <= RANK_A && count[r + run] >= 3)
                {
                    run++;
                }
                maxRun = Math.max(maxRun, run);
            }
        }
        for (int len = maxRun; len >= 2; len--)
        {
            for (int start = 3; start + len - 1 <= RANK_A; start++)
            {
                if (!runAvailableAtLeast(count, start, len, 3))
                {
                    continue;
                }
                int[] rest = copy(count);
                decrementRange(rest, start, len, 3);
                int restTotal = n - 3 * len;
                if (restTotal == len)
                {
                    return new DdzCombo(DdzCardType.PLANE_ONE, start + len - 1, len, cards);
                }
                if (restTotal == 2 * len && allEven(rest))
                {
                    return new DdzCombo(DdzCardType.PLANE_PAIR, start + len - 1, len, cards);
                }
            }
        }
        return null;
    }

    /** 取走 rank 的 take 张后其余各点是否均为偶数（四带两对的翅膀判定） */
    private static boolean allEvenAfterTaking(int[] count, int rank, int take)
    {
        for (int r = 0; r <= RANK_MAX; r++)
        {
            int left = r == rank ? count[r] - take : count[r];
            if (left % 2 != 0)
            {
                return false;
            }
        }
        return true;
    }

    private static boolean allEven(int[] count)
    {
        for (int r = 0; r <= RANK_MAX; r++)
        {
            if (count[r] % 2 != 0)
            {
                return false;
            }
        }
        return true;
    }

    private static int[] copy(int[] count)
    {
        return count.clone();
    }

    private static void decrement(int[] count, int rank, int amount)
    {
        count[rank] -= amount;
    }

    private static void decrementRange(int[] count, int start, int len, int amount)
    {
        for (int r = start; r < start + len; r++)
        {
            count[r] -= amount;
        }
    }

    private static boolean runAvailableAtLeast(int[] count, int start, int len, int need)
    {
        for (int r = start; r < start + len; r++)
        {
            if (count[r] < need)
            {
                return false;
            }
        }
        return true;
    }

    // ==================== 提示私有辅助 ====================

    /** sorted 中 rank 的前 k 张（不重复 id）；不足或 rank<0 返回 null */
    private static List<Integer> cardsOfRank(List<Integer> sorted, int rank, int k)
    {
        if (rank < 0)
        {
            return null;
        }
        List<Integer> cards = new ArrayList<>(k);
        for (int card : sorted)
        {
            if (rankOf(card) == rank)
            {
                cards.add(card);
                if (cards.size() == k)
                {
                    return cards;
                }
            }
        }
        return null;
    }

    /** 比 rank 大的、张数 ≥k 的最低点，取其 k 张 */
    private static List<Integer> cardsOfRankAbove(List<Integer> sorted, int[] count, int rank, int k)
    {
        for (int card : sorted)
        {
            int r = rankOf(card);
            if (r > rank && count[r] >= k)
            {
                return cardsOfRank(sorted, r, k);
            }
        }
        return null;
    }

    private static List<Integer> singleOfRankAbove(List<Integer> sorted, int[] count, int rank)
    {
        for (int card : sorted)
        {
            if (rankOf(card) > rank)
            {
                return List.of(card);
            }
        }
        return null;
    }

    private static Integer lowestCard(List<Integer> sorted, int[] count)
    {
        for (int card : sorted)
        {
            if (count[rankOf(card)] > 0)
            {
                return card;
            }
        }
        return null;
    }

    /** 取 k 张最小散牌（可同点；就地扣减 count） */
    private static List<Integer> lowestCards(List<Integer> sorted, int[] count, int k)
    {
        List<Integer> picked = new ArrayList<>(k);
        for (int card : sorted)
        {
            if (picked.size() == k)
            {
                break;
            }
            if (count[rankOf(card)] > 0)
            {
                picked.add(card);
                count[rankOf(card)]--;
            }
        }
        return picked.size() == k ? picked : null;
    }

    /** count 中最低的一对 */
    private static List<Integer> lowestPair(List<Integer> sorted, int[] count)
    {
        for (int card : sorted)
        {
            if (count[rankOf(card)] >= 2)
            {
                return cardsOfRank(sorted, rankOf(card), 2);
            }
        }
        return null;
    }

    /** 取 k 个最小对子（就地扣减 count） */
    private static List<Integer> lowestPairs(List<Integer> sorted, int[] count, int k)
    {
        List<Integer> picked = new ArrayList<>(2 * k);
        for (int card : sorted)
        {
            if (picked.size() == 2 * k)
            {
                break;
            }
            if (count[rankOf(card)] >= 2)
            {
                List<Integer> pair = cardsOfRank(sorted, rankOf(card), 2);
                picked.addAll(pair);
                count[rankOf(card)] -= 2;
            }
        }
        return picked.size() == 2 * k ? picked : null;
    }

    private static List<Integer> concat(List<Integer> a, List<Integer> b)
    {
        List<Integer> merged = new ArrayList<>(a.size() + b.size());
        merged.addAll(a);
        merged.addAll(b);
        return merged;
    }

    /** 最小的满足 count>=need 且 rank>=minRank 的非王 rank；无则 -1 */
    private static int lowestRankAtLeast(int[] count, int need, int minRank)
    {
        for (int r = Math.max(3, minRank); r <= RANK_2; r++)
        {
            if (count[r] >= need)
            {
                return r;
            }
        }
        return -1;
    }

    /**
     * 顺子/连对滑窗提示：最低的、每点张数≥per、长度 len、最高点压过 lastHigh 的窗口。
     */
    private static List<Integer> straightWindow(List<Integer> sorted, int[] count, int len, int lastHigh, int per)
    {
        for (int start = 3; start + len - 1 <= RANK_A; start++)
        {
            int high = start + len - 1;
            if (high <= lastHigh)
            {
                continue;
            }
            boolean ok = true;
            for (int r = start; r <= high; r++)
            {
                if (count[r] < per)
                {
                    ok = false;
                    break;
                }
            }
            if (!ok)
            {
                continue;
            }
            List<Integer> cards = new ArrayList<>(len * per);
            for (int r = start; r <= high; r++)
            {
                cards.addAll(cardsOfRank(sorted, r, per));
            }
            return cards;
        }
        return null;
    }

    /** 机身牌收集：start 起 len 个连续 rank 各取 3 张 */
    private static List<Integer> bodyCards(List<Integer> sorted, int start, int len)
    {
        List<Integer> cards = new ArrayList<>(len * 3);
        for (int r = start; r < start + len; r++)
        {
            cards.addAll(cardsOfRank(sorted, r, 3));
        }
        return cards;
    }
}
