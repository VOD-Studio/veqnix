package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 群消息 @ 提及快照项：发送时按成员表快照昵称（其后改名不影响历史消息渲染）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImMentionVO
{
    /** @所有人哨兵值（仅群主/管理员可发） */
    public static final long ALL_USER_ID = -1L;

    private Long userId;

    private String nickName;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer start;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer end;

    public ImMentionVO(Long userId, String nickName)
    {
        this(userId, nickName, null, null);
    }

    public static ImMentionVO ofAll()
    {
        return new ImMentionVO(ALL_USER_ID, "所有人");
    }
}
