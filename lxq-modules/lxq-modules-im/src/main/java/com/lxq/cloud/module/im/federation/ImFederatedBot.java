package com.lxq.cloud.module.im.federation;

import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 一群一个不可登录的 Kizuna 身份。-2 仅留在本地，不同群的昵称、头像和权限互不共享。 */
record ImFederatedBot(String roomAddress, String name, String avatar)
{
    static final String PREFIX = "lxq-bot-";
    // Kizuna 的媒体 ID 本地段上限为 64 字符，26 位 ULID 与摘要保留完整。
    static final String AVATAR_PREFIX = "bp-";

    static String localId(String roomAddress)
    {
        return PREFIX + roomAddress.substring(0, roomAddress.indexOf('@'));
    }

    String avatarId()
    {
        return AVATAR_PREFIX + localId(roomAddress).substring(PREFIX.length()) + "-"
                + UUID.nameUUIDFromBytes(avatar.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
    }

    Map<String, Object> profile(ImFederationMedia media)
    {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("local_user_id", localId(roomAddress));
        data.put("display_name", name);
        data.put("is_shadow", false);
        data.put("is_bot", true);
        data.put("can_login", false);
        data.put("privacy", Map.of("allow_federated_dm", false, "share_read_receipts", false, "share_presence", false));
        if (avatar != null && media.inspect(avatar) != null) data.put("avatar_media_id", avatarId());
        return data;
    }

    /** 昵称仅在不与真人、全体提醒冲突时可用。地址由房间绑定，不能按昵称推断机器人身份。 */
    ImFederatedMentionParser.MemberIdentity identity(List<ImFederatedMentionParser.MemberIdentity> members)
    {
        List<String> handles = new ArrayList<>(List.of(PREFIX + roomAddress, localId(roomAddress)));
        ImMentionVO mention = new ImMentionVO(ImGroupBotService.BOT_USER_ID, name);
        var named = new ImFederatedMentionParser.MemberIdentity(ImGroupBotService.BOT_USER_ID, List.of(name), true);
        List<ImFederatedMentionParser.MemberIdentity> candidates = new ArrayList<>(members);
        candidates.add(named);
        if (ImFederatedMentionParser.uniqueNickname(mention, candidates)) handles.add(name);
        return new ImFederatedMentionParser.MemberIdentity(ImGroupBotService.BOT_USER_ID, handles, true);
    }
}
