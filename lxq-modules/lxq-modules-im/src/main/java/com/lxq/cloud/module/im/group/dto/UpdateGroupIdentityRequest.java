package com.lxq.cloud.module.im.group.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.Size;

/**
 * 更新本人的群昵称。显式传空串或 null 清除群昵称，旧版头像框字段忽略。
 *
 * @author lxq
 */
@JsonIgnoreProperties("avatarFrame")
public class UpdateGroupIdentityRequest
{
    /** 我在本群的昵称（0~30字符；空串清除） */
    @Size(max = 30, message = "群昵称不能超过30个字符")
    private String groupNickname;

    private boolean groupNicknameProvided;

    public String getGroupNickname()
    {
        return groupNickname;
    }

    @JsonSetter("groupNickname")
    public void setGroupNickname(String groupNickname)
    {
        this.groupNickname = groupNickname;
        this.groupNicknameProvided = true;
    }

    public boolean hasGroupNickname()
    {
        return groupNicknameProvided;
    }
}
