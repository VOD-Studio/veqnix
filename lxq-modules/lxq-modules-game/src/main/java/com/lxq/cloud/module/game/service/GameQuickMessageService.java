package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.game.dto.GameQuickMessageSaveRequest;
import com.lxq.cloud.module.game.entity.GameQuickMessage;
import com.lxq.cloud.module.game.mapper.GameQuickMessageMapper;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.GameQuickMessageVO;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/** 游戏快捷消息查询与后台维护服务。 */
@Service
@RequiredArgsConstructor
public class GameQuickMessageService
{
    private static final Map<String, String> SUPPORTED_GAMES = Map.of(
            "ddz", "斗地主",
            "nms", "牛马杀",
            "mahjong", "红中麻将");

    private final GameQuickMessageMapper quickMessageMapper;

    /** 门户房间只读取当前游戏已启用的快捷消息。 */
    public List<GameQuickMessageVO> listEnabled(String gameType)
    {
        String normalizedGameType = requireGameType(gameType);
        return quickMessageMapper.selectList(new LambdaQueryWrapper<GameQuickMessage>()
                        .eq(GameQuickMessage::getGameType, normalizedGameType)
                        .eq(GameQuickMessage::getEnabled, 1)
                        .orderByAsc(GameQuickMessage::getSort)
                        .orderByAsc(GameQuickMessage::getId))
                .stream().map(this::toVO).toList();
    }

    /** 后台分页列表，可按游戏、正文和启用状态筛选。 */
    public GamePageResult<GameQuickMessageVO> adminPage(long pageNum, long pageSize, String gameType,
            String content, Integer enabled)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(100, Math.max(1, pageSize));
        String normalizedGameType = normalize(gameType);
        if (normalizedGameType != null)
        {
            requireGameType(normalizedGameType);
        }
        String normalizedContent = normalize(content);
        if (enabled != null && enabled != 0 && enabled != 1)
        {
            throw new ServiceException("启用状态不合法");
        }

        LambdaQueryWrapper<GameQuickMessage> wrapper = new LambdaQueryWrapper<GameQuickMessage>()
                .eq(normalizedGameType != null, GameQuickMessage::getGameType, normalizedGameType)
                .like(normalizedContent != null, GameQuickMessage::getContent, normalizedContent)
                .eq(enabled != null, GameQuickMessage::getEnabled, enabled)
                .orderByAsc(GameQuickMessage::getGameType)
                .orderByAsc(GameQuickMessage::getSort)
                .orderByAsc(GameQuickMessage::getId);
        Page<GameQuickMessage> page = quickMessageMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<GameQuickMessageVO> records = page.getRecords().stream().map(this::toVO).toList();
        return new GamePageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameQuickMessageVO create(GameQuickMessageSaveRequest request)
    {
        String gameType = requireGameType(request.getGameType());
        String content = requireContent(request.getContent());
        ensureUnique(null, gameType, content);

        GameQuickMessage message = new GameQuickMessage();
        applyRequest(message, request, gameType, content);
        message.setCreateBy(SecurityUtils.getUsername());
        message.setUpdateBy(SecurityUtils.getUsername());
        try
        {
            quickMessageMapper.insert(message);
        }
        catch (DuplicateKeyException exception)
        {
            throw new ServiceException("该游戏下已存在相同快捷消息");
        }
        return toVO(quickMessageMapper.selectById(message.getId()));
    }

    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameQuickMessageVO update(Long id, GameQuickMessageSaveRequest request)
    {
        GameQuickMessage message = requireExisting(id);
        String gameType = requireGameType(request.getGameType());
        String content = requireContent(request.getContent());
        ensureUnique(id, gameType, content);

        applyRequest(message, request, gameType, content);
        message.setUpdateBy(SecurityUtils.getUsername());
        try
        {
            quickMessageMapper.updateById(message);
        }
        catch (DuplicateKeyException exception)
        {
            throw new ServiceException("该游戏下已存在相同快捷消息");
        }
        return toVO(quickMessageMapper.selectById(id));
    }

    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public void delete(List<Long> ids)
    {
        if (ids == null || ids.isEmpty() || ids.stream().anyMatch(id -> id == null || id <= 0))
        {
            throw new ServiceException("请选择要删除的快捷消息");
        }
        quickMessageMapper.deleteByIds(ids.stream().distinct().toList());
    }

    private void applyRequest(GameQuickMessage message, GameQuickMessageSaveRequest request,
            String gameType, String content)
    {
        message.setGameType(gameType);
        message.setContent(content);
        message.setSort(request.getSort() == null ? 0 : request.getSort());
        message.setEnabled(request.getEnabled() == null ? 1 : request.getEnabled());
    }

    private void ensureUnique(Long excludedId, String gameType, String content)
    {
        LambdaQueryWrapper<GameQuickMessage> wrapper = new LambdaQueryWrapper<GameQuickMessage>()
                .eq(GameQuickMessage::getGameType, gameType)
                .eq(GameQuickMessage::getContent, content)
                .ne(excludedId != null, GameQuickMessage::getId, excludedId);
        if (quickMessageMapper.selectCount(wrapper) > 0)
        {
            throw new ServiceException("该游戏下已存在相同快捷消息");
        }
    }

    private GameQuickMessage requireExisting(Long id)
    {
        if (id == null || id <= 0)
        {
            throw new ServiceException("快捷消息不存在");
        }
        GameQuickMessage message = quickMessageMapper.selectById(id);
        if (message == null)
        {
            throw new ServiceException("快捷消息不存在");
        }
        return message;
    }

    private String requireGameType(String gameType)
    {
        String normalized = normalize(gameType);
        if (normalized == null || !SUPPORTED_GAMES.containsKey(normalized))
        {
            throw new ServiceException("不支持该游戏的快捷消息");
        }
        return normalized;
    }

    private String requireContent(String content)
    {
        String normalized = normalize(content);
        if (normalized == null)
        {
            throw new ServiceException("快捷消息不能为空");
        }
        if (normalized.length() > 200)
        {
            throw new ServiceException("快捷消息不能超过 200 个字符");
        }
        return normalized;
    }

    private String normalize(String value)
    {
        if (value == null)
        {
            return null;
        }
        String normalized = value.strip();
        return normalized.isEmpty() ? null : normalized;
    }

    private GameQuickMessageVO toVO(GameQuickMessage message)
    {
        GameQuickMessageVO vo = new GameQuickMessageVO();
        vo.setId(message.getId());
        vo.setGameType(message.getGameType());
        vo.setGameName(SUPPORTED_GAMES.getOrDefault(message.getGameType(), message.getGameType()));
        vo.setContent(message.getContent());
        vo.setSort(message.getSort());
        vo.setEnabled(message.getEnabled());
        vo.setCreateTime(message.getCreateTime());
        vo.setUpdateTime(message.getUpdateTime());
        return vo;
    }
}
