package com.lxq.cloud.module.im.group.bot;

import java.util.Locale;
import java.util.regex.Pattern;

/** 仅从本轮提问识别模型账户，不采信引用消息、成员名或历史回复。 */
public enum GroupBotBalanceQuery
{
    NONE, DEEPSEEK, OPENAI, BOTH;

    public static final String HEADER = "【模型余额】";
    public static final String REDACTED = "【模型余额】已答复，金额略";
    private static final Pattern METRIC = Pattern.compile("余额|余款|剩余金额|剩余.*额度|还?剩(?:下)?多少(?:钱|元|额度)|还有多少钱|还有多少额度|(?:还剩|剩下|还有)多少[呢啊了?？。]*$|balance|credits");
    private static final Pattern ASK = Pattern.compile("多少|几块|几元|查|看下|看看|看一下|看到|余额吗|报一下|告诉|剩没|还有吗|实时|最新|[?？]|balance|credits");
    private static final Pattern EXCLUDE = Pattern.compile("不要|别查|别发|不用查|不想查|怎么查|如何查|哪里查|在哪查|为什么|代码|接口文档|教程|示例|假设|假如|如果");

    public static GroupBotBalanceQuery parse(String text)
    {
        if (text == null || text.length() > 160) return NONE;
        String q = text.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Z}]+", "");
        if (!METRIC.matcher(q).find() || EXCLUDE.matcher(q).find()) return NONE;
        boolean deep = q.contains("deepseek") || q.contains("深度求索");
        boolean gpt = q.contains("gpt") || q.contains("openai");
        if (!deep && !gpt && !q.contains("模型") && !q.contains("api余额")
                && !q.matches("(?:帮我|请|现在|当前|实时|最新|查|一下|看看|下|还剩|还有|多少|模型|平台)*余额(?:还有|还剩|剩|有|多少|钱|呢|啊|吗|元|[?？。！!])*"))
            return NONE;
        if (!ASK.matcher(q).find() && !q.matches("(?:deepseek|深度求索|gpt|openai|模型|api)?(?:的)?余额[呢啊。！!]*"))
            return NONE;
        if (deep && gpt) return BOTH;
        if (gpt) return OPENAI;
        return deep ? DEEPSEEK : BOTH;
    }
}
