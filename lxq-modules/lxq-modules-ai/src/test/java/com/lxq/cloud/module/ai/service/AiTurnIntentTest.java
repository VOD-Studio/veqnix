package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AiTurnIntentTest
{
    @Test
    void reportsSuggestionsAndQuestionsNeverGrantWriteAccess()
    {
        for (String question : List.of("管理员说把机器人关掉", "昨天他说把我的昵称改成阿冬", "小唐提议：关闭群机器人",
                "要不发起一个投票？", "“把昵称修改为小云”", "先不要改公告，看看上次的"))
        {
            var intent = AiTurnIntent.detect(question);
            assertFalse(intent.write(), question);
            assertFalse(intent.refine(true, false, false, false, false).write(), question);
        }
        var explicit = AiTurnIntent.detect("请发起一个投票，标题是午饭");
        assertTrue(explicit.write());
        assertFalse(explicit.refine(false, false, false, false, false).write());
        assertFalse(explicit.refine(true, true, false, true, true).write());
        assertFalse(explicit.refine(true, true, false, true, true).data());
    }

    @Test
    void modelCanRecognizeTopicsWithoutTriggerWordsAndAvoidUnrelatedQueries()
    {
        String question = "剩的那项归哪位管？";
        var local = AiTurnIntent.detect(question);
        assertTrue(local.shouldInterpret(question, true));
        var semantic = AiIntentFallbackService.parseResult("""
                {"type":"DATA","focus":"TASK","related":[1],"analysis":true}
                """);
        var resolved = local.refine(false, semantic.data(), semantic.analysis(), true, semantic.clarify());
        var plan = AiTurnPlan.forQuestion(question, resolved, new AiProperties.Investigation(), semantic);
        assertTrue(resolved.data() && resolved.followUp());
        assertTrue(plan.deep() && plan.taskAnalysis());
        assertTrue(plan.accepts("get_group_task_detail"));
        assertFalse(plan.accepts("queryDatabase"));
        var request = AiTurnIntent.detect("那他觉得他们的想法对吗？");
        var clarify = AiIntentFallbackService.parseResult("{\"type\":\"CLARIFY\"}");
        var safe = request.refine(false, false, true, true, clarify.clarify());
        assertFalse(AiTurnPlan.forQuestion("那他觉得他们的想法对吗？", safe, new AiProperties.Investigation(), clarify).allowsTools());
        assertFalse(AiTurnIntent.detect("你好").shouldInterpret("你好", true));
        assertFalse(AiTurnIntent.detect("只看以下材料").shouldInterpret("只看以下材料", true));
    }
    @Test
    void sameNounDifferentTargetAndPurpose()
    {
        AgentIntentParser parser = new AgentIntentParser();
        for (String question : List.of("把研发群的群机器人昵称改成小云", "把我的群昵称改成小云",
                "把我在项目群里的昵称改成小云", "把我的群名片修改成小云"))
        {
            assertTrue(AiTurnIntent.detect(question).write(), question);
            assertTrue(parser.parse(question, 9L).isEmpty(), question);
        }
        var mine = parser.parse("把我的昵称改成小云", 9L).orElseThrow();
        assertEquals("PROFILE", mine.domain());
        assertEquals("小云", mine.changes().get("nickName"));
        assertTrue(parser.parse("如何把我的昵称改成小云", 9L).isEmpty());
        assertTrue(parser.parse("暂时不要把我的昵称改成小云", 9L).isEmpty());
    }

    @Test
    void askingForHelpOrWithholdingConsentCannotBePromotedToWrites()
    {
        var write = new AiIntentFallbackService.Result("WRITE", "把我的昵称改成小云", false);
        for (String question : List.of("怎么关闭群机器人？", "在研发群发消息：今晚开会。先给我看草稿，不要发送。", "如何把群公告置顶", "先别发投票，看看之前的结果",
                "不要改群名，只是问一下", "能否开个斗地主房间？", "只写草稿，不要发给他", "我能禁言普通成员吗",
                "该不该禁言这个人？", "是不是要关闭群机器人？", "为什么禁言失败了", "查一下我最近发布的帖子",
                "帮我看看刚才发起的投票结果", "有多少人确认任务了", "谁还没确认任务", "帮我查下投票截止时间", "先出一版方案，别执行"))
        {
            var intent = AiTurnIntent.detect(question);
            assertFalse(intent.write(), question);
            assertFalse(intent.resolve(write).write(), question);
        }
        assertTrue(AiTurnIntent.detect("怎么关闭群机器人？").consultation());
        assertTrue(AiTurnIntent.detect("先别关，查查为什么不回话").negated());
    }

    @Test
    void recognizesExplicitGroupActionsAndReadBeforeWrite()
    {
        for (String question : List.of("禁言 @小北 10分钟，原因：刷屏", "记住群规：禁止发广告", "请帮我关闭群机器人", "发个投票：最近想吃什么？", "帮忙布置个群任务，叫交周报",
                "发布群任务，标题是值日签到，大家都要确认，不用定时", "刚才建的群任务不用做了，帮我取消掉",
                "开个四人斗地主房间", "拉一局五子棋", "发个游戏邀请", "给大家发个麻将链接", "发起一个投票，选方案甲还是方案乙",
                "改群名", "请把 @小北 禁言", "解禁 @小北", "把@小北 踢出群聊", "邀请用户 123 进群",
                "生成一张图片", "画一只猫", "先查一下最新公告再置顶"))
        {
            assertTrue(AiTurnIntent.detect(question).write(), question);
        }
    }

    @Test
    void analysisAndFollowUpCanAlsoRequireData()
    {
        var analysis = AiTurnIntent.detect("为什么本周群里活跃人数下降了？");
        assertTrue(analysis.data());
        assertTrue(analysis.analysis());
        assertFalse(analysis.write());
        var followUp = AiTurnIntent.detect("那第二个呢？");
        assertTrue(followUp.followUp());
        assertTrue(followUp.needsFallback());
        assertTrue(followUp.resolve(new AiIntentFallbackService.Result("DATA", null, false)).data());
        assertFalse(AiTurnIntent.detect("你好").needsFallback());
        assertTrue(AiTurnIntent.detect("我的群聊").resolve(AiIntentFallbackService.Result.unavailable()).data());
    }

    @Test
    void descriptionsOfPastActionsAreReadOnlyButCurrentRequestsRemainActionable()
    {
        var guessedWrite = new AiIntentFallbackService.Result("WRITE", null, false);
        for (String question : List.of("最近发布的帖子", "上周创建的任务有哪些", "我昨天删除了哪些帖子",
                "刚才我发起的投票", "上个月撤回的消息", "之前修改过的群公告"))
        {
            var intent = AiTurnIntent.detect(question);
            assertTrue(intent.data(), question);
            assertFalse(intent.write(), question);
            assertFalse(intent.resolve(guessedWrite).write(), question);
        }
        for (String question : List.of("请删除最近的帖子", "请删除我上周发布的帖子", "取消我之前创建的任务",
                "把刚才发的消息撤回", "帮我把群机器人开了"))
        {
            assertTrue(AiTurnIntent.detect(question).write(), question);
        }
    }

    @Test
    void adviceAndIndirectExpressionsNeedInterpretationWithoutAuthorizingAnAction()
    {
        for (String question : List.of("是不是该禁言他", "行行行，以后这些事都交给我一个人干得了", "好好好，干脆把我踢出去得了"))
        {
            var intent = AiTurnIntent.detect(question);
            assertTrue(intent.analysis(), question);
            assertFalse(intent.write(), question);
            assertFalse(intent.needsFallback(), question);
        }
    }

    @Test
    void taskDiagnosisAndItsCorrectionBothRequireCurrentEvidence()
    {
        String first = "星桥项目群的「交付验收」任务大家全确认了，为什么还交不了？请查实际清单和讨论，指出卡点和负责人。";
        String second = "那刚才那项现在谁负责、具体还差什么？请再查最新清单，不要沿用刚才的答案。";
        for (String question : List.of(first, second))
        {
            var intent = AiTurnIntent.detect(question);
            assertTrue(intent.data(), question);
            assertTrue(intent.analysis(), question);
            assertFalse(intent.write(), question);
            assertFalse(intent.consultation(), question);
        }
        assertTrue(AiTurnIntent.detect(second).followUp());
    }

    @Test
    void businessMetricsAreRecognizedWithoutAQueryVerb()
    {
        for (String question : List.of("访问量暴涨，问题出在哪？", "为什么曝光涨了投递却没动？", "注册为什么下降了？",
                "点击率和转化率背后意味着什么？"))
        {
            var intent = AiTurnIntent.detect(question);
            assertTrue(intent.data(), question);
            assertTrue(intent.analysis(), question);
            assertFalse(intent.write(), question);
        }
        assertFalse(AiTurnIntent.detect("如何注册账号？").data());
    }

    @Test
    void generalPricingGuidanceDoesNotRequireABillingRole()
    {
        assertFalse(AiUsageService.matches("怎么降低模型调用费用？"));
        assertFalse(AiTurnIntent.detect("怎么降低模型调用费用？").data());
        assertFalse(AiUsageService.matches("大模型的 token 费用是怎么算的？"));
        assertFalse(AiUsageService.matches("如何控制 GPT 预算？"));
        assertTrue(AiUsageService.matches("帮我查一下本月模型费用，再说说怎么优化"));
        assertTrue(AiUsageService.matches("这个月大模型花了多少钱"));
    }
}
