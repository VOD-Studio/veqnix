package com.lxq.cloud.module.im.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.util.List;

public record ImAppearanceUpdateRequest(
        @JsonDeserialize(using = ImRequestJson.Text.class) String avatarFrameId,
        @JsonDeserialize(using = ImRequestJson.Text.class) String bubbleThemeId,
        @JsonDeserialize(contentUsing = ImRequestJson.Text.class) List<String> titleCodes,
        @JsonDeserialize(using = ImRequestJson.LongInteger.class) Long revision)
{
}
