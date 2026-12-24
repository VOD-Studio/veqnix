package com.lxq.cloud.module.game.nms.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.card.NmsCardRegistry;
import com.lxq.cloud.module.game.nms.enums.NmsPhase;
import com.lxq.cloud.module.game.nms.enums.NmsRole;
import com.lxq.cloud.module.game.nms.enums.NmsSuit;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 牛马杀引擎支撑工具（纯静态：距离/摸牌/经济/日志/判定/上下文构建——无 Spring 依赖便于单测）。
 *
 * @author lxq
 */
public final class NmsSupport
{
    /** 生活成本默认值（每圈每位员工；实际取值见 NmsGameConfig.lifeCost ← game.nms.life-cost） */
    public static final int LIFE_COST = 300;

    /** 变卖装备单价 */
    public static final int SELL_EQUIP_PRICE = 1000;

    /** 消费摸牌价格 */
    public static final int BUY_DRAW_PRICE = 1000;

    /** 绩效奖金/罚款基准 */
    public static final int VOTE_BONUS = 1500;

    /** 老板追加罚款门槛 */
    public static final int BOSS_FINE_THRESHOLD = 3000;

    /** 老板公账初始 */
    public static final int BOSS_COMPANY_MONEY = 5000;

    /** 员工初始存款 */
    public static final int STAFF_MONEY = 3000;

    /** 员工初始体力 / 老板初始体力 */
    public static final int STAFF_HP = 4;

    public static final int BOSS_HP = 6;

    /** 基础攻击范围（无武器） */
    public static final int BASE_RANGE = 1;

    private NmsSupport()
    {
    }

    public static ObjectNode obj()
    {
        return JsonNodeFactory.instance.objectNode();
    }

    // ==================== 玩家与存活环 ====================

    /** 存活玩家列表（座位序） */
    public static List<NmsPlayerState> alivePlayers(NmsGameState s)
    {
        return s.getPlayers().stream().filter(NmsPlayerState::isAlive).toList();
    }

    public static NmsPlayerState player(NmsGameState s, int seat)
    {
        if (seat < 0 || seat >= s.getPlayers().size())
        {
            throw new IllegalStateException("座位越界：" + seat);
        }
        return s.getPlayers().get(seat);
    }

    /** 座位展示名（日志/提示统一入口：真人昵称、机器人"AI·xx"；未装配时兜底"玩家N"——禁止 P 编号） */
    public static String seatName(NmsGameState s, int seat)
    {
        if (seat < 0 || seat >= s.getPlayers().size())
        {
            return "玩家" + seat;
        }
        String nickName = s.getPlayers().get(seat).getNickName();
        return nickName == null || nickName.isBlank() ? "玩家" + seat : nickName;
    }

    /**
     * 距离：存活环座次差（顺/逆时针取小）+ 目标 BBA/关系户 +1 - 来源 地铁 -1，下限 1。
     */
    public static int distance(NmsGameState s, int fromSeat, int toSeat)
    {
        if (fromSeat == toSeat)
        {
            return 0;
        }
        List<Integer> ring = alivePlayers(s).stream().map(NmsPlayerState::getSeat).toList();
        int i = ring.indexOf(fromSeat);
        int j = ring.indexOf(toSeat);
        if (i < 0 || j < 0)
        {
            return Integer.MAX_VALUE;
        }
        int n = ring.size();
        int cw = Math.floorMod(j - i, n);
        int ccw = Math.floorMod(i - j, n);
        int d = Math.min(cw, ccw);
        NmsPlayerState from = player(s, fromSeat);
        NmsPlayerState to = player(s, toSeat);
        if (to.getHorseDef() != null || to.hasSkill(NmsSkillRegistry.GUAN_XI_HU))
        {
            d += 1;
        }
        if (from.getHorseAtk() != null)
        {
            d -= 1;
        }
        return Math.max(1, d);
    }

    /** 攻击范围：武器范围或基础 1 */
    public static int attackRange(NmsPlayerState p)
    {
        return p.getWeapon() == null ? BASE_RANGE : NmsCardRegistry.def(p.getWeapon().code()).range();
    }

    public static boolean inAttackRange(NmsGameState s, int fromSeat, int toSeat)
    {
        return distance(s, fromSeat, toSeat) <= attackRange(player(s, fromSeat));
    }

    /** 下一位存活座位（含从 seat+1 起找） */
    public static int nextAlive(NmsGameState s, int seat)
    {
        for (int step = 1; step <= s.getPlayerMode(); step++)
        {
            int candidate = Math.floorMod(seat + step, s.getPlayerMode());
            if (player(s, candidate).isAlive())
            {
                return candidate;
            }
        }
        return seat;
    }

    /** 从 begin 起按行动顺位的存活座位序列（begin 优先） */
    public static List<Integer> aliveFrom(NmsGameState s, int begin)
    {
        List<Integer> result = new ArrayList<>();
        int cursor = begin;
        for (int i = 0; i < s.getPlayerMode(); i++)
        {
            if (player(s, cursor).isAlive())
            {
                result.add(cursor);
            }
            cursor = Math.floorMod(cursor + 1, s.getPlayerMode());
        }
        return result;
    }

