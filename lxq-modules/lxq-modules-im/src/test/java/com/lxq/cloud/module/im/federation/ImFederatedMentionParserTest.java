package com.lxq.cloud.module.im.federation;

import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImFederatedMentionParserTest
{
    private static final long REMOTE_SENDER = 8_000_000_000_000_001L;

    @Test
    void parsesPublicHandlesAndKeepsEachMentionPosition()
    {
        List<ImFederatedMentionParser.MemberIdentity> members = List.of(
                new ImFederatedMentionParser.MemberIdentity(501L, List.of("群昵称小明", "小明", "xiaoming", "501@home.example", "小明@home.example")),
                new ImFederatedMentionParser.MemberIdentity(502L, List.of("张三", "zhangsan", "502@home.example")),
                new ImFederatedMentionParser.MemberIdentity(503L, List.of("张三丰", "zhangsanfeng", "503@home.example")),
                new ImFederatedMentionParser.MemberIdentity(REMOTE_SENDER, List.of("远端发送者", "alice@peer.example"))
        );

        String text = "@张三丰 你好，@501@home.example 请看下 @小明，顺便别提醒 @远端发送者";
        List<ImMentionVO> mentions = ImFederatedMentionParser.parse(
                text,
                REMOTE_SENDER,
                false,
                members);

        assertEquals(List.of(503L, 501L, 501L), mentions.stream().map(ImMentionVO::getUserId).toList());
        assertEquals(List.of("@张三丰", "@501@home.example", "@小明"), mentions.stream()
                .map(mention -> text.substring(mention.getStart(), mention.getEnd())).toList());
    }

    @Test
    void keepsRemoteNicknamesAndOnlyRewritesPositionedLocalMentions()
    {
        String alias = "@小明";
        String text = alias + " 分享 " + alias + " @远端用户";
        assertEquals("@501@home.example 分享 @小明 @远端用户", ImFederationStore.federatedMentionText(text,
                List.of(new ImMentionVO(501L, "小明", 0, alias.length()),
                        new ImMentionVO(REMOTE_SENDER, "远端用户", text.lastIndexOf('@'), text.length())),
                id -> id + "@home.example",
                List.of(new ImFederatedMentionParser.MemberIdentity(REMOTE_SENDER, List.of("远端用户")))));
    }

    @Test
    void ambiguousAndReservedRemoteNamesStillTargetTheSelectedMember()
    {
        for (String name : List.of("小明", "ALL", "所有人", "跨站成员"))
        {
            String text = "@" + name;
            assertEquals("@alice@peer.example", ImFederationStore.federatedMentionText(text,
                    List.of(new ImMentionVO(REMOTE_SENDER, name, 0, text.length())), id -> "alice@peer.example",
                    List.of(new ImFederatedMentionParser.MemberIdentity(REMOTE_SENDER, List.of(name)),
                            new ImFederatedMentionParser.MemberIdentity(501L, List.of("小明")))));
        }
    }

    @Test
    void botRequestsUseAddressesEvenForUniqueAliasesAndNeverGuessDuplicateNames()
    {
        var room = new ImFederationStore.Room(7L, "room@home.test", "home.test", "mirror", false);
        long bot = REMOTE_SENDER + 1;
        String text = "@云小助 查@小明 的帖子";
        var members = List.of(new ImFederatedMentionParser.MemberIdentity(REMOTE_SENDER, List.of("小明")));
        String wire = ImFederationStore.federatedMentionText(text,
                List.of(new ImMentionVO(bot,"云小助",0,4),new ImMentionVO(REMOTE_SENDER,"小明",6,9)),
                id -> id == bot ? "lxq-bot-room@home.test" : "501@home.test",members,room);
        assertEquals("@lxq-bot-room@home.test 查@501@home.test 的帖子",wire);
        var localMembers = List.of(
                new ImFederatedMentionParser.MemberIdentity(-2L,List.of("lxq-bot-room@home.test")),
                new ImFederatedMentionParser.MemberIdentity(501L,List.of("小明","501@home.test")),
                new ImFederatedMentionParser.MemberIdentity(502L,List.of("小明","502@home.test")));
        assertEquals(List.of(-2L,501L),ImFederatedMentionParser.parse(wire,REMOTE_SENDER,false,localMembers)
                .stream().map(ImMentionVO::getUserId).toList());
        assertTrue(ImFederatedMentionParser.parse("@小明 你好",REMOTE_SENDER,false,localMembers).isEmpty());
    }

    @Test
    void usesFederationAddressWhenAnotherSitesBotIsMentionedByItsCachedName()
    {
        var room = new ImFederationStore.Room(7L, "room@home.test", "home.test", "owner", false);
        long bot = REMOTE_SENDER + 1;
        var members = List.of(new ImFederatedMentionParser.MemberIdentity(bot, List.of("旧昵称"), true),
                new ImFederatedMentionParser.MemberIdentity(REMOTE_SENDER, List.of("小明")));
        assertEquals("@mofu@peer.example 禁言 @alice@peer.example", ImFederationStore.federatedMentionText(
                "@旧昵称 禁言 @小明", List.of(new ImMentionVO(bot, "旧昵称", 0, 4), new ImMentionVO(REMOTE_SENDER, "小明", 8, 11)),
                id -> id == bot ? "mofu@peer.example" : "alice@peer.example", members, room));
    }

    @Test
    void listsWhoIsMentionedOnceAndSkipsAllAndLocalBot()
    {
        assertEquals(List.of("bot@peer.example", "501@home.example"), ImFederationStore.mentionedAddresses(List.of(
                        new ImMentionVO(REMOTE_SENDER, "莫芙", 0, 3), new ImMentionVO(501L, "小明", 4, 7),
                        new ImMentionVO(REMOTE_SENDER, "莫芙", 8, 11), new ImMentionVO(502L, "已注销", 12, 16),
                        new ImMentionVO(ImMentionVO.ALL_USER_ID, "所有人", 17, 21)),
                id -> id == REMOTE_SENDER ? "bot@peer.example" : id == 501L ? "501@home.example" : null));
    }

    @Test
    void ignoresEmailsPrefixMismatchesAndSelfMentions()
    {
        List<ImFederatedMentionParser.MemberIdentity> members = List.of(
                new ImFederatedMentionParser.MemberIdentity(501L, List.of("alice", "501@home.example")),
                new ImFederatedMentionParser.MemberIdentity(REMOTE_SENDER, List.of("bob", "bob@peer.example"))
        );

        List<ImMentionVO> mentions = ImFederatedMentionParser.parse(
                "联系 test@alice.com 或 @alice2 或 @alice@other.com 或 @bob",
                REMOTE_SENDER,
                false,
                members);

        assertTrue(mentions.isEmpty());
    }

    @Test
    void supportsPunctuationEmojiAndZeroWidthTerminatorsAndCaseInsensitiveAscii()
    {
        List<ImFederatedMentionParser.MemberIdentity> members = List.of(
                new ImFederatedMentionParser.MemberIdentity(501L, List.of("小明", "XiaoMing")),
                new ImFederatedMentionParser.MemberIdentity(502L, List.of("小红"))
        );

        List<ImMentionVO> mentions = ImFederatedMentionParser.parse(
                "@xiaoming😀 @小红\u200B看一下！",
                REMOTE_SENDER,
                false,
                members);

        assertEquals(List.of("xiaoming", "小红"), mentions.stream().map(ImMentionVO::getNickName).toList());
        assertEquals(List.of(501L, 502L), mentions.stream().map(ImMentionVO::getUserId).toList());
    }

    @Test
    void parsesNumericLocalpartFallbackUsedBeforeProfileSync()
    {
        List<ImFederatedMentionParser.MemberIdentity> members = List.of(
                new ImFederatedMentionParser.MemberIdentity(201L, List.of("跨站远端丁", "qaremote", "201", "201@site-b.example"))
        );

        assertEquals(List.of(new ImMentionVO(201L, "201", 0, 4)),
                ImFederatedMentionParser.parse("@201 联邦提及测试", REMOTE_SENDER, false, members));
        assertTrue(ImFederatedMentionParser.parse("版本@2010 不应误匹配", REMOTE_SENDER, false, members).isEmpty());
    }

    @Test
    void resolvesMentionAllOnlyForOwnerOrAdmin()
    {
        List<ImFederatedMentionParser.MemberIdentity> members = List.of(
                new ImFederatedMentionParser.MemberIdentity(501L, List.of("小明"))
        );

        assertTrue(ImFederatedMentionParser.parse("@所有人 集合", REMOTE_SENDER, false, members).isEmpty());
        assertTrue(ImFederatedMentionParser.parse("@all ping", REMOTE_SENDER, false, members).isEmpty());

        assertEquals(List.of(new ImMentionVO(ImMentionVO.ALL_USER_ID, "所有人", 0, 4)),
                ImFederatedMentionParser.parse("@所有人 集合", REMOTE_SENDER, true, members));
        assertEquals(List.of(new ImMentionVO(ImMentionVO.ALL_USER_ID, "all", 0, 4)),
                ImFederatedMentionParser.parse("@all ping", REMOTE_SENDER, true, members));
        assertEquals(List.of(new ImMentionVO(ImMentionVO.ALL_USER_ID, "全体成员", 0, 5)),
                ImFederatedMentionParser.parse("@全体成员，请查看", REMOTE_SENDER, true, members));
    }
}
