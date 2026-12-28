package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.im.attachment.*;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.service.*;
import com.lxq.cloud.module.im.group.bot.*;
import com.lxq.cloud.module.im.group.bot.capabilities.*;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.*;
import com.lxq.cloud.module.im.realtime.ImRealtimePublisher;
import com.lxq.cloud.module.im.service.*;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.monomer.config.ds.ImDbConfig;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 两个独立站点的应用/数据库，以适配器消息和本机 HTTP 媒体代理重放联邦事件。 */
@EnabledIfEnvironmentVariable(named="LXQ_BOT_FED_IT", matches="isolated")
class GroupBotFederationIT
{
    @EnableTransactionManagement static class Tx {}
    @TempDir Path root;
    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    final long homeId = ThreadLocalRandom.current().nextLong(1000000,9000000);
    final long shadow = 8000000000000000L + homeId;
    long seq;
    HttpServer proxy;
    Site home, peer;

    class Site implements AutoCloseable
    {
        final AnnotationConfigApplicationContext app = new AnnotationConfigApplicationContext();
        final JdbcTemplate db;
        final String domain;
        final long group;
        final long user;
        final ImFederationStore store;
        final ImFederationAdapterController adapter;
        final ImGroupTaskService tasks;
        final ImGroupMessageService chat;
        final ImGroupPinService pins;
        final ImGroupService groups;
        final ImAttachmentService files;
        final ImGroupBotAiGateway model = mock(ImGroupBotAiGateway.class);

