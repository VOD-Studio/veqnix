package com.lxq.cloud.module.music.vo;

import lombok.Data;

/**
 * 扫码轮询结果：WAITING 待扫码 / SCANNED 已扫待确认 / CONFIRMED 已绑定 / EXPIRED 二维码过期。
 *
 * @author lxq
 */
@Data
public class MusicQrcodeCheckVO
{
    private String status;

    private String message;

    /** CONFIRMED 时回传最新绑定信息 */
    private MusicAccountVO account;
}
