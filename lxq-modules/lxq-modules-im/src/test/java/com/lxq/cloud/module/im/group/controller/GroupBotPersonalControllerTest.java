package com.lxq.cloud.module.im.group.controller;

import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway;
import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.vo.ImGroupBotVO;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupBotPersonalControllerTest
{
    @Test @SuppressWarnings("unchecked")
    void privateQueryUsesLoginAndOnlyAnalyzesTextOnExplicitRequest()
    {
        var bots = mock(ImGroupBotService.class);
        var direct = mock(ImMessageService.class);
        var group = mock(ImGroupMessageService.class);
        ObjectProvider<ImGroupBotAiGateway> provider = mock(ObjectProvider.class);
        var ai = mock(ImGroupBotAiGateway.class);
        when(provider.getObject()).thenReturn(ai);
        var api = new GroupBotPersonalController(null,bots,null,group,null,direct,provider);
        var bot = new ImGroupBotVO();
        bot.setEnabled(true);
        when(bots.getBot(7L,9L)).thenReturn(bot);
        var text = new ImMessageVO();
        text.setMsgType(1);
        text.setSenderId(7L);
        text.setContent("周五见");
        var file = new ImMessageVO();
        file.setMsgType(2);
        file.setContent("附件地址");
        when(direct.search(7L,12L,"","all",1,30))
                .thenReturn(new ImPageResult<>(List.of(text,file),2,1,30,false));
        when(direct.search(7L,13L,"","all",1,30)).thenThrow(new ServiceException("没有权限"));
        try (var login = mockStatic(SecurityUtils.class))
        {
            login.when(SecurityUtils::getUserId).thenReturn(7L);
            var result = api.query(9L,new GroupBotPersonalController.Query("direct",12L,"","")).getData();
            assertEquals(1,result.size());
            assertTrue(result.get(0).contains("周五见"));
            assertThrows(ServiceException.class, () -> api.query(9L,
                    new GroupBotPersonalController.Query("direct",13L,"","分析")));
            verifyNoInteractions(ai);
            when(ai.passive(contains("哪天"),eq(result.get(0)))).thenReturn("周五");
            assertTrue(api.query(9L,new GroupBotPersonalController.Query("direct",12L,"","哪天"))
                    .getData().get(0).contains("周五"));
            verifyNoInteractions(group);
        }
    }
}
