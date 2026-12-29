package com.lxq.cloud.module.im.federation;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.lxq.cloud.module.im.group.service.ImGroupService;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 本站能力目录，以及由边车确认后交给本站执行的业务操作。 */
@Service
@ConditionalOnProperty(name = "lxq.im.federation.enabled", havingValue = "true")
class ImFederationBotFunctions
{
    private static final String SUPPORTED_BUILTINS = "member.kick,member.mute,member.invite,message.redact";
    private static final String DEFAULT_AUTOMATION = "member.mute,member.invite";
    private static final List<String> BUILTIN_NAMES = List.of(SUPPORTED_BUILTINS.split(","));
    private static final String ANNOUNCEMENT = "lxq.announcement.update";
    private static final int MAX_ANNOUNCEMENT_LENGTH = 2000;
    private static final Map<String, Object> ANNOUNCEMENT_DEFINITION = Map.of(
            "name", ANNOUNCEMENT, "title", "修改群公告", "category", "群协作",
            "description", "修改当前群公告。留空则清空。仅归属站的群主和管理员可确认。",
            "risk", "confirm", "scope", "room", "ask", "local_admin",
            "parameters", Map.of("type", "object", "required", List.of("content"), "properties", Map.of(
                    "content", Map.of("type", "string", "title", "公告正文（留空则清空）",
                            "maxLength", MAX_ANNOUNCEMENT_LENGTH, "editable", true))));

    private final JdbcTemplate jdbc;
    private final ImFederationStore store;
    private final ImGroupService groups;
    private final boolean announcementEnabled;
    private final Map<String, Object> catalog;

    ImFederationBotFunctions(@Qualifier("imDataSource") DataSource dataSource,
                             ImFederationStore store, ImGroupService groups,
                             @Value("${lxq.im.federation.bot.functions.builtins:" + SUPPORTED_BUILTINS + "}") String builtins,
                             @Value("${lxq.im.federation.bot.functions.approval:" + SUPPORTED_BUILTINS + "}") String approval,
                             @Value("${lxq.im.federation.bot.functions.delegation:" + SUPPORTED_BUILTINS + "}") String delegation,
                             @Value("${lxq.im.federation.bot.functions.automation:" + DEFAULT_AUTOMATION + "}") String automation,
                             @Value("${lxq.im.federation.bot.functions.announcement:true}") boolean announcementEnabled)
    {
        this.jdbc = new JdbcTemplate(dataSource);
        this.store = store;
        this.groups = groups;
        this.announcementEnabled = announcementEnabled;
        List<String> enabled = configuredNames("builtins", builtins);
        catalog = Map.of("builtins", enabled,
                "approval", configuredNames("approval", approval).stream().filter(enabled::contains).toList(),
                "delegation", configuredNames("delegation", delegation).stream().filter(enabled::contains).toList(),
                "automation", configuredNames("automation", automation).stream().filter(enabled::contains).toList(),
                "items", announcementEnabled ? List.of(ANNOUNCEMENT_DEFINITION) : List.of());
    }

    Map<String, Object> catalog() { return catalog; }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> preview(String name, JsonNode request)
    {
        AnnouncementCall call = announcementCall(name, request);
        store.requireFederatedAnnouncementEditor(call.group(), call.actor());
        return Map.of("title", "修改群公告？", "approve", "确认修改");
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> execute(String name, JsonNode request)
    {
        AnnouncementCall call = announcementCall(name, request);
        // 已成功的调用只读取原回执。首次执行仍须鉴权，拒绝时回执随事务一起回滚。
        if (recordOnce(call))
        {
            store.requireFederatedAnnouncementEditor(call.group(), call.actor());
            groups.updateAnnouncement(call.actor(), call.group(), call.content());
        }
        return Map.of("status", "done", "note", call.content().isEmpty() ? "群公告已清空。" : "群公告已更新。");
    }

    /** 回执与群公告、联邦发件箱共同提交；失败回滚时可安全重试。 */
    private boolean recordOnce(AnnouncementCall call)
    {
        try
        {
            jdbc.update("""
                    INSERT INTO im_federation_announcement_call (call_id, bot_federation_id, actor_id, group_id, content)
                    VALUES (?,?,?,?,?)
                    """, call.id(), call.bot(), call.actor(), call.group(), call.content());
            return true;
        }
        catch (DuplicateKeyException duplicate)
        {
            // 锁定读拿到已提交的回执，即使事务的普通读快照建立得更早。
            AnnouncementCall previous = jdbc.queryForObject("""
                    SELECT call_id, bot_federation_id, actor_id, group_id, content
                    FROM im_federation_announcement_call WHERE call_id=? FOR UPDATE
                    """, (row, index) -> new AnnouncementCall(row.getString(1), row.getString(2), row.getLong(3),
                            row.getLong(4), row.getString(5)), call.id());
            if (!call.equals(previous)) throw ImFederationFailure.conflict("联邦调用 ID 已用于不同的群公告操作");
            return false;
        }
    }

    private AnnouncementCall announcementCall(String name, JsonNode request)
    {
        if (!announcementEnabled || !ANNOUNCEMENT.equals(name))
            throw ImFederationFailure.missing("本站未开放这项机器人功能");
        String id = ImFederationStore.requiredText(request, "call_id");
        String bot = ImFederationStore.requiredText(request, "bot_federation_id");
        if (id.length() > 320 || bot.length() > 320) throw ImFederationFailure.invalid("联邦 ID 过长");
        long actor = ImFederationStore.positiveId(ImFederationStore.requiredText(request, "actor_local_user_id"));
        long group = ImFederationStore.positiveId(ImFederationStore.requiredText(request, "local_room_id"));
        JsonNode args = request.path("arguments");
        JsonNode content = args.path("content");
        if (!args.isObject() || args.size() != 1 || !content.isTextual())
            throw ImFederationFailure.invalid("群公告参数须为正文字符串");
        if (content.textValue().length() > MAX_ANNOUNCEMENT_LENGTH)
            throw ImFederationFailure.invalid("群公告不能超过 2000 字");
        return new AnnouncementCall(id, bot, actor, group, content.textValue().strip());
    }

    private static List<String> configuredNames(String key, String value)
    {
        List<String> names = Arrays.stream(value.split(",")).map(String::strip).filter(name -> !name.isEmpty()).distinct().toList();
        for (String name : names)
        {
            if (!BUILTIN_NAMES.contains(name))
                throw new IllegalArgumentException("lxq.im.federation.bot.functions." + key + " 不支持 " + name);
        }
        return names;
    }

    private record AnnouncementCall(String id, String bot, long actor, long group, String content) {}
}