    // ==================== 牌堆 ====================

    /** 摸 1 张（牌堆空则洗弃牌堆重组；双空返回 null） */
    public static NmsCard drawOne(NmsGameState s)
    {
        if (s.getDrawPile().isEmpty())
        {
            if (s.getDiscardPile().isEmpty())
            {
                return null;
            }
            s.getDrawPile().addAll(s.getDiscardPile());
            s.getDiscardPile().clear();
            NmsCardRegistry.shuffle(s.getDrawPile(), s.getRandom());
            log(s, "system", "摸牌堆已耗尽，弃牌堆洗牌重组");
        }
        return s.getDrawPile().remove(s.getDrawPile().size() - 1);
    }

    /** 摸 n 张（尽力而为） */
    public static void draw(NmsGameState s, NmsPlayerState p, int n, String reason)
    {
        for (int i = 0; i < n; i++)
        {
            NmsCard card = drawOne(s);
            if (card == null)
            {
                return;
            }
            p.getHand().add(card);
        }
        log(s, "action", seatName(s, p.getSeat()) + " 摸了 " + n + " 张牌（" + reason + "）");
    }

    public static void discard(NmsGameState s, NmsCard card)
    {
        s.getDiscardPile().add(card);
    }

    /** 弃置目标随机 1 张手牌（返回 null=无手牌） */
    public static NmsCard discardRandomHand(NmsGameState s, NmsPlayerState p)
    {
        if (p.getHand().isEmpty())
        {
            return null;
        }
        NmsCard card = p.getHand().remove(s.getRandom().nextInt(p.getHand().size()));
        discard(s, card);
        return card;
    }

    /** 抽走目标随机 1 张手牌（不落弃牌堆——转移类效果专用，如【抢功】） */
    public static NmsCard takeRandomHand(NmsGameState s, NmsPlayerState p)
    {
        if (p.getHand().isEmpty())
        {
            return null;
        }
        return p.getHand().remove(s.getRandom().nextInt(p.getHand().size()));
    }

    /** 装备槽取牌（取出不落弃牌堆） */
    public static NmsCard takeEquip(NmsPlayerState p, String slot)
    {
        return switch (slot)
        {
            case "WEAPON" -> p.getWeapon();
            case "ARMOR" -> p.getArmor();
            case "HORSE_DEF" -> p.getHorseDef();
            case "HORSE_ATK" -> p.getHorseAtk();
            default -> null;
        };
    }

    public static void setEquip(NmsPlayerState p, String slot, NmsCard card)
    {
        switch (slot)
        {
            case "WEAPON" -> p.setWeapon(card);
            case "ARMOR" -> p.setArmor(card);
            case "HORSE_DEF" -> p.setHorseDef(card);
            case "HORSE_ATK" -> p.setHorseAtk(card);
            default -> throw new IllegalStateException("未知装备槽：" + slot);
        }
    }

    /** 判定翻牌：从牌堆顶翻 1 张并置入弃牌堆（判定区残留卡不回池） */
    public static NmsCard judgeFlip(NmsGameState s)
    {
        NmsCard card = drawOne(s);
        if (card != null)
        {
            discard(s, card);
        }
        return card;
    }

    // ==================== 经济 ====================

    /** 玩家金钱变动（唯一入口；老板资金走公账） */
    public static void changeMoney(NmsGameState s, NmsPlayerState p, int delta, String reason)
    {
        int before = p.getMoney();
        p.setMoney(before + delta);
        eco(s, p.getSeat(), before, delta, p.getMoney(), reason);
    }

    /** 公账变动（唯一入口；变更后返回是否触发老板破产） */
    public static boolean changeCompany(NmsGameState s, int delta, String reason)
    {
        int before = s.getCompanyMoney();
        s.setCompanyMoney(before + delta);
        eco(s, -1, before, delta, s.getCompanyMoney(), reason);
        return s.getCompanyMoney() < 0;
    }

    private static void eco(NmsGameState s, int seat, int before, int change, int after, String reason)
    {
        List<NmsInterop.NmsEcoLog> logs = s.getEcoLogs();
        // 序号取末条 +1（环形裁剪后 size()+1 会与存量序号撞号，前端 :key 冲突）
        long no = logs.isEmpty() ? 1 : logs.get(logs.size() - 1).getNo() + 1;
        logs.add(new NmsInterop.NmsEcoLog(no, seat, before, change, after, reason, System.currentTimeMillis()));
        if (logs.size() > 100)
        {
            logs.subList(0, logs.size() - 100).clear();
        }
    }

    // ==================== 日志 ====================

    public static void log(NmsGameState s, String tag, String text)
    {
        List<NmsInterop.NmsLogEntry> logs = s.getLogs();
        long no = logs.isEmpty() ? 1 : logs.get(logs.size() - 1).getNo() + 1;
        logs.add(new NmsInterop.NmsLogEntry(no, text, tag));
        if (logs.size() > 200)
        {
            logs.subList(0, logs.size() - 200).clear();
        }
    }

