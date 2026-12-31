package com.lxq.monomer.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.service.AiDialogueFocus;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.BotRequest;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.ConversationTurn;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability.BotActionContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupBotUnderstandingTest
{
    private static ConversationTurn line(long id, long sender, long age, String relation, Long parent)
    {
        return new ConversationTurn(sender < 0, "同名", "14:00", "本群禁止刷屏", id, sender, 1, Set.of(),
                parent, null, relation, age);
    }

    private static GroupTurnUnderstanding understanding(List<ConversationTurn> history, boolean bare)
    {
        var ctx = new BotActionContext(15L,"群",21L,"同名",1,200L,null, true);
        return new GroupTurnUnderstanding(new ObjectMapper(), new BotRequest(15L,"群","助手",21L,"同名",
                bare ? "" : "本群禁止刷屏", "",history,ctx,List.of(),line(200,21,0,"current",null),bare,"mention"));
    }

    private GroupTurnUnderstanding.Decision add(long from)
    {
        return new GroupTurnUnderstanding.Decision(GroupTurnUnderstanding.Kind.ADD, Set.of(from),false,false,false,
                from, "rules", "本群禁止刷屏", "", "");
    }

    @Test void bareCallOnlyLinksTheLatestVisibleStatementByTheSameSender()
    {
        var own = line(190,21,7,"asker",null);
        var history = List.of(line(187,21,10,"asker",null),own,line(191,22,3,"others",null),line(192,-2,1,"prior_answer",190L));
        var turn = understanding(history,true);
        assertSame(own,turn.source(add(190)));
        assertNull(turn.source(add(187)));
        assertNull(turn.source(add(191)));
        assertNull(turn.source(add(192)));
        assertNull(turn.source(add(200)));
        assertNull(understanding(List.of(line(175,21,121,"asker",null)),true).previous());
        assertNull(understanding(List.of(line(201,21,0,"asker",null)),true).previous());
        assertEquals(200L,understanding(history,false).source(add(200)).messageId());
    }

    @Test void quotedAuthorAndOlderQuestionSurviveHeavyTraffic()
    {
        var history = new ArrayList<ConversationTurn>();
        history.add(line(110,22,200,"others",null));
        history.add(line(111,21,190,"asker",110L));
        history.add(line(112,-2,180,"prior_answer",111L));
        history.add(line(113,23,160,"quoted",null));
        for (int i=120;i<150;i++) history.add(line(i,22,150-i,"others",null));
        assertEquals(history.subList(0,4),GroupTurnUnderstanding.bounded(history,24));
        var selected = understanding(history,false).focused(add(142));
        assertTrue(selected.contains(history.get(3)));
        assertTrue(selected.stream().noneMatch(t -> t.messageId() == 141));
    }

    @Test void repeatedClauseNeedsClarificationButSimpleParallelRulesArePreserved()
    {
        String repeated = "成员不许转发他人图片，成员不许转发他人图片做表情";
        var first = GroupTurnUnderstanding.separate(repeated,repeated);
        assertEquals("成员不许转发他人图片",first.text());
        assertTrue(first.question().endsWith("？"));
        String parallel = "群里禁止刷屏，禁止发广告";
        assertEquals(parallel, GroupTurnUnderstanding.separate(parallel,parallel).text());
        assertEquals("", GroupTurnUnderstanding.separate(parallel,parallel).question());
    }

    @Test void genericClarificationUsesOnlySelectedSpeakersAndSkipsInterjections()
    {
        var lin = new ConversationTurn(false,"小林","","我提议试试",101L,22L,3,Set.of(),null,null,"others",20L);
        var gu = new ConversationTurn(false,"小顾","","我觉得要谨慎",102L,23L,3,Set.of(),null,null,"others",15L);
        var history = List.of(lin,gu,line(103,-2,3,"prior_answer",102L),line(104,24,2,"others",null));
        var turn = understanding(history,false);
        var selected = new GroupTurnUnderstanding.Decision(GroupTurnUnderstanding.Kind.CHAT,Set.of(101L,102L),
                true,false,false,null,"","","","");
        assertEquals("你指的是小顾还是小林？",turn.speakerQuestion(selected,history));
        assertNull(turn.speakerQuestion(selected, List.of(lin)));
        assertNull(turn.speakerQuestion(add(101),history));
        assertNull(understanding(history,true).speakerQuestion(selected,history));
    }

    @Test void clarificationExcludesBotEvenWhenPersonFieldWasOmitted()
    {
        var lookup = understanding(List.of(line(101,22,50,"others",null),line(102,-2,42,"prior_answer",101L)),false);
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("""
                {"kind":"ASK","related":[101,102],"question":"是指助手还是同名？"}
                """);
        var decision = lookup.decide(client,"",null);
        assertNotNull(decision);
        assertEquals(GroupTurnUnderstanding.Kind.ASK,decision.kind());
        assertFalse(decision.question().contains("助手"));
    }

    @Test void selectedReplyChainDoesNotAdoptAnInterleavedConversation()
    {
        var proposal = line(101,22,49,"others",null);
        var objection = line(102,23,41,"others",101L);
        var question = line(104,21,30,"asker",102L);
        var answer = line(105,-2,24,"prior_answer",104L);
        var lookup = understanding(List.of(proposal,objection,line(103,25,34,"others",null),question,answer,
                line(106,25,12,"others",null)), false);
        var model = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(model.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("""
                {"kind":"CHAT","related":[123456],"dialogue":{"links":[[102,"OPPOSE",101],[0,"CLARIFY",105],
                 [0,"RESUME",123456],[0,"RESUME",23],[0,"SUPPORT","106"]],"senderId":22}}
                """);
        var decision = lookup.decide(model,"",null);
        assertNotNull(decision);
        assertEquals(Set.of(101L,102L,105L),decision.related());
        assertTrue(decision.attribution());
        assertEquals(List.of(proposal,objection,question,answer),lookup.focused(decision));
        assertTrue(decision.work().answerFormat().contains("102 OPPOSE 101"));
    }

    @Test void dialogueDoesNotSupplyOperationHistoryOrAcceptUnknownSources()
    {
        var lookup = understanding(List.of(line(111,22,1,"others",null)), false);
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("""
                {"kind":"ACT","dialogue":{"tone":"VENT","links":[[0,"RESUME",111]]},"plan":{"sourceDependent":true}}
                """, """
                {"kind":"ACT","related":[4444]}
                """);
        var decision = lookup.decide(client,"",null);
        assertNotNull(decision);
        assertTrue(decision.related().isEmpty());
        assertTrue(decision.work().sourceDependent());
        assertEquals(AiDialogueFocus.EMPTY,decision.work().dialogue());
        assertNull(lookup.decide(client,"",null));
    }

    @Test void resumingAClarificationUsesOnlyTheOriginalAskersTarget()
    {
        var model = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(model.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("""
                {"kind":"CHAT","person":"implicit","dialogue":{"links":[[0,"RESUME",104]]}}
                """);
        var lin = new ConversationTurn(false,"小林","","我赞成",101L,22L,3,Set.of(),null,null,"others",20L);
        var gu = new ConversationTurn(false,"小顾","","在吃饭",105L,23L,3,Set.of(),null,null,"others",1L);
        var answer = line(104,-2,3,"prior_answer",103L);
        for (long asker : List.of(21L,24L))
        {
            var previous = new ConversationTurn(false,"小张","","小林怎么看",103L,asker,3,Set.of(),
                    null,null,asker == 21L ? "asker" : "others",5L);
            var lookup = understanding(List.of(lin,previous,answer,gu),false);
            var decision = lookup.decide(model,"",null);
            assertNotNull(decision);
            assertEquals(asker == 21L ? GroupTurnUnderstanding.Kind.CHAT : GroupTurnUnderstanding.Kind.ASK,decision.kind());
        }
    }
}
