package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;

import java.util.List;

/**
 * @提及快照 JSON 编解码（im_group_message.mention_json 列）。
 *
 * <p>历史脏数据容错：解析失败按无提及处理，不让单条坏消息拖垮历史查询。</p>
 *
 * @author lxq
 */
public final class ImMentionCodec
{
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final TypeReference<List<ImMentionVO>> MENTION_LIST =
            new TypeReference<>() { };

    private ImMentionCodec()
    {
    }

    /** 空串/非法 JSON 返回空列表（历史消息无提及时不出参 null）。 */
    public static List<ImMentionVO> parse(String mentionJson)
    {
        if (mentionJson == null || mentionJson.isBlank())
        {
            return List.of();
        }
        try
        {
            List<ImMentionVO> parsed = MAPPER.readValue(mentionJson, MENTION_LIST);
            return parsed == null ? List.of() : parsed;
        }
        catch (Exception e)
        {
            return List.of();
        }
    }

    /** 空列表写空串（列 NOT NULL DEFAULT ''）。 */
    public static String write(List<ImMentionVO> mentions)
    {
        if (mentions == null || mentions.isEmpty())
        {
            return "";
        }
        try
        {
            return MAPPER.writeValueAsString(mentions);
        }
        catch (Exception e)
        {
            return "";
        }
    }
}
