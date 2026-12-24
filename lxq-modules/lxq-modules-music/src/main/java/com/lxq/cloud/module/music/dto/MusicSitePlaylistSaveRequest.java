package com.lxq.cloud.module.music.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 站点歌单新增/修改请求。playlistId 支持直接粘贴歌单分享链接，由对应平台解析出原生 ID。
 *
 * @author lxq
 */
@Data
public class MusicSitePlaylistSaveRequest
{
    /** 平台编码，留空为默认平台（网易云） */
    @Size(max = 32, message = "平台编码过长")
    private String provider;

    @NotBlank(message = "请填写歌单 ID 或分享链接")
    @Size(max = 300, message = "歌单 ID 或链接过长")
    private String playlistId;

    @Min(value = 0, message = "排序不能小于 0")
    @Max(value = 9999, message = "排序不能大于 9999")
    private Integer sort;

    @Min(value = 0, message = "启用状态不合法")
    @Max(value = 1, message = "启用状态不合法")
    private Integer enabled;

    @Size(max = 200, message = "备注不能超过 200 个字符")
    private String remark;
}
