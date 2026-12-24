package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupPinnedMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupNoticeContent;
import com.lxq.cloud.module.im.group.service.ImGroupPinService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** LXQ 扩展事件。调用者已按房间加锁和事件地址去重，入站不接受本站业务主键或载荷指定的操作人。 */
@Component
public class ImFederationCollaboration
{
    static final String TASK = "x.info.lxq.task.create";
    static final String TASK_CHANGE = "x.info.lxq.task.change";
    static final String ANNOUNCEMENT = "x.info.lxq.announcement";
    static final String PIN = "x.info.lxq.pin";
    static final Set<String> TYPES = Set.of(TASK, TASK_CHANGE, ANNOUNCEMENT, PIN);

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final String domain;
    private final ImGroupMemberMapper members;
    private final ImGroupPinnedMessageMapper pinMapper;
    private final ImGroupService groups;
    private final ImGroupPinService pins;
    private final ImGroupTaskService tasks;

    public ImFederationCollaboration(@Qualifier("imDataSource") DataSource ds, ObjectMapper json,
            @Value("${lxq.im.federation.domain:}") String domain, ImGroupMemberMapper members,
            ImGroupPinnedMessageMapper pinMapper, ImGroupService groups, ImGroupPinService pins, ImGroupTaskService tasks)
    {
        this.db = new JdbcTemplate(ds);
        this.json = json;
        this.domain = domain;
        this.members = members;
        this.pinMapper = pinMapper;
        this.groups = groups;
        this.pins = pins;
        this.tasks = tasks;
    }

    /** 返回 true 表示还要在聊天流展示卡片或群动态。无效事件不能阻塞后续事件。 */
    boolean apply(ImFederationStore.Room room, String sender, String type, JsonNode data, ImGroupMessage message)
    {
        long group = room.groupId();
        long actor = message.getSenderId();
        if (room.isDirect() || room.archived() || !ImFederationStore.isShadowId(actor) || room.isBotAddress(sender))
            return false;
        ImGroupMember member = members.selectMember(group, actor);
        if (member == null || !ImGroupMember.STATUS_ACTIVE.equals(member.getStatus()) || Boolean.TRUE.equals(member.getMuted()))
            return false;
        boolean fromHome = !room.isOwner() && sender.endsWith("@" + room.ownerDomain());
        if (TASK_CHANGE.equals(type))
        {
            changeTask(group, member, fromHome, data);
            return false;
        }
        if (!fromHome) return false;
        if (TASK.equals(type)) return importTask(group, sender, data, message);
        if (!Integer.valueOf(ImGroupMember.ROLE_OWNER).equals(member.getRole())
                && !Integer.valueOf(ImGroupMember.ROLE_ADMIN).equals(member.getRole())) return false;
        if (ANNOUNCEMENT.equals(type))
        {
            String value = data.path("content").textValue();
            if (value == null || value.length() > 2000 || value.indexOf(0) >= 0) return false;
            var view = groups.updateAnnouncement(actor, group, value);
            message.setMsgType(ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE);
            message.setContent(ImGroupNoticeContent.encode(json, ImGroupNoticeContent.ACTION_ANNOUNCEMENT_UPDATED,
                    actor, view.getUpdatedByName(), null, null, value));
            return true;
        }
        if (PIN.equals(type) && data.path("pin").isBoolean())
        {
            Long target = db.query("""
                    SELECT m.id FROM im_federation_message f JOIN im_group_message m ON m.id=f.message_id
                     WHERE f.group_id=? AND m.group_id=f.group_id AND f.federation_id=? AND f.seq IS NOT NULL
                       AND m.del_flag='0' AND (m.msg_type<>4 OR ?=0) AND m.id>?
                    """, rs -> rs.next() ? rs.getLong(1) : null, group, data.path("target").asText(),
                    data.path("pin").asBoolean(), member.getJoinMessageId());
            if (target != null)
            {
                if (!data.path("pin").asBoolean()) pins.unpin(actor,group,target);
                else if (pinMapper.countPins(group)<10) pins.pin(actor,group,target);
            }
        }
        return false;
    }

    private boolean importTask(long group, String sender, JsonNode data, ImGroupMessage message)
    {
        String title = data.path("title").textValue();
        String description = data.path("description").asText("");
        long time = data.path("remind_at").asLong();
        if (title == null || title.isBlank() || title.length() > 60 || title.indexOf(0) >= 0
                || description.length() > 500 || time < 0 || time > 253402214400000L
                || !data.path("members").isArray() || data.path("members").size() > 1000) return false;
        Set<String> roster = new HashSet<>();
        data.path("members").forEach(item -> roster.add(item.asText()));
        if (!roster.contains(sender)) return false;
        List<Long> ids = db.query("""
                SELECT m.user_id, COALESCE(s.federation_id,CONCAT(m.user_id,'@',?)) AS address
                  FROM im_group_member m LEFT JOIN im_federation_shadow_user s ON s.user_id=m.user_id
                 WHERE m.group_id=? AND m.status='0'
                """, (rs,i) -> roster.contains(rs.getString(2)) ? rs.getLong(1) : null, domain, group)
                .stream().filter(java.util.Objects::nonNull).toList();
        LocalDateTime reminder = time == 0 ? null : LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault());
        message.setContent(tasks.importCard(message,title,description,reminder,ids));
        message.setMsgType(ImMessageContentValidator.TASK_MESSAGE_TYPE);
        return true;
    }

    private void changeTask(long group, ImGroupMember member, boolean fromHome, JsonNode data)
    {
        record Target(long id, long creator, boolean pending) {}
        long actor = member.getUserId();
        Target target = db.query("""
                SELECT t.id,t.creator_id,c.confirmed FROM im_federation_message f
                  JOIN im_group_message m ON m.id=f.message_id AND m.group_id=f.group_id
                  JOIN im_group_task t ON t.group_id=m.group_id AND m.sender_id=t.creator_id
                       AND m.client_msg_id=CONCAT('task-card-',t.id)
                  LEFT JOIN im_group_task_confirm c ON c.task_id=t.id AND c.user_id=?
                 WHERE f.group_id=? AND f.federation_id=? AND f.event_type=? AND f.seq IS NOT NULL
                   AND t.status=0 AND t.del_flag='0' AND m.del_flag='0' AND m.msg_type=10 AND m.id>?
                """, r -> r.next() ? new Target(r.getLong(1),r.getLong(2),
                        r.getObject(3)!=null && !r.getBoolean(3)) : null,
                actor, group, data.path("target").asText(), TASK, member.getJoinMessageId());
        if (target == null) return;
        String action = data.path("action").asText();
        if ("confirm".equals(action) && target.pending()) tasks.confirm(actor,group,target.id());
        if (fromHome && actor == target.creator() && ("finish".equals(action) || "cancel".equals(action)))
            tasks.finish(actor,group,target.id(),"cancel".equals(action));
    }
}