    // ==================== 桌面出牌 ====================

    /** 桌面出牌记录上限（环形） */
    public static final int TABLE_PLAY_CAP = 40;

    /** 记录一次桌面出牌（打出/使用/亮牌——公开信息；text 为动作词：使用/打出/拼点…） */
    public static void tablePlay(NmsGameState s, int seat, List<NmsCard> cards, String text)
    {
        if (cards == null || cards.isEmpty())
        {
            return;
        }
        List<NmsInterop.NmsTablePlay> plays = s.getTablePlays();
        long no = plays.isEmpty() ? 1 : plays.get(plays.size() - 1).getNo() + 1;
        plays.add(new NmsInterop.NmsTablePlay(no, s.getRound(), seat, new ArrayList<>(cards), text));
        if (plays.size() > TABLE_PLAY_CAP)
        {
            plays.subList(0, plays.size() - TABLE_PLAY_CAP).clear();
        }
    }

    public static void tablePlay(NmsGameState s, int seat, NmsCard card, String text)
    {
        tablePlay(s, seat, card == null ? null : List.of(card), text);
    }

    // ==================== 上下文构建 ====================

    public static ObjectNode ctx(NmsGameState s)
    {
        ObjectNode node = obj();
        node.put("round", s.getRound());
        node.put("turn", s.getTurnSeat());
        return node;
    }

    public static int ctxSeat(JsonNode ctx, String field, int fallback)
    {
        JsonNode node = ctx.path(field);
        return node.isInt() || node.isLong() ? node.intValue() : fallback;
    }

    public static long ctxLong(JsonNode ctx, String field, long fallback)
    {
        JsonNode node = ctx.path(field);
        return node.isNumber() ? node.longValue() : fallback;
    }

    public static String ctxStr(JsonNode ctx, String field, String fallback)
    {
        JsonNode node = ctx.path(field);
        return node.isTextual() ? node.textValue() : fallback;
    }

    public static List<Long> ctxUidArray(JsonNode ctx, String field)
    {
        List<Long> uids = new ArrayList<>();
        JsonNode node = ctx.path(field);
        if (node.isArray())
        {
            node.forEach(item -> uids.add(item.asLong()));
        }
        return uids;
    }

    /** 座位数组读取（濒死询问顺位等） */
    public static List<Integer> ctxSeatList(JsonNode ctx, String field)
    {
        List<Integer> seats = new ArrayList<>();
        JsonNode node = ctx.path(field);
        if (node.isArray())
        {
            node.forEach(item -> seats.add(item.asInt()));
        }
        return seats;
    }

    public static ArrayNode uidArray(List<NmsCard> cards)
    {
        ArrayNode array = JsonNodeFactory.instance.arrayNode();
        cards.forEach(card -> array.add(card.uid()));
        return array;
    }

    // ==================== 展示辅助 ====================

    /** 卡牌展示名（日志用） */
    public static String cardName(String code)
    {
        return "【" + NmsCardRegistry.def(code).name() + "】";
    }

    /** 身份名（仅对已公开身份使用——出局翻牌/老板明牌/终局；调用方保证可见性） */
    public static String roleName(NmsRole role)
    {
        return role == null ? "未知" : role.getLabel();
    }

    /** 手牌上限（员工=体力，老板=6；含技能加成） */
    public static int handLimit(NmsGameState s, NmsPlayerState p)
    {
        int limit = p.isBoss() ? 6 : p.getHp();
        if (p.hasSkill(NmsSkillRegistry.LAO_YOU_TIAO))
        {
            limit += 1;
        }
        if (p.hasSkill(NmsSkillRegistry.JING_SHEN_GU_DONG) && player(s, s.getBossSeat()).isAlive())
        {
            limit += 1;
        }
        return Math.max(0, limit);
    }

    /** 拼点点数（数据造假 +2） */
    public static int duelRank(NmsGameState s, NmsPlayerState p, NmsCard card)
    {
        int rank = card.rank();
        if (p.hasSkill(NmsSkillRegistry.SHU_JU))
        {
            rank += 2;
        }
        return rank;
    }

    /**
     * 是否黑桃 A~5（背锅触发判定）。
     * 2026-09-17 平衡性调整：原为黑桃 2~9（约 62% 概率 + 扣 3 血），转移制下过强——
     * 改为 A~5（约 38% 概率）且伤害降为 2 点。
     */
    public static boolean isSpadeLow(NmsCard card)
    {
        return card.suit() == NmsSuit.SPADE && card.rank() >= 1 && card.rank() <= 5;
    }

    /** 从手牌按谓词查找 1 张 */
    public static NmsCard findHand(NmsPlayerState p, Predicate<NmsCard> predicate)
    {
        return p.getHand().stream().filter(predicate).findFirst().orElse(null);
    }

    public static boolean isPlayPhase(NmsGameState s, NmsPlayerState p)
    {
        return s.getPhase() == NmsPhase.PLAY && s.getAsk() != null
                && "PLAY".equals(s.getAsk().getKind()) && s.getAsk().getSeat() == p.getSeat();
    }
}
