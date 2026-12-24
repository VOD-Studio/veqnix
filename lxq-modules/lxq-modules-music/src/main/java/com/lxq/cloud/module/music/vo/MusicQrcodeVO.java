package com.lxq.cloud.module.music.vo;

import lombok.Data;

/**
 * 网易云扫码登录二维码。qrImage 为 kite 返回的 base64 图片（可能已带 data: 前缀），为空时前端退化为显示 url。
 *
 * @author lxq
 */
@Data
public class MusicQrcodeVO
{
    private String key;

    private String qrImage;

    private String url;

    private int expireSeconds;
}
