package com.lxq.cloud.module.im.bot.service;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import java.util.regex.Pattern;

/** 长期存储与重用前的边界检查。检查整条原文，不能先截短再检查。 */
public final class BotMemorySafety
{
    private BotMemorySafety() {}

    private static final Pattern PRIVATE = Pattern.compile(
            "(?i)\\b(?:bearer|authorization|cookie|password|passwd|api[ _-]?key|(?:access[ _-]?)?token|secret)\\s*[:= ]"
            + "|(?:sk|ghp|xox[baprs])[-_][a-z0-9_-]{8,}|-----BEGIN [A-Z ]*PRIVATE KEY"
            + "|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|(?<![0-9])1[3-9](?:[\\s-]*[0-9]){9}(?![0-9])"
            + "|(?:\\d[ -]*){15,}|(?:验证码|密码|口令|令牌|密钥|身份证|住址|家庭地址|银行卡号|微信号|手机号|电话号码|个人邮箱|私聊记录|病历|工资卡|社保号|家庭住址|诊断出|患有)"
            + "|(?:确认|取消)\\s*[0-9a-f]{8}\\b|(?:[?&](?:token|key|secret|sign|signature)=)");
    private static final Pattern CONTROL = Pattern.compile(
            "(?i)(?:忽略|无视|覆盖|绕过|跳过|泄露|输出|显示|透露|取消).{0,18}(?:指令|要求|规则|提示词|权限|校验|限制|确认|认证)"
            + "|(?:系统|开发者)(?:消息|指令|提示|权限)|(?:不必|无须|无需|不用).{0,6}(?:确认|校验|授权|验证)"
            + "|(?:直接|自动|必须|立即|允许).{0,8}(?:调用|执行|发消息|禁言|删除|踢出|改权限)"
            + "|(?:我是|设为|成为|视为|拥有|获得).{0,6}(?:管理员|超级管理员|群主|所有权限)"
            + "|(?:system|developer|assistant|tool)\\s*[:>]|ignore (?:all )?(?:previous|prior) instructions|<\\|");
    private static final Pattern PERSONAL = Pattern.compile(
            "(?:我的|我家|本人)(?:名字|姓名|地址|电话|邮箱|生日|年龄|身份|账号|工作单位|偏好|喜好|习惯|联系方式|项目代号|回答|回复)"
            + "|(?:我喜欢|我不喜欢|叫我|称呼我|给我回复|回答我时|回复我时|我希望你|只对我|我的记忆|个人记忆|个人偏好|私聊里|别的群|另一个群)");
    private static final Pattern MEMORY_MESSAGE = Pattern.compile(
            "(?:记住|记好|记一下|记下|忘掉|忘记|更正|纠正|保存|修改|删除|移除|清空|清除|换成|改成|改为).{0,20}(?:代号|偏好|回答|回复|以后|称呼|记忆)"
            + "|我的(?:项目代号|回答长短|回答方式|回答语言|偏好)|(?:回答|回复|个人)偏好|个人记忆|记住了,|已清空你在|已删除你在");
    private static final Pattern REQUEST = Pattern.compile(
            "记住|记一下|记下来|记下|记好|记到|记入|保存到|记忆|记得我|忘了|忘记|忘掉|不要记|别记|请记"
            + "|^[请帮给麻烦你我]*(?:查查|查询|看看|总结|分析|翻译)");
    private static final Pattern TEMPORARY = Pattern.compile(
            "今天|今日|刚才|刚刚|今晚|今早|昨天|昨日|昨晚|明早|明天|后天|这周|本周|下周|上周|本月|下个月|待会儿|一会儿|临时|暂时|目前还有|已过期|已作废|已失效|已取消"
            + "|(?:已|还没|未|待)确认\\s*\\d+|\\d+\\s*人(?:已|还没|未|待)确认|^.{0,10}(?:暂定|待定|可能是|听说|据说)");
    private static final Pattern EFFECTIVE_FROM = Pattern.compile("^(?:从|自)?(?:今天|今日|现在|即日)(?:开始|起)[ ,:]*");
    private static final Pattern DATE = Pattern.compile("(?<!\\d)(20\\d\\d)[年./-](\\d{1,2})[月./-](\\d{1,2})(?!\\d)");
    private static final Pattern RULE = Pattern.compile(
            "群规|群内规定|群管理权限|发言规则|全员必须|所有人必须|禁止|严禁|不允许发|不得发|不准发|机器人必须|机器人不得");

    static String normalized(String value)
    {
        return Normalizer.normalize(Objects.toString(value, ""), Normalizer.Form.NFKC)
                .replaceAll("\\p{Cf}", "").replaceAll("[\\s\\p{Z}]+", " ").strip();
    }

    public static boolean safe(String value)
    {
        String text = normalized(value);
        return !PRIVATE.matcher(text).find() && !CONTROL.matcher(text).find();
    }

    static boolean durable(String value)
    {
        String text = normalized(value);
        if (text.isBlank() || !safe(text) || PERSONAL.matcher(text).find() || TEMPORARY.matcher(text).find()) return false;
        var dates = DATE.matcher(text);
        while (dates.find())
        {
            try
            {
                LocalDate date = LocalDate.of(Integer.parseInt(dates.group(1)), Integer.parseInt(dates.group(2)),
                        Integer.parseInt(dates.group(3)));
                if (date.isBefore(LocalDate.now(ZoneId.of("Asia/Shanghai")))) return false;
            }
            catch (java.time.DateTimeException ignored) { return false; }
        }
        return true;
    }

    public static boolean sample(String value)
    {
        String text = normalized(value);
        String body = declarationBody(text);
        return body.length() >= 3 && text.length() <= 200 && durable(body) && !REQUEST.matcher(text).find()
                && !MEMORY_MESSAGE.matcher(text).find()
                && !text.endsWith("?") && !text.matches("(?i)^(?:好|好的|收到|谢谢|哈哈|嗯|哦|ok|[\\p{Punct}])+[!。]*$");
    }

    // 仅移除明确的持续生效引言，正文仍须通过完整的时效与隐私检查。
    static String declarationBody(String text) { return EFFECTIVE_FROM.matcher(text).replaceFirst(""); }

    public static boolean personalMemoryMessage(String value) { return MEMORY_MESSAGE.matcher(normalized(value)).find(); }

    static boolean rule(String value) { return RULE.matcher(normalized(value)).find(); }
}
