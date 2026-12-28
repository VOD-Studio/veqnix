package com.lxq.cloud.module.im.group.service;

import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotTriggerService;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

@Slf4j
@Service
public class GroupBotActivity
{
    private final JdbcTemplate db;
    private final ImGroupBotService bots;
    private final ImGroupService groups;
    private final ImGroupMessageService messages;
    private final ImGroupMessageMapper mapper;
    private final ObjectProvider<ImGroupBotAiGateway> ai;
    private final StringRedisTemplate redis;
    private final Executor executor;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGlobalBotService globalBotService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGlobalBotTriggerService globalBotTriggerService;

    public GroupBotActivity(@Qualifier("imDataSource") javax.sql.DataSource source, ImGroupBotService bots, ImGroupService groups,
            ImGroupMessageService messages, ImGroupMessageMapper mapper, ObjectProvider<ImGroupBotAiGateway> ai,
            StringRedisTemplate redis, @Qualifier("aiChatExecutor") Executor executor)
    {
        this.db = new JdbcTemplate(source);
        this.bots = bots;
        this.groups = groups;
        this.messages = messages;
        this.mapper = mapper;
        this.ai = ai;
        this.redis = redis;
        this.executor = executor;
    }

    public record Options(boolean welcome, boolean review, boolean proactive, String summaryTime,
                          String reminderTime, String reminderText) {}
    private record Policy(long editor, Options options) {}

    private Policy policy(long group)
    {
        return db.query("SELECT * FROM im_group_bot_activity WHERE group_id=?", (r,n) ->
                new Policy(r.getLong("editor_id"), new Options(r.getBoolean("welcome"),
                        r.getBoolean("review_enabled"), r.getBoolean("proactive"), r.getString("summary_time"),
                        r.getString("reminder_time"), r.getString("reminder_text"))), group)
                .stream().findFirst().orElse(null);
    }

    public Options settings(long group, long user)
    {
        if (!Boolean.TRUE.equals(bots.getBot(user,group).getCanEdit())) throw new ServiceException("仅群主或管理员可管理自动行为");
        Policy p = policy(group);
        return p == null ? new Options(false,false,false,"","","") : p.options();
    }

    public Options save(long group, long user, Options options)
    {
        settings(group,user);
        if (options == null || !validTime(options.summaryTime()) || !validTime(options.reminderTime())
                || options.reminderText() == null || options.reminderText().length() > 300
                || (!options.reminderTime().isEmpty() && options.reminderText().isBlank()))
            throw new ServiceException("请检查时间或提醒内容");
        db.update("""
                INSERT INTO im_group_bot_activity(group_id,editor_id,welcome,review_enabled,proactive,summary_time,reminder_time,reminder_text)
                VALUES (?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE editor_id=VALUES(editor_id),welcome=VALUES(welcome),
                review_enabled=VALUES(review_enabled),proactive=VALUES(proactive),summary_time=VALUES(summary_time),
                reminder_time=VALUES(reminder_time),reminder_text=VALUES(reminder_text)
                """,group,user,options.welcome(),options.review(),options.proactive(),options.summaryTime(),
                options.reminderTime(),options.reminderText().strip());
        return options;
    }

    static boolean validTime(String value)
    {
        return value != null && (value.isEmpty() || value.matches("([01][0-9]|2[0-3]):[0-5][0-9]"));
    }

    // 最近实际读取的对象只保留引用，后续仍需重新鉴权，绝不缓存原图或私聊内容。
    Long previous(long group,long user,String kind)
    {
        try
        {
            String value = redis.opsForValue().get("im:bot:ref:" + group + ":" + user + ":" + kind);
            return value == null ? null : Long.valueOf(value);
        }
        catch (RuntimeException ex) { return null; }
    }

    // 同一人连续发送多条消息时模型可能乱序完成，只允许更新到较新的请求。ID 用等宽字符串比较，避免浮点精度丢失。
    private static final org.springframework.data.redis.core.script.DefaultRedisScript<Long> STORE_REFERENCE =
            new org.springframework.data.redis.core.script.DefaultRedisScript<>("""
                    local last = redis.call('GET', KEYS[2])
                    if last and last > ARGV[1] then return 0 end
                    redis.call('SET', KEYS[1], ARGV[2], 'EX', 1800)
                    redis.call('SET', KEYS[2], ARGV[1], 'EX', 1800)
                    return 1
                    """,Long.class);

    void rememberReference(long group,long user,String kind,long id,long trigger)
    {
        String key = "im:bot:ref:" + group + ":" + user + ":" + kind;
        try { redis.execute(STORE_REFERENCE,List.of(key,key+":turn"),
                String.format(java.util.Locale.ROOT,"%019d",trigger),Long.toString(id)); }
        catch (RuntimeException ex) { log.debug("暂时无法保存群机器人上下文"); }
    }

    public String preference(long group, long user)
    {
        return db.query("SELECT preference FROM im_group_bot_preference WHERE group_id=? AND user_id=?",
                (r,n) -> r.getString(1), group,user).stream().findFirst().orElse("");
    }

    public void remember(long group,long user,String text)
    {
        groups.requireActiveMember(group,user);
        if (text == null || text.length() > 300) throw new ServiceException("偏好最多300字");
        if (text.isBlank()) db.update("DELETE FROM im_group_bot_preference WHERE group_id=? AND user_id=?",group,user);
        else db.update("""
                INSERT INTO im_group_bot_preference(group_id,user_id,preference) VALUES(?,?,?)
                ON DUPLICATE KEY UPDATE preference=VALUES(preference)
                """,group,user,text.strip());
    }

