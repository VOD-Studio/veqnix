package com.lxq.cloud.module.ai.service;

import java.util.regex.Pattern;

/**
 * 本轮可以做什么。对话目的与业务对象分开判断，关键词只提供线索，不代表用户同意执行。
 * 查询、分析和追问可以重叠，咨询和否定不能被分类模型升级成写操作。
 */
public record AiTurnIntent(boolean write, boolean data, boolean analysis, boolean followUp,
                           boolean consultation, boolean negated, boolean needsFallback)
{
    private static final Pattern SUBJECT = Pattern.compile(
            "个人资料|我的资料|昵称|签名|邮件|简历|分享|冷却|候选人|岗位|机会刊|日报|周报|月报|订阅|使用情况|使用详情|活跃"
            + "|聊天|消息|会话记录|群聊|我的群|群里|群公告|任务|清单|负责人|谁负责|投票|机器人|置顶|通知|未读|好友|备注|私信"
            + "|音乐|歌曲|歌词|歌单|歌手|听歌|网易云|专辑|每日推荐|推荐.{0,4}歌|论坛|帖子|评论|系统|用户数|概况|状态");
    private static final Pattern BUSINESS = Pattern.compile(
            "访问量|浏览量|阅读量|访客|流量|点击量|点击率|曝光量|投递|注册|新增用户|转化|留存|流失|日活|月活");
    private static final Pattern QUERY = Pattern.compile(
            "统计|查询|查查|查一下|查下|请查|再查|核实|核对|查看|看看|多少|几个|哪些|有没有|汇总|总和|平均|排名|前[0-9一二三四五十百]+"
            + "|趋势|占比|分布|对比|最近|本月|上月|本周|上周|七日|七天|近7天|概括");
    private static final Pattern ANALYSIS = Pattern.compile(
            "为什么|为啥|怎么回事|原因|分析|排查|诊断|根因|复盘|数据说明|意味着|背后|深层|本质|利弊|权衡|取舍|对比|比较|评估|建议|方案"
            + "|怎么选|怎么办|怎么解决|该不该|合不合适|有没有必要|有必要|怎么看|是不是|要不要"
            + "|卡点|卡在|瓶颈|还差什么|还缺什么|交不了|问题出在|反而|不升反降|没有跟上|却没");
    // 这类表达可能有反话或情绪，值得结合上文理解，不能把它当作确定的分工或操作委托。
    private static final Pattern INDIRECT = Pattern.compile(
            "行行行|好好好|对对对|(?:都|全).{0,10}我一个人.{0,8}(?:得了|算了|好了|是吧)");
    private static final Pattern FOLLOW_UP = Pattern.compile(
            "^(那|再|继续|接着|刚才|之前|上面|上次|按刚|还有呢|然后呢|第.{1,3}个|换一个|它|这个|那个|他呢|她呢|就用|同样|照旧)|呢[？?。 ]*$");
    private static final Pattern CONSULT = Pattern.compile(
            "怎么(?!回事)|怎样|如何|操作步骤|教程|有没有权限|有权限.{0,12}吗|支持.{0,12}吗|会不会|会发生|假如|如果|请问"
            + "|教我|演示|举例|帮我写.{0,8}(?:文案|草稿)|拟.{0,4}(?:草稿|文案)|只是问|可不可以|是否可以|该不该|要不要|有必要|是不是");
    private static final Pattern CAPABILITY_QUESTION = Pattern.compile("能否|能不能|可以.{0,16}吗|能.{0,16}吗|吗[？?。!！ ]*$");
    private static final Pattern NEGATED = Pattern.compile(
            "先别|别再|不要|不用(?!定时|做了|提醒)|不许|无需|禁止|暂不|先不|不需要|不允许|不想|不执行|(?<!能)不能"
            + "|别.{0,4}(?:发|动|改|删|关|开|提交|操作|执行|踢|禁|画|邀请|移|记|撤|生成|建|取消|置顶)"
            + "|仅(?:需|仅|供|作|看|查)|只(?:想|是|要|需|看|查|问|分析|解释|给.{0,3}(?:建议|方案|思路|草稿))|先.{0,4}(?:出|给).{0,4}(?:思路|方案|草稿)");
    private static final Pattern ACTION = Pattern.compile(
            "发帖|发个帖|回帖|回复帖|撤回|发.{0,8}(?:消息|信息|投票|任务|公告|私信|通知|评论)|发给|转告|告诉(?:他|她|TA|ta)|捎"
            + "|发起|发布|创建|新建|修改|更改|更新|调整|变更|更换|换成|改成|改为|设为|设成|删除|解除|取消|关闭|开启|启用|停用|设置"
            + "|置顶|确认任务|完结|截止|改名|改昵称|改一下|标.{0,3}已读|清空|清除|重置|关掉|打开|删掉|(?:把|帮我|给我).{0,24}(?:关了|开了|删了)"
            + "|(?:布置|安排|建|搞|弄|来|结束|关闭).{0,5}(?:任务|投票)|改群名|改群公告|踢出|踢掉|踢走|踢\\s*@|禁言|解禁|移出|移除|邀请.{0,12}(?:加入|入群|进群|成员|用户|\\d)"
            + "|开房|(?:开|拉|来|组|建).{0,6}(?:局|房间|五子棋|斗地主|牛马杀|麻将|狼人杀)|发.{0,12}(?:游戏|房间|五子棋|斗地主|牛马杀|麻将|狼人杀).{0,5}(?:链接|邀请|卡片)"
            + "|(?:生成|制作|做).{0,10}(?:图片|插图|海报|视频|语音)|画[一两0-9]*[幅张只个]|生图|朗读|记住|记下|忘掉|忘记");
    // 引号/冒号后的公告或群规可以包含禁令，但独立追加的撤销、仅预览要求必须阻止写入。
    private static final Pattern WITHDRAW = Pattern.compile(
            "(?:[。！？!?，,；;\\n]|^|[：:])\\s*(?:等等|算了|先别|别真的|不用真的|不要(?:真的|实际)?(?:发出|发送|发布|执行|提交|修改|操作)|"
            + "暂时?不(?:发|执行|提交)|(?:只|仅|先).{0,8}(?:草稿|预览|别发|别改|别执行|不要发|不发|不改|不执行))");
    private static final Pattern REQUEST = Pattern.compile("帮我|帮忙|替我|麻烦你|请你|给我|我要|请把|请将|麻烦把|麻烦将|^(把|将)");
    private static final Pattern DIRECT_CREATION = Pattern.compile("^(?:请|麻烦)?(?:发起|发个|发一个|创建|新建|发布|布置)(?:一个|一条|个)?(?:单选|多选)?群?(?:投票|任务)");
    // 只消去描述已发生事件的动词，保留同句的当前委托，例如“删除我上周发布的帖子”仍有“删除”。
    private static final String EVENT = "(?:发起|发布|创建|新建|修改|更改|更新|删除|取消|关闭|开启|启用|停用|撤回|禁言|解禁|置顶|生成|发送)";
    private static final Pattern PAST_ACTION = Pattern.compile(
            "(?:已经|之前|刚才|刚刚|昨天|前天|上周|上个月|上月|上次)(?:我|他|她|我们|刚|曾经|曾)?"
            + "(?:" + EVENT + "|[发建改删开])(?:了|过)?的?|" + EVENT + "(?:了|过|的|成功|失败)|[发建改删开](?:过|的)");
    private static final Pattern READ_ONLY = Pattern.compile(
            "查查|查一下|查下|查看|看看|分析|统计|排查|查询|为什么|为啥|谁.{0,8}(?:发|改|删|开|关|踢|禁|确认|没)|什么时候|几点|情况|进度|结果|记录|发过|已经|被禁言"
            + "|多少|几个人|几人|哪些|谁还|未确认|没确认|已确认|截止时间|截止日期|多久|是什么"
            + "|(?:发起|发布|更改|修改|取消|创建|关闭|禁言|删除|撤回|置顶|生成)了(?:什么|哪些|几|多少|谁|吗|没)|有没有|是否|是谁|过的|[他她]说[：:]");
    private static final Pattern THEN_ACT = Pattern.compile("(?:再|然后|并|接着)(?:帮我|替我|给我|请|把|将)?(?:发|改|更|关|开|置顶|撤|删|取|建|创|完结|截止|禁言|踢)");
    private static final Pattern GREETING = Pattern.compile("(?i)^(?:你好|您好|谢谢|多谢|早安|晚安|再见|嗨|在吗|hi|hello)[呀啊吗!！。？? ]*$");
    // 仅作写保护。出现转述、提案时，让模型理解话题，不能直接拿其中的话去执行。
    private static final Pattern REPORTED = Pattern.compile(
            "(?:^|[，,。\\s])(?:要不然?|不如|要是|假设|建议|考虑|比如|据说|听说)|(?:说|提议|建议|原话|转述|写道|提到)[了过的是]*[：:，,「“\"]"
            + "|[他她]说|(?:说|提议|建议)\\s*(?:把|要|让|请|帮|去|想)|^\\s*[「“\"]|(?:群主|管理员|老板|同事|朋友)(?:说|让|要求|希望|想)");

    public static boolean indirectRemark(String question)
    {
        return question != null && INDIRECT.matcher(question).find();
    }

    public static AiTurnIntent detect(String question)
    {
        String q = question == null ? "" : question.strip();
        // 本轮明确限定了信息来源，材料里的动作动词、费用查询或记忆请求不能升级为实际委托。
        if (AiTurnPlan.restrictedToMaterial(q))
            return new AiTurnIntent(false, false, ANALYSIS.matcher(q).find(),
                    AiTurnPlan.rephrase(q) || FOLLOW_UP.matcher(q).find(), false, true, false);
        if (AiPersonalMemoryService.isSharedCommand(q))
        {
            boolean denied = WITHDRAW.matcher(q).find()
                    || q.matches("(?s).*(先别|别保存|不要记住|不要记了|暂不|仅预览|只问|[?？]).*");
            return new AiTurnIntent(!denied, false, false, false, false, denied, false);
        }
        // 标题、群规和消息正文中的问句或禁止事项不代表用户在否定前面的指令。
        String head = q.split("[：:\\n]", 2)[0];
        String command = ACTION.matcher(head).find() ? head : q;
        if (command.contains("禁言")) command = command.replaceFirst("[，,\\s]*(原因|理由)(?:是)?$", "");
        boolean negated = NEGATED.matcher(command).find() || WITHDRAW.matcher(q).find();
        boolean requested = REQUEST.matcher(command).find();
        boolean consultation = REPORTED.matcher(command).find() || CONSULT.matcher(command).find()
                || (!requested && CAPABILITY_QUESTION.matcher(command).find());
        boolean indirect = indirectRemark(command);
        boolean analysis = indirect || ANALYSIS.matcher(q).find();
        boolean followUp = FOLLOW_UP.matcher(q).find();
        boolean query = QUERY.matcher(q).find();
        boolean data = query || SUBJECT.matcher(q).find() || ((!consultation || analysis) && BUSINESS.matcher(q).find());
        String current = PAST_ACTION.matcher(command).replaceAll(" ");
        boolean action = ACTION.matcher(current).find();
        boolean readOnly = indirect || (!action && !current.equals(command))
                || (READ_ONLY.matcher(current).find() && !THEN_ACT.matcher(current).find());
        boolean write = !negated && !consultation && !readOnly && action
                && (requested || DIRECT_CREATION.matcher(current).find() || !ANALYSIS.matcher(command).find());
        boolean fallback = !write && !negated && !consultation && !analysis && !readOnly && !q.isBlank()
                && !GREETING.matcher(q).matches() && (followUp || !query || requested);
        return new AiTurnIntent(write, data, analysis, followUp, consultation, negated, fallback);
    }

    /** 分类器只改变读数、追问、分析预算和操作降级，不能把转述或缺少委托的请求升级为直接写。 */
    public AiTurnIntent refine(boolean requestsWrite, boolean needsLookup, boolean analyze, boolean related, boolean clarify)
    {
        return new AiTurnIntent(write && requestsWrite && !consultation && !negated && !clarify,
                needsLookup && !clarify, analyze, followUp || related, consultation, negated, false);
    }

    /** 问候和限定材料无需路由，其余交给模型判断，包括看似简单却可能跨多个来源的查询。 */
    public boolean shouldInterpret(String question, boolean hasHistory)
    {
        return question != null && !question.isBlank() && !GREETING.matcher(question.strip()).matches()
                && !AiTurnPlan.restrictedToMaterial(question);
    }

    /** 即使兜底服务不可用，保留本地识别出的读取意图。 */
    public AiTurnIntent resolve(AiIntentFallbackService.Result fallback)
    {
        if (!needsFallback || fallback == null || fallback.failed()) return this;
        return new AiTurnIntent(fallback.write(), data || fallback.data(), analysis, followUp, consultation, negated, false);
    }
}
