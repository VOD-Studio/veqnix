package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.config.AiProperties;

import java.util.Set;
import java.util.regex.Pattern;

/** 两个入口共用的决策规则。深度只控制证据和复查预算，绝不授予操作权限。 */
public record AiTurnPlan(Depth depth, int limit, int evidenceChars, boolean verify, boolean taskAnalysis, Focus focus)
{
    public enum Depth { QUICK, NORMAL, DEEP, COMPLEX }

    public enum Focus { GENERAL, TASK, BOT_SETTINGS, CONVERSATION, PROVIDED, VOTE_HELP, CLARIFY }
    private static final Pattern VOTE_HELP = Pattern.compile(
            "(?:怎么|如何|怎样).{0,8}(?:发起|发|创建|新建|建).{0,5}投票|投票.{0,5}(?:怎么|如何|怎样)(?:发起|发|创建|新建|建)");
    static final Pattern PROVIDED = Pattern.compile(
            "(?:只|仅)(?:根据|基于|用|看|按)(?:以下|下列|下面|上面|这些|这组|我给|我提供|我贴|题中|题面)|(?:不要|无需|别)(?:查系统|调用工具|查后台|查库)");
    private static final Pattern REPHRASE = Pattern.compile(
            "^(?:(?:上次|之前|刚才)(?:回答)?太(?:简短|详细|长|短)了?[，,。 ]*)?(?:请|再|这次|那|能不能|麻烦|刚才的回答|刚才说的|上面那段|把上面那段|把刚才的回答|给我|换个方式|[,， ]){0,8}"
            + "(?:详细展开|展开说|展开讲|详细点|简短点|太长了|说重点|精简一下|说人话|说得简单|压缩成|缩短到|换句话说|换个说法)");
    private static final Pattern BOT_SETTINGS = Pattern.compile("机器人.{0,20}(?:昵称|名字|名称|改名|开启|关闭|改成|启用|停用|设置)|(?:关闭|启用|开[启关]|关掉|停用|设置|改名).{0,15}机器人");
    private static final Pattern OTHER_SOURCE = Pattern.compile("简历|帖子|论坛|岗位|邮件|私信|网页|联网|图片|附件|投递|歌曲|文件|知识库|新闻|天气");
    private static final Pattern COMPLEX = Pattern.compile(
            "综合|深入|深度|根因|复盘|交叉|多角度|结合.{0,24}(?:对比|分析|判断|讨论|记录|评论)|先.{2,50}再.{2,}|原因.{0,24}(建议|怎么|方案|解决)");
    private static final Pattern WHY = Pattern.compile(
            "为什么|为啥|怎么回事|怎么还|卡在|卡哪|瓶颈|背后|言外|潜台词|讽刺|阴阳|反话|意味着|到底|看法|靠谱不|是不是|排查|怎么选|利弊|有必要|该不该");
    private static final Pattern TASK = Pattern.compile("任务|确认.{0,10}(没|完|还)|清单|卡在哪|交不了|进度|催谁|谁还没");

    public static boolean restrictedToMaterial(String question)
    {
        return question != null && (PROVIDED.matcher(question).find() || rephrase(question));
    }

    static boolean rephrase(String question)
    {
        return REPHRASE.matcher(question).find()
                && !question.matches("(?s).*(?:最新|重新查|查一下|查下|再查|查群|搜索|联网|帮我发|然后发|再发给|现在谁|当前进度).*");
    }

    public static boolean onlyCurrentMaterial(String question)
    {
        return restrictedToMaterial(question) && question.matches("(?s).*(?:只|仅)(?:根据|基于|用|看|按)(?:以下|下面|下列|题面|题中).*");
    }

    public static AiTurnPlan forQuestion(String question, AiTurnIntent intent, AiProperties.Investigation config)
    {
        return forQuestion(question, intent, config, AiIntentFallbackService.Result.unavailable());
    }

    public static AiTurnPlan forQuestion(String question, AiTurnIntent intent, AiProperties.Investigation config,
                                         AiIntentFallbackService.Result semantic)
    {
        return plan(question, intent, config, semantic.work(), semantic.failed() ? null
                : semantic.clarify() ? Focus.CLARIFY : semantic.focus(), semantic.analysis());
    }

    public static AiTurnPlan forGroup(String question, AiTurnIntent intent, AiProperties.Investigation config, AiAgentPlan work)
    {
        return forGroup(question, intent, config, work, null);
    }

