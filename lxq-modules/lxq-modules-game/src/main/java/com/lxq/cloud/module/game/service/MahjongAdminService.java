package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameMahjongRoom;
import com.lxq.cloud.module.game.mapper.GameMahjongMoveMapper;
import com.lxq.cloud.module.game.mapper.GameMahjongRoomMapper;
import com.lxq.cloud.module.game.mapper.GameMahjongSeatMapper;
import com.lxq.cloud.module.game.mahjong.engine.MahjongEngine;
import com.lxq.cloud.module.game.mahjong.engine.MahjongGameState;
import com.lxq.cloud.module.game.mahjong.engine.MahjongRuleConfig;
import com.lxq.cloud.module.game.mahjong.engine.MahjongViewBuilder;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.MahjongAdminRecordDetailVO;
import com.lxq.cloud.module.game.vo.MahjongAdminRecordVO;
import com.lxq.cloud.module.game.vo.MahjongMoveVO;
import com.lxq.cloud.module.game.vo.MahjongSeatVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 麻将后台审计服务（对局记录分页 + 明细：四家手牌全亮 + 完整审计时间线）。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class MahjongAdminService
{
    private final GameMahjongRoomMapper roomMapper;

    private final GameMahjongSeatMapper seatMapper;

    private final GameMahjongMoveMapper moveMapper;

    private final ObjectMapper objectMapper;

    /** 对局记录分页（筛选：状态/结果/是否含字牌/玩家关键词/时间范围） */
    public GamePageResult<MahjongAdminRecordVO> records(long pageNum, long pageSize, String status, String result,
            Integer includeHonors, String playerKeyword, String beginTime, String endTime)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(50, Math.max(1, pageSize));
        Page<MahjongAdminRecordVO> page = roomMapper.selectRecordPage(new Page<>(safePageNum, safePageSize),
                normalize(status), normalize(result), includeHonors, normalize(playerKeyword),
                parseTime(beginTime), parseTime(endTime));
        List<MahjongAdminRecordVO> records = new ArrayList<>(page.getRecords());
        for (MahjongAdminRecordVO record : records)
        {
            decorate(record);
            GameMahjongRoom room = roomMapper.selectById(record.getRoomId());
            record.setRuleSummary(room == null ? null : readRule(room.getRuleJson()).summary());
        }
        return new GamePageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 对局详情（四家手牌全亮——后台审计视角 + 完整动作时间线） */
    public MahjongAdminRecordDetailVO detail(Long roomId)
    {
        GameMahjongRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("对局不存在");
        }
        MahjongAdminRecordVO record = new MahjongAdminRecordVO();
        record.setRoomId(room.getId());
        record.setRoomNo(room.getRoomNo());
        record.setStatus(room.getStatus());
        record.setResult(room.getResult());
        record.setWinnerSeat(room.getWinnerSeat());
        record.setIncludeHonors(room.getIncludeHonors());
        record.setTurnNo(room.getTurnNo());
        record.setMoveCount(room.getMoveCount());
        record.setStartTime(room.getStartTime());
        record.setEndTime(room.getEndTime());
        record.setCreateTime(room.getCreateTime());
        decorate(record);
        record.setRuleSummary(readRule(room.getRuleJson()).summary());
        MahjongAdminRecordDetailVO detail = new MahjongAdminRecordDetailVO();
        detail.setRecord(record);
        // 座位（昵称 + 结算冗余列；手牌从终局快照取）
        Map<Integer, MahjongSeatVO> byNo = new TreeMap<>();
        for (MahjongSeatVO seat : seatMapper.selectSeatsWithUser(roomId))
        {
            if (Boolean.TRUE.equals(seat.getIsBot()))
            {
                seat.setNickName(MahjongViewBuilder.botName(seat.getSeatNo() == null ? 0 : seat.getSeatNo()));
                seat.setAvatar(null);
            }
            seat.setMelds(new ArrayList<>());
            seat.setDiscards(new ArrayList<>());
            seat.setHandCount(0);
            byNo.put(seat.getSeatNo(), seat);
        }
        if (room.getStateJson() != null)
        {
            MahjongGameState state = readState(room.getStateJson());
            for (int seat = 0; seat < state.getPlayers().size(); seat++)
            {
                MahjongSeatVO view = MahjongViewBuilder.seatView(byNo.getOrDefault(seat, new MahjongSeatVO()),
                        state.player(seat), true);
                byNo.put(seat, view);
            }
            if (state.getSettlement() != null)
            {
                detail.setDeltas(state.getSettlement().getDeltas());
                detail.setEndReason(state.getSettlement().getEndReason());
            }
        }
        detail.setSeats(new ArrayList<>(byNo.values()));
        // 时间线
        List<MahjongMoveVO> moves = moveMapper.selectByRoomAsc(roomId);
        Map<Integer, String> names = new TreeMap<>();
        byNo.forEach((seatNo, seat) -> names.put(seatNo, seat.getNickName()));
        for (MahjongMoveVO move : moves)
        {
            move.setNickName(names.get(move.getSeatNo()));
            move.setActionLabel(label(move.getAction()));
        }
        detail.setMoves(moves);
        return detail;
    }

    private void decorate(MahjongAdminRecordVO record)
    {
        record.setStatusLabel(switch (record.getStatus() == null ? "" : record.getStatus())
        {
            case "WAITING" -> "等待开局";
            case "PLAYING" -> "对局中";
            case "SETTLED" -> "已结算";
            case "CANCELED" -> "已取消";
            case "ABORTED" -> "已流局";
            case "EXPIRED" -> "已过期";
            default -> record.getStatus();
        });
        if (record.getResult() != null)
        {
            record.setResultLabel(GameMahjongRoom.RESULT_DRAW.equals(record.getResult()) ? "流局" : "有人胡牌");
        }
    }

    private static String label(String action)
    {
        return switch (action == null ? "" : action)
        {
            case MahjongEngine.AUDIT_START -> "开局";
            case MahjongEngine.AUDIT_DRAW -> "摸牌";
            case MahjongEngine.AUDIT_DISCARD -> "出牌";
            case MahjongEngine.AUDIT_CHI -> "吃";
            case MahjongEngine.AUDIT_PENG -> "碰";
            case MahjongEngine.AUDIT_GANG -> "杠";
            case MahjongEngine.AUDIT_PASS -> "过";
            case MahjongEngine.AUDIT_HU -> "胡牌";
            case MahjongEngine.AUDIT_DRAW_GAME -> "流局";
            case MahjongEngine.AUDIT_SETTLE -> "结算";
            default -> action;
        };
    }

    private MahjongRuleConfig readRule(String json)
    {
        if (json == null || json.isBlank())
        {
            return MahjongRuleConfig.defaults();
        }
        try
        {
            return objectMapper.readValue(json, MahjongRuleConfig.class).normalize();
        }
        catch (Exception exception)
        {
            return MahjongRuleConfig.defaults();
        }
    }

    private MahjongGameState readState(String json)
    {
        try
        {
            return objectMapper.readValue(json, MahjongGameState.class);
        }
        catch (Exception exception)
        {
            throw new ServiceException("对局快照解析失败");
        }
    }

    private String normalize(String value)
    {
        if (value == null)
        {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    private LocalDateTime parseTime(String value)
    {
        if (value == null || value.isBlank())
        {
            return null;
        }
        try
        {
            return LocalDateTime.parse(value.strip());
        }
        catch (DateTimeParseException exception)
        {
            throw new ServiceException("时间格式不合法（应为 yyyy-MM-ddTHH:mm:ss）");
        }
    }
}
