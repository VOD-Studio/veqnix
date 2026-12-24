package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lxq.cloud.module.game.dto.GameQuickMessageSaveRequest;
import com.lxq.cloud.module.game.entity.GameQuickMessage;
import com.lxq.cloud.module.game.mapper.GameQuickMessageMapper;
import com.lxq.common.core.exception.ServiceException;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 游戏快捷消息按游戏隔离与后台校验回归。 */
@ExtendWith(MockitoExtension.class)
class GameQuickMessageServiceTest
{
    @BeforeAll
    static void initializeMybatisMetadata()
    {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                GameQuickMessage.class);
    }

    @Mock
    private GameQuickMessageMapper quickMessageMapper;

    @InjectMocks
    private GameQuickMessageService quickMessageService;

    @Test
    void listEnabledShouldFilterByRequestedGameAndEnabledStatus()
    {
        GameQuickMessage message = new GameQuickMessage();
        message.setId(1L);
        message.setGameType("ddz");
        message.setContent("快点啊，我等的花都谢了！");
        message.setSort(10);
        message.setEnabled(1);
        when(quickMessageMapper.selectList(any())).thenReturn(List.of(message));

        var result = quickMessageService.listEnabled(" ddz ");

        assertEquals(1, result.size());
        assertEquals("斗地主", result.get(0).getGameName());
        assertEquals(message.getContent(), result.get(0).getContent());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<GameQuickMessage>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(quickMessageMapper).selectList(captor.capture());
        LambdaQueryWrapper<GameQuickMessage> wrapper = (LambdaQueryWrapper<GameQuickMessage>) captor.getValue();
        String sqlSegment = wrapper.getSqlSegment();
        assertTrue(sqlSegment.contains("game_type"));
        assertTrue(sqlSegment.contains("enabled"));
        assertTrue(wrapper.getParamNameValuePairs().containsValue("ddz"));
        assertTrue(wrapper.getParamNameValuePairs().containsValue(1));
    }

    @Test
    void mahjongQuickMessagesAreSupported()
    {
        GameQuickMessage message = new GameQuickMessage();
        message.setGameType("mahjong");
        when(quickMessageMapper.selectList(any())).thenReturn(List.of(message));
        assertEquals("红中麻将", quickMessageService.listEnabled("mahjong").get(0).getGameName());
    }

    @Test
    void listEnabledShouldRejectUnsupportedGame()
    {
        ServiceException exception = assertThrows(ServiceException.class,
                () -> quickMessageService.listEnabled("gomoku"));

        assertEquals("不支持该游戏的快捷消息", exception.getMessage());
        verify(quickMessageMapper, never()).selectList(any());
    }

    @Test
    void updateShouldRejectDuplicateContentInsideSameGame()
    {
        GameQuickMessage existing = new GameQuickMessage();
        existing.setId(8L);
        existing.setGameType("nms");
        existing.setContent("旧消息");
        when(quickMessageMapper.selectById(8L)).thenReturn(existing);
        when(quickMessageMapper.selectCount(any())).thenReturn(1L);

        GameQuickMessageSaveRequest request = new GameQuickMessageSaveRequest();
        request.setGameType("nms");
        request.setContent("先别动手，听我解释！");
        request.setSort(20);
        request.setEnabled(1);

        ServiceException exception = assertThrows(ServiceException.class,
                () -> quickMessageService.update(8L, request));

        assertEquals("该游戏下已存在相同快捷消息", exception.getMessage());
        verify(quickMessageMapper, never()).updateById(any(GameQuickMessage.class));
    }

    @Test
    void deleteShouldRejectInvalidIds()
    {
        assertThrows(ServiceException.class, () -> quickMessageService.delete(List.of(1L, 0L)));
        verify(quickMessageMapper, never()).deleteByIds(any());
    }
}
