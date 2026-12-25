package com.lxq.cloud.module.im.group.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.service.ImFederationControlClient;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.common.core.context.SecurityContextHolder;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImGroupFederationBotCommandsTest
{
    @AfterEach
    void clearContext()
    {
        SecurityContextHolder.remove();
    }

    @Test
    void listsCommandsOfActiveRemoteBotsAndSkipsUnavailableOnes() throws Exception
    {
        Set<String> asked = ConcurrentHashMap.newKeySet();
        HttpServer sidecar = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        sidecar.createContext("/local/v1/rooms/18/members/", exchange -> {
            asked.add(exchange.getRequestURI().getPath());
            boolean mofu = exchange.getRequestURI().getPath().endsWith("/mofu@peer.example/commands")
                    && "Bearer test".equals(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = (mofu ? """
                    {"items":[{"name":"点歌","aliases":["song"],"description":"唱一首","source":"音乐","requires_mention":true,"later":1},{"name":"help"}]}
                    """ : "{\"error\":{\"code\":\"CAPABILITY_UNSUPPORTED\"}}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(mofu ? 200 : 409, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        sidecar.start();
        try
        {
            SecurityContextHolder.setUserId("501");
            var groups = mock(ImGroupService.class);
            when(groups.members(501L, 18L)).thenReturn(List.of(
                    member(501, null, false, "0"), member(-2, null, true, "0"),
                    member(701, "mofu@peer.example", true, "0"), member(702, "old@peer.example", true, "0"),
                    member(703, "left@peer.example", true, "1"), member(704, "alice@peer.example", false, "0")));
            var control = new ImFederationControlClient(new ObjectMapper(), true,
                    "http://127.0.0.1:" + sidecar.getAddress().getPort(), "test", "lxq.example");
            MockMvcBuilders.standaloneSetup(new ImGroupFederationController(groups, control, mock(ImFederationStore.class))).build()
                    .perform(get("/api/im/groups/18/federation/bot-commands"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0].userId").value(701))
                    .andExpect(jsonPath("$.data[0].commands[0].name").value("点歌"))
                    .andExpect(jsonPath("$.data[0].commands[0].aliases[0]").value("song"))
                    .andExpect(jsonPath("$.data[0].commands[0].requiresMention").value(true))
                    .andExpect(jsonPath("$.data[0].commands[1].requiresMention").value(false));
            assertEquals(Set.of("/local/v1/rooms/18/members/mofu@peer.example/commands",
                    "/local/v1/rooms/18/members/old@peer.example/commands"), asked);
        }
        finally
        {
            sidecar.stop(0);
        }
    }

    private static ImGroupMemberVO member(long id, String address, boolean bot, String status)
    {
        var member = new ImGroupMemberVO();
        member.setUserId(id);
        member.setFederationId(address);
        member.setBot(bot);
        member.setStatus(status);
        return member;
    }
}
