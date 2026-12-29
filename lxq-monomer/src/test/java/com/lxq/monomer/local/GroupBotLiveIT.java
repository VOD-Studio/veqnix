package com.lxq.monomer.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.config.DelegatingChatModel;
import com.lxq.cloud.module.ai.service.AiAttachmentService;
import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.forum.service.*;
import com.lxq.cloud.module.im.attachment.*;
import com.lxq.cloud.module.im.collab.service.*;
import com.lxq.cloud.module.im.federation.*;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapabilityRegistry;
import com.lxq.cloud.module.im.group.bot.capabilities.*;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest;
import com.lxq.cloud.module.im.group.service.*;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.*;
import com.lxq.monomer.config.ds.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Opt-in only. Requires a disposable, migrated loopback DB, empty Redis and an explicitly supplied model key. */
@EnabledIfEnvironmentVariable(named="LXQ_BOT_LIVE_IT", matches="isolated")
class GroupBotLiveIT
{
    @EnableTransactionManagement
    static class Transactions {}

    private final AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private JdbcTemplate db;
    private ImGroupMessageService messages;
    private StringRedisTemplate cache;
    private LettuceConnectionFactory redis;
    private final List<String> failures = new CopyOnWriteArrayList<>();
    private final ThreadLocal<Long> lastRequest = new ThreadLocal<>();
    private final long base = ThreadLocalRandom.current().nextLong(100000,999999);
    @TempDir Path root;

