package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.entity.ImGroupVoteOption;
import com.lxq.cloud.module.im.collab.event.ImCollabEvent;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteOptionMapper;
import com.lxq.cloud.module.im.collab.vo.ImCollabEventVO;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 把边车计票映射为 LXQ 群投票卡片和本地选项 ID。 */
@Service
public class ImFederationPolls
{
    private static final DateTimeFormatter END_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ImGroupVoteMapper votes;
    private final ImGroupVoteOptionMapper options;
    private final ImGroupMemberMapper members;
    private final ApplicationEventPublisher events;

    ImFederationPolls(@Qualifier("imDataSource") DataSource dataSource, ObjectMapper json,
                      ImGroupVoteMapper votes, ImGroupVoteOptionMapper options, ImGroupMemberMapper members,
                      ApplicationEventPublisher events)
    {
        this.jdbc = new JdbcTemplate(dataSource);
        this.json = json;
        this.votes = votes;
        this.options = options;
        this.members = members;
        this.events = events;
    }

    public record State(long messageId, String address, int totalVoters, Map<String, Integer> tally) {}

    record Imported(long voteId, String cardContent) {}

    public State state(long voteId)
    {
        return jdbc.query("""
                SELECT poll.message_id, message.federation_id, poll.total_voters, poll.tally
                  FROM im_federation_poll poll
                  LEFT JOIN im_federation_message message ON message.message_id=poll.message_id
                 WHERE poll.vote_id=?
                """, r -> r.next() ? new State(r.getLong(1), r.getString(2), r.getInt(3), parseTally(r.getString(4))) : null, voteId);
    }

    public String optionAddress(ImGroupVoteOption option)
    {
        return option.getFederationOptionId() == null ? option.getId().toString() : option.getFederationOptionId();
    }

    public Map<String, Object> payload(ImGroupVote vote, List<ImGroupVoteOption> choices)
    {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("question", vote.getTitle());
        content.put("options", choices.stream().map(option ->
                Map.of("id", optionAddress(option), "text", option.getContent())).toList());
        content.put("multi_select", vote.getMode() == ImGroupVote.MODE_MULTI);
        if (vote.getEndTime() != null)
        {
            content.put("closes_at", vote.getEndTime().atZone(ZoneId.systemDefault()).toInstant().toString());
        }
        return content;
    }

    public static String cardContent(ObjectMapper mapper, ImGroupVote vote, List<String> choices)
    {
        var card = mapper.createObjectNode();
        card.put("type", "vote");
        card.put("voteId", vote.getId());
        card.put("title", vote.getTitle());
        card.put("mode", vote.getMode());
        var preview = card.putArray("options");
        choices.stream().limit(10).forEach(preview::add);
        if (vote.getEndTime() != null)
        {
            card.put("endTime", END_FORMAT.format(vote.getEndTime()));
        }
        return card.toString();
    }

    void bind(long voteId, long messageId)
    {
        jdbc.update("INSERT INTO im_federation_poll(vote_id,message_id,tally) VALUES(?,?,JSON_OBJECT())",
                voteId, messageId);
    }

    Imported importPoll(long groupId, long senderId, JsonNode content)
    {
        String title = displayText(content.path("question").asText());
        JsonNode items = content.path("options");
        if (title.isEmpty() || !items.isArray() || items.size() < 2 || items.size() > 100) return null;
        List<ImGroupVoteOption> choices = new ArrayList<>();
        Set<String> addresses = new HashSet<>();
        for (JsonNode item : items)
        {
            String address = item.path("id").asText();
            String label = displayText(item.path("text").asText());
            if (label.isEmpty() || address.isBlank() || address.length() > 128 || !addresses.add(address)) return null;
            ImGroupVoteOption option = new ImGroupVoteOption();
            option.setFederationOptionId(address);
            option.setContent(label);
            option.setSortNo(choices.size());
            choices.add(option);
        }
        LocalDateTime now = LocalDateTime.now();
        ImGroupVote vote = new ImGroupVote();
        vote.setGroupId(groupId);
        vote.setCreatorId(senderId);
        vote.setTitle(title);
        vote.setMode(content.path("multi_select").asBoolean() ? ImGroupVote.MODE_MULTI : ImGroupVote.MODE_SINGLE);
        vote.setStatus(ImGroupVote.STATUS_OPEN);
        vote.setEndTime(endTime(content.path("closes_at").asText("")));
        vote.setDelFlag("0");
        vote.setCreateTime(now);
        vote.setUpdateTime(now);
        votes.insert(vote);
        for (ImGroupVoteOption option : choices)
        {
            option.setVoteId(vote.getId());
            options.insert(option);
        }
        return new Imported(vote.getId(), cardContent(json, vote, choices.stream().map(ImGroupVoteOption::getContent).toList()));
    }

