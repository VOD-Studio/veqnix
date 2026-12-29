package com.lxq.monomer.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.ai.service.AiBillingClient;
import com.lxq.cloud.module.forum.service.ForumPostService;
import com.lxq.cloud.module.forum.vo.*;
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
        when(vote.execute(any(),any())).thenReturn("已发起");
        for (long id : List.of(100L,101L))
        {
            var req = new BotRequest(8L,"群","助手",6L,"群名片","发投票","",List.of(),
                    new BotActionContext(8L,"群",6L,"群名片",3,id,null),List.of(vote));
            var turn = actions.turn(req,scope);
            if (id == 100)
            {
                turn.consultedSources();
                assertTrue(turn.invoke(vote,Map.of("title","投票")).contains("待确认"));
                verify(vote,never()).execute(any(),any());
            }
            else
            {
                assertEquals("已发起",turn.invoke(vote,Map.of("title","投票")));
                assertEquals("已发起",turn.invoke(vote,Map.of("title","重复")));
                verify(vote).execute(eq(req.actionContext()),eq(Map.of("title","投票")));
            }
        }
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
        verify(groups,never()).mute(any(),any(),any(),anyBoolean());
        String key = saved.keySet().iterator().next();
        String command = "确认 " + key.substring(key.lastIndexOf(':')+1);
        actions.turn(request(1,101,command),scope).confirm();
        actions.turn(request(1,102,command),scope).confirm();
        verify(groups,times(1)).mute(6L,8L,7L,true);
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
