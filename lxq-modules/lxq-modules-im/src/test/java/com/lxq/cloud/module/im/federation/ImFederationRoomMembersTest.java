package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.mapper.ImStickerFavoriteMapper;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.realtime.ImRealtimePublisher;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ImFederationRoomMembersTest
{
    private static final long GROUP_ID = 3L;
    private static final long SHADOW_USER_ID = 8_000_000_000_000_001L;
    private static final long SHADOW_BOT_ID = 8_000_000_000_000_163L;

    @SuppressWarnings("unchecked")
    @Test
    void roomMembersIncludesShadowBotFlagAndExcludesNormalOrAnonymizedMembers() throws Exception
    {
        List<String> memberQueries = new ArrayList<>();
        ImGroupMapper groups = mock(ImGroupMapper.class);
        when(groups.selectById(GROUP_ID)).thenReturn(activeGroup());

        DataSource dataSource = dataSourceFor(sql -> {
            if (sql.contains("FROM im_federation_room")) return mirrorRoomResultSet();
            if (sql.contains("FROM im_group_member"))
            {
                memberQueries.add(sql);
                return roomMembersResultSet();
            }
            throw new AssertionError("unexpected SQL: " + sql);
        });

        ImFederationStore store = newStore(dataSource, groups, mock(ImGroupMemberMapper.class));
        List<Map<String, Object>> items = (List<Map<String, Object>>) store.roomMembers(GROUP_ID).get("items");

        assertEquals(1, memberQueries.size());
        assertTrue(memberQueries.get(0).contains("s.is_bot"), "roomMembers 查询应读取影子用户的 is_bot 字段");
        assertTrue(memberQueries.get(0).contains("s.anonymized"), "roomMembers 查询应排除已匿名化的影子用户");

        assertEquals(3, items.size());

        Map<String, Object> local = items.get(0);
        assertEquals("1", local.get("local_user_id"));
        assertEquals(false, local.get("is_shadow"));
        assertFalse(Boolean.TRUE.equals(local.get("is_bot")));

        Map<String, Object> human = items.get(1);
        assertEquals(Long.toString(SHADOW_USER_ID), human.get("local_user_id"));
        assertEquals("alice@peer.test", human.get("federation_id"));
        assertEquals(true, human.get("is_shadow"));
        assertFalse(Boolean.TRUE.equals(human.get("is_bot")));

        Map<String, Object> bot = items.get(2);
        assertEquals(Long.toString(SHADOW_BOT_ID), bot.get("local_user_id"));
        assertEquals("mofu@peer.test", bot.get("federation_id"));
        assertEquals(true, bot.get("is_shadow"));
        assertEquals(true, bot.get("is_bot"));
    }

    @Test
    void applyMemberChangeResponsePreservesShadowBotFlagOnlyWhenNotAnonymized() throws Exception
    {
        ObjectMapper json = new ObjectMapper();
        ImGroupMapper groups = mock(ImGroupMapper.class);
        when(groups.lockGroup(GROUP_ID)).thenReturn(GROUP_ID);
        when(groups.selectById(GROUP_ID)).thenReturn(activeGroup());
        ImGroupMemberMapper members = mock(ImGroupMemberMapper.class);
        ImGroupMember activeMember = new ImGroupMember();
        activeMember.setGroupId(GROUP_ID);
        activeMember.setUserId(SHADOW_BOT_ID);
        activeMember.setRole(ImGroupMember.ROLE_MEMBER);
        activeMember.setStatus("0");
        activeMember.setMuted(false);
        when(members.selectMember(GROUP_ID, SHADOW_BOT_ID)).thenReturn(activeMember);

        var request = json.createObjectNode()
                .put("action", "join")
                .put("role", "member")
                .put("is_bot", true)
                .put("actor_federation_id", "1@peer.test")
                .put("seq", 10L);

        DataSource activeBotDb = dataSourceFor(sql -> {
            if (sql.contains("FROM im_group WHERE id=? FOR UPDATE")) return oneRow();
            if (sql.contains("FROM im_federation_room")) return mirrorRoomResultSet();
            if (sql.contains("FROM im_federation_shadow_user")) return shadowResultSet(SHADOW_BOT_ID, "mofu@peer.test", true, false);
            if (sql.contains("FROM im_federation_member_seq")) return seqResultSet(10L);
            throw new AssertionError("unexpected SQL: " + sql);
        });
        Map<String, Object> botResponse = newStore(activeBotDb, groups, members)
                .applyMemberChange(GROUP_ID, "mofu@peer.test", request);
        assertEquals(true, botResponse.get("is_shadow"));
        assertEquals(true, botResponse.get("is_bot"));

        DataSource anonymizedBotDb = dataSourceFor(sql -> {
            if (sql.contains("FROM im_group WHERE id=? FOR UPDATE")) return oneRow();
            if (sql.contains("FROM im_federation_room")) return mirrorRoomResultSet();
            if (sql.contains("FROM im_federation_shadow_user")) return shadowResultSet(SHADOW_BOT_ID, "mofu@peer.test", true, true);
            if (sql.contains("FROM im_federation_member_seq")) return seqResultSet(10L);
            throw new AssertionError("unexpected SQL: " + sql);
        });
        Map<String, Object> anonymizedResponse = newStore(anonymizedBotDb, groups, members)
                .applyMemberChange(GROUP_ID, "mofu@peer.test", request);
        assertEquals(true, anonymizedResponse.get("is_shadow"));
        assertFalse(Boolean.TRUE.equals(anonymizedResponse.get("is_bot")));
    }

    @Test
    void applyMemberChangeSyncsLocalVirtualBotEnabledOnKickAndJoin() throws Exception
    {
        ObjectMapper json = new ObjectMapper();
        ImGroupMapper groups = mock(ImGroupMapper.class);
        when(groups.lockGroup(GROUP_ID)).thenReturn(GROUP_ID);
        when(groups.selectById(GROUP_ID)).thenReturn(activeGroup());
        List<String> executedUpdates = new ArrayList<>();

        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenAnswer(inv -> {
            Connection connection = mock(Connection.class);
            when(connection.prepareStatement(anyString())).thenAnswer(psInv -> {
                String sql = psInv.getArgument(0, String.class);
                PreparedStatement ps = mock(PreparedStatement.class);
                when(ps.executeQuery()).thenAnswer(qInv -> {
                    if (sql.contains("FROM im_group WHERE id=? FOR UPDATE")) return oneRow();
                    if (sql.contains("FROM im_federation_room")) return ownerRoomResultSet();
                    if (sql.contains("FROM im_federation_member_seq")) return emptyResultSet();
                    if (sql.contains("FROM im_federation_shadow_user")) return emptyResultSet();
                    if (sql.contains("FROM im_group g") && sql.contains("im_group_bot")) return botResultSet("小爱同学");
                    throw new AssertionError("unexpected query SQL: " + sql);
                });
                when(ps.executeUpdate()).thenAnswer(uInv -> {
                    executedUpdates.add(sql);
                    return 1;
                });
                return ps;
            });
            return connection;
        });

        ImFederationStore store = newStore(dataSource, groups, mock(ImGroupMemberMapper.class));
        String botAddress = "lxq-bot-01M9HSHGCF6ZEWYEQBBVKKXP5W@lxq.test";

        Map<String, Object> kicked = store.applyMemberChange(GROUP_ID, botAddress, json.createObjectNode()
                .put("action", "kick")
                .put("actor_federation_id", "mofu@peer.test")
                .put("seq", 11L));
        assertEquals("lxq-bot-01M9HSHGCF6ZEWYEQBBVKKXP5W", kicked.get("local_user_id"));
        assertEquals(true, kicked.get("is_bot"));
        assertEquals(false, kicked.get("active"));
        assertTrue(executedUpdates.stream().anyMatch(s -> s.contains("im_group_bot") && s.contains("enabled=0")));

        executedUpdates.clear();
        Map<String, Object> rejoined = store.applyMemberChange(GROUP_ID, botAddress, json.createObjectNode()
                .put("action", "join")
                .put("role", "member")
                .put("actor_federation_id", "mofu@peer.test")
                .put("seq", 12L));
        assertEquals(true, rejoined.get("active"));
        assertTrue(executedUpdates.stream().anyMatch(s -> s.contains("im_group_bot") && s.contains("enabled=1")));
    }

    private static ResultSet ownerRoomResultSet() throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, false);
        when(rs.getLong("group_id")).thenReturn(GROUP_ID);
        when(rs.getString("federation_room_id")).thenReturn("01M9HSHGCF6ZEWYEQBBVKKXP5W@lxq.test");
        when(rs.getString("owner_domain")).thenReturn("lxq.test");
        when(rs.getString("role")).thenReturn("owner");
        when(rs.getBoolean("archived")).thenReturn(false);
        when(rs.getString("kind")).thenReturn("group");
        return rs;
    }

    private static ResultSet emptyResultSet() throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(false);
        return rs;
    }

    private static ResultSet botResultSet(String name) throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, false);
        when(rs.getString("bot_name")).thenReturn(name);
        when(rs.getString("bot_avatar")).thenReturn("");
        return rs;
    }

    @FunctionalInterface
    private interface SqlStub
    {
        ResultSet query(String sql) throws SQLException;
    }

    private static DataSource dataSourceFor(SqlStub stub) throws SQLException
    {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenAnswer(inv -> {
            Connection connection = mock(Connection.class);
            when(connection.prepareStatement(anyString())).thenAnswer(psInv -> {
                String sql = psInv.getArgument(0, String.class);
                PreparedStatement ps = mock(PreparedStatement.class);
                when(ps.executeQuery()).thenAnswer(qInv -> stub.query(sql));
                return ps;
            });
            return connection;
        });
        return dataSource;
    }

    private static ImFederationStore newStore(DataSource dataSource, ImGroupMapper groups, ImGroupMemberMapper members)
    {
        return new ImFederationStore(
                dataSource,
                new ObjectMapper(),
                groups,
                members,
                mock(ImGroupMessageMapper.class),
                mock(ApplicationEventPublisher.class),
                mock(ImFederationPreferenceService.class),
                mock(ImFederationMedia.class),
                mock(ImStickerFavoriteMapper.class),
                mock(ImFederationPolls.class),
                mock(ImAttachmentService.class),
                mock(ImFederationCollaboration.class),
                mock(ImRealtimePublisher.class),
                true,
                "lxq.test"
        );
    }

    private static ImGroup activeGroup()
    {
        ImGroup group = new ImGroup();
        group.setId(GROUP_ID);
        group.setGroupName("永无止境");
        group.setOwnerId(1L);
        group.setStatus("0");
        group.setDelFlag("0");
        return group;
    }

    private static ResultSet oneRow() throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, false);
        return rs;
    }

    private static ResultSet seqResultSet(long seq) throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, false);
        when(rs.getLong(1)).thenReturn(seq);
        return rs;
    }

    private static ResultSet mirrorRoomResultSet() throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, false);
        when(rs.getLong("group_id")).thenReturn(GROUP_ID);
        when(rs.getString("federation_room_id")).thenReturn("room@peer.test");
        when(rs.getString("owner_domain")).thenReturn("peer.test");
        when(rs.getString("role")).thenReturn("mirror");
        when(rs.getBoolean("archived")).thenReturn(false);
        when(rs.getString("kind")).thenReturn("group");
        return rs;
    }

    private static ResultSet roomMembersResultSet() throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, true, true, false);
        when(rs.getLong("user_id")).thenReturn(1L, SHADOW_USER_ID, SHADOW_BOT_ID);
        when(rs.getString("federation_id")).thenReturn(null, "alice@peer.test", "mofu@peer.test");
        when(rs.getInt("role")).thenReturn(1, 3, 3);
        when(rs.getString("status")).thenReturn("0", "0", "0");
        when(rs.getBoolean("muted")).thenReturn(false, false, false);
        when(rs.getBoolean("is_bot")).thenReturn(false, false, true);
        return rs;
    }

    private static ResultSet shadowResultSet(long userId, String address, boolean bot, boolean anonymized) throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, false);
        when(rs.getLong("user_id")).thenReturn(userId);
        when(rs.getString("federation_id")).thenReturn(address);
        when(rs.getString("display_name")).thenReturn("Mofu");
        when(rs.getString("avatar_url")).thenReturn("");
        when(rs.getString("avatar_media_id")).thenReturn("");
        when(rs.getString("bio")).thenReturn("");
        when(rs.getBoolean("anonymized")).thenReturn(anonymized);
        when(rs.getTimestamp("updated_at")).thenReturn(Timestamp.from(Instant.parse("2026-12-27T00:00:00Z")));
        when(rs.getBoolean("is_bot")).thenReturn(bot);
        return rs;
    }
}
