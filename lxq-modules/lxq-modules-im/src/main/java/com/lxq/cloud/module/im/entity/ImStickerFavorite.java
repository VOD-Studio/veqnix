package com.lxq.cloud.module.im.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 自定义表情收藏（user_id + url 联合主键）。
 *
 * @author lxq
 */
@Data
@TableName("im_sticker_favorite")
public class ImStickerFavorite
{
    private Long userId;

    /** 表情地址（/file/statics/... 相对路径，与消息 content 同一形态） */
    private String url;

    private LocalDateTime createTime;
}
