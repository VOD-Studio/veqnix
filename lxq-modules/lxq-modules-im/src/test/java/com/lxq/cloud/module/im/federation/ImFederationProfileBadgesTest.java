package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.group.vo.ImSiteBadge;
import com.lxq.cloud.module.im.mapper.ImStickerFavoriteMapper;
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

class ImFederationProfileBadgesTest
{
    @Test
    void siteBadgeNormalizationEnforcesBoundsDeduplicationAndAllowedTones()
    {
        List<ImSiteBadge> normalized = ImSiteBadge.normalize(List.of(
                new ImSiteBadge("  站长 ", "ACCENT"),
                new ImSiteBadge("站长", "neutral"),
                new ImSiteBadge("论坛管理员", "unknown-tone"),
                new ImSiteBadge("   ", "accent"),
                new ImSiteBadge("音乐管理员", "neutral"),
                new ImSiteBadge("AI管理员", "neutral"),
                new ImSiteBadge("超出上限第五个", "accent")
        ));

        assertEquals(4, normalized.size());
        assertEquals(new ImSiteBadge("站长", "accent"), normalized.get(0));
        assertEquals(new ImSiteBadge("论坛管理员", ""), normalized.get(1));
        assertEquals(new ImSiteBadge("音乐管理员", "neutral"), normalized.get(2));
        assertEquals(new ImSiteBadge("AI管理员", "neutral"), normalized.get(3));

        List<Map<String, String>> wire = ImSiteBadge.toAdapterList(normalized);
        assertEquals("accent", wire.get(0).get("tone"));
        assertFalse(wire.get(1).containsKey("tone"), "空 tone 不应序列化到线协议中");
    }

    @SuppressWarnings("unchecked")
    @Test
    void localProfileEmitsAdminAndCustomManagementRoleBadgesSkippingOrdinaryRole() throws Exception
    {
        DataSource dataSource = dataSourceFor(sql -> {
            if (sql.contains("FROM sys_user WHERE"))
            {
                return singleUserRow(2L, "管理员小王");
            }
            if (sql.contains("SELECT COUNT(*) FROM sys_user_role"))
            {
                return countRow(1);
            }
            if (sql.contains("SELECT ur.user_id, r.role_key, r.role_name"))
            {
                return rolesResultSet(
                        new Object[] {2L, "admin", "超级管理员"},
                        new Object[] {2L, "qrdinary_character", "普通角色"},
                        new Object[] {2L, "forum_admin", "论坛管理员"}
                );
            }
            throw new AssertionError("unexpected SQL: " + sql);
        });

        ImFederationStore store = newStore(dataSource);
        Map<String, Object> profile = store.profile(2L);

        assertEquals(true, profile.get("is_site_admin"));
        List<Map<String, String>> badges = (List<Map<String, String>>) profile.get("badges");
        assertEquals(2, badges.size());
        assertEquals(Map.of("label", "超管", "tone", "accent"), badges.get(0));
        assertEquals(Map.of("label", "论坛管理员", "tone", "neutral"), badges.get(1));
    }