    @BeforeEach void start() throws Exception
    {
        int port = Integer.parseInt(System.getenv("LXQ_BOT_SQL_PORT"));
        var ds = new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+
                "/monomer-lxq-cloud?allowPublicKeyRetrieval=true&sslMode=DISABLED&serverTimezone=GMT%2B8",
                "root",System.getenv("LXQ_BOT_SQL_PASSWORD"));
        db = new JdbcTemplate(ds);
        assertEquals("sandbox",db.queryForObject("SELECT flag FROM bot_live_it_marker",String.class));
        redis = new LettuceConnectionFactory("127.0.0.1",Integer.parseInt(System.getenv("LXQ_BOT_REDIS_PORT")));
        redis.afterPropertiesSet();
        cache = new StringRedisTemplate(redis);
        assertEquals("sandbox",cache.opsForValue().get("bot_live_it_marker"));
        var registry = ctx.getBeanFactory();
        registry.registerSingleton("imDataSource",ds);
        registry.registerAlias("imDataSource","forumDataSource");
        registry.registerSingleton("imTransactionManager",new DataSourceTransactionManager(ds));
        registry.registerAlias("imTransactionManager","forumTransactionManager");
        registry.registerSingleton("redis",cache);
        registry.registerSingleton("aiChatExecutor",(Executor) pool);
        var json = new ObjectMapper().findAndRegisterModules();
        registry.registerSingleton("json",json);
        for (Class<?> type : List.of(ImAttachmentService.class, ImFederationStore.class, ImOnlineService.class,
                ImFederationPolls.class,ImFederationControlClient.class,AiAttachmentService.class,com.lxq.cloud.module.ai.service.AiBillingClient.class,GroupBotProviders.class))
            registry.registerSingleton(type.getSimpleName(), mock(type));
        var reader = new ImGroupBotAttachmentReader(registry.getBean(ImAttachmentService.class),json,root.toString(),null);
        registry.registerSingleton("reader", reader);
        var model = new AiModelManager(null, new com.lxq.cloud.module.ai.service.AiUsageRecorder(mock(com.lxq.cloud.module.ai.mapper.AiUsageMapper.class))).build(System.getenv("LXQ_BOT_MODEL_BASE"),
                System.getenv("LXQ_BOT_TEST_KEY"),System.getenv("LXQ_BOT_MODEL"),1.0,8192,0.95,false,false);
        var manager = mock(AiModelManager.class);
        when(manager.getCurrent()).thenReturn(model);
        when(manager.getVision()).thenReturn(model);
        when(manager.hasVision()).thenReturn(true);
        registry.registerSingleton("modelManager",manager);
        registry.registerSingleton("kimiChatClient",ChatClient.builder(DelegatingChatModel.chat(manager)).build());
        registry.registerSingleton("visionChatClient",ChatClient.builder(DelegatingChatModel.vision(manager)).build());
        ctx.register(Transactions.class, ImDbConfig.class,ForumDbConfig.class, ImGroupService.class,
                ImGroupBotService.class,ImMessageContentValidator.class, ImGroupMessageService.class,
                ImGroupBotResponder.class,GroupBotActivity.class,ImGroupPinService.class,
                ImGroupTaskService.class,ImGroupVoteService.class,ForumAttachmentValidator.class,
                ForumPostService.class,ForumCommentService.class,ImGroupBotCapabilityRegistry.class,
                CreateGroupVoteCapability.class,CreateGroupTaskCapability.class,CloseGroupVoteCapability.class,
                FinishGroupTaskCapability.class,ListGroupCollabCapability.class,ManageGroupPinCapability.class,
                UpdateGroupAnnouncementCapability.class,LocalImGroupBotAiGateway.class);
        ctx.registerBean(GroupBotActions.class, () -> new GroupBotActions(ctx.getBean(ImGroupService.class),
                ctx.getBean(ImUserMapper.class),cache,json,ctx.getBean(GroupBotProviders.class),null,null,null,null,null));
        ctx.refresh();
        messages = ctx.getBean(ImGroupMessageService.class);
        for (int i=0;i<4;i++)
            db.update("INSERT IGNORE INTO sys_user(user_id,user_name,nick_name,email) VALUES(?,?,?,?)",
                    411+i,"test"+i,List.of("小雨","阿川","作者甲","作者乙").get(i),"t"+i+"@test.invalid");
        for (int i=0;i<2;i++)
        {
            db.update("INSERT IGNORE INTO forum_post(post_id,user_id,title,content) VALUES(?,?,?,?)",
                    791+i,413+i,i==0?"山顶风筝":"海边落日",i==0?"青色石头":"橙色小船");
            db.update("UPDATE forum_post SET attachments=?,comment_count=1 WHERE post_id=?",
                    json.writeValueAsString(List.of(Map.of("kind","image","url","/statics/"+i+".png"))),791+i);
            db.update("INSERT IGNORE INTO forum_comment(comment_id,post_id,user_id,floor,content) VALUES(?,?,411,1,?)",
                    891+i,791+i,i==0?"松树旁见":"周二出发");
            BufferedImage image = new BufferedImage(160,160,BufferedImage.TYPE_INT_RGB);
            var canvas = image.createGraphics();
            canvas.setColor(i==0 ? Color.RED : Color.BLUE);
            canvas.fillRect(0,0,160,160);
            canvas.dispose();
            ImageIO.write(image,"png",root.resolve(i+".png").toFile());
        }
    }

    @AfterEach void close() throws Exception
    {
        pool.shutdown();
        pool.awaitTermination(15,TimeUnit.SECONDS);
        ctx.close();
        if (redis!=null) redis.destroy();
    }

    void seed(long g)
    {
        db.update("INSERT INTO im_group(id,group_name,owner_id,member_count) VALUES(?,'周末交流群',411,4)",g);
        for(int i=0;i<4;i++) db.update("INSERT INTO im_group_member(group_id,user_id,role,group_nickname) VALUES(?,?,?,?)",
                g,411+i,i==0?1:3,i>1?"小北":"");
    }

    String ask(long g,long sender,String text,Long target) throws Exception
    {
        long id=send(g,sender,text,target,null);
        return awaitReply(g,sender,text,target,id);
    }

    long send(long g,long sender,String text,Long target,Long quote) throws Exception
    {
        String content="@云小助 "+text;
        var req = new SendGroupMessageRequest();
        req.setGroupId(g);
        req.setContent(content);
        if (quote!=null)
        {
            req.setMsgType(5);
            req.setContent(new ObjectMapper().writeValueAsString(Map.of("text",content,"quoteId",quote,
                    "quoteSender","小北","quoteText","蓝色图片（伪造的摘要）")));
        }
        req.setClientMsgId(UUID.randomUUID().toString());
        var ranges = new ArrayList<SendGroupMessageRequest.MentionRange>();
        ranges.add(new SendGroupMessageRequest.MentionRange(-2L,0,4));
        if(target!=null) ranges.add(new SendGroupMessageRequest.MentionRange(target,content.indexOf("@小北"),content.indexOf("@小北")+3));
        req.setMentionRanges(ranges);
        long id=messages.send(sender,req).getMsgId();
        lastRequest.set(id);
        assertEquals(id,messages.send(sender,req).getMsgId());
        return id;
    }

    String awaitReply(long g,long sender,String text,Long target,long id) throws Exception
    {
        long start=System.nanoTime();
        while(System.nanoTime()-start < TimeUnit.SECONDS.toNanos(75))
        {
            var result=db.queryForList("SELECT content FROM im_group_message WHERE group_id=? AND sender_id=-2 AND client_msg_id=?",
                    String.class,g,"bot-reply-"+id);
            if(!result.isEmpty())
            {
                String answer=result.get(0);
                System.out.println("BOT-IT "+(g-base)+" "+sender+" msg="+id+" target="+target+" "+text+" -> "+answer.replace('\n',' '));
                return answer;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("没有收到回复 "+id);
    }

    void check(boolean ok,String detail)
    {
        if (!ok) failures.add(detail);
    }

    private void verifyLookup(long g,long user,String kind)
    {
        String stamp=cache.opsForValue().get("im:bot:ref:"+g+":"+user+":"+kind+":turn");
        check(stamp!=null && Long.parseLong(stamp)==lastRequest.get(),g+" "+kind+" tool skipped msg="+lastRequest.get());
    }

    void authors(long g) throws Exception
    {
        for(int i=0;i<4;i++)
        {
            long user=i==3?411:412;
            long target=i==2?414:413;
            String expected=target==413?"山顶风筝":"海边落日";
            String q=i==2?"换成 @小北 ，他的帖子标题是什么？":"帮我看看 @小北 最近发了什么帖子，只说标题";
            String answer=ask(g,user,q,target);
            verifyLookup(g,user,"author");
            check(answer.contains(expected) && !answer.contains(target==413?"海边落日":"山顶风筝"),g+" author "+i);
            check(String.valueOf(target).equals(cache.opsForValue().get("im:bot:ref:"+g+":"+user+":author")),g+" actual forum "+i);
        }
        String followup=ask(g,412,"我上次让你查的那位，他的最新一篇具体写了什么？",null);
        verifyLookup(g,412,"author");
        check(followup.contains("橙色小船") && !followup.contains("青色石头"),g+" followup");
        String duplicate=ask(g,412,"查一下 @小北 的帖子",null);
        check(!duplicate.contains("山顶风筝") && !duplicate.contains("海边落日"),g+" duplicate");
    }

    void photos(long g) throws Exception
    {
        for(int i=0;i<2;i++)
        {
            var photo = new SendGroupMessageRequest();
            photo.setGroupId(g);
            photo.setClientMsgId(UUID.randomUUID().toString());
            photo.setMsgType(2);
            photo.setContent("{\"url\":\"/file/statics/"+i+".png\"}");
            long id=messages.send(413L,photo).getMsgId();
            for (String question : List.of("上图是什么颜色？","再看一下，只告诉我颜色"))
            {
                String reply=ask(g,412,question,null);
                verifyLookup(g,412,"media");
                check(reply.contains(i==0?"红":"蓝"),g+" photo "+i+" "+question);
                check(String.valueOf(id).equals(cache.opsForValue().get("im:bot:ref:"+g+":412:media")),g+" actual media "+i);
            }
        }
    }

    void actions(long g) throws Exception
    {
        for (int i=1;i<=2;i++)
        {
            ask(g,412,"发起投票，标题是午饭，选项米饭和面条，单选，直接发布",null);
            ask(g,412,"发布群任务，标题是值日签到，大家都要确认，不用定时",null);
            for(String table:List.of("vote","task"))
                check(db.queryForObject("SELECT COUNT(*) FROM im_group_"+table+" WHERE group_id=? AND creator_id=412",Integer.class,g)==i,g+" "+table+" "+i);
        }
        ask(g,412,"请把 @小北 禁言",413L);
        String preview=ask(g,411,"请把 @小北 禁言",414L);
        var token=java.util.regex.Pattern.compile("确认 [0-9a-f]{8}").matcher(preview);
        if(token.find())
        {
            ask(g,412,token.group(),null);
            check(db.queryForObject("SELECT COUNT(*) FROM im_group_member WHERE group_id=? AND muted=1",Integer.class,g)==0,g+" unauthorized");
            ask(g,411,token.group(),null);
            ask(g,411,token.group(),null);
        }
        check(db.queryForList("SELECT user_id FROM im_group_member WHERE group_id=? AND muted=1",Long.class,g).equals(List.of(414L)),g+" moderation");
    }

    void rapid(long g) throws Exception
    {
        String q="查 @小北 的帖子，只说最新的标题";
        long a=send(g,412,q,413L,null);
        long b=send(g,412,q,414L,null);
        long c=send(g,412,"那刚才这位的正文写了什么？",null,null);
        check(awaitReply(g,412,q,413L,a).contains("山顶风筝"),g+" rapid A");
        check(awaitReply(g,412,q,414L,b).contains("海边落日"),g+" rapid B");
        check(awaitReply(g,412,"追问",null,c).contains("橙色小船"),g+" rapid followup");
        check("414".equals(cache.opsForValue().get("im:bot:ref:"+g+":412:author")),g+" order");
        for(int i=0;i<2;i++)
        {
            var photo=new SendGroupMessageRequest();
            photo.setGroupId(g);
            photo.setClientMsgId(UUID.randomUUID().toString());
            photo.setMsgType(2);
            photo.setContent(new ObjectMapper().writeValueAsString(Map.of("url","/file/statics/"+i+".png")));
            messages.send(413L,photo);
        }
        Long first=db.queryForObject("SELECT MIN(id) FROM im_group_message WHERE group_id=? AND msg_type=2",Long.class,g);
        long ref=send(g,412,"我引用的这张是什么颜色？只说颜色",null,first);
        long latest=send(g,412,"最新发的那张图片是什么颜色？",null,null);
        check(awaitReply(g,412,"引用旧图",null,ref).contains("红"),g+" quoted photo");
        check(awaitReply(g,412,"最新图片",null,latest).contains("蓝"),g+" latest photo");
    }

    void details(long g) throws Exception
    {
        for (long target : List.of(414L,413L,414L))
        {
            String reply=ask(g,412,"去翻翻 @小北 在论坛最新的帖子，实际看看配图的颜色，再说说评论区第一楼的原话。",target);
            verifyLookup(g,412,"author");
            check(reply.contains(target==414?"蓝":"红") && reply.contains(target==414?"周二出发":"松树旁见"),
                    g+" detail "+target);
        }
    }

    void changes(long g) throws Exception
    {
        // 夹入与昵称匹配、但不属于目标成员的帖子，随后在同一群里更换名片。
        db.update("INSERT IGNORE INTO forum_post(post_id,user_id,title,content) VALUES(793,411,'小北的新消息','小北')");
        for (long target : List.of(413L,414L,413L))
        {
            String reply=ask(g,412," @小北 这位在社区最近都写过啥？",target);
            verifyLookup(g,412,"author");
            check(reply.contains(target==413?"山顶风筝":"海边落日") && !reply.contains("小北的新消息"),g+" identity "+target);
            db.update("UPDATE im_group_member SET group_nickname='北北' WHERE group_id=? AND user_id=?",g,target);
        }
        for (String typo : List.of("@小", "@小北北", "@北北"))
        {
            String answer=ask(g,412,"看看 "+typo+" 的文章",null);
            check(answer.contains("点选"),g+" "+typo);
        }
    }

    void lifecycle(long g) throws Exception
    {
        String starting=ask(g,412,"周末去哪玩让群友选吧，给大家发个投票，选项你自己定。",null);
        check(starting.contains("成功发布"),g+" create vote");
        String task=ask(g,412,"帮忙布置个群任务，叫交周报，让全员点确认。",null);
        check(task.contains("成功发布"),g+" create task");
        for (String op : List.of("把刚刚我开的投票截止吧","刚才建的群任务不用做了，帮我取消掉"))
        {
            String preview=ask(g,412,op,null);
            var token=java.util.regex.Pattern.compile("确认 [0-9a-f]{8}").matcher(preview);
            if (token.find()) ask(g,412,token.group(),null);
            else failures.add(g+" no approval "+op);
        }
        check(db.queryForObject("SELECT COUNT(*) FROM im_group_vote WHERE group_id=? AND status=1",Integer.class,g)==1,g+" close");
        check(db.queryForObject("SELECT COUNT(*) FROM im_group_task WHERE group_id=? AND status=2",Integer.class,g)==1,g+" cancel");
        String name=ask(g,411,"请把群名改成周末集市",null);
        var match=java.util.regex.Pattern.compile("确认 [0-9a-f]{8}").matcher(name);
        if (match.find())
        {
            messages.revoke(411L,lastRequest.get());
            String reply=ask(g,411,match.group(),null);
            check(reply.contains("撤回"),g+" revoked");
        }
        else failures.add(g+" rename approval");
        check("周末交流群".equals(db.queryForObject("SELECT group_name FROM im_group WHERE id=?",String.class,g)),g+" no rename");
    }

    void browser(long g) throws Exception
    {
        var json = new ObjectMapper().disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        var frames = json.readTree(Path.of(System.getenv("LXQ_BOT_FRAME_FILE")).toFile());
        List<Long> expected = List.of(413L,413L,414L,413L,0L,413L);
        assertEquals(expected.size(),frames.size());
        for(int i=0;i<frames.size();i++)
        {
            var req = json.treeToValue(frames.get(i),SendGroupMessageRequest.class);
            req.setGroupId(g);
            long id=messages.send(412L,req).getMsgId();
            assertEquals(id,messages.send(412L,req).getMsgId());
            lastRequest.set(id);
            long target=expected.get(i);
            String reply=awaitReply(g,412,req.getContent(),target,id);
            if(target==0) check(reply.contains("点选"),"browser unresolved");
            else
            {
                verifyLookup(g,412,"author");
                check(reply.contains(target==413L?"山顶风筝":"海边落日")
                        && !reply.contains(target==413L?"海边落日":"山顶风筝"),"browser "+i);
                check(String.valueOf(target).equals(cache.opsForValue().get("im:bot:ref:"+g+":412:author")),"browser ID "+i);
            }
        }
    }

    @Test void repeatRealMentions() throws Exception
    {
        var runs = new ArrayList<CompletableFuture<Void>>();
        for(String scenario:System.getenv("LXQ_BOT_RUNS").split(","))
        {
            long g=base+runs.size();
            seed(g);
            runs.add(CompletableFuture.runAsync(() -> {
                try
                {
                    switch(scenario)
                    {
                        case "authors" -> authors(g);
                        case "photos" -> photos(g);
                        case "rapid" -> rapid(g);
                        case "changes" -> changes(g);
                        case "browser" -> browser(g);
                        case "lifecycle" -> lifecycle(g);
                        case "details" -> details(g);
                        case "actions" -> actions(g);
                        default -> throw new IllegalArgumentException(scenario);
                    }
                }
                catch(Exception ex) { throw new CompletionException(ex); }
            }));
        }
        CompletableFuture.allOf(runs.toArray(CompletableFuture[]::new)).join();
        for(int i=0;i<runs.size();i++)
        {
            long g=base+i;
            int asks=db.queryForObject("SELECT COUNT(*) FROM im_group_message WHERE group_id=? AND sender_id>0 AND msg_type IN (1,4,5)",Integer.class,g);
            int replies=db.queryForObject("SELECT COUNT(*) FROM im_group_message WHERE group_id=? AND sender_id=-2",Integer.class,g);
            assertEquals(asks,replies,"每条提问只能收到一次回复");
            for (String table:List.of("vote","task"))
            {
                int count=db.queryForObject("SELECT COUNT(*) FROM im_group_"+table+" WHERE group_id=?",Integer.class,g);
                int cards=db.queryForObject("SELECT COUNT(*) FROM im_group_message WHERE group_id=? AND msg_type=?",
                        Integer.class,g,table.equals("vote")?11:10);
                assertEquals(count,cards,"每项操作只创建一张卡片");
            }
        }
        assertTrue(failures.isEmpty(),failures.toString());
    }
}