    private boolean enabled(long group, Policy p)
    {
        if (p == null || !bots.isEnabledForGroup(group)) return false;
        if (globalBotService != null && !globalBotService.isGroupActivityEnabled()) return false;
        var member = groups.requireActiveMember(group,p.editor());
        return !Boolean.TRUE.equals(member.getMuted()) && Boolean.TRUE.equals(bots.getBot(p.editor(),group).getCanEdit());
    }

    private boolean claim(String key, long seconds)
    {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("im:bot:" + key,"1",Duration.ofSeconds(seconds)));
    }

    @TransactionalEventListener
    public void joined(ImGroupActionEvent event)
    {
        var e = event.payload();
        if (e == null || !ImGroupEventVO.ACTION_MEMBER_JOINED.equals(e.getAction())) return;
        long id = e.getGroupId();
        executor.execute(() -> run(id, () -> {
            Policy p = policy(id);
            if (p != null && p.options().welcome() && enabled(id,p) && claim("join:" + id,10))
                publish(id,p,"欢迎新成员加入！需要帮忙时可以 @我。","welcome-" + id + "-" + System.currentTimeMillis(),floor(id));
        }));
    }

    private Long floor(long group)
    {
        return bots.sharedConversation(group) ? mapper.sharedHistoryFloor(group) : null;
    }

    /** 未被提及时只允许无工具的被动评估，不以消息作者或管理员身份执行任何动作。 */
    public void observe(ImGroupMessageVO msg, boolean mentioned)
    {
        if (msg.getMsgType() == null || msg.getMsgType() != 1 || msg.getMsgId() == null) return;
        long id = msg.getGroupId();
        run(id, () -> {
            Policy p = policy(id);
            boolean allowLegacyProactive = globalBotTriggerService == null && p != null && p.options().proactive() && !mentioned;
            if (p == null || !(p.options().review() || allowLegacyProactive) || !enabled(id,p)) return;
            Long floor = floor(id);
            var visible = messages.visibleToBot(p.editor(),id,msg.getMsgId());
            if (visible == null || !ImGroupBotResponder.shareable(visible,floor)
                    || msg.getMsgId() <= mapper.sharedHistoryFloor(id)
                    || Boolean.TRUE.equals(groups.requireActiveMember(id,msg.getSenderId()).getMuted())) return;
            if (p.options().review())
            {
                String result = ai.getObject().passive("检查群消息是否明显包含诈骗、骚扰或人身攻击，仅输出 FLAG 或 OK。",visible.getContent());
                if ("FLAG".equals(result == null ? "" : result.strip()))
                {
                    if (claim("review:" + id,120))
                        publish(id,p,"刚才的消息可能存在诈骗或攻击性内容，请管理员核实。","review-" + msg.getMsgId(),floor);
                    return;
                }
            }
            if (mentioned || globalBotTriggerService != null || !p.options().proactive() || !claim("talk:" + id,900)) return;
            String reply = ai.getObject().passive("仅当适合补充有用信息或自然活跃气氛时回应一句，否则只输出 PASS。不要冒充群友或声称执行了操作。",visible.getContent());
            if (reply != null && !reply.strip().equalsIgnoreCase("PASS"))
                publish(id,p,reply,"talk-" + msg.getMsgId(),floor);
        });
    }

    @Scheduled(fixedDelay=20000, initialDelay=15000)
    public void schedule()
    {
        var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        String time = now.format(DateTimeFormatter.ofPattern("HH:mm"));
        var ids = db.queryForList("SELECT group_id FROM im_group_bot_activity WHERE summary_time=? OR reminder_time=?",
                Long.class,time,time);
        for (long id : ids) executor.execute(() -> run(id, () -> {
            Policy p = policy(id);
            if (!enabled(id,p)) return;
            String key = id + "-" + now.toLocalDate();
            Long floor = floor(id);
            if (time.equals(p.options().reminderTime()) && claim("remind:" + key,90000))
                publish(id,p,"每日提醒 · " + p.options().reminderText(),"remind-" + key,floor);
            if (time.equals(p.options().summaryTime())
                    && (globalBotService == null || globalBotService.isAutoSummaryEnabled())
                    && claim("summary:" + key,90000))
            {
                long min = mapper.sharedHistoryFloor(id);
                String context = messages.historyWindow(p.editor(),id,100,"latest",null).records().stream()
                        .filter(m -> m.getMsgId() > min && !m.isSenderBot() && m.getSenderId() > 0 && m.getMsgType() == 1
                                && m.getSendTime().isAfter(now.minusDays(1)) && ImGroupBotResponder.shareable(m,floor))
                        .map(m -> m.getContent().substring(0,Math.min(m.getContent().length(),500))).collect(Collectors.joining("\n"));
                if (context.isBlank()) return;
                String summary = ai.getObject().passive("总结最近一天群聊样本中的结论、分歧和待办，不编造。",context);
                if (summary != null && !summary.isBlank() && mapper.sharedHistoryFloor(id) <= min)
                    publish(id,p,"每日小结（最近100条中的可见文字）\n" + summary,"summary-" + key,floor);
            }
        }));
    }

    private void publish(long id,Policy p,String text,String key,Long floor)
    {
        if (text.isBlank() || !p.equals(policy(id)) || !enabled(id,p)) return;
        messages.sendBotMessage(id,text.substring(0,Math.min(1800,text.length())), List.of(),"bot-" + key,floor);
    }

    private void run(long id,Runnable task)
    {
        try { task.run(); }
        catch (Exception ex) { log.warn("群机器人自动任务跳过 group={} cause={}",id,ex.getClass().getSimpleName()); }
    }
}
