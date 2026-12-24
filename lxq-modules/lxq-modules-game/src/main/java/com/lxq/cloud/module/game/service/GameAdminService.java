package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.enums.GameResult;
import com.lxq.cloud.module.game.enums.GameRoomStatus;
import com.lxq.cloud.module.game.mapper.GameMoveMapper;
import com.lxq.cloud.module.game.mapper.GameRoomMapper;
import com.lxq.cloud.module.game.vo.GameMoveVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.GameRecordDetailVO;
import com.lxq.cloud.module.game.vo.GameRecordVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 后台对局审计服务（管理员视角：全部状态可见，含最终棋盘与完整落子记录）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GameAdminService
{
    private static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_KEYWORD_LENGTH = 50;

    /** 合法的筛选取值（防任意串透传，白名单对齐枚举） */
    private static final Set<String> STATUS_VALUES = Set.of(GameRoomStatus.values()).stream()
            .map(Enum::name).collect(java.util.stream.Collectors.toSet());

    private static final Set<String> RESULT_VALUES = Set.of(GameResult.values()).stream()
            .map(Enum::name).collect(java.util.stream.Collectors.toSet());

    private final GameRoomMapper roomMapper;

    private final GameMoveMapper moveMapper;

    private final ObjectMapper objectMapper;

    /** 对局列表（筛选：类型/玩家关键词/结果/状态/创建时间范围） */
    public GamePageResult<GameRecordVO> records(long pageNum, long pageSize, String typeCode,
            String playerKeyword, String result, String status, String beginTime, String endTime)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<GameRecordVO> page = roomMapper.selectRecordPage(new Page<>(safePageNum, safePageSize),
                normalize(typeCode), normalizeKeyword(playerKeyword),
                safeEnum(result, RESULT_VALUES, "结果取值不合法"),
                safeEnum(status, STATUS_VALUES, "状态取值不合法"),
                parseDate(beginTime, false), parseDate(endTime, true));
        page.getRecords().forEach(this::fillWinnerNickName);
        return new GamePageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 对局详情：基础信息 + 双方玩家 + 最终棋盘（原始 JSON 与结构化）+ 完整落子记录 */
    public GameRecordDetailVO detail(Long roomId)
    {
        if (roomId == null || roomId <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        GameRecordDetailVO detail = roomMapper.selectRecordDetail(roomId);
        if (detail == null)
        {
            throw new ServiceException("对局不存在");
        }
        fillWinnerNickName(detail);
        detail.setFinalBoard(parseBoard(detail.getFinalBoardJson()));
        detail.setMoves(moveMapper.selectByRoomAsc(roomId).stream().map(GameMoveVO::from).toList());
        return detail;
    }

    private void fillWinnerNickName(GameRecordVO record)
    {
        if (record.getWinnerId() == null)
        {
            return;
        }
        record.setWinnerNickName(Objects.equals(record.getWinnerId(), record.getBlackPlayerId())
                ? record.getBlackNickName() : record.getWhiteNickName());
    }

    private List<List<Integer>> parseBoard(String boardJson)
    {
        if (boardJson == null || boardJson.isBlank())
        {
            return List.of();
        }
        try
        {
            return objectMapper.readValue(boardJson,
                    objectMapper.getTypeFactory().constructCollectionType(List.class,
                            objectMapper.getTypeFactory().constructCollectionType(List.class, Integer.class)));
        }
        catch (Exception exception)
        {
            log.warn("后台对局棋盘解析失败，roomId 相关数据容错为空：{}", exception.getMessage());
            return List.of();
        }
    }

    /** 日期串 → LocalDateTime（endTime 取当天 23:59:59.999；空/非法返回 null 并忽略该条件） */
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
