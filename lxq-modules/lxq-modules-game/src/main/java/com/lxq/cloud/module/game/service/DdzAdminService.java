package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.entity.GameDdzMove;
import com.lxq.cloud.module.game.enums.DdzResult;
import com.lxq.cloud.module.game.enums.DdzRoomStatus;
import com.lxq.cloud.module.game.mapper.GameDdzMoveMapper;
import com.lxq.cloud.module.game.mapper.GameDdzRoomMapper;
import com.lxq.cloud.module.game.mapper.GameDdzSeatMapper;
import com.lxq.cloud.module.game.vo.DdzAdminRecordDetailVO;
import com.lxq.cloud.module.game.vo.DdzAdminRecordVO;
import com.lxq.cloud.module.game.vo.DdzMoveVO;
import com.lxq.cloud.module.game.vo.DdzSeatVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 后台斗地主审计服务（管理员视角：全部状态可见，含完整动作时间线与原始发牌数据；
 * 与 GameAdminService（五子棋）并列，前台对局记录页按游戏类型切换数据源）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DdzAdminService
{
    private static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_KEYWORD_LENGTH = 50;

    /** 合法的筛选取值（防任意串透传，白名单对齐枚举） */
    private static final Set<String> STATUS_VALUES = Set.of(DdzRoomStatus.values()).stream()
            .map(Enum::name).collect(java.util.stream.Collectors.toSet());

    private static final Set<String> RESULT_VALUES = Set.of(DdzResult.values()).stream()
            .map(Enum::name).collect(java.util.stream.Collectors.toSet());

    private final GameDdzRoomMapper roomMapper;

    private final GameDdzSeatMapper seatMapper;

    private final GameDdzMoveMapper moveMapper;

    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    /** 对局列表（筛选：状态/结果/玩家关键词/人数模式/创建时间范围；座位批量装配） */
    public GamePageResult<DdzAdminRecordVO> records(long pageNum, long pageSize, String status, String result,
            String playerKeyword, Integer playerMode, String beginTime, String endTime)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<DdzAdminRecordVO> page = roomMapper.selectRecordPage(new Page<>(safePageNum, safePageSize),
                safeEnum(status, STATUS_VALUES, "状态取值不合法"),
                safeEnum(result, RESULT_VALUES, "结果取值不合法"),
                normalizeKeyword(playerKeyword),
                playerMode == null ? null : (playerMode == 3 || playerMode == 4 ? playerMode : null),
                parseDate(beginTime, false), parseDate(endTime, true));
        fillSeats(page.getRecords());
        return new GamePageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 对局详情：房间 + 座位 + 完整动作时间线（DEAL 全员手牌）+ 原始发牌 JSON（审计无脱敏） */
    public DdzAdminRecordDetailVO detail(Long roomId)
    {
        if (roomId == null || roomId <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        com.lxq.cloud.module.game.entity.GameDdzRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("对局不存在");
        }
        DdzAdminRecordDetailVO vo = new DdzAdminRecordDetailVO();
        vo.setRoomId(room.getId());
        vo.setRoomNo(room.getRoomNo());
        vo.setPlayerMode(room.getPlayerMode());
        vo.setStatus(room.getStatus());
        vo.setResult(room.getResult());
        vo.setResultLabel(resultLabel(room.getResult()));
        vo.setMultiplier(room.getMultiplier());
        vo.setSpringFlag(room.getSpringFlag());
        vo.setRoundNo(room.getRoundNo());
        vo.setMoveCount(room.getMoveCount());
        vo.setStartTime(room.getStartTime());
        vo.setEndTime(room.getEndTime());
        vo.setCreateTime(room.getCreateTime());
        vo.setLandlordSeat(room.getLandlordSeat());
        vo.setBidScore(room.getBidScore());
        vo.setSeats(seatMapper.selectSeatsWithUser(roomId));
        List<GameDdzMove> moves = moveMapper.selectByRoomAsc(roomId);
        Map<Integer, String> seatNames = new HashMap<>();
        vo.getSeats().forEach(seat -> seatNames.put(seat.getSeatNo(), seat.getNickName()));
        String latestDealJson = null;
        for (GameDdzMove move : moves)
        {
            if (GameDdzMove.ACTION_DEAL.equals(move.getAction()))
            {
                latestDealJson = move.getCardsJson();
            }
        }
        vo.setDealJson(latestDealJson);
        vo.setMoves(moves.stream().map(move -> {
            DdzMoveVO item = DdzMoveVO.from(move);
            item.setNickName(seatNames.get(move.getSeatNo()));
            if (GameDdzMove.ACTION_PLAY.equals(move.getAction()))
            {
                item.setCards(readCards(move.getCardsJson()));
            }
            else if (GameDdzMove.ACTION_DEAL.equals(move.getAction()))
            {
                item.setDealHands(parseDealHands(move, room.getPlayerMode()));
            }
            return item;
        }).toList());
        return vo;
    }

    private void fillSeats(List<DdzAdminRecordVO> records)
    {
        if (records == null || records.isEmpty())
        {
            return;
        }
        List<DdzSeatVO> seats = seatMapper.selectSeatsWithUserBatch(
                records.stream().map(DdzAdminRecordVO::getRoomId).toList());
        Map<Long, List<DdzSeatVO>> byRoom = new HashMap<>();
        for (DdzSeatVO seat : seats)
        {
            byRoom.computeIfAbsent(seat.getRoomId(), key -> new java.util.ArrayList<>()).add(seat);
        }
        for (DdzAdminRecordVO record : records)
        {
            record.setSeats(byRoom.getOrDefault(record.getRoomId(), List.of()));
            record.setResultLabel(resultLabel(record.getResult()));
        }
    }

    private String resultLabel(String result)
    {
        if (result == null)
        {
            return null;
        }
        try
        {
            return DdzResult.valueOf(result).label();
        }
        catch (IllegalArgumentException exception)
        {
            return result;
        }
    }

    private List<Integer> readCards(String cardsJson)
    {
        try
        {
            com.fasterxml.jackson.databind.JsonNode node = objectMapper.readTree(cardsJson);
            List<Integer> cards = new java.util.ArrayList<>();
            if (node != null && node.isArray())
            {
                node.forEach(card -> cards.add(card.asInt()));
            }
            return cards;
        }
        catch (Exception exception)
        {
            return List.of();
        }
    }

    private Map<Integer, List<Integer>> parseDealHands(GameDdzMove dealMove, int playerMode)
    {
        Map<Integer, List<Integer>> hands = new HashMap<>();
        try
        {
            com.fasterxml.jackson.databind.JsonNode handsNode =
                    objectMapper.readTree(dealMove.getCardsJson()).path("hands");
            for (int seat = 0; seat < playerMode; seat++)
            {
                List<Integer> cards = new java.util.ArrayList<>();
                com.fasterxml.jackson.databind.JsonNode seatCards = handsNode.path(String.valueOf(seat));
                if (seatCards.isArray())
                {
                    seatCards.forEach(card -> cards.add(card.asInt()));
                }
                hands.put(seat, cards);
            }
        }
        catch (Exception exception)
        {
            log.warn("后台发牌 JSON 解析失败：roomId={}", dealMove.getRoomId());
        }
        return hands;
    }

    /** 日期串 → LocalDateTime（endTime 取当天末；空/非法返回 null 并忽略该条件） */
    private LocalDateTime parseDate(String value, boolean endOfDay)
    {
        if (value == null || value.isBlank())
        {
            return null;
        }
        try
        {
            LocalDate date = LocalDate.parse(value.strip());
            return endOfDay ? date.atTime(23, 59, 59, 999999999) : date.atStartOfDay();
        }
        catch (DateTimeParseException exception)
        {
            throw new ServiceException("时间范围格式不正确（应为 yyyy-MM-dd）");
        }
    }

    private String safeEnum(String value, Set<String> allowed, String message)
    {
        String normalized = normalize(value);
        if (normalized == null)
        {
            return null;
        }
        if (!allowed.contains(normalized))
        {
            throw new ServiceException(message);
        }
        return normalized;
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

    private String normalizeKeyword(String keyword)
    {
        String normalized = normalize(keyword);
        if (normalized == null)
        {
            return null;
        }
        return normalized.length() > MAX_KEYWORD_LENGTH ? normalized.substring(0, MAX_KEYWORD_LENGTH) : normalized;
    }
}
