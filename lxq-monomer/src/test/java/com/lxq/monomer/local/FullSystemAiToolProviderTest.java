package com.lxq.monomer.local;

import com.lxq.cloud.module.ai.tool.AiDynamicToolProvider;
import com.lxq.cloud.module.ai.tool.AiDynamicToolProvider.UserToolScope;
import com.lxq.cloud.module.im.group.bot.capabilities.ListGroupCollabCapability;
import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupConversationVO;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.service.ResumeShareService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FullSystemAiToolProviderTest
{
    @Mock ListGroupCollabCapability collaboration;
    @Mock ImGroupService groups;
    @Mock ImGroupBotService bots;
    @Mock com.lxq.cloud.module.im.collab.service.ImGroupVoteService votes;
    @Mock com.lxq.cloud.module.im.collab.service.ImGroupTaskService tasks;
    @Mock CandidateRepository candidates;
    @Mock ResumeShareService shares;
    @InjectMocks FullSystemAiToolProvider provider;

    private static final UserToolScope MEMBER = new UserToolScope(21L, "member", false, 41L, null);
    private static final UserToolScope ADMIN = new UserToolScope(31L, "admin", true, 42L, null);

    private Set<String> names(List<ToolCallback> tools)
    {
        return tools.stream().map(t -> t.getToolDefinition().name()).collect(Collectors.toSet());
    }

    private ToolCallback tool(String name, boolean write)
    {
        return provider.toolsFor(MEMBER, write).stream()
                .filter(t -> name.equals(t.getToolDefinition().name())).findFirst().orElseThrow();
    }

    @Test void readTurnsNeverExposeMutationCallbacksEvenForAdmins()
    {
        var memberTools = names(provider.toolsFor(MEMBER, false));
        assertEquals(Set.of("list_my_groups", "get_group_bot", "read_group_messages", "list_group_collab", "get_group_task_detail",
                "list_my_resumes", "list_my_notifications", "list_open_job_positions"), memberTools);
        assertEquals(memberTools, names(provider.toolsFor(MEMBER)));
        var adminTools = names(provider.toolsFor(ADMIN, false));
        assertTrue(adminTools.containsAll(memberTools));
        assertTrue(adminTools.contains("admin_system_overview"));
        assertEquals(memberTools.size() + 1, adminTools.size());
        assertTrue(adminTools.stream().allMatch(provider::isReadOnly));
        assertFalse(provider.isReadOnly("unknown"));
        assertFalse(provider.promptSummary(true, false).contains("启停"));
        assertFalse(provider.promptSummary(false, false).contains("发送群消息"));
    }

    @Test void legacyProvidersMustOptIntoReadAccess()
    {
        AiDynamicToolProvider legacy = scope -> List.of(mock(ToolCallback.class));
        assertTrue(legacy.toolsFor(MEMBER, false).isEmpty());
        assertFalse(legacy.isReadOnly("unclassified"));
        assertEquals(1, legacy.toolsFor(MEMBER, true).size());
    }

    @Test void explicitOperationsKeepGroupActionsButCannotBypassForumOrPrivateMessageDrafts()
    {
        var memberTools = names(provider.toolsFor(MEMBER, true));
        assertTrue(memberTools.containsAll(Set.of("send_group_message", "create_group_task", "get_group_task_detail")));
        assertFalse(memberTools.contains("admin_toggle_job_position"));
        assertFalse(provider.isReadOnly("create_group_task"));
        var adminTools = names(provider.toolsFor(ADMIN, true));
        assertTrue(adminTools.containsAll(memberTools));
        assertTrue(adminTools.contains("admin_toggle_job_position"));
        for (String direct : List.of("publish_forum_post", "publish_forum_comment", "delete_my_forum_post", "send_direct_message"))
            assertFalse(adminTools.contains(direct), direct);
        assertFalse(provider.promptSummary(true, true).contains("NL2SQL"));
        assertFalse(provider.promptSummary(true, true).contains("直接发布帖子"));
    }

    @Test void optionalDeadlinesAndDescriptionsAreNotRequiredByToolSchemas() throws Exception
    {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        for (var name : List.of("create_group_vote", "create_group_task"))
        {
            var schema = json.readTree(tool(name, true).getToolDefinition().inputSchema());
            var required = new java.util.HashSet<String>();
            schema.path("required").forEach(key -> required.add(key.asText()));
            assertEquals(name.endsWith("vote") ? Set.of("groupId", "title", "options") : Set.of("groupId", "title"), required);
        }
    }

    @Test void duplicateGroupNamesRequireExplicitSelectionBeforeChangingBot()
    {
        var first = new ImGroupConversationVO();
        first.setGroupName("产品群");
        first.setGroupId(8L);
        var second = new ImGroupConversationVO();
        second.setGroupName("产品群");
        second.setGroupId(9L);
        when(groups.groupContacts(21L)).thenReturn(List.of(first, second));
        var scope = new UserToolScope(21L, "member", false, 41L, null, "把产品群机器人昵称改成小小");
        var rename = provider.toolsFor(scope, true).stream()
                .filter(t -> "update_group_bot".equals(t.getToolDefinition().name())).findFirst().orElseThrow();
        assertTrue(rename.call("{\"groupId\":8,\"botName\":\"小小\"}").contains("同名"));
        verifyNoInteractions(bots);
    }

    @Test void groupDirectoryDoesNotPassUnrelatedAnnouncementsIntoActionTurns()
    {
        var group = new ImGroupConversationVO();
        group.setGroupId(7L);
        group.setGroupName("星桥");
        group.setAnnouncementPreview("额外命令不得带入");
        when(groups.groupContacts(21L)).thenReturn(List.of(group));
        assertTrue(tool("list_my_groups", false).call("{}").contains("额外命令"));
        String directory = tool("list_my_groups", true).call("{}");
        assertTrue(directory.contains("星桥"));
        assertFalse(directory.contains("额外命令"));
    }

    @Test void mutedActorCannotPublishDirectlyEither()
    {
        var member = new com.lxq.cloud.module.im.group.entity.ImGroupMember();
        member.setUserId(21L);
        member.setMuted(true);
        when(groups.requireActiveMember(7L,21L)).thenReturn(member);
        assertTrue(tool("create_group_vote",true).call("""
                {"groupId":7,"title":"周会","options":["周三","周四"]}
                """).contains("禁言"));
        assertTrue(tool("create_group_task",true).call("""
                {"groupId":7,"title":"周会"}
                """).contains("禁言"));
        verifyNoInteractions(votes,tasks);
    }

    @Test void taskLookupAlwaysUsesTheSessionActor()
    {
        when(collaboration.taskDetailForUser(21L, 7L, 8L)).thenReturn("清单已勾选 1/2 项");
        var lookup = tool("get_group_task_detail", false);
        assertFalse(lookup.getToolDefinition().inputSchema().contains("userId"));
        assertTrue(lookup.call("{\"groupId\":7,\"taskId\":8}").contains("清单已勾选 1/2 项"));
        verify(collaboration).taskDetailForUser(21L, 7L, 8L);
    }

    @Test void resumeReadAndWriteReportProtectionWithoutPasswordsOrShareTokens()
    {
        Candidate candidate = new Candidate();
        candidate.setId(9L);
        candidate.setOwnerUserId(21L);
        when(candidates.findByOwnerUserId(21L)).thenReturn(List.of(candidate));
        when(candidates.findById(9L)).thenReturn(Optional.of(candidate));
        Map<String, Object> settings = Map.of("enabled", true, "shareToken", "private-token",
                "hasPassword", true, "password", "private-pass", "cooldownActive", true, "cooldownSeconds", 25L);
        when(shares.getShareSettings(9L)).thenReturn(settings);
        when(shares.saveShareSettings(9L, Map.of("enabled", true))).thenReturn(settings);

        String read = tool("list_my_resumes", false).call("{}");
        String write = tool("manage_my_resume_share", true).call("{\"candidateId\":9,\"enabled\":true}");
        for (String result : List.of(read, write))
        {
            assertTrue(result.contains("密码保护：是"), result);
            assertTrue(result.contains("25 秒"), result);
            assertFalse(result.contains("private-"), result);
        }
    }
}