    @SuppressWarnings("unchecked")
    @Test
    void shadowDecorationAndResponseExposeSiteBadgesAndAnonymizeClearsThem() throws Exception
    {
        List<String> updateSqls = new ArrayList<>();
        String initialBadgesJson = "[{\"label\":\"站长\",\"tone\":\"accent\"}]";
        long shadowId = 8_000_000_000_000_010L;

        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0, String.class);
            PreparedStatement statement = mock(PreparedStatement.class);
            if (sql.contains("UPDATE im_federation_shadow_user"))
            {
                updateSqls.add(sql);
                when(statement.executeUpdate()).thenReturn(1);
                return statement;
            }
            if (sql.contains("FROM im_federation_shadow_user"))
            {
                boolean cleared = !updateSqls.isEmpty();
                ResultSet shadowRs = shadowRow(shadowId, "alice@peer.test",
                        cleared ? "已注销用户" : "Alice", cleared, cleared ? null : initialBadgesJson);
                when(statement.executeQuery()).thenReturn(shadowRs);
                return statement;
            }
            if (sql.contains("FROM im_group_member WHERE user_id=?"))
            {
                ResultSet empty = mock(ResultSet.class);
                when(empty.next()).thenReturn(false);
                when(statement.executeQuery()).thenReturn(empty);
                return statement;
            }
            throw new AssertionError("unexpected SQL: " + sql);
        });

        ImFederationStore store = newStore(dataSource);

        ImGroupMemberVO member = new ImGroupMemberVO();
        member.setUserId(shadowId);
        store.decorateMember(member);
        assertEquals(List.of(new ImSiteBadge("站长", "accent")), member.getSiteBadges());

        Map<String, Object> before = store.shadow("alice@peer.test");
        List<Map<String, String>> beforeBadges = (List<Map<String, String>>) before.get("badges");
        assertEquals(List.of(Map.of("label", "站长", "tone", "accent")), beforeBadges);

        Map<String, Object> after = store.anonymizeShadow("alice@peer.test", new ObjectMapper().createObjectNode());
        assertEquals(1, updateSqls.size());
        assertTrue(updateSqls.get(0).contains("site_badges=NULL"), "匿名化影子用户必须清空 site_badges");
        assertFalse(after.containsKey("badges"), "匿名化后响应不应再包含来源站点徽标");
    }

    private static ImFederationStore newStore(DataSource dataSource)
    {
        ImFederationPreferenceService preferences = mock(ImFederationPreferenceService.class);
        when(preferences.get(org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(new ImFederationPreferenceService.Preferences(true, true, true));
        return new ImFederationStore(
                dataSource,
                new ObjectMapper(),
                mock(ImGroupMapper.class),
                mock(ImGroupMemberMapper.class),
                mock(ImGroupMessageMapper.class),
                mock(ApplicationEventPublisher.class),
                preferences,
                mock(ImFederationMedia.class),
                mock(ImStickerFavoriteMapper.class),
                mock(ImFederationPolls.class),
                mock(ImAttachmentService.class),
                mock(ImFederationCollaboration.class),
                mock(ImRealtimePublisher.class),
                true,
                "veqnix.test");
    }

    @FunctionalInterface
    private interface SqlQuery
    {
        ResultSet run(String sql) throws SQLException;
    }

    private static DataSource dataSourceFor(SqlQuery handler) throws Exception
    {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenAnswer(inv -> {
            PreparedStatement statement = mock(PreparedStatement.class);
            ResultSet rs = handler.run(inv.getArgument(0, String.class));
            when(statement.executeQuery()).thenReturn(rs);
            return statement;
        });
        return dataSource;
    }

    private static ResultSet singleUserRow(long userId, String name) throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, false);
        when(rs.getLong("user_id")).thenReturn(userId);
        when(rs.getString("name")).thenReturn(name);
        when(rs.getString("avatar")).thenReturn("");
        return rs;
    }

    private static ResultSet countRow(int count) throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        java.sql.ResultSetMetaData meta = mock(java.sql.ResultSetMetaData.class);
        when(meta.getColumnCount()).thenReturn(1);
        when(rs.getMetaData()).thenReturn(meta);
        when(rs.next()).thenReturn(true, false);
        when(rs.getInt(1)).thenReturn(count);
        when(rs.getObject(1)).thenReturn(count);
        return rs;
    }

    private static ResultSet rolesResultSet(Object[]... rows) throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        final int[] idx = {-1};
        when(rs.next()).thenAnswer(inv -> ++idx[0] < rows.length);
        when(rs.getLong("user_id")).thenAnswer(inv -> (Long) rows[idx[0]][0]);
        when(rs.getString("role_key")).thenAnswer(inv -> (String) rows[idx[0]][1]);
        when(rs.getString("role_name")).thenAnswer(inv -> (String) rows[idx[0]][2]);
        return rs;
    }

    private static ResultSet shadowRow(long userId, String address, String name, boolean anonymized, String siteBadges) throws SQLException
    {
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, false);
        when(rs.getLong("user_id")).thenReturn(userId);
        when(rs.getString("federation_id")).thenReturn(address);
        when(rs.getString("display_name")).thenReturn(name);
        when(rs.getString("avatar_url")).thenReturn("");
        when(rs.getString("avatar_media_id")).thenReturn("");
        when(rs.getString("bio")).thenReturn("");
        when(rs.getBoolean("anonymized")).thenReturn(anonymized);
        when(rs.getBoolean("is_bot")).thenReturn(false);
        when(rs.getTimestamp("updated_at")).thenReturn(Timestamp.from(Instant.parse("2026-12-29T00:00:00Z")));
        when(rs.getString("site_badges")).thenReturn(siteBadges);
        return rs;
    }
}
