package com.lxq.cloud.module.im.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 内置表情包项。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImStickerVO
{
    /** 表情名（去扩展名的资源文件名，如 1f602） */
    private String name;

    /** 经网关的相对路径（/file/statics/stickers/xxx.png），可直接作为 msgType=2 消息 content 的 url */
    private String url;
}