    public static AiTurnPlan forGroup(String question, AiTurnIntent intent, AiProperties.Investigation config,
                                      AiAgentPlan work, Focus focus)
    {
        return plan(question, intent, config, work, focus, intent.analysis());
    }

    private static AiTurnPlan plan(String question, AiTurnIntent intent, AiProperties.Investigation config,
                                   AiAgentPlan work, Focus selected, boolean analysis)
    {
        // 有语义结果时按模型判断和分解的步骤分配预算。分类服务不可用时才回退到文字线索。
        boolean complexRequest = selected == null && COMPLEX.matcher(question).find();
        boolean analyze = selected == null ? complexRequest || intent.analysis() || WHY.matcher(question).find() : analysis;
        Depth depth = complexRequest || work.steps().size() >= 4 ? Depth.COMPLEX : analyze || work.multiStep() ? Depth.DEEP
                : intent.write() || intent.data() || intent.followUp() || intent.consultation() ? Depth.NORMAL : Depth.QUICK;
        int limit = switch (depth)
        {
            case QUICK, NORMAL -> config.getNormalTools();
            case DEEP -> config.getDeepTools();
            case COMPLEX -> config.getComplexTools();
        };
        Focus focus = Focus.GENERAL;
        if (selected == null && !OTHER_SOURCE.matcher(question).find())
        {
            if (intent.consultation() && !intent.write() && VOTE_HELP.matcher(question).find()
                    && !question.matches("(?s).*(?:查|历史|当前|上次|最近|结果|权限|失败|任务|统计).*")) focus = Focus.VOTE_HELP;
            else if (BOT_SETTINGS.matcher(question).find() && !TASK.matcher(question).find()) focus = Focus.BOT_SETTINGS;
            else if (!intent.write() && TASK.matcher(question).find() && (question.contains("群") || question.contains("任务")
                    || (intent.followUp() && question.contains("清单")))) focus = Focus.TASK;
        }
        if (selected != null) focus = selected;
        if (!intent.write() && !intent.data() && focus == Focus.GENERAL &&
                (work.dialogue().tone() == AiDialogueFocus.Tone.VENT || work.dialogue().tone() == AiDialogueFocus.Tone.IRONY
                        || selected == null && AiTurnIntent.indirectRemark(question))) focus = Focus.CONVERSATION;
        // 模型的主题不能将针对群机器人的修改跨域到个人资料，也不能据讨论开启写权限。
        if (intent.write())
        {
            boolean scoped = BOT_SETTINGS.matcher(question).find() && !TASK.matcher(question).find()
                    && !OTHER_SOURCE.matcher(question).find();
            focus = scoped || focus == Focus.BOT_SETTINGS ? Focus.BOT_SETTINGS : Focus.GENERAL;
        }
        // 已选通用用法时只采用内置说明。分类不可用时若仍有业务数据需求，保留查询能力。
        if (selected == null && intent.data() && focus == Focus.VOTE_HELP) focus = Focus.GENERAL;
        boolean diagnoseTask = analyze && focus == Focus.TASK && (selected == null || intent.data());
        if (!intent.write() && restrictedToMaterial(question)) focus = Focus.PROVIDED;
        return new AiTurnPlan(depth, Math.max(1, Math.min(16, limit)),
                Math.max(2000, Math.min(48000, config.getEvidenceChars())), config.isVerify(),
                diagnoseTask, focus);
    }

    // 同一次查证可以涉及群设置、讨论、附件和公开资料。跨来源不扩展至账号资料、私信、外部网络或 SQL。
    private static final Set<String> RELATED_READS = Set.of(
            "list_my_groups", "get_group_bot", "list_group_collab", "get_group_task_detail",
            "read_group_messages", "search_group_messages", "get_recent_group_messages", "earlier_group_messages",
            "get_group_overview", "inspect_group_attachment", "search_platform_knowledge", "searchKnowledge",
            "searchForumPosts", "getForumPostDetail", "getPublicInfo", "list_open_job_positions",
            "search_public_forum", "public_post_detail", "list_public_jobs");

    /** 只扩展两个业务主题的只读来源。写入沿用独立的作用域限制。 */
    public boolean acceptsRead(String name)
    {
        return accepts(name) || (focus == Focus.TASK || focus == Focus.BOT_SETTINGS) && RELATED_READS.contains(name);
    }

