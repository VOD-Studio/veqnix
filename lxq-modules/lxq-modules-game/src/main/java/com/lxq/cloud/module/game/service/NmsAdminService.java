package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameNmsRoom;
import com.lxq.cloud.module.game.entity.GameNmsSeat;
import com.lxq.cloud.module.game.mapper.GameNmsMoveMapper;
import com.lxq.cloud.module.game.mapper.GameNmsRoomMapper;
import com.lxq.cloud.module.game.mapper.GameNmsSeatMapper;
import com.lxq.cloud.module.game.mapper.NmsInviteMapper;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.NmsAdminRecordDetailVO;
import com.lxq.cloud.module.game.vo.NmsAdminRecordVO;
import com.lxq.cloud.module.game.vo.NmsMoveVO;
import com.lxq.cloud.module.game.vo.NmsSeatVO;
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
 * 牛马杀后台审计服务（对局记录分页 + 明细：座位身份全亮 + 审计时间线）。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class NmsAdminService
{
    private final GameNmsRoomMapper roomMapper;

    private final GameNmsSeatMapper seatMapper;

    private final GameNmsMoveMapper moveMapper;

    private final NmsInviteMapper inviteMapper;

    /** 对局记录分页（筛选：状态/结果/玩家关键词/人数/时间范围） */
    public GamePageResult<NmsAdminRecordVO> records(long pageNum, long pageSize, String status, String result,
            String playerKeyword, Integer playerMode, String beginTime, String endTime)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(50, Math.max(1, pageSize));
        Page<NmsAdminRecordVO> page = roomMapper.selectRecordPage(new Page<>(safePageNum, safePageSize),
                normalize(status), normalize(result), normalize(playerKeyword), playerMode,
                parseTime(beginTime), parseTime(endTime));
        List<NmsAdminRecordVO> records = new ArrayList<>(page.getRecords());
        records.forEach(record -> {
            if (record.getResult() != null)
            {
                record.setResultLabel(switch (record.getResult())
                {
                    case "BOSS_WIN" -> "公司方胜利";
                    case "WORKER_WIN" -> "牛马员工胜利";
                    case "SPY_WIN" -> "商业间谍独胜";
                    default -> record.getResult();
                });
            }
        });
        return new GamePageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 对局详情（座位身份全亮——后台审计视角 + 完整动作时间线） */
    public NmsAdminRecordDetailVO detail(Long roomId)
    {
        GameNmsRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("对局不存在");
        }
        NmsAdminRecordDetailVO detail = new NmsAdminRecordDetailVO();
        NmsAdminRecordVO record = new NmsAdminRecordVO();
        record.setRoomId(room.getId());
        record.setRoomNo(room.getRoomNo());
        record.setPlayerMode(room.getPlayerMode());
        record.setBotLevel(room.getBotLevel());
        record.setStatus(room.getStatus());
        record.setResult(room.getResult());
        record.setResultLabel(switch (room.getResult() == null ? "" : room.getResult())
        {
            case "BOSS_WIN" -> "公司方胜利";
            case "WORKER_WIN" -> "牛马员工胜利";
            case "SPY_WIN" -> "商业间谍独胜";
            default -> null;
        });
        record.setWinnerCamp(room.getWinnerCamp());
        record.setRoundNo(room.getRoundNo());
        record.setMoveCount(room.getMoveCount());
        record.setStartTime(room.getStartTime());
        record.setEndTime(room.getEndTime());
        record.setCreateTime(room.getCreateTime());
        detail.setRecord(record);
        // 座位（身份全亮）
        Map<Integer, NmsSeatVO> byNo = new TreeMap<>();
        seatMapper.selectSeatsWithUser(roomId).forEach(seat -> {
            if (Boolean.TRUE.equals(seat.getIsBot()))
            {
                seat.setNickName(com.lxq.cloud.module.game.nms.engine.NmsViewBuilder.botName(
                        seat.getSeatNo() == null ? 0 : seat.getSeatNo()));
                seat.setAvatar(null);
            }
            byNo.put(seat.getSeatNo(), seat);
        });
        detail.setSeats(new ArrayList<>(byNo.values()));
        // 时间线
        List<NmsMoveVO> moves = moveMapper.selectByRoomAsc(roomId);
        Map<Integer, String> names = new TreeMap<>();
        byNo.forEach((seatNo, seat) -> names.put(seatNo, seat.getNickName()));
        moves.forEach(move -> move.setNickName(names.get(move.getSeatNo())));
        detail.setMoves(moves);
        return detail;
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
