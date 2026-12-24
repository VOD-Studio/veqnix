package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameWerewolfRoom;
import com.lxq.cloud.module.game.mapper.GameWerewolfMoveMapper;
import com.lxq.cloud.module.game.mapper.GameWerewolfRoomMapper;
import com.lxq.cloud.module.game.mapper.GameWerewolfSeatMapper;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfEngine;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfGameState;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfPlayerState;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfRuleConfig;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfViewBuilder;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.WerewolfAdminRecordDetailVO;
import com.lxq.cloud.module.game.vo.WerewolfAdminRecordVO;
import com.lxq.cloud.module.game.vo.WerewolfMoveVO;
import com.lxq.cloud.module.game.vo.WerewolfSeatVO;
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
 * 狼人杀后台审计服务（对局记录分页 + 明细：全员亮身份 + 完整审计时间线）。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class WerewolfAdminService
{
    private final GameWerewolfRoomMapper roomMapper;

    private final GameWerewolfSeatMapper seatMapper;

    private final GameWerewolfMoveMapper moveMapper;

    private final ObjectMapper objectMapper;

    /** 对局记录分页（筛选：状态/结果/人数/玩家关键词/时间范围） */
    public GamePageResult<WerewolfAdminRecordVO> records(long pageNum, long pageSize, String status, String result,
            Integer playerCount, String playerKeyword, String beginTime, String endTime)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(50, Math.max(1, pageSize));
        Page<WerewolfAdminRecordVO> page = roomMapper.selectRecordPage(new Page<>(safePageNum, safePageSize),
                normalize(status), normalize(result), playerCount, normalize(playerKeyword),
                parseTime(beginTime), parseTime(endTime));
        List<WerewolfAdminRecordVO> records = new ArrayList<>(page.getRecords());
        for (WerewolfAdminRecordVO record : records)
        {
            decorate(record);
            GameWerewolfRoom room = roomMapper.selectById(record.getRoomId());
            record.setRuleSummary(room == null ? null : readRule(room.getRuleJson()).summary());
        }
        return new GamePageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 对局详情（全员亮身份——后台审计视角 + 完整动作时间线） */
    public WerewolfAdminRecordDetailVO detail(Long roomId)
    {
        GameWerewolfRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("对局不存在");
        }
        WerewolfAdminRecordVO record = new WerewolfAdminRecordVO();
        record.setRoomId(room.getId());
        record.setRoomNo(room.getRoomNo());
        record.setStatus(room.getStatus());
        record.setResult(room.getResult());
        record.setPlayerCount(room.getPlayerCount());
        record.setDayNo(room.getDayNo());
        record.setMoveCount(room.getMoveCount());
        record.setStartTime(room.getStartTime());
        record.setEndTime(room.getEndTime());
        record.setCreateTime(room.getCreateTime());
        decorate(record);
        record.setRuleSummary(readRule(room.getRuleJson()).summary());
        WerewolfAdminRecordDetailVO detail = new WerewolfAdminRecordDetailVO();
        detail.setRecord(record);
        // 座位（昵称 + 结算冗余列：身份/死因全亮）
        Map<Integer, WerewolfSeatVO> byNo = new TreeMap<>();
        for (WerewolfSeatVO seat : seatMapper.selectSeatsWithUser(roomId))
        {
            if (Boolean.TRUE.equals(seat.getIsBot()))
            {
                seat.setNickName(WerewolfViewBuilder.botName(seat.getSeatNo() == null ? 0 : seat.getSeatNo()));
                seat.setAvatar(null);
            }
            byNo.put(seat.getSeatNo(), seat);
        }
        boolean settled = GameWerewolfRoom.STATUS_SETTLED.equals(room.getStatus());
        if (room.getStateJson() != null)
        {
            WerewolfGameState state = readState(room.getStateJson());
            for (WerewolfPlayerState player : state.getPlayers())
            {
                WerewolfSeatVO view = byNo.getOrDefault(player.getSeatNo(), new WerewolfSeatVO());
                view.setSeatNo(player.getSeatNo());
                view.setUserId(player.getUserId());
                view.setNickName(player.isBot() ? WerewolfViewBuilder.botName(player.getSeatNo()) : view.getNickName());
                view.setAlive(player.isAlive());
                view.setDeathDay(player.getDeathDay());
                if (settled && player.getRole() != null)
                {
                    view.setRole(player.getRole().name());
                    view.setRoleLabel(player.getRole().getDisplayName());
                }
                view.setDeathCause(settled ? player.getDeathCause() : null);
                byNo.put(player.getSeatNo(), view);
            }
            if (state.getSettlement() != null)
            {
                detail.setEndReason(state.getSettlement().getWinnerCamp() == null ? ""
                        : state.getSettlement().getWinnerCamp().getDisplayName() + "获胜：" + state.getSettlement().getReason());
            }
        }
        detail.setSeats(new ArrayList<>(byNo.values()));
        // 时间线
        List<WerewolfMoveVO> moves = moveMapper.selectByRoomAsc(roomId);
        Map<Integer, String> names = new TreeMap<>();
        byNo.forEach((seatNo, seat) -> names.put(seatNo, seat.getNickName()));
        for (WerewolfMoveVO move : moves)
        {
            move.setNickName(move.getSeatNo() == null ? null : names.get(move.getSeatNo()));
            if (!settled)
            {
                WerewolfRoomService.redactMoveFor(move, null);
            }
            move.setActionLabel(label(move.getAction()));
        }
        detail.setMoves(moves);
        return detail;
    }

    private void decorate(WerewolfAdminRecordVO record)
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
            record.setResultLabel(GameWerewolfRoom.RESULT_WOLF_WIN.equals(record.getResult())
                    ? "狼人阵营获胜" : "好人阵营获胜");
        }
    }

    private static String label(String action)
    {
        return switch (action == null ? "" : action)
        {
            case WerewolfEngine.AUDIT_START -> "开局";
            case WerewolfEngine.AUDIT_GUARD -> "守卫守护";
            case WerewolfEngine.AUDIT_WOLF_KILL -> "狼人袭击";
            case WerewolfEngine.AUDIT_WOLF_CHAT -> "狼频道";
            case WerewolfEngine.AUDIT_SEER -> "预言家查验";
            case WerewolfEngine.AUDIT_WITCH_SAVE -> "女巫·解药";
            case WerewolfEngine.AUDIT_WITCH_POISON -> "女巫·毒药";
            case WerewolfEngine.AUDIT_WITCH_SKIP -> "女巫·不用药";
            case WerewolfEngine.AUDIT_DAWN -> "天亮";
            case WerewolfEngine.AUDIT_SPEECH -> "发言";
            case WerewolfEngine.AUDIT_VOTE -> "投票";
            case WerewolfEngine.AUDIT_EXILE -> "放逐出局";
            case WerewolfEngine.AUDIT_EXILE_TIE -> "平票";
            case WerewolfEngine.AUDIT_HUNT -> "猎人开枪";
            case WerewolfEngine.AUDIT_SETTLE -> "结算";
            default -> action;
        };
    }

    private WerewolfRuleConfig readRule(String json)
    {
        if (json == null || json.isBlank())
        {
            return WerewolfRuleConfig.defaults();
        }
        try
        {
            return objectMapper.readValue(json, WerewolfRuleConfig.class).normalize();
        }
        catch (Exception exception)
        {
            return WerewolfRuleConfig.defaults();
        }
    }

    private WerewolfGameState readState(String json)
    {
        try
        {
            return objectMapper.readValue(json, WerewolfGameState.class);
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
