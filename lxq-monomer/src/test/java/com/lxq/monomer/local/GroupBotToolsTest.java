package com.lxq.monomer.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.ai.service.AiBillingClient;
import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.service.BotChatModel;
import com.lxq.cloud.module.forum.service.ForumPostService;
import com.lxq.cloud.module.forum.vo.*;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotGroupMemoryService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.*;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability.BotActionContext;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class GroupBotToolsTest
{
    private final GroupScopeTools scope = mock(GroupScopeTools.class);
    private final ForumPostService forum = mock(ForumPostService.class);
    private final ChatClient vision = mock(ChatClient.class,RETURNS_DEEP_STUBS);
    private final AiModelManager models = mock(AiModelManager.class);
    private final AiBillingClient billing = mock(AiBillingClient.class);
    private final LocalImGroupBotAiGateway gateway = new LocalImGroupBotAiGateway(mock(ChatClient.class),vision,models,billing,new ObjectMapper(),null);
    private final ImGroupService groups = mock(ImGroupService.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final GroupBotActions actions = new GroupBotActions(groups,null,redis,new ObjectMapper(),null,null,null,null,null,null);

    private BotRequest request(int role,long msg,String prompt)
    {
        return new BotRequest(8L,"群","助手",6L,"群名片",prompt,"",List.of(),
                new BotActionContext(8L,"群",6L,"群名片",role,msg,null),List.of());
    }

    private ToolCallback tool(String name)
    {
        ReflectionTestUtils.setField(gateway,"forumPostService",forum);
        return Arrays.stream(ToolCallbacks.from(gateway.new Inspection(scope)))
                .filter(t -> t.getToolDefinition().name().equals(name)).findFirst().orElseThrow();
    }

    @Test @SuppressWarnings("unchecked")
    void writtenPreviewCannotStandInForTheConfirmationCard()
    {
        ReflectionTestUtils.setField(gateway, "aiProperties", new AiProperties());
        ReflectionTestUtils.setField(gateway, "actions", actions);
        var model = mock(BotChatModel.class);
        when(models.botChat()).thenReturn(model);
        when(model.client()).thenReturn(vision);
        when(vision.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("{\"kind\":\"ACT\"}");
        when(scope.replyStyleMode()).thenReturn("adaptive");
        when(scope.members()).thenReturn("群名片");
        var vote = mock(com.lxq.cloud.module.im.group.bot.ImGroupBotCapability.class);
        when(vote.name()).thenReturn("create_group_vote");
        when(vote.description()).thenReturn("发起投票");
        when(vote.inputSchemaJson()).thenReturn("{\"type\":\"object\"}");
        var actor = new ImGroupMember();
        actor.setRole(3);
        when(groups.requireActiveMember(8L,6L)).thenReturn(actor);
        ValueOperations<String,String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        String text = "午饭吃面条还是米饭？替咱们群把这两个选项做成能点的投票，标题就叫午饭。";
        var req = new BotRequest(8L,"群","助手",6L,"群名片",text,"",List.of(),
                new BotActionContext(8L,"群",6L,"群名片",3,109L,null),List.of(vote),
                new ConversationTurn(false,"群名片","12:00",text,109L,6L,3,Set.of(),null,null,"self",0L),false,"mention");
        String written = "投票预览：午饭，面条或米饭。请确认后发布。";
        when(model.reply(anyString(), anyString(), anyList(), any(), anyList(), eq(true)))
                .thenReturn(written, written, written).thenAnswer(call -> {
                    List<ToolCallback> tools = call.getArgument(2);
                    return tools.stream().filter(t -> "create_group_vote".equals(t.getToolDefinition().name()))
                            .findFirst().orElseThrow().call("{\"title\":\"午饭\",\"options\":[\"面条\",\"米饭\"]}");
                });
        assertEquals("没有生成可确认的操作卡片，本次未执行。", gateway.generateReply(req,scope));
        verifyNoInteractions(redis);
        assertTrue(gateway.generateReply(req,scope).startsWith("@@IM_BOT_CONFIRM_CARD@@"));
        verify(model,times(4)).reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true));
        verify(ops).set(anyString(),anyString(),eq(Duration.ofMinutes(3)));
        verify(vote,never()).execute(any(),any());
    }

    @Test void exhaustedReadBudgetUsesReceiptsWithoutRestartingTools()
    {
        var settings = new AiProperties();
        settings.getInvestigation().setNormalTools(1);
        ReflectionTestUtils.setField(gateway, "aiProperties", settings);
        ReflectionTestUtils.setField(gateway, "actions", actions);
        var model = mock(BotChatModel.class);
        when(models.botChat()).thenReturn(model);
        when(scope.replyStyleMode()).thenReturn("adaptive");
        when(scope.members()).thenReturn("群名片");
        when(scope.getGroupOverview()).thenReturn("群公告：明天九点集合");
        when(model.reply(anyString(), anyString(), anyList(), any(), anyList(), anyBoolean())).thenAnswer(invocation -> {
            List<ToolCallback> tools = invocation.getArgument(2);
            var overview = tools.stream().filter(t -> t.getToolDefinition().name().equals("get_group_overview"))
                    .findFirst().orElseThrow();
            overview.call("{}");
            return overview.call("{}");
        });
        var summary = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(model.client()).thenReturn(summary);
        when(summary.prompt().system(contains("查询已经停止")).user(contains("明天九点集合")).call().content())
                .thenReturn("公告说九点集合，地点尚未核实。");
        assertEquals("公告说九点集合，地点尚未核实。", gateway.generateReply(request(3, 100, "查看群公告"), scope));
        verify(scope).getGroupOverview();
        verify(model).reply(anyString(), anyString(), anyList(), any(), anyList(), anyBoolean());
        verifyNoInteractions(redis);
    }

    @Test void authorIsBoundByIdEvenIfNicknameIsDifferent()
    {
        when(scope.mentioned()).thenReturn(Set.of(32L));
        when(scope.active(32)).thenReturn(true);
        ForumPostVO post = new ForumPostVO();
        post.setUserId(32L);
        post.setNickName("论坛昵称");
        post.setTitle("测试标题");
        ForumAttachment picture = new ForumAttachment();
        picture.setKind("image");
        post.setAttachments(List.of(picture,picture));
        when(forum.page(32L,1,10,"")).thenReturn(new ForumPageResult<>(List.of(post),1,1,10,false));
        var tool = tool("search_public_forum");
        assertTrue(tool.getToolDefinition().inputSchema().contains("authorId"));
        String answer = tool.call("{\"authorId\":0,\"keyword\":\"群名片\",\"page\":1}");
        assertTrue(answer.contains("论坛昵称"),answer);
        assertTrue(answer.contains("image, image"));
        assertTrue(tool.call("{\"authorId\":32,\"keyword\":\"群名片\",\"page\":1}").contains("论坛昵称"));
        verify(scope,times(2)).remember("author",32);
        verify(forum,times(2)).page(32L,1,10,"");
        verifyNoMoreInteractions(forum);
    }

    @Test void explicitQuoteTakesPrecedenceOverRememberedAuthor()
    {
        ReflectionTestUtils.setField(gateway, "forumPostService", forum);
        when(scope.mentioned()).thenReturn(Set.of());
        when(scope.active(32)).thenReturn(true);
        when(scope.previous("author")).thenReturn(18L);
        when(forum.page(32L, 1, 10, "")).thenReturn(new ForumPageResult<>(List.of(), 0, 1, 10, false));
        var inspection = gateway.new Inspection(scope, 32L);
        inspection.posts(-1L, "", 1);
        verify(forum).page(32L, 1, 10, "");
        verify(scope, never()).previous("author");
    }

    @Test void foreignOrAmbiguousAccountCannotSilentlyFallBackToAllPosts()
    {
        var tool = tool("search_public_forum");
        when(scope.mentioned()).thenReturn(Set.of(7L,8L));
        assertTrue(tool.call("{\"authorId\":0,\"keyword\":\"\",\"page\":1}").contains("多个"));
        when(scope.active(anyLong())).thenReturn(true);
        when(scope.previous("author")).thenReturn(7L);
        assertTrue(tool.call("{\"authorId\":-1,\"keyword\":\"\",\"page\":1}").contains("多个"));
        assertTrue(tool.call("{\"authorId\":6,\"keyword\":\"\",\"page\":1}").contains("不一致"));
        assertTrue(tool.call("{\"authorId\":8000000000000001,\"keyword\":\"\",\"page\":1}").contains("本站"));
        verifyNoInteractions(forum);
    }

    @Test void followupReadsTheActualMediaAgain()
    {
        when(scope.previous("media")).thenReturn(83L);
        when(scope.attachment(83L)).thenReturn(new BotAttachments(
                List.of(new BotImage("image/png",new byte[]{1,2,3},"图")),null,""));
        when(models.hasVision()).thenReturn(true);
        var spec = mock(ChatClient.ChatClientRequestSpec.class,RETURNS_SELF);
        when(vision.prompt()).thenReturn(spec);
        var result = mock(ChatClient.CallResponseSpec.class);
        when(spec.call()).thenReturn(result);
        when(result.content()).thenReturn("有一只小羊");
        assertTrue(tool("inspect_group_attachment").call("{\"messageId\":-1,\"question\":\"再看一下\"}").contains("小羊"));
        verify(spec).messages(argThat((List<org.springframework.ai.chat.messages.Message> turns) ->
                turns.size() == 1 && ((UserMessage)turns.get(0)).getMedia().size() == 1));
        verify(scope).attachment(83L);
    }

    @Test @SuppressWarnings("unchecked")
    void sharedMemoryOnlyAcceptsCurrentAuthorizedTextAndBindsSenderAndSource()
    {
        var memory = mock(ImGlobalBotGroupMemoryService.class);
        var settings = mock(ImGlobalBotService.class);
        ReflectionTestUtils.setField(actions, "groupMemoryService", memory);
        ReflectionTestUtils.setField(actions, "globalBotService", settings);
        var request = request(3, 107, "记住本群约定：例会时间：周五");
        var turn = actions.turn(request, scope);
        assertTrue(turn.callbacks().isEmpty());
        when(settings.isStyleMemoryEnabled()).thenReturn(true);
        for (String q : List.of("谁知道群规？", "记住我的项目代号是海风", "记住本群约定：周五，先别保存",
                "记住本群约定：周五？", "只根据以下材料分析：记住本群约定：周五"))
        {
            var other = actions.turn(request(3, 109, q), scope);
            assertTrue(other.callbacks().stream().noneMatch(t -> t.getToolDefinition().name().equals("remember_group_memory")), q);
            assertTrue(other.rememberGroupMemory("facts", "add", "周五").contains("未修改"), q);
        }
        assertEquals(List.of("remember_group_memory"), turn.callbacks().stream().map(t -> t.getToolDefinition().name()).toList());
        assertTrue(turn.rememberGroupMemory("facts","remove","例会时间：周五").contains("忘记"));
        assertTrue(turn.rememberGroupMemory("facts","add","例会时间：周六").contains("未修改"));
        assertTrue(turn.rememberGroupMemory("facts","add","周五").contains("未修改"));
        var noColon = actions.turn(request(1, 110, "记住群规机器人不许回复机器人"), scope);
        assertTrue(noColon.rememberGroupMemory("rules", "add", "回复机器人").contains("未修改"));
        verifyNoInteractions(groups, memory, redis);
        var actor = new ImGroupMember();
        actor.setRole(3);
        when(groups.requireActiveMember(8L,6L)).thenReturn(actor);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(eq("im:bot:write:8:107"), eq("1"), any(Duration.class))).thenReturn(true);
        when(memory.rememberFromConversation(8L,6L,3,"facts","add","例会时间：周五",107L)).thenReturn("记住了");
        assertEquals("记住了", turn.rememberGroupMemory("facts","add","例会时间:周五"));
        assertEquals("记住了", turn.rememberGroupMemory("facts","add","例会时间：周五"));
        verify(memory).rememberFromConversation(8L,6L,3,"facts","add","例会时间：周五",107L);
    }

    @Test void normalMemberDoesNotGetAdminToolOrAccessToOtherConversations()
    {
        var tools = actions.turn(request(3,100,"移出他"),scope).callbacks();
        assertFalse(tools.isEmpty());
        assertTrue(tools.stream().noneMatch(t -> t.getToolDefinition().name().matches(".*(admin|personal|direct).*")));
        assertTrue(actions.turn(request(3,100,""),scope).administer("remove",7,"").contains("权限"));
        assertTrue(actions.turn(request(1,100,""),scope).administer("remove",7,"").contains("@"));
        verifyNoInteractions(groups);
    }

    @Test @SuppressWarnings("unchecked")
    void creationAfterToolOutputRequiresApprovalWhileDirectCreationRunsOnlyOnce()
    {
        ValueOperations<String,String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        var member = new ImGroupMember();
        member.setRole(3);
        when(groups.requireActiveMember(8L,6L)).thenReturn(member);
        var vote = mock(com.lxq.cloud.module.im.group.bot.ImGroupBotCapability.class);
        when(vote.name()).thenReturn("create_group_vote");
        when(vote.execute(any(),any())).thenReturn("群投票已成功发布到群聊！voteId=123，标题：「投票」");
        for (long id : List.of(99L,100L,101L))
        {
            var req = new BotRequest(8L,"群","助手",6L,"群名片","发投票","",List.of(),
                    new BotActionContext(8L,"群",6L,"群名片",3,id,null),List.of(vote));
            var turn = actions.turn(req,scope);
            if (id <= 100)
            {
                if (id == 99) turn.requirePreview();
                else turn.consultedSources();
                assertTrue(turn.invoke(vote,Map.of("title","投票")).contains("待确认"));
                verify(vote,never()).execute(any(),any());
            }
            else
            {
                assertEquals("群投票已成功发布到群聊！标题：「投票」",turn.invoke(vote,Map.of("title","投票")));
                assertEquals("群投票已成功发布到群聊！标题：「投票」",turn.invoke(vote,Map.of("title","重复")));
                verify(vote).execute(eq(req.actionContext()),eq(Map.of("title","投票")));
            }
        }
    }

    @Test @SuppressWarnings("unchecked")
    void gameChosenFromRetrievedDataCannotBePublishedWithoutApproval()
    {
        ValueOperations<String,String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        var member = new ImGroupMember();
        member.setRole(3);
        when(groups.requireActiveMember(8L,6L)).thenReturn(member);
        var turn = actions.turn(request(3,118L,"看刚才大家选的游戏，开一局"),scope);
        turn.consultedSources();
        assertTrue(turn.game("gomoku",0).contains("待确认"));
        String card = turn.result("");
        assertTrue(card.startsWith("@@IM_BOT_CONFIRM_CARD@@") && card.contains("game"));
        verify(ops).set(anyString(),anyString(),eq(Duration.ofMinutes(3)));
    }

    @Test void moderationRequiresOneTargetAndExplicitConfirmation()
    {
        @SuppressWarnings("unchecked") ValueOperations<String,String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        Map<String,String> saved = new HashMap<>();
        doAnswer(i -> { saved.put(i.getArgument(0),i.getArgument(1)); return null; })
                .when(ops).set(anyString(),anyString(),any(Duration.class));
        when(ops.getAndDelete(anyString())).thenAnswer(i -> saved.remove((String)i.getArgument(0)));
        when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        var member = new ImGroupMember();
        member.setRole(1);
        when(groups.requireActiveMember(8L,6L)).thenReturn(member);
        when(scope.originalRequestVisible(100)).thenReturn(true);
        var target = new ImGroupMember();
        target.setRole(3);
        when(groups.requireActiveMember(8L,7L)).thenReturn(target);
        when(scope.active(7)).thenReturn(true);
        when(scope.mentioned()).thenReturn(Set.of(7L));
        var person = new com.lxq.cloud.module.im.group.vo.ImGroupMemberVO();
        person.setUserId(7L);
        person.setNickName("小北");
        person.setGroupNickname("群名片");
        person.setRemark("私有备注");
        person.setAvatar("/avatar.png");
        when(groups.members(6L,8L)).thenReturn(List.of(person));
        String preview = actions.turn(request(1,100,"请把 @小北 禁言"),scope).moderationPreview();
        assertTrue(preview.startsWith("@@IM_BOT_CONFIRM_CARD@@"),preview);
        assertTrue(preview.contains("initiatorId"));
        assertTrue(preview.contains("\"targetId\":\"7\""));
        assertTrue(preview.contains("群名片") && preview.contains("/avatar.png"));
        assertFalse(preview.contains("私有备注"));
        verify(groups,never()).mute(any(),any(),any(),anyBoolean(),anyInt(),any());
        String key = saved.keySet().iterator().next();
        String command = "确认 " + key.substring(key.lastIndexOf(':')+1);
        actions.turn(request(1,101,command),scope).confirm();
        actions.turn(request(1,102,command),scope).confirm();
        verify(groups,times(1)).mute(6L,8L,7L,true,0,null);
        assertTrue(actions.turn(request(2,103,"踢出 @小北"),scope).moderationPreview().contains("权限"));
        assertTrue(actions.turn(request(1,104,"把@小北 踢出群聊"),scope).moderationPreview().contains("确认移出"));
        when(scope.mentioned()).thenReturn(Set.of(7L,8L));
        assertTrue(actions.turn(request(1,105,"禁言 @甲 @乙"),scope).moderationPreview().contains("一位"));
        verify(groups,never()).removeMember(any(),any(),any());
        when(scope.originalRequestVisible(104)).thenReturn(true);
        String removeKey = saved.keySet().iterator().next();
        String confirmRemove = "确认 " + removeKey.substring(removeKey.lastIndexOf(':') + 1);
        when(scope.mentioned()).thenReturn(Set.of());
        assertTrue(actions.turn(request(1,106,confirmRemove),scope).confirm().contains("已完成"));
        assertTrue(actions.turn(request(1,107,confirmRemove),scope).confirm().contains("已执行"));
        verify(groups,times(1)).removeMember(6L,8L,7L);
        when(scope.mentioned()).thenReturn(Set.of(7L));
        actions.turn(request(1,108,"解除禁言 @小北"),scope).moderationPreview();
        String cancelKey = saved.keySet().iterator().next();
        String token = cancelKey.substring(cancelKey.lastIndexOf(':') + 1);
        assertTrue(actions.turn(request(1,109,"取消 " + token),scope).confirm().contains("已取消"));
        assertTrue(actions.turn(request(1,110,"确认 " + token),scope).confirm().contains("过期"));
        verify(groups,never()).mute(6L,8L,7L,false);
    }

    @Test void mutePreviewBindsDurationReasonAndOriginalActor() throws Exception
    {
        @SuppressWarnings("unchecked") ValueOperations<String,String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        Map<String,String> saved = new HashMap<>();
        doAnswer(i -> { saved.put(i.getArgument(0),i.getArgument(1)); return null; })
                .when(ops).set(anyString(),anyString(),any(Duration.class));
        when(ops.getAndDelete(anyString())).thenAnswer(i -> saved.remove((String)i.getArgument(0)));
        when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        var actor = new ImGroupMember();
        actor.setRole(2);
        var target = new ImGroupMember();
        target.setRole(3);
        when(groups.requireActiveMember(8L,6L)).thenReturn(actor);
        when(groups.requireActiveMember(8L,7L)).thenReturn(target);
        when(scope.originalRequestVisible(anyLong())).thenReturn(true);
        when(scope.active(7)).thenReturn(true);
        when(scope.mentioned()).thenReturn(Set.of(7L));
        long msg = 200;
        for (var example : Map.of("十分钟",10, "10分钟，让他冷静一下",10, "1 个小时",60, "24 小时",1440).entrySet())
        {
            String suffix = " 禁言 " + example.getKey() + "，原因：重复刷屏";
            when(scope.textWithoutMentions()).thenReturn("请把 " + suffix);
            var turn = actions.turn(request(2,msg++,"请把 @10分钟" + suffix),scope);
            String preview = turn.moderationPreview();
            assertTrue(preview.startsWith("@@IM_BOT_CONFIRM_CARD@@"),preview);
            var card = new ObjectMapper().readTree(preview.substring("@@IM_BOT_CONFIRM_CARD@@".length()));
            assertEquals(example.getValue().intValue(), card.path("minutes").asInt());
            assertEquals("重复刷屏", card.path("reason").asText());
            assertTrue(card.path("preview").asText().contains(card.path("duration").asText()));
            String confirmation = "确认 " + card.path("token").asText();
            assertTrue(actions.turn(request(2,msg++,confirmation),scope).confirm().contains("已完成"));
            assertTrue(actions.turn(request(2,msg++,confirmation),scope).confirm().contains("已执行"));
            verify(groups).mute(6L,8L,7L,true,example.getValue(),"重复刷屏");
            clearInvocations(groups);
        }
    }

    @Test void ambiguousMutesNeverBecomePermanentOrExecuteThroughTool()
    {
        when(scope.mentioned()).thenReturn(Set.of(7L));
        for (String suffix : List.of("30分钟","半小时","1小时10分钟","到明天","1.5小时","10分钟，原因：" + "长".repeat(201)))
        {
            when(scope.textWithoutMentions()).thenReturn("禁言 " + suffix);
            var turn = actions.turn(request(1,200,"禁言 @小北 " + suffix),scope);
            String response = turn.moderationPreview();
            assertTrue(response.contains("10 分钟") || response.contains("200 字"),response);
            assertEquals(response,turn.administer("mute",7,""));
        }
        when(scope.textWithoutMentions()).thenReturn("不要禁言");
        var negated = actions.turn(request(1,201,"不要禁言 @小北"),scope);
        assertNull(negated.moderationPreview());
        assertTrue(negated.administer("mute",7,"").contains("明确操作"));
        verifyNoInteractions(redis, groups);
    }

    @Test void conflictingNamedAndMentionedMembersDoNotCreateModerationCards()
    {
        when(scope.mentioned()).thenReturn(Set.of(7L));
        for (String action : List.of("移出群", "解禁", "禁言"))
        {
            String text = "跟你说一下，把乙" + action;
            when(scope.textWithoutMentions()).thenReturn(text);
            var turn = actions.turn(request(1, 203, "@甲 " + text), scope);
            String preview = turn.moderationPreview();
            assertNotNull(preview);
            assertFalse(preview.contains("确认卡") || preview.startsWith("@@IM_BOT_CONFIRM_CARD@@"));
        }
        verifyNoInteractions(redis, groups);
    }

    @Test void approvalIsScopedConsumedOnceAndRechecksRole()
    {
        @SuppressWarnings("unchecked") ValueOperations<String,String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        Map<String,String> saved = new HashMap<>();
        doAnswer(i -> { saved.put(i.getArgument(0),i.getArgument(1)); return null; })
                .when(ops).set(anyString(),anyString(),any(Duration.class));
        when(ops.getAndDelete(anyString())).thenAnswer(i -> saved.remove((String)i.getArgument(0)));
        when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        var member = new ImGroupMember();
        member.setRole(1);
        when(groups.requireActiveMember(8L,6L)).thenReturn(member);
        when(scope.originalRequestVisible(100)).thenReturn(true);
        var turn = actions.turn(request(1,100,"改群名"),scope);
        assertTrue(turn.administer("rename",0,"周末组").contains("待确认"));
        verify(groups,never()).updateGroup(any(),any(),any());
        String key = saved.keySet().iterator().next();
        assertTrue(key.startsWith("im:bot:approval:8:6:"));
        String confirmation = "确认 " + key.substring(key.lastIndexOf(':')+1);
        assertTrue(actions.turn(request(1,101,confirmation),scope).confirm().contains("已完成"));
        assertTrue(actions.turn(request(1,102,confirmation),scope).confirm().contains("过期"));
        verify(groups).updateGroup(eq(6L),eq(8L),argThat(r -> "周末组".equals(r.getName())));
        actions.turn(request(1,103,"改名"),scope).administer("rename",0,"新群");
        String next = saved.keySet().iterator().next();
        String second = "确认 " + next.substring(next.lastIndexOf(':')+1);
        assertTrue(actions.turn(request(3,104,second),scope).confirm().contains("权限"));
        actions.turn(request(1,105,"改名"),scope).administer("rename",0,"撤回测试");
        String last = saved.keySet().iterator().next();
        String third = "确认 " + last.substring(last.lastIndexOf(':')+1);
        assertTrue(actions.turn(request(1,106,third),scope).confirm().contains("撤回"));
        verify(groups,times(1)).updateGroup(any(),any(),any());
    }
}