        Site(boolean owner) throws Exception
        {
            domain = owner ? "home.test" : "peer.test";
            group = owner ? homeId : homeId+1;
            user = owner ? homeId : homeId+1;
            String schema = owner ? "monomer-lxq-cloud" : System.getenv().getOrDefault("LXQ_BOT_PEER_SCHEMA","bot_peer");
            int port = Integer.parseInt(System.getenv("LXQ_BOT_SQL_PORT"));
            var ds = new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+"/"+schema+
                    "?allowPublicKeyRetrieval=true&sslMode=DISABLED&serverTimezone=GMT%2B8",
                    "root",System.getenv("LXQ_BOT_SQL_PASSWORD"));
            db = new JdbcTemplate(ds);
            assertEquals("sandbox",db.queryForObject("SELECT flag FROM bot_live_it_marker",String.class));
            var factory = app.getBeanFactory();
            factory.registerSingleton("imDataSource",ds);
            factory.registerSingleton("imTransactionManager",new DataSourceTransactionManager(ds));
            factory.registerSingleton("json",json);
            factory.registerSingleton("model",model);
            for (var type: List.of(ImOnlineService.class,ImFederationControlClient.class,
                    ImFederationPolls.class,ImRealtimePublisher.class,ImGroupVoteService.class))
                factory.registerSingleton(type.getSimpleName(),mock(type));
            app.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "file.path",root.resolve(domain).resolve("public").toString(),
                    "lxq.im.federation.domain",domain,"lxq.im.federation.enabled","true",
                    "lxq.im.federation.control-url","http://127.0.0.1:"+proxy.getAddress().getPort(),
                    "lxq.im.federation.control-secret","example")));
            app.register(Tx.class, ImDbConfig.class,ImGroupService.class,ImGroupBotService.class,
                    ImMessageContentValidator.class,ImGroupMessageService.class,ImGroupPinService.class,
                    ImGroupTaskService.class,ImGroupBotResponder.class,ImGroupBotCapabilityRegistry.class,
                    ImGroupBotAttachmentReader.class,ImBotFederatedMediaReader.class,
                    ImFederationStore.class,ImFederationBotFunctions.class,ImFederationAdapterController.class,
                    ImFederationMedia.class,ImAttachmentService.class,
                    ImFederationPreferenceService.class,ImFederationCollaboration.class,
                    ListGroupCollabCapability.class,CreateGroupTaskCapability.class,FinishGroupTaskCapability.class,
                    UpdateGroupAnnouncementCapability.class,ManageGroupPinCapability.class);
            app.refresh();
            store=app.getBean(ImFederationStore.class);
            adapter=app.getBean(ImFederationAdapterController.class);
            tasks=app.getBean(ImGroupTaskService.class);
            chat=app.getBean(ImGroupMessageService.class);
            pins=app.getBean(ImGroupPinService.class);
            groups=app.getBean(ImGroupService.class);
            files=app.getBean(ImAttachmentService.class);
            db.update("INSERT IGNORE INTO sys_user(user_id,user_name,nick_name,email) VALUES(?,?,?,?)",
                    user,"u"+user,domain,user+"@"+domain);
            db.update("INSERT INTO im_group(id,group_name,owner_id,member_count) VALUES(?,'跨站测试',?,2)",group,owner?user:shadow);
            String remote = owner ? (homeId+1)+"@peer.test" : homeId+"@home.test";
            db.update("INSERT INTO im_federation_shadow_user(user_id,federation_id,display_name) VALUES(?,?,?)",shadow,remote,"对站");
            db.update("INSERT INTO im_group_member(group_id,user_id,role) VALUES(?,?,?),(?,?,?)",
                    group,user,owner?1:3,group,shadow,owner?3:1);
            db.update("INSERT INTO im_federation_room(group_id,federation_room_id,owner_domain,role) VALUES(?,?,'home.test',?)",
                    group,"g"+homeId+"@home.test",owner?"owner":"mirror");
        }

        long send(int type, String body)
        {
            var r = new SendGroupMessageRequest();
            r.setGroupId(group);
            r.setClientMsgId(UUID.randomUUID().toString());
            r.setMsgType(type);
            r.setContent(body);
            return chat.send(user,r).getMsgId();
        }

        com.lxq.cloud.module.im.group.vo.ImGroupMessageVO view(long id)
        {
            var view=com.lxq.cloud.module.im.group.vo.ImGroupMessageVO.from(
                    app.getBean(ImGroupMessageMapper.class).selectById(id));
            store.decorateMessage(view);
            return view;
        }

        long relay(Site dest, String type) throws Exception
        {
            var row = db.queryForMap("SELECT * FROM im_federation_outbox WHERE group_id=? AND event_type=? ORDER BY cursor_id DESC LIMIT 1",group,type);
            var event = json.createObjectNode();
            event.put("seq",++seq).put("federation_id","E"+homeId+"s"+seq+"@"+domain)
                    .put("event_type",type).put("sender_federation_id",user+"@"+domain)
                    .put("fallback_text",row.get("fallback_text").toString());
            ObjectNode data = (ObjectNode)json.readTree(row.get("payload").toString());
            if (type.equals(ImFederationStore.MEDIA))
            {
                ObjectNode item = (ObjectNode)data.path("items").path(0);
                String id = item.path("media_id").asText()+"@"+domain;
                item.put("media_id",id).put("url","/local/v1/media/"+id+"?"+SIGNED);
            }
            event.set("content",data);
            if (row.get("txn_id") != null)
            {
                event.put("txn_id",row.get("txn_id").toString());
                store.ackMessage(group,event);
                store.ackMessage(group,event);
            }
            var result = dest.store.writeMessage(dest.group,event);
            assertEquals(result.get("local_message_id"),dest.store.writeMessage(dest.group,event).get("local_message_id"));
            return Long.parseLong(result.get("local_message_id").toString());
        }

        @Override public void close() { app.close(); }
    }

    /** Kizuna 0.1.4 起，签名地址带有类型和文件名。 */
    private static final String SIGNED="exp=2000000000&sig=abcdefghijklmnopqrstuvw&kind=file&name=%E6%B5%8B%E8%AF%95+%2B1.js";

    @BeforeEach void setup() throws Exception
    {
        proxy=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        proxy.createContext("/local/v1/media/", exchange -> {
            // 边车按原文校验签名参数，转交时改动一个字符都会被拒绝。
            String query=exchange.getRequestURI().getRawQuery();
            if (query!=null && !SIGNED.equals(query))
            {
                exchange.sendResponseHeaders(403,-1);
                exchange.close();
                return;
            }
            String address=exchange.getRequestURI().getPath().substring("/local/v1/media/".length());
            var file=(address.endsWith("@peer.test") ? peer : home).store.downloadMedia(address.split("@")[0]);
            byte[] bytes=file.resource().getContentAsByteArray();
            exchange.getResponseHeaders().set("Content-Type",file.mimeType());
            exchange.sendResponseHeaders(200,bytes.length);
            try (var output=exchange.getResponseBody()) { output.write(bytes); }
        });
        proxy.start();
        home=new Site(true);
        peer=new Site(false);
    }

    @AfterEach void close()
    {
        if (proxy!=null) proxy.stop(0);
        if (home!=null) home.close();
        if (peer!=null) peer.close();
    }

    @Test void directFile() throws Exception
    {
        for (var site : List.of(home,peer))
            site.db.update("UPDATE im_federation_room SET kind='direct' WHERE group_id=?",site.group);
        byte[] data = "export const value = 42".getBytes(StandardCharsets.UTF_8);
        var file = home.files.upload(home.user,new MockMultipartFile("file","测试.js","application/javascript",data));
        home.send(9,json.writeValueAsString(Map.of("attachmentId",file.attachmentId())));
        long id = home.relay(peer,ImFederationStore.MEDIA);
        String body = peer.db.queryForObject("SELECT content FROM im_group_message WHERE id=?",String.class,id);
        String attachment = json.readTree(body).path("attachmentId").asText();
        assertNotEquals(file.attachmentId(),attachment);
        assertArrayEquals(data, peer.files.download(peer.user, attachment).content().getContentAsByteArray());
        assertThrows(ServiceException.class, () -> peer.files.download(home.user, attachment));
    }

    @Test void rejectedMessageAndMovedOwner() throws Exception
    {
        long id=peer.send(1,"太长的消息");
        String txn=peer.db.queryForObject("SELECT txn_id FROM im_federation_message WHERE message_id=?",String.class,id);
        var body=json.createObjectNode().put("txn_id",txn).put("code","CONTENT_TOO_LARGE").put("message","too large");
        assertEquals("pending",peer.view(id).getFederationStatus());
        peer.store.rejectMessage(peer.group,body);
        peer.store.rejectMessage(peer.group,body);
        assertEquals("rejected",peer.view(id).getFederationStatus());
        // 编辑、撤回等事件的事务没有对应消息，同样按已处理返回。
        peer.store.rejectMessage(peer.group,body.deepCopy().put("txn_id","lxq-redact-1"));
        // 已确认的消息不会因为迟到的拒绝变成失败。
        long confirmed=peer.send(1,"正常消息");
        peer.relay(home,ImFederationStore.TEXT);
        String confirmedTxn=peer.db.queryForObject("SELECT txn_id FROM im_federation_message WHERE message_id=?",String.class,confirmed);
        peer.store.rejectMessage(peer.group,body.deepCopy().put("txn_id",confirmedTxn));
        assertEquals("confirmed",peer.view(confirmed).getFederationStatus());

        var mirror=json.createObjectNode().put("federation_room_id","g"+homeId+"@home.test").put("owner_domain","third.test")
                .put("name","跨站测试").put("kind","group");
        assertEquals("third.test",peer.store.upsertMirror(mirror).get("owner_domain"));
        assertEquals("third.test",peer.store.findRoom(peer.group).ownerDomain());
        assertThrows(ImFederationFailure.class,()->peer.store.upsertMirror(mirror.deepCopy().put("owner_domain","peer.test")));
    }

    @Test void remoteBotIsMarkedAndAdmitted() throws Exception
    {
        String address="mofu@peer.test";
        var profile=json.createObjectNode().put("federation_id",address).put("display_name","Mofu");
        assertEquals(false,home.store.upsertShadow(profile).get("is_bot"));
        profile.put("is_bot",true);
        assertEquals(true,home.store.upsertShadow(profile).get("is_bot"));
        home.db.update("UPDATE im_federation_shadow_user SET is_bot=FALSE WHERE federation_id=?",address);

        // 资料还没同步时，入群事件也会带上标识。
        var join=json.createObjectNode().put("action","join").put("role","member").put("is_bot",true)
                .put("actor_federation_id",home.user+"@home.test").put("seq",++seq);
        assertEquals(true,home.store.applyMemberChange(home.group,address,join).get("is_bot"));
        long bot=Long.parseLong(home.store.shadow(address).get("local_user_id").toString());
        @SuppressWarnings("unchecked")
        var adapterMembers=(List<Map<String,Object>>)home.store.roomMembers(home.group).get("items");
        assertEquals(true,adapterMembers.stream().filter(m->address.equals(m.get("federation_id"))).findFirst().orElseThrow().get("is_bot"));
        assertFalse(Boolean.TRUE.equals(adapterMembers.stream().filter(m->Long.toString(shadow).equals(m.get("local_user_id"))).findFirst().orElseThrow().get("is_bot")));
        var member=home.groups.members(home.user,home.group).stream().filter(m->m.getUserId()==bot).findFirst().orElseThrow();
        assertTrue(member.isBot());
        assertTrue(member.isOnline());
        assertFalse(home.groups.members(home.user,home.group).stream().filter(m->m.getUserId()==shadow).findFirst().orElseThrow().isBot());

        // 对端可能已经改名；消息正文和结构化提及仍必须指向同一个远端机器人。
        var command = new SendGroupMessageRequest();
        command.setGroupId(home.group);
        command.setClientMsgId(UUID.randomUUID().toString());
        command.setMsgType(1);
        command.setContent("@Mofu 请管理这个群");
        command.setMentionRanges(List.of(new SendGroupMessageRequest.MentionRange(bot, 0, 5)));
        home.chat.send(home.user, command);
        var commandPayload = json.readTree(home.db.queryForObject("""
                SELECT payload FROM im_federation_outbox WHERE group_id=? AND event_type='kizuna.message.text'
                ORDER BY cursor_id DESC LIMIT 1
                """, String.class, home.group));
        assertEquals("@mofu@peer.test 请管理这个群", commandPayload.path("body").asText());
        assertEquals(List.of(address), json.convertValue(commandPayload.path("mentions").path("users"), List.class));

        var message=json.createObjectNode().put("seq",++seq).put("federation_id","M"+homeId+"@home.test")
                .put("event_type",ImFederationStore.TEXT).put("sender_federation_id",address).put("fallback_text","@云小助 你好");
        message.putObject("content").put("body","@云小助 你好");
        long id=Long.parseLong(home.store.writeMessage(home.group,message).get("local_message_id").toString());
        assertTrue(home.view(id).isSenderBot());
        // 两个机器人不会互相回答。
        verify(home.model,after(1500).never()).generateReply(any(),any());

        // 房间默认不接纳机器人，邀请前先放行，且只发一次。
        assertEquals(true,((Map<?,?>)home.store.getRoom(home.group).get("access")).get("bot_admission"));
        assertFalse(peer.store.getRoom(peer.group).containsKey("access"));
        home.store.invite(home.group,home.user,"other-bot@peer.test","invite-1");
        home.store.invite(home.group,home.user,"another@peer.test","invite-2");
        assertEquals(List.of("kizuna.room.access","kizuna.room.invite","kizuna.room.invite"),home.db.queryForList("""
                SELECT event_type FROM im_federation_outbox
                 WHERE group_id=? AND event_type IN ('kizuna.room.access','kizuna.room.invite') ORDER BY cursor_id
                """,String.class,home.group));
        var own=home.store.botProfile("lxq-bot-g"+homeId);
        assertEquals(true,own.get("is_bot"));
    }

    @Test void cardIsAnsweredOnceAndUpdatedInPlace() throws Exception
    {
        String address="mofu@peer.test";
        home.store.upsertShadow(json.createObjectNode().put("federation_id",address).put("display_name","Mofu").put("is_bot",true));
        var card=(ObjectNode)json.readTree("""
                {"version":1,"kind":"grant","title":"申请管理 @云小助 的群","requested_by":"%s","expires_at":"2099-01-01T00:00:00Z",
                 "answerers":{"users":["%s"],"site_admin":"home.test"},
                 "blocks":[{"type":"checks","id":"functions","label":"功能","options":[{"id":"member.mute","text":"禁言"}]},
                           {"type":"switch","id":"delegate.member.mute","label":"委托来源站管理","value":false}],
                 "actions":[{"id":"reject","text":"拒绝"},{"id":"approve","text":"同意"}]}
                """.formatted((homeId+1)+"@peer.test",home.user+"@home.test"));
        String cardId="C"+homeId+"@home.test";
        var event=json.createObjectNode().put("seq",++seq).put("federation_id",cardId).put("event_type","kizuna.ext.card.create")
                .put("sender_federation_id",address).put("fallback_text","Mofu 申请管理这个群");
        event.set("content",card);
        long id=Long.parseLong(home.store.writeMessage(home.group,event).get("local_message_id").toString());
        assertEquals(Long.toString(id),home.store.writeMessage(home.group,event).get("local_message_id"));
        var view=home.view(id);
        assertEquals("[卡片] 申请管理 @云小助 的群",view.getContent());
        assertTrue(view.getMentionList()==null || view.getMentionList().isEmpty());
        assertEquals(address,view.getFederationCard().bot());
        assertEquals("Mofu",view.getFederationCard().people().get(address).name());
        assertEquals("对站",view.getFederationCard().people().get((homeId+1)+"@peer.test").name());
        verify(home.model,after(800).never()).generateReply(any(),any());

        // 影子用户、未知操作和不在群里的人都不能答复，编辑接口也不能改卡片。
        assertThrows(ImFederationFailure.class,()->home.store.answerCard(home.group,id,shadow,"approve",null));
        assertThrows(ImFederationFailure.class,()->home.store.answerCard(home.group,id,home.user,"other",null));
        assertThrows(ImFederationFailure.class,()->home.store.answerCard(home.group,id,home.user+5,"approve",null));
        assertThrows(ImFederationFailure.class,()->home.store.editLocal(home.group,id,home.user,"改掉"));
        home.store.answerCard(home.group,id,home.user,"approve",
                Map.of("functions",List.of("member.mute"),"delegate.member.mute",true));
        var answer=json.readTree(home.db.queryForObject(
                "SELECT payload FROM im_federation_outbox WHERE group_id=? AND event_type='kizuna.ext.card.answer'",String.class,home.group));
        assertEquals(cardId,answer.path("card_id").asText());
        assertEquals("approve",answer.path("action").asText());
        assertEquals("member.mute",answer.path("values").path("functions").path(0).asText());
        assertTrue(answer.path("values").path("delegate.member.mute").booleanValue());

        // 边车写回结果；重复与更早的更新不生效，别人不能改。
        var done=card.deepCopy();
        done.putObject("result").put("status","approved").put("answered_by",home.user+"@home.test");
        var edit=json.createObjectNode().put("edit_federation_id","X"+homeId+"@home.test").put("sender_federation_id",address)
                .put("seq",++seq).put("fallback_text","已同意");
        edit.set("content",done);
        assertThrows(ImFederationFailure.class,()->home.store.applyEdit(home.group,cardId,
                edit.deepCopy().put("sender_federation_id",(homeId+1)+"@peer.test")));
        assertEquals(false,home.store.applyEdit(home.group,cardId,edit).get("edited"));
        var stale=edit.deepCopy();
        stale.set("content",card);
        home.store.applyEdit(home.group,cardId,stale);
        view=home.view(id);
        assertEquals("approved",view.getFederationCard().content().path("result").path("status").asText());
        assertEquals("home.test",view.getFederationCard().people().get(home.user+"@home.test").name());
        assertEquals("已同意",view.getFederationCard().fallback());
        assertFalse(view.isEdited());
        assertThrows(ImFederationFailure.class,()->home.store.answerCard(home.group,id,home.user,"approve",null));
        assertEquals(cardId,home.store.cardAddress(home.group,id,home.user));

        // 本站群机器人署名的卡片也能保存和更新。
        String own="lxq-bot-g"+homeId+"@home.test";
        var ownEvent=event.deepCopy().put("seq",++seq).put("federation_id","O"+homeId+"@home.test").put("sender_federation_id",own);
        long ownId=Long.parseLong(home.store.writeMessage(home.group,ownEvent).get("local_message_id").toString());
        home.store.applyEdit(home.group,"O"+homeId+"@home.test",edit.deepCopy().put("seq",++seq).put("sender_federation_id",own));
        assertEquals(own,home.view(ownId).getFederationCard().bot());
        assertNotNull(home.view(ownId).getFederationCard().people().get(own));

        // 一次性操作审批可以指派给发起人以外的人，且仍使用同一个通用答复端点。
        var confirm = card.deepCopy().put("kind", "confirm").put("title", "同意禁言？");
        var approvalEvent = event.deepCopy().put("seq",++seq).put("federation_id","P"+homeId+"@home.test");
        approvalEvent.set("content",confirm);
        long approvalId = Long.parseLong(home.store.writeMessage(home.group,approvalEvent).get("local_message_id").toString());
        assertThrows(ImFederationFailure.class,()->home.store.answerCard(home.group,approvalId,shadow,"approve",null));
        home.store.answerCard(home.group,approvalId,home.user,"approve",null);
        assertEquals("P"+homeId+"@home.test",home.store.cardAddress(home.group,approvalId,home.user));
    }

    @Test void federatedAnnouncementHonorsPreviewPermissionsAndDurableIdempotency() throws Exception
    {
        String name = "lxq.announcement.update";
        String bot = "mofu@peer.test";
        var call = json.createObjectNode().put("call_id","%026d@peer.test".formatted(homeId)).put("bot_federation_id",bot)
                .put("actor_local_user_id",Long.toString(home.user)).put("local_room_id",Long.toString(home.group));
        call.putObject("arguments").put("content","测试群公告 🙂");
        var invalid = call.deepCopy();
        invalid.putObject("arguments").put("content","长".repeat(2001));
        assertEquals(400,assertThrows(ImFederationFailure.class,()->home.adapter.previewBotFunction(name,invalid)).status().value());
        var shadowCall = call.deepCopy().put("actor_local_user_id",Long.toString(shadow));
        assertEquals(403,assertThrows(ImFederationFailure.class,()->home.adapter.executeBotFunction(name,shadowCall)).status().value());
        var mirror = call.deepCopy().put("actor_local_user_id",Long.toString(peer.user))
                .put("local_room_id",Long.toString(peer.group));
        assertEquals(403,assertThrows(ImFederationFailure.class,()->peer.adapter.previewBotFunction(name,mirror)).status().value());

        assertEquals("修改群公告？",home.adapter.previewBotFunction(name,call).get("title"));
        assertEquals("",home.groups.getAnnouncement(home.user,home.group).getContent());
        assertEquals(0,home.db.queryForObject("SELECT COUNT(*) FROM im_federation_announcement_call WHERE group_id=?",
                Integer.class,home.group));

        home.db.update("UPDATE im_group_member SET role=3 WHERE group_id=? AND user_id=?",home.group,home.user);
        assertEquals(403,assertThrows(ImFederationFailure.class,()->home.adapter.executeBotFunction(name,call)).status().value());
        home.db.update("UPDATE im_group_member SET role=2 WHERE group_id=? AND user_id=?",home.group,home.user);
        home.db.update("UPDATE sys_user SET status='1' WHERE user_id=?",home.user);
        assertEquals(403,assertThrows(ImFederationFailure.class,()->home.adapter.executeBotFunction(name,call)).status().value());
        home.db.update("UPDATE sys_user SET status='0' WHERE user_id=?",home.user);

        var pool = Executors.newFixedThreadPool(2);
        try
        {
            var first = pool.submit(()->home.adapter.executeBotFunction(name,call));
            var second = pool.submit(()->home.adapter.executeBotFunction(name,call));
            assertEquals("done",first.get(5,TimeUnit.SECONDS).get("status"));
            assertEquals("done",second.get(5,TimeUnit.SECONDS).get("status"));
        }
        finally
        {
            pool.shutdownNow();
        }
        assertEquals("测试群公告 🙂",home.groups.getAnnouncement(home.user,home.group).getContent());
        assertEquals(1,home.db.queryForObject("SELECT COUNT(*) FROM im_federation_outbox WHERE group_id=? AND event_type=?",
                Integer.class,home.group,"x.info.lxq.announcement"));

        var clear = call.deepCopy();
        clear.putObject("arguments").put("content","");
        assertEquals(409,assertThrows(ImFederationFailure.class,()->home.adapter.executeBotFunction(name,clear)).status().value());
        clear.put("call_id","1%025d@peer.test".formatted(homeId));
        assertEquals("done",home.adapter.executeBotFunction(name,clear).get("status"));
        home.db.update("UPDATE im_group_member SET role=3 WHERE group_id=? AND user_id=?",home.group,home.user);
        assertEquals("done",home.adapter.executeBotFunction(name,call).get("status"));
        assertEquals(409,assertThrows(ImFederationFailure.class,()->home.adapter.executeBotFunction(name,shadowCall)).status().value());
        var fresh = call.deepCopy().put("call_id","2%025d@peer.test".formatted(homeId));
        assertEquals(403,assertThrows(ImFederationFailure.class,()->home.adapter.executeBotFunction(name,fresh)).status().value());
        assertEquals("",home.groups.getAnnouncement(home.user,home.group).getContent());
        assertEquals(2,home.db.queryForObject("SELECT COUNT(*) FROM im_federation_outbox WHERE group_id=? AND event_type=?",
                Integer.class,home.group,"x.info.lxq.announcement"));
    }

    @Test void profileTellsWhoIsSiteAdmin()
    {
        assertEquals(false,home.store.profile(home.user).get("is_site_admin"));
        assertEquals(false,home.store.profile(shadow).get("is_site_admin"));
        home.db.update("INSERT INTO sys_user_role(user_id,role_id) SELECT ?,role_id FROM sys_role WHERE role_key='admin' LIMIT 1",home.user);
        assertEquals(true,home.store.profile(home.user).get("is_site_admin"));
    }

    @Test void draftIsReplacedByTheFinalMessage() throws Exception
    {
        String address=peer.user+"@peer.test";
        var realtime=home.app.getBean(ImRealtimePublisher.class);
        var draft=json.createObjectNode().put("kind","draft").put("sender_federation_id",address).put("active",true)
                .put("ttl_ms",600000).put("txn_id","reply-1").put("rev",1).put("body","可以，");
        home.store.applyEphemeral(home.group,draft);
        var sent=org.mockito.ArgumentCaptor.forClass(com.lxq.cloud.module.im.group.vo.ImGroupEventVO.class);
        verify(realtime).publishGroupEvent(eq(home.user),sent.capture());
        var event=sent.getValue();
        assertEquals("federation_draft",event.getAction());
        assertEquals(shadow,event.getMemberUserId());
        assertEquals(60000,event.getTtlMs());
        assertEquals("可以，",event.getDraft().content());
        assertEquals(1,event.getDraft().rev());

        home.store.applyEphemeral(home.group,draft.deepCopy().put("rev",2).put("active",false).put("cancelled",true));
        verify(realtime,times(2)).publishGroupEvent(eq(home.user),sent.capture());
        assertEquals(false,sent.getValue().getActive());
        assertThrows(ImFederationFailure.class,()->home.store.applyEphemeral(home.group,draft.deepCopy().put("rev",0)));
        home.store.applyEphemeral(home.group,draft.deepCopy().put("sender_federation_id","stranger@peer.test"));

        var message=json.createObjectNode().put("seq",++seq).put("federation_id","D"+homeId+"@home.test").put("txn_id","reply-1")
                .put("event_type",ImFederationStore.TEXT).put("sender_federation_id",address).put("fallback_text","可以，它耐阴");
        message.putObject("content").put("body","可以，它耐阴");
        long id=Long.parseLong(home.store.writeMessage(home.group,message).get("local_message_id").toString());
        assertEquals("reply-1",home.view(id).getFederationTxnId());
        // 正式消息已经到了，迟到的草稿不再推送。
        home.store.applyEphemeral(home.group,draft.deepCopy().put("rev",3));
        verify(realtime,times(2)).publishGroupEvent(eq(home.user),argThat(e->"federation_draft".equals(e.getAction())));
    }

    @Test void fallbackMediaIsRestored() throws Exception
    {
        java.nio.file.Files.createDirectories(root.resolve("home.test/public"));
        java.nio.file.Files.write(root.resolve("home.test/public/photo.png"),
                new org.springframework.core.io.ClassPathResource("stickers/1f44c.png").getContentAsByteArray());
        home.send(2,json.writeValueAsString(Map.of("url","/file/statics/photo.png")));
        long id=home.relay(peer,ImFederationStore.MEDIA);
        String shown=peer.db.queryForObject("SELECT content FROM im_group_message WHERE id=?",String.class,id);
        assertEquals(2,peer.view(id).getMsgType());

        // 复原成导入失败时的样子，再补取。
        String broken="UPDATE im_group_message m JOIN im_federation_message f ON f.message_id=m.id SET m.msg_type=1,m.content=f.fallback_text,m.send_time=?,m.del_flag=? WHERE m.id=?";
        var recent=java.time.LocalDateTime.now();
        peer.db.update(broken,recent,"0",id);
        assertEquals(1,peer.view(id).getMsgType());
        assertTrue(peer.store.restoreFallbackMedia()>=1);
        assertEquals(2,peer.view(id).getMsgType());
        assertEquals(shown,peer.db.queryForObject("SELECT content FROM im_group_message WHERE id=?",String.class,id));

        // 已撤回和地址已过期的消息不动。
        peer.db.update(broken,recent,"2",id);
        peer.store.restoreFallbackMedia();
        assertEquals(1,peer.db.queryForObject("SELECT msg_type FROM im_group_message WHERE id=?",Integer.class,id));
        peer.db.update(broken,recent.minusDays(2),"0",id);
        peer.store.restoreFallbackMedia();
        assertEquals(1,peer.db.queryForObject("SELECT msg_type FROM im_group_message WHERE id=?",Integer.class,id));
    }

    @Test void sharedTools() throws Exception
    {
        var ctx = new ImGroupBotCapability.BotActionContext(home.group,"群",home.user,"群主",1,123L,null,true);
        var taskMapper=home.app.getBean(ImGroupTaskMapper.class);
        var messages=home.app.getBean(ImGroupMessageMapper.class);
        assertThrows(ServiceException.class,()->peer.groups.updateAnnouncement(peer.user,peer.group,"非法"));
        String saved=home.app.getBean(UpdateGroupAnnouncementCapability.class).execute(ctx,Map.of("content","九点集合"));
        assertTrue(saved.contains("已提交"),saved);
        assertNull(messages.sharedAnnouncement(home.group,0));
        home.relay(peer,ImFederationCollaboration.ANNOUNCEMENT);
        assertEquals("九点集合",messages.sharedAnnouncement(home.group,0));
        assertEquals("九点集合",peer.groups.getAnnouncement(peer.user,peer.group).getContent());

        var localOnly=new com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest();
        localOnly.setTitle("只在本站");
        var privateTask=home.tasks.create(home.user,home.group,localOnly);
        assertEquals(1,privateTask.getTotal());
        assertThrows(ServiceException.class,()->home.tasks.finish(home.user,home.group,privateTask.getTaskId(),true,true));
        assertTrue(taskMapper.sharedBotTasks(home.group,null).isEmpty());
        peer.send(1,"制造不同的站内编号");
        var invalid=json.createObjectNode();
        invalid.put("event_type",ImFederationCollaboration.ANNOUNCEMENT)
                .put("sender_federation_id",peer.user+"@peer.test").put("fallback_text","非法").put("seq",++seq)
                .put("federation_id","Invalid"+homeId+"@peer.test").putObject("content").put("content","非法");
        home.store.writeMessage(home.group,invalid);
        assertEquals("九点集合",home.groups.getAnnouncement(home.user,home.group).getContent());
        peer.send(1,"本地第二条");
        peer.send(1,"本地第三条");
        byte[] bytes="测试内容五六七".getBytes(StandardCharsets.UTF_8);
        var file=peer.files.upload(peer.user,new MockMultipartFile("file","报告.txt","text/plain",bytes));
        long remote=peer.send(9,json.writeValueAsString(Map.of("attachmentId",file.attachmentId())));
        String randomMediaId=peer.db.queryForObject("SELECT media_id FROM im_federation_message WHERE message_id=?",String.class,remote);
        var media=home.app.getBean(ImFederationMedia.class);
        var invalidItem=json.createObjectNode().put("media_id",randomMediaId+"@peer.test")
                .put("url","https://example.invalid/other").put("size",bytes.length)
                .put("mime_type","text/plain").put("alt","报告.txt");
        assertNull(media.importFile(invalidItem,"peer.test",shadow,home.files));
        invalidItem.put("url","/local/v1/media/"+randomMediaId+"@peer.test?exp=2000000000&sig=abcdefghijklmnopqrstuvw");
        assertNull(media.importFile(invalidItem,"other.test",shadow,home.files));
        assertNull(media.importFile(invalidItem.put("size",bytes.length-1),"peer.test",shadow,home.files));
        long local=peer.relay(home,ImFederationStore.MEDIA);
        assertNotEquals(remote,local);
        var source=home.chat.visibleToBot(home.user,home.group,local);
        assertEquals(9,source.getMsgType(),source.getContent());
        assertNotEquals(file.attachmentId(),json.readTree(source.getContent()).path("attachmentId").asText());
        var pin=home.app.getBean(ManageGroupPinCapability.class);
        String pinned=pin.execute(ctx,Map.of("messageId",local));
        assertTrue(pinned.contains("已提交"),pinned);
        home.relay(peer,ImFederationCollaboration.PIN);
        assertEquals(remote,peer.pins.pins(peer.user,peer.group).get(0).getMessageId());

        peer.db.update("INSERT INTO im_group_task(group_id,creator_id,title,description) VALUES(?,?,'本地旧任务',''),(?,?,'旧任务二','')",
                peer.group,peer.user,peer.group,peer.user);
        var created=home.app.getBean(CreateGroupTaskCapability.class).execute(ctx,Map.of("title","交周报","description","周三前"));
        assertTrue(created.contains("已提交"),created);
        assertTrue(taskMapper.sharedBotTasks(home.group,null).isEmpty());
        home.relay(peer,ImFederationCollaboration.TASK);
        long task=taskMapper.sharedBotTasks(home.group,null).get(0).getId();
        long mirror=peer.app.getBean(ImGroupTaskMapper.class).sharedBotTasks(peer.group,null).get(0).getId();
        assertNotEquals(task,mirror);
        assertEquals(1,taskMapper.sharedBotTasks(home.group,null).size());
        assertEquals(2,peer.tasks.detail(peer.user,peer.group,mirror).getTotal());
        peer.tasks.confirm(peer.user,peer.group,mirror);
        peer.relay(home,ImFederationCollaboration.TASK_CHANGE);
        assertEquals(1,home.tasks.detail(home.user,home.group,task).getConfirmedCount());
        home.tasks.confirm(home.user,home.group,task);
        home.relay(peer,ImFederationCollaboration.TASK_CHANGE);
        assertEquals(2,peer.tasks.detail(peer.user,peer.group,mirror).getConfirmedCount());
        assertThrows(ServiceException.class,()->peer.tasks.finish(peer.user,peer.group,mirror,false));

        CompletableFuture<String> observed=new CompletableFuture<>();
        when(home.model.generateReply(any(),any())).thenAnswer(call->{
            try
            {
                ImGroupBotAiGateway.BotRequest req=call.getArgument(0);
                ImGroupBotAiGateway.GroupScopeTools tools=call.getArgument(1);
                assertTrue(tools.shared());
                assertEquals(List.of("list_group_collab"),req.capabilities().stream().map(ImGroupBotCapability::name).toList());
                var document=tools.attachment(local).document();
                assertArrayEquals(bytes,document.content().getContentAsByteArray());
                String result=req.capabilities().get(0).execute(req.actionContext(),Map.of("kind","task"));
                observed.complete(tools.getGroupOverview()+result);
            }
            catch(Throwable ex) { observed.completeExceptionally(ex); }
            return "已核对";
        });
        peer.send(1,"@云小助 查公告、置顶、报告和任务");
        peer.relay(home,ImFederationStore.TEXT);
        String overview=observed.get(12,TimeUnit.SECONDS);
        for (String word:List.of("九点集合","报告.txt","交周报","2/2")) assertTrue(overview.contains(word),overview);
        assertFalse(overview.contains("只在本站"));
        assertTrue(home.app.getBean(FinishGroupTaskCapability.class).execute(ctx,Map.of("taskId",task,"cancel",true)).contains("已取消"));
        home.relay(peer,ImFederationCollaboration.TASK_CHANGE);
        assertEquals(2,peer.tasks.detail(peer.user,peer.group,mirror).getStatus());
        home.pins.changeSharedPin(home.user,home.group,local,false);
        home.relay(peer,ImFederationCollaboration.PIN);
        assertTrue(peer.pins.pins(peer.user,peer.group).isEmpty());
        home.groups.updateAnnouncement(home.user,home.group,"");
        home.relay(peer,ImFederationCollaboration.ANNOUNCEMENT);
        assertEquals("",peer.groups.getAnnouncement(peer.user,peer.group).getContent());
        String id=json.readTree(source.getContent()).path("attachmentId").asText();
        home.store.redactMessage(home.group,source.getFederationId(),json.createObjectNode()
                .put("seq",++seq).put("redact_federation_id","R"+homeId+"@peer.test"));
        assertNull(home.chat.visibleToBot(home.user,home.group,local));
        assertThrows(ServiceException.class,()->home.files.downloadGroupAttachment(home.user,home.group,local,id));
        home.db.update("UPDATE im_group_member SET join_message_id=? WHERE group_id=? AND user_id=?",local+10,home.group,shadow);
        assertThrows(ServiceException.class,()->home.tasks.detail(shadow,home.group,task));
        assertNull(messages.sharedAnnouncement(home.group,local+10));
        assertThrows(ServiceException.class,()->home.pins.changeSharedPin(home.user,home.group,local,true));
        assertTrue(taskMapper.sharedBotTasks(home.group,null).isEmpty());
    }
}
