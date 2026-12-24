package com.lxq.cloud.module.game.mahjong.engine;

import com.lxq.cloud.module.game.mahjong.enums.MahjongPhase;
import com.lxq.cloud.module.game.vo.MahjongDiscardVO;
import com.lxq.cloud.module.game.vo.MahjongLogVO;
import com.lxq.cloud.module.game.vo.MahjongMeldVO;
import com.lxq.cloud.module.game.vo.MahjongOverVO;
import com.lxq.cloud.module.game.vo.MahjongSeatVO;
import com.lxq.cloud.module.game.vo.MahjongStateVO;

import java.util.ArrayList;
import java.util.List;

/**
 * 麻将按人脱敏快照构建（纯静态）。
 *
 * <p>脱敏红线：他人手牌永不进入 VO（hand=null，只给 handCount）；听牌提示 myOptions 仅填本人；
 * 公开日志只含引擎写入的公开文本；终局 over 内全员亮牌。
 *
 * @author lxq
 */
public final class MahjongViewBuilder
{
    public static final String[] BOT_NAMES = {"AI·东风", "AI·南风", "AI·西风", "AI·北风"};

    private static final int LOG_VIEW_LIMIT = 80;

    private MahjongViewBuilder()
    {
    }

    public static String botName(int seat)
    {
        return BOT_NAMES[Math.floorMod(seat, MahjongEngine.PLAYERS)];
    }

    /** 对局态（PLAYING/SETTLED）按 viewerSeat 脱敏；viewerSeat&lt;0 为观战/非成员视角 */
    public static MahjongStateVO forState(Long roomId, String roomNo, String status, MahjongGameState s,
            List<MahjongSeatVO> seatBases, int viewerSeat)
    {
        MahjongStateVO vo = new MahjongStateVO();
        vo.setRoomId(roomId);
        vo.setRoomNo(roomNo);
        vo.setGameType("mahjong");
        vo.setStatus(status);
        vo.setRule(s.getRule());
        vo.setWallCount(s.getWall().size());
        vo.setPoolSize(s.getRule().poolSize());
        vo.setTurnSeat(s.getTurnSeat());
        vo.setTurnNo(s.getTurnNo());
        vo.setPhase(s.getPhase() == null ? null : s.getPhase().name());
        vo.setDeadline(s.getDeadline() > 0 ? s.getDeadline() : null);
        vo.setServerTime(System.currentTimeMillis());
        vo.setVersion(s.getVersion());
        vo.setOwnerId(s.getPlayers().isEmpty() ? null : s.player(0).getUserId());
        List<MahjongSeatVO> seats = new ArrayList<>();
        for (int seat = 0; seat < s.getPlayers().size(); seat++)
        {
            seats.add(seatView(baseOf(seatBases, seat), s.player(seat), seat == viewerSeat || s.isFinished()));
        }
        vo.setSeats(seats);
        boolean viewerPending = false;
        if (s.getClaim() != null && viewerSeat >= 0)
        {
            viewerPending = s.getClaim().getPending().contains(viewerSeat)
                    && !s.getClaim().getResponses().containsKey(viewerSeat);
        }
        // CLAIM 期不向他人透出谁可碰杠：只有本人知道轮到自己表态
        if (s.getPhase() == MahjongPhase.DRAWN)
        {
            vo.setCurrentSeat(s.getTurnSeat());
        }
        else
        {
            vo.setCurrentSeat(viewerPending ? viewerSeat : null);
        }
        if (viewerSeat >= 0 && viewerSeat < s.getPlayers().size())
        {
            MahjongPlayerState mine = s.player(viewerSeat);
            vo.setMySeat(viewerSeat);
            vo.setMyHand(new ArrayList<>(mine.getHand()));
            vo.setMyMelds(meldVos(mine.getMelds()));
            vo.setMyDiscards(discardVos(mine.getDiscards()));
            vo.setMyOptions(MahjongEngine.options(s, viewerSeat));
            vo.setMyTurn(Boolean.TRUE.equals(vo.getMyOptions().getMyTurn()));
        }
        else
        {
            vo.setMySeat(-1);
            vo.setMyTurn(false);
        }
        vo.setLastDiscardSeat(s.getLastDiscardSeat());
        vo.setLastDiscard(s.getLastDiscard() == null ? null : discardVo(s.getLastDiscard()));
        vo.setClaimOpen(s.getClaim() != null);
        vo.setClaimPending(viewerPending ? List.of(viewerSeat) : new ArrayList<>());
        vo.setLogs(logVos(s, seats));
        if (s.isFinished())
        {
            vo.setOver(overVo(roomId, roomNo, s, seats));
        }
        return vo;
    }

