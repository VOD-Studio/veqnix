package com.lxq.cloud.module.im.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

import java.util.List;

/** 管理员向指定用户追加授予的头衔编码。 */
@Data
public class ImTitleGrantRequest
{
    @JsonDeserialize(contentUsing = ImRequestJson.Text.class)
    private List<String> titleCodes;
}
