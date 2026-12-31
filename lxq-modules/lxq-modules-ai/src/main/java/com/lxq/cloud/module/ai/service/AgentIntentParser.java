package com.lxq.cloud.module.ai.service;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 对高风险写操作使用确定性解析，不让大模型直接决定表名、字段或 SQL。
 * 解析失败时只给用户说明，不执行任何写入。
 */
@Component
public class AgentIntentParser
{
    /** 修改指令判定：只放复合动词，不放宽到单字“改/换”——避免“改天再查”“换个说法”这类闲聊被误判为写操作 */
    private static final Pattern MODIFY = Pattern.compile("修改|更改|更新|设置|调整|变更|更换|换成|改成|改为|设为|设成");
    // 这些对象各有自己的工具；“昵称”“名字”等同名字段不能借道个人资料预览。
    private static final Pattern OTHER_TARGET = Pattern.compile(
            "机器人|群(?:聊|昵称|名片|名称|名|公告|里|内|中|的|把|改|设置|[0-9])|在.{0,20}群|好友备注|帖子|评论|任务|投票|歌单");
    private static final Pattern TARGET_USER = Pattern.compile("(?:用户|账号)(?:ID)?\\s*[#：:]?\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern RESOURCE = Pattern.compile("简历(?:ID)?\\s*[#：:]?\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    /**
     * 字段名与值之间的连接词 = 可选动词 + 可选补语（成/为/到/至/是）+ 可选冒号。
     * 两部分自由组合即可覆盖“修改为/修改成/改成/换成/设为/设置为/调整到/更新成/是/：”等自然说法，
     * 不再逐个枚举完整短语——否则“把手机号修改成157…”这类动词带“成”的说法会被漏掉。
     */
    private static final String CONNECTOR =
            "(?:修改|更改|更新|设置|调整|变更|更换|设|改|换|变|填|弄)?\\s*(?:成|为|到|至|是)?\\s*[：:]?\\s*";
    private static final Pattern PHONE = Pattern.compile("(?:手机号码|手机号|联系电话|电话)" + CONNECTOR + "(1[3-9]\\d{9})");
    private static final Pattern EMAIL = Pattern.compile("(?:电子邮箱|邮箱|e-?mail)" + CONNECTOR + "([\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME = Pattern.compile("(?:姓名|名字|昵称)" + CONNECTOR + "([\\p{IsHan}A-Za-z·]{2,30})");
    private static final Pattern DEPARTMENT = Pattern.compile("(?:所属)?部门" + CONNECTOR + "([\\p{IsHan}A-Za-z0-9_-]{1,30})");
    private static final Pattern SMTP_HOST = Pattern.compile("(?:SMTP(?:主机|地址|服务器)?|邮件服务器)" + CONNECTOR + "([A-Za-z0-9.-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SMTP_PORT = Pattern.compile("(?:SMTP)?端口" + CONNECTOR + "(\\d{1,5})", Pattern.CASE_INSENSITIVE);
    private static final Pattern SMTP_USER = Pattern.compile("SMTP(?:用户名|账号)" + CONNECTOR + "([^，,。\\s]{1,128})", Pattern.CASE_INSENSITIVE);
    private static final Pattern SSL = Pattern.compile("(?:SMTP)?(?:SSL|TLS)" + CONNECTOR + "(开启|启用|打开|关闭|禁用|true|false)", Pattern.CASE_INSENSITIVE);

    public boolean isModificationCommand(String question)
    {
        return question != null && MODIFY.matcher(question).find() && !otherTarget(question)
                && AiTurnIntent.detect(question).write();
    }

    static boolean otherTarget(String question)
    {
        return OTHER_TARGET.matcher(question).find();
    }

    public Optional<Intent> parse(String question, Long actorUserId)
    {
        if (!isModificationCommand(question)) return Optional.empty();
        String q = question.trim();
        Long targetUserId = longCapture(TARGET_USER, q).orElse(actorUserId);
        Long resourceId = longCapture(RESOURCE, q).orElse(null);

        String domain = inferDomain(q);
        Map<String, Object> changes = new LinkedHashMap<>();
        switch (domain)
        {
            case "PROFILE" -> parseProfile(q, changes);
            case "MAIL" -> parseMail(q, changes);
            case "RESUME" -> parseResume(q, changes);
            default -> { }
        }
        if (changes.isEmpty()) return Optional.empty();
        return Optional.of(new Intent(domain, targetUserId, resourceId, changes));
    }

    private String inferDomain(String q)
    {
        String lower = q.toLowerCase(Locale.ROOT);
        if (q.contains("简历") || q.contains("工作经历") || q.contains("项目经验")
                || q.contains("技能栈") || q.contains("求职岗位")) return "RESUME";
        if (lower.contains("smtp") || q.contains("邮件配置") || q.contains("收发规则")
                || q.contains("模板偏好")) return "MAIL";
        return "PROFILE";
    }

    private void parseProfile(String q, Map<String, Object> changes)
    {
        capture(NAME, q).ifPresent(v -> changes.put("nickName", v));
        capture(PHONE, q).ifPresent(v -> changes.put("phonenumber", v));
        capture(DEPARTMENT, q).ifPresent(v -> changes.put("department", v));
    }

    private void parseMail(String q, Map<String, Object> changes)
    {
        capture(SMTP_HOST, q).ifPresent(v -> changes.put("smtpHost", v));
        longCapture(SMTP_PORT, q).ifPresent(v -> changes.put("smtpPort", v.intValue()));
        capture(SMTP_USER, q).ifPresent(v -> changes.put("smtpUsername", v));
        capture(SSL, q).ifPresent(v -> changes.put("smtpSsl", !v.matches("关闭|禁用|(?i:false)")));
        captureTail(q, "收发规则").ifPresent(v -> changes.put("receiveRules", v));
        captureTail(q, "模板偏好").ifPresent(v -> changes.put("templatePreference", v));
    }

    private void parseResume(String q, Map<String, Object> changes)
    {
        capture(NAME, q).ifPresent(v -> changes.put("name", v));
        capture(PHONE, q).ifPresent(v -> changes.put("phone", v));
        capture(EMAIL, q).ifPresent(v -> changes.put("email", v));
        captureTail(q, "工作经历").ifPresent(v -> changes.put("workExperience", v));
        captureTail(q, "项目经验").ifPresent(v -> changes.put("projectExperience", v));
        captureTail(q, "技能栈").ifPresent(v -> changes.put("techStack", v));
        captureTail(q, "求职岗位").ifPresent(v -> changes.put("targetPosition", v));
    }

    private Optional<String> capture(Pattern pattern, String text)
    {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? Optional.of(matcher.group(1).trim()) : Optional.empty();
    }

    private Optional<Long> longCapture(Pattern pattern, String text)
    {
        return capture(pattern, text).flatMap(value -> {
            try { return Optional.of(Long.valueOf(value)); }
            catch (NumberFormatException e) { return Optional.empty(); }
        });
    }

    private Optional<String> captureTail(String text, String key)
    {
        int at = text.indexOf(key);
        if (at < 0) return Optional.empty();
        String tail = text.substring(at + key.length())
                .replaceFirst("^" + CONNECTOR, "")
                .trim();
        if (tail.isEmpty()) return Optional.empty();
        if (tail.length() > 4000) tail = tail.substring(0, 4000);
        return Optional.of(tail);
    }

    public record Intent(String domain, Long targetUserId, Long resourceId, Map<String, Object> changes) { }
}