    /** 终局明细（全员亮牌 + 番型 + 分值） */
    public static MahjongOverVO overVo(Long roomId, String roomNo, MahjongGameState s, List<MahjongSeatVO> seatViews)
    {
        MahjongSettlement result = s.getSettlement() == null ? new MahjongSettlement() : s.getSettlement();
        MahjongOverVO over = new MahjongOverVO();
        over.setRoomId(roomId);
        over.setRoomNo(roomNo);
        over.setDraw(result.isDraw());
        over.setDiscarderSeat(result.getDiscarderSeat());
        over.setWinnerSeat(result.getWinnerSeat());
        over.setWinnerName(result.getWinnerSeat() == null ? null : MahjongEngine.displayName(s, result.getWinnerSeat()));
        over.setFans(result.getFans());
        over.setTotalFan(result.getTotalFan());
        over.setPerLoser(result.getPerLoser());
        over.setBaseScore(result.getBaseScore());
        over.setEndReason(result.getEndReason());
        over.setWallLeft(result.getWallLeft());
        over.setDeltas(result.getDeltas());
        List<MahjongSeatVO> seats = new ArrayList<>();
        for (int seat = 0; seat < s.getPlayers().size(); seat++)
        {
            MahjongSeatVO view = seatViews != null && seat < seatViews.size() ? seatViews.get(seat)
                    : seatView(baseOf(null, seat), s.player(seat), true);
            view.setHand(new ArrayList<>(s.player(seat).getHand()));
            seats.add(view);
        }
        over.setSeats(seats);
        return over;
    }

    public static MahjongSeatVO seatView(MahjongSeatVO base, MahjongPlayerState p, boolean revealHand)
    {
        MahjongSeatVO vo = new MahjongSeatVO();
        vo.setRoomId(base.getRoomId());
        vo.setSeatNo(p.getSeatNo());
        vo.setUserId(p.getUserId());
        vo.setUserName(base.getUserName());
        vo.setNickName(base.getNickName() != null && !base.getNickName().isBlank()
                ? base.getNickName() : MahjongEngine.displayName(p.getNickName(), p.getSeatNo(), p.isBot()));
        vo.setAvatar(p.isBot() ? null : base.getAvatar());
        vo.setIsBot(p.isBot());
        vo.setReady(base.getReady());
        vo.setScore(p.getScore());
        vo.setFanTotal(p.getFanTotal());
        vo.setIsWinner(p.isWinner() ? 1 : 0);
        vo.setIsDealer(p.getSeatNo() == 0);
        vo.setRematch(base.getRematch());
        vo.setHandCount(p.getHand().size());
        vo.setHand(revealHand ? new ArrayList<>(p.getHand()) : null);
        vo.setMelds(meldVos(p.getMelds()));
        vo.setDiscards(discardVos(p.getDiscards()));
        return vo;
    }

    public static List<MahjongMeldVO> meldVos(List<MahjongMeld> melds)
    {
        List<MahjongMeldVO> result = new ArrayList<>();
        if (melds == null)
        {
            return result;
        }
        for (MahjongMeld meld : melds)
        {
            result.add(new MahjongMeldVO(meld.getKind().name(), meld.getKind().getLabel(), meld.getTile(),
                    meld.getFromSeat(), meld.getKind().getCount()));
        }
        return result;
    }

    public static List<MahjongDiscardVO> discardVos(List<MahjongDiscard> discards)
    {
        List<MahjongDiscardVO> result = new ArrayList<>();
        if (discards == null)
        {
            return result;
        }
        for (MahjongDiscard discard : discards)
        {
            result.add(discardVo(discard));
        }
        return result;
    }

    public static MahjongDiscardVO discardVo(MahjongDiscard discard)
    {
        return new MahjongDiscardVO(discard.getTile(), discard.isClaimed(), discard.isTsumogiri());
    }

    private static List<MahjongLogVO> logVos(MahjongGameState s, List<MahjongSeatVO> seats)
    {
        List<MahjongLog> logs = s.getLogs();
        int from = Math.max(0, logs.size() - LOG_VIEW_LIMIT);
        List<MahjongLogVO> result = new ArrayList<>(logs.size() - from);
        for (int i = from; i < logs.size(); i++)
        {
            MahjongLog log = logs.get(i);
            String nickName = log.getSeat() >= 0 && log.getSeat() < seats.size() ? seats.get(log.getSeat()).getNickName() : "";
            result.add(new MahjongLogVO(log.getNo(), log.getSeat(), nickName, log.getText()));
        }
        return result;
    }

    private static MahjongSeatVO baseOf(List<MahjongSeatVO> seatBases, int seat)
    {
        if (seatBases != null)
        {
            for (MahjongSeatVO base : seatBases)
            {
                if (base.getSeatNo() != null && base.getSeatNo() == seat)
                {
                    return base;
                }
            }
        }
        MahjongSeatVO base = new MahjongSeatVO();
        base.setSeatNo(seat);
        return base;
    }
}
