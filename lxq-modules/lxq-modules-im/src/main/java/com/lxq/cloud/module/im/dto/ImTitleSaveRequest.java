package com.lxq.cloud.module.im.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

/** 新增或修改头衔目录项。 */
@Data
public class ImTitleSaveRequest
{
    @JsonDeserialize(using = ImRequestJson.Text.class)
    private String titleCode;

    @JsonDeserialize(using = ImRequestJson.Text.class)
    private String titleName;

    @JsonDeserialize(using = ImRequestJson.Text.class)
    private String colorKey;

    @JsonDeserialize(using = ImRequestJson.Text.class)
    private String iconKey;

    @JsonDeserialize(using = ImRequestJson.Text.class)
    private String description;

    @JsonDeserialize(using = ImRequestJson.IntegerNumber.class)
    private Integer sortNo;

    @JsonDeserialize(using = ImRequestJson.IntegerNumber.class)
    private Integer status;
}
