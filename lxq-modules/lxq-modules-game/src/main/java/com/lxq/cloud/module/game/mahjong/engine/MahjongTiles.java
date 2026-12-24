package com.lxq.cloud.module.game.mahjong.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 麻将牌工具（牌编码 ↔ 下标互转、按规则构池、排序与中文名）。
 *
 * <p>牌编码（TileCode，JSON/前端/审计统一）：万 1m~9m、筒 1p~9p、条 1s~9s、
 * 字牌 east/south/west/north/zhong/fa/bai；下标 0~8 万、9~17 筒、18~26 条、27~33 字牌（红中=31）。
 *
 * <p>牌池：万/筒/条各 9 种 ×4 = 108 张，红中固定 4 张；includeHonors 时再加入东南西北发白 6 种 ×4 = 24 张。
 *
 * @author lxq
 */
public final class MahjongTiles
{
    public static final String ZHONG = "zhong";

    /** 数牌花色后缀：万/筒/条 */
    public static final List<String> SUITS = List.of("m", "p", "s");

    /** 随 includeHonors 可选的 6 种字牌 */
    public static final List<String> OPTIONAL_HONORS = List.of("east", "south", "west", "north", "fa", "bai");

    /** 全部 7 种字牌（下标 27~33；红中固定存在，其余可选） */
    public static final List<String> HONORS = List.of("east", "south", "west", "north", ZHONG, "fa", "bai");

    public static final int KINDS = 34;

    public static final int HONOR_START = 27;

    public static final int ZHONG_INDEX = HONOR_START + HONORS.indexOf(ZHONG);

    /** 全部 34 种牌（下标即序） */
    public static final List<String> ALL;

    /** 基础牌池张数（不含可选字牌） */
    public static final int BASE_POOL_SIZE = 112;

    /** 含字牌牌池张数 */
    public static final int HONOR_POOL_SIZE = 136;

    private static final String[] NUMERALS = {"一", "二", "三", "四", "五", "六", "七", "八", "九"};

    static
    {
        List<String> all = new ArrayList<>(KINDS);
        for (String suit : SUITS)
        {
            for (int number = 1; number <= 9; number++)
            {
                all.add(number + suit);
            }
        }
        all.addAll(HONORS);
        ALL = Collections.unmodifiableList(all);
    }

    private MahjongTiles()
    {
    }

    /** 牌编码 → 下标（未知返回 -1） */
    public static int indexOf(String code)
    {
        if (code == null || code.isEmpty())
        {
            return -1;
        }
        int honor = HONORS.indexOf(code);
        if (honor >= 0)
        {
            return HONOR_START + honor;
        }
        if (code.length() == 2)
        {
            int suit = SUITS.indexOf(code.substring(1));
            if (suit >= 0)
            {
                int number = code.charAt(0) - '0';
                if (number >= 1 && number <= 9)
                {
                    return suit * 9 + (number - 1);
                }
            }
        }
        return -1;
    }

    public static String codeAt(int index)
    {
        return ALL.get(index);
    }

    public static boolean isValid(String code)
    {
        return indexOf(code) >= 0;
    }

    public static boolean isHonor(String code)
    {
        return indexOf(code) >= HONOR_START;
    }

    public static boolean isSuit(String code)
    {
        int index = indexOf(code);
        return index >= 0 && index < HONOR_START;
    }

    /** 数牌花色后缀（m/p/s）；字牌或非法返回 null */
    public static String suitOf(String code)
    {
        int index = indexOf(code);
        if (index < 0 || index >= HONOR_START)
        {
            return null;
        }
        return SUITS.get(index / 9);
    }

    /** 数牌点数 1~9；字牌或非法返回 0 */
    public static int numberOf(String code)
    {
        int index = indexOf(code);
        if (index < 0 || index >= HONOR_START)
        {
            return 0;
        }
        return index % 9 + 1;
    }

    public static boolean isTerminal(String code)
    {
        int number = numberOf(code);
        return number == 1 || number == 9;
    }

    public static boolean isWild(String code)
    {
        return ZHONG.equals(code);
    }

    /** 构造牌池（未洗牌；每种 4 张）：108 数牌 + 4 红中，includeHonors 时再加 24 张字牌 */
    public static List<String> buildPool(boolean includeHonors)
    {
        List<String> pool = new ArrayList<>(includeHonors ? HONOR_POOL_SIZE : BASE_POOL_SIZE);
        for (String suit : SUITS)
        {
            for (int number = 1; number <= 9; number++)
            {
                addCopies(pool, number + suit, 4);
            }
        }
        addCopies(pool, ZHONG, 4);
        if (includeHonors)
        {
            for (String honor : OPTIONAL_HONORS)
            {
                addCopies(pool, honor, 4);
            }
        }
        return pool;
    }

    /** 牌池中出现的牌种（去重，按下标序） */
    public static List<String> poolKinds(boolean includeHonors)
    {
        List<String> kinds = new ArrayList<>(includeHonors ? KINDS : KINDS - OPTIONAL_HONORS.size());
        for (int index = 0; index < KINDS; index++)
        {
            String code = ALL.get(index);
            if (index < HONOR_START || ZHONG.equals(code) || includeHonors)
            {
                kinds.add(code);
            }
        }
        return kinds;
    }

    /** 就地按下标排序（万→筒→条→字牌） */
    public static void sort(List<String> tiles)
    {
        tiles.sort(Comparator.comparingInt(MahjongTiles::indexOf));
    }

    /** 去重并排序（手牌种类的有序视图） */
    public static List<String> distinctSorted(Collection<String> tiles)
    {
        java.util.TreeSet<String> set = new java.util.TreeSet<>(Comparator.comparingInt(MahjongTiles::indexOf));
        set.addAll(tiles);
        return new ArrayList<>(set);
    }

    /** 计数向量（下标=牌下标） */
    public static int[] counts(Collection<String> tiles)
    {
        int[] counts = new int[KINDS];
        if (tiles == null)
        {
            return counts;
        }
        for (String tile : tiles)
        {
            int index = indexOf(tile);
            if (index >= 0)
            {
                counts[index]++;
            }
        }
        return counts;
    }

    public static int count(Collection<String> tiles, String tile)
    {
        if (tiles == null || tile == null)
        {
            return 0;
        }
        int result = 0;
        for (String item : tiles)
        {
            if (tile.equals(item))
            {
                result++;
            }
        }
        return result;
    }

    /** 牌中文名（一万/一筒/一条/东风/红中…；未知原样返回） */
    public static String label(String code)
    {
        int index = indexOf(code);
        if (index < 0)
        {
            return code;
        }
        if (index >= HONOR_START)
        {
            return switch (code)
            {
                case "east" -> "东风";
                case "south" -> "南风";
                case "west" -> "西风";
                case "north" -> "北风";
                case ZHONG -> "红中";
                case "fa" -> "发财";
                case "bai" -> "白板";
                default -> code;
            };
        }
        return NUMERALS[index % 9] + suitLabel(code);
    }

    /** 数牌花色中文名（万/筒/条） */
    public static String suitLabel(String code)
    {
        String suit = suitOf(code);
        if (suit == null)
        {
            return "";
        }
        return switch (suit)
        {
            case "m" -> "万";
            case "p" -> "筒";
            default -> "条";
        };
    }

    private static void addCopies(List<String> pool, String tile, int copies)
    {
        for (int i = 0; i < copies; i++)
        {
            pool.add(tile);
        }
    }
}