    void applyResult(long groupId, long messageId, long seq, String sender, JsonNode content)
    {
        // applyEdit 已在同一事务中锁群。仅匹配本群的跨站成员，本站回执不能覆盖正在同步的改票。
        record Binding(long voteId, boolean multi, int total, Map<String, Integer> tally, Long remoteId) {}
        Binding previous = jdbc.query("""
                SELECT p.vote_id, v.mode, p.total_voters, p.tally, m.user_id
                  FROM im_federation_poll p JOIN im_group_vote v ON v.id=p.vote_id
                  LEFT JOIN im_federation_shadow_user s ON s.federation_id=?
                  LEFT JOIN im_group_member m ON m.group_id=v.group_id AND m.user_id=s.user_id AND m.status='0'
                 WHERE p.message_id=? AND v.group_id=? AND p.last_result_seq<?
                """, r -> r.next() ? new Binding(r.getLong(1), r.getInt(2) == ImGroupVote.MODE_MULTI,
                r.getInt(3), parseTally(r.getString(4)), r.getObject(5, Long.class)) : null, sender, messageId, groupId, seq);
        if (previous == null) return;
        long voteId = previous.voteId();
        int total = Math.max(content.path("total_voters").asInt(), 0);
        Map<String, Integer> tally = new LinkedHashMap<>();
        for (JsonNode item : content.path("tally"))
        {
            String address = item.path("option_id").asText();
            if (!address.isBlank() && address.length() <= 128)
            {
                tally.put(address, Math.max(item.path("votes").asInt(), 0));
            }
        }
        if (jdbc.update("""
                UPDATE im_federation_poll SET last_result_seq=?,total_voters=?,tally=?
                 WHERE vote_id=? AND last_result_seq<?
                """, seq, total, json.valueToTree(tally).toString(),
                voteId, seq) == 0) return;
        boolean closed = content.path("closed").asBoolean();
        if (closed)
        {
            jdbc.update("UPDATE im_group_vote SET status=1 WHERE id=?", voteId);
        }
        // 离线补发时边车的当前状态可能已截止，先前的投票事件仍带 closed=true。只有截止事件附带 closed_at。
        if (!content.hasNonNull("closed_at") && previous.remoteId() != null && ImFederationStore.isShadowId(previous.remoteId()))
        {
            syncRemoteBallot(voteId, previous.remoteId(), previous.multi(), previous.tally(), tally, total - previous.total());
        }
        ImCollabEventVO view = new ImCollabEventVO();
        view.setGroupId(groupId);
        view.setVoteId(voteId);
        view.setEvent(closed ? ImCollabEventVO.EVENT_VOTE_CLOSED : ImCollabEventVO.EVENT_VOTE_UPDATED);
        if (closed)
        {
            view.setData(Map.of("status", ImGroupVote.STATUS_CLOSED));
        }
        List<Long> targets = members.selectActiveMemberIds(groupId).stream()
                .filter(id -> !ImFederationStore.isShadowId(id))
                .toList();
        events.publishEvent(new ImCollabEvent(view, targets));
    }

    private void syncRemoteBallot(long voteId, long userId, boolean multi, Map<String, Integer> before,
                                  Map<String, Integer> after, int addedVoters)
    {
        Map<String, Long> optionIds = new LinkedHashMap<>();
        Set<String> selected = new HashSet<>();
        jdbc.query("""
                SELECT o.id, o.federation_option_id, b.id AS ballot_id
                  FROM im_group_vote_option o
                  LEFT JOIN im_group_vote_ballot b ON b.vote_id=o.vote_id AND b.option_id=o.id AND b.user_id=?
                 WHERE o.vote_id=?
                """, r -> {
            String address = r.getString(2) == null ? Long.toString(r.getLong(1)) : r.getString(2);
            optionIds.put(address, r.getLong(1));
            if (r.getObject(3) != null) selected.add(address);
        }, userId, voteId);
        Set<String> next = optionIds.keySet().equals(after.keySet())
                ? remoteChoices(before, after, addedVoters, selected, multi) : Set.of();
        if (next.equals(selected)) return;
        jdbc.update("DELETE FROM im_group_vote_ballot WHERE vote_id=? AND user_id=?", voteId, userId);
        if (!next.isEmpty())
        {
            jdbc.batchUpdate("INSERT INTO im_group_vote_ballot(vote_id, option_id, user_id) VALUES(?,?,?)",
                    next.stream().map(key -> new Object[]{voteId, optionIds.get(key), userId}).toList());
        }
    }

    /**
     * Kizuna 0.1.1 按房间顺序逐票回调，提供发送人和全量计票，未透传 option_ids。
     * 当前选择 = 此人的旧选择 + 两次权威计票的差。缺失历史或变化超出一张选票时只保留统计。
     */
    static Set<String> remoteChoices(Map<String, Integer> before, Map<String, Integer> after,
                                     int addedVoters, Set<String> selected, boolean multi)
    {
        if (!before.isEmpty() && !before.keySet().equals(after.keySet())) return Set.of();
        if (addedVoters != (selected.isEmpty() ? 1 : 0)) return Set.of();
        Set<String> next = new HashSet<>();
        for (String key : after.keySet())
        {
            int count = after.get(key) - before.getOrDefault(key, 0) + (selected.contains(key) ? 1 : 0);
            if (count < 0 || count > 1) return Set.of();
            if (count == 1) next.add(key);
        }
        return !multi && next.size() > 1 ? Set.of() : next;
    }

    private Map<String, Integer> parseTally(String encoded)
    {
        try
        {
            Map<String, Integer> tally = new LinkedHashMap<>();
            json.readTree(encoded).fields().forEachRemaining(entry -> tally.put(entry.getKey(), entry.getValue().asInt()));
            return tally;
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException impossible)
        {
            throw new IllegalStateException("联邦投票计票格式无效", impossible);
        }
    }

    private static String displayText(String value)
    {
        return value.replaceAll("\\p{Cntrl}", " ").strip().codePoints().limit(60)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static LocalDateTime endTime(String value)
    {
        if (value.isBlank()) return null;
        try
        {
            return OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        }
        catch (DateTimeParseException invalid)
        {
            return null;
        }
    }
}