    public boolean accepts(String name)
    {
        return switch (focus)
        {
            case GENERAL -> true;
            case CONVERSATION, PROVIDED, VOTE_HELP, CLARIFY -> false;
            case TASK -> Set.of("list_my_groups", "list_group_collab", "get_group_task_detail",
                    "read_group_messages", "search_group_messages", "get_recent_group_messages",
                    "earlier_group_messages", "get_group_overview").contains(name);
            case BOT_SETTINGS -> Set.of("list_my_groups", "get_group_bot", "update_group_bot",
                    "get_group_overview", "search_platform_knowledge", "searchKnowledge").contains(name);
        };
    }

    public boolean deep() { return depth == Depth.DEEP || depth == Depth.COMPLEX; }

    public boolean allowsTools() { return focus == Focus.GENERAL || focus == Focus.TASK || focus == Focus.BOT_SETTINGS; }

    public String guidance()
    {
        String base = """
                先判断用户在咨询、要求操作、补充条件，还是希望解决一个问题。优先使用用户最近的更正。
                对照当前点名、引用及同话题原话，分清提问者、转述者、原说话人和被评价者。插话不改变原话归属；不同群、同名或相似称呼不能合并。
                问某人如何看待他人观点时，只说明那个人表达过的态度，别代入你自己的判断。分清提议、反话和委托。人或事有多个解释且会改变答案时，用一句话给出有依据的候选让用户选，不擅自归人。
                操作和实时数据以服务端本轮回执为准。没有调用、暂不可用、没有查到、缺参数、无权限、待确认和已执行须明确区分。
                不要模拟工具或展示内部推演。用公开称呼和标题指代，省略内部编号、字段名和工具名。逐项覆盖用户所问，不把多项核对改为单项诊断。只问名称和人员就只给这些字段，不附加进度说明。前后数据不同时说明变化，不能无依据地认定此前说错了。
                先给判断，理由只保留改变判断的部分。用户限定了长度、条数或字段就严格遵守，简单追问不重复上一轮的完整分析。
                """;
        if (focus == Focus.CLARIFY)
            return base + "此轮指代无法唯一确定，先用一句话问清关键的人或事。能找到候选时用各自说法区分，不代答、不执行。";
        if (focus == Focus.CONVERSATION)
            return base + "结合对话理解反话和潜台词，先回应眼前的事。对方只是倾诉时不必给方案，需要建议时给一条可行做法。"
                    + "不编造前情，不评价语气，不替人定义情绪或承诺做事。";
        if (focus == Focus.VOTE_HELP)
            return base + "只讲发起群投票的方法，给一个能直接照说的例子。群协作开启时在群里 @机器人，写标题和 2 到 10 个选项，默认单选，可指定多选。务必说明截止时间可选，不填时由发起人手动截止。不查询或推断现有投票，本轮不执行。";
        if (focus == Focus.PROVIDED) base += "只按用户给定的材料分析，指出可验证的结论与材料的局限，不声称查询过外部数据。\n";
        if (focus == Focus.BOT_SETTINGS) base += "涉及群机器人的昵称或开关。实际操作先核实所属群和该群机器人配置。不得改账号昵称或个人群昵称。"
                + "只咨询时说明有权限的成员可在群管理 → 群机器人编辑昵称并保存，开关单独设置；不做任何修改，未核实权限时不要断言用户有权操作。\n";
        if (focus == Focus.TASK) base += "按用户点名的群和任务查清单与相关讨论，用户还需要其他资料时按需结合其他来源，使用任务标题和姓名，勿显示 taskId、groupId 等内部编号。"
                + "逐项确认是否覆盖本轮所问。两次查询得到相同记录时停止翻查，明确缺少的证据。不得从勾选状态推定系统交付规则。\n";
        if (!deep()) return base;
        return base + """
                先核实问题前提，找出用户真正要判断或改善的事。需要实时证据时先定位对象，再按需查详情、相关讨论、时间范围或对照数据。
                判断最可能的原因前检查替代解释和反例。明确区分已核实事实、推测及缺口，证据不足就给出可验证的下一步，避免归咎个人。
                """
                + (taskAnalysis ? "判断卡点时查任务清单、负责人和相关讨论。用两三句话分别说明记录、可能的解释和最值得核实的一步。"
                + "成员确认只表示收到。对应的事项写明‘未勾选’，不要只给计数，不能据此说实际没做、验收未通过或进度是否落后。"
                + "旧发言只说明当时情况，除非有更新证据，否则要核实现在是否仍然如此。不要重复列出相同信息。\n" : "")
                + (depth == Depth.COMPLEX ? "拆分各项诉求，逐项检查是否回答，比较方案的代价与收益，优先给出最有用的一步。\n" : "");
    }
}
