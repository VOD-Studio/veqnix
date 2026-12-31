package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.mapper.AiUsageMapper;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper.Entry;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper.Limits;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class AiUsageService
{
    private static final Pattern TARGET = Pattern.compile("deep\\s*seek|深度求索|gpt|open\\s*ai|模型|全站|平台AI|API密钥|API账户|API账号", Pattern.CASE_INSENSITIVE);
    private static final Pattern METRIC = Pattern.compile("余额|剩余|余量|额度|用量|消耗|消费|开销|花费|花了|费用|账单|预算|用了多少|调用次数|调用了多少|还剩|剩多少|花多少|用了几次|多少.*(?:钱|词元|token)|(?:token|词元).*多少|balance|usage", Pattern.CASE_INSENSITIVE);
    private static final String HEADER = "【模型用量与余额】";
    // 咨询计价、优化策略不需要读取站点账单。若明确要查账后分析，仍留在站内处理。
    private static final Pattern COST_GUIDANCE = Pattern.compile(
            "降低|减少|节省|节约|控制|优化|省钱|降本|定价|计价|计费|收费标准|估算|预算方案"
            + "|(?:如何|怎么|怎样).{0,12}(?:算|省|节约|收取|设置|管理)|(?:含义|是什么|什么意思)");
    private static final Pattern ACCOUNT_QUERY = Pattern.compile(
            "余额|余量|额度还剩|还剩多少|剩余额度|查询|查查|查看|查一下|列出|今天|昨天|本月|上月|这个月|全站|本站|平台账单|花了多少");

    public record Report(String today, String since, List<Entry> entries, Limits limits,
                         AiBillingClient.Billing billing, List<String> alerts) {}

    private final AiUsageMapper mapper;
    private final AiBillingClient client;

    public AiUsageService(AiUsageMapper mapper, AiBillingClient client)
    {
        this.mapper = mapper;
        this.client = client;
    }

    public Report report(boolean refresh)
    {
        var today = LocalDate.now(AiUsageRecorder.ZONE);
        var entries = mapper.daily();
        var limits = mapper.limits();
        var billing = client.read(refresh);
        List<String> alerts = new ArrayList<>();
        for (var b : billing.balances())
        {
            if (b.error() != null) continue;
            if (!b.available() || ("CNY".equals(b.currency()) && limits.lowCny().signum() > 0 && b.total().compareTo(limits.lowCny()) <= 0))
                alerts.add(b.account() + " 余额不足或已达提醒线，剩余 " + b.total() + " " + b.currency());
        }
        for (String provider : List.of("DeepSeek", "OpenAI"))
        {
            BigDecimal budget = "DeepSeek".equals(provider) ? limits.budgetCny() : limits.budgetUsd();
            if (budget.signum() == 0) continue;
            BigDecimal cost = entries.stream().filter(e -> e.provider().equals(provider) && !e.day().isBefore(today.withDayOfMonth(1)))
                    .map(Entry::cost).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (cost.compareTo(budget) >= 0) alerts.add(provider + " 本月站内预估费用已达预算 " + budget + " " + currency(provider));
        }
        return new Report(today.toString(), mapper.since(), entries, limits, billing, alerts);
    }

    public void save(Limits limits)
    {
        for (var n : Arrays.asList(limits.lowCny(), limits.budgetCny(), limits.budgetUsd()))
            if (n == null || n.signum() < 0 || n.scale() > 2 || n.compareTo(BigDecimal.valueOf(9999999999L)) > 0)
                throw new ServiceException("提醒金额须为非负数，最多两位小数");
        mapper.save(limits);
    }

    private static String currency(String provider) { return "DeepSeek".equals(provider) ? "CNY" : "USD"; }

    public static boolean matches(String question)
    {
        if (question == null || question.isBlank()) return false;
        if (COST_GUIDANCE.matcher(question).find() && !ACCOUNT_QUERY.matcher(question).find()) return false;
        if (question.matches(".*(?:我的|我个人|本人).*(?:AI|助手)用量.*")) return false;
        return (TARGET.matcher(question).find() && METRIC.matcher(question).find())
                || question.matches("(?i).{0,15}(AI|API|AI助手)(的)?(用量|费用|余额|额度|消费|预算|账单).{0,18}")
                || question.matches("(?i).{0,12}(余额还剩多少|还剩多少额度|还有多少余额|还有多少额度|用量和余额|用量与余额|查一下余额|查询余额)[？?。！! ]*");
    }

    public static boolean isReport(String content)
    {
        return content != null && content.startsWith(HEADER);
    }

    public String answer(String question, boolean admin)
    {
        if (!admin) return "平台模型用量和账户余额仅限站点管理员查看。查询个人用量可问“我最近 7 天使用了多少次 AI？”";
        try
        {
            return format(question.toLowerCase(Locale.ROOT).replaceAll("\\s+", ""), report(false));
        }
        catch (RuntimeException e)
        {
            return "暂时无法读取模型用量和余额，请稍后在模型配置页刷新。";
        }
    }

    static String format(String q, Report r)
    {
        boolean deep = q.contains("deepseek") || q.contains("深度求索");
        boolean gpt = q.contains("gpt") || q.contains("openai");
        if (!deep && !gpt) deep = gpt = true;
        LocalDate today = LocalDate.parse(r.today());
        String period = q.contains("昨天") ? "昨天" : q.contains("今天") || q.contains("今日") ? "今天"
                : q.contains("上月") || q.contains("上个月") ? "上月" : q.matches(".*(7天|七天|一周).*") ? "近7天"
                : q.matches(".*(30天|三十天).*") ? "近30天" : q.matches(".*(累计|总共|全部|历史).*") ? "累计" : "本月";
        LocalDate from = switch (period) {
            case "昨天" -> today.minusDays(1);
            case "今天" -> today;
            case "上月" -> today.withDayOfMonth(1).minusMonths(1);
            case "近7天" -> today.minusDays(6);
            case "近30天" -> today.minusDays(29);
            case "累计" -> LocalDate.MIN;
            default -> today.withDayOfMonth(1);
        };
        LocalDate end = switch (period) {
            case "昨天" -> today.minusDays(1);
            case "上月" -> today.withDayOfMonth(1).minusDays(1);
            default -> today;
        };
        StringBuilder text = new StringBuilder(HEADER).append(r.today()).append("（北京时间）\n\n");
        if (deep)
        {
            if (r.billing().balances().isEmpty()) text.append("DeepSeek 未配置可查询的官方密钥。\n\n");
            for (var b : r.billing().balances())
                text.append(b.account()).append(" ").append(b.error() != null ? b.error() :
                        "余额 " + b.total() + " " + b.currency() + "，其中赠金 " + b.granted() + "，充值余额 " + b.toppedUp()
                                + (b.available() ? "" : "，当前不可用")).append("。\n\n");
        }
        if (gpt)
        {
            var org = r.billing().openai();
            text.append("GPT 预付余额请到 OpenAI 账单页查看。").append(org.error() != null ? org.error() :
                    "组织本月（UTC）对话用量 " + org.tokens() + " Token，组织总费用 " + org.usd() + " USD").append("。\n\n");
        }
        text.append(period).append("站内记录（自 ").append(r.since()).append(" 起按模型统计）\n");
        long total = 0;
        for (String name : List.of("DeepSeek", "OpenAI", "其他", "legacy"))
        {
            if (!(deep && gpt) && !name.equals(deep ? "DeepSeek" : "OpenAI")) continue;
            var rows = r.entries().stream().filter(e -> name.equals(e.provider()) && !e.day().isBefore(from) && !e.day().isAfter(end)).toList();
            if (rows.isEmpty()) continue;
            long tokens = rows.stream().mapToLong(Entry::tokens).sum();
            total += tokens;
            text.append("\n- ").append(name.equals("legacy") ? "历史未归属" : name).append(" ").append(tokens).append(" Token");
            if (name.equals("legacy")) continue;
            text.append("，输入 ").append(rows.stream().mapToLong(Entry::input).sum())
                .append("（含已知缓存命中 ").append(rows.stream().mapToLong(Entry::cached).sum())
                .append("），输出 ").append(rows.stream().mapToLong(Entry::output).sum());
            if (rows.stream().allMatch(e -> e.cost() != null))
                text.append("，预估 ").append(rows.stream().map(Entry::cost).reduce(BigDecimal.ZERO, BigDecimal::add)
                        .stripTrailingZeros().toPlainString()).append(" ").append(currency(name));
        }
        text.append(total == 0 ? "\n暂无可归属的用量记录。" : "\n\n合计 " + total + " Token。");
        if (q.contains("预算"))
        {
            if (deep) text.append("\n\nDeepSeek 月预算 ").append(r.limits().budgetCny()).append(" CNY。");
            if (gpt) text.append("\n\nOpenAI 月预算 ").append(r.limits().budgetUsd()).append(" USD。");
            text.append(" 0 表示未设置，达到预算仅提醒。");
        }
        for (String alert : r.alerts())
            if (deep && alert.startsWith("DeepSeek") || gpt && alert.startsWith("OpenAI")) text.append("\n\n提醒：").append(alert);
        return text.append(" 站内统计仅含返回用量的调用，实际费用以官方账单为准。").toString();
    }
}
