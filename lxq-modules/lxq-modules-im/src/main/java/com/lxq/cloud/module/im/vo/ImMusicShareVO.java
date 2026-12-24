package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/** 聊天里分享过的一首歌，同一首只保留最近一次分享。 */
@Data
public class ImMusicShareVO
{
    /** 网易云曲目 ID，可直接用于站内播放和歌词接口 */
    private String trackId;

    private String title;

    private String artist;

    /** 形如 4:05，分享时没有时长则为空字符串 */
    private String duration;

    /** 分享人，本人分享的也在内 */
    private Long sharerId;

    /** 分享人名称，依次取备注、群昵称、平台昵称 */
    private String sharerName;

    /** 单聊会话 ID，来自群聊时为空 */
    private Long conversationId;

    /** 群 ID，来自单聊时为空 */
    private Long groupId;

    private Long msgId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime sendTime;

    @JsonIgnore
    private String content;
}
