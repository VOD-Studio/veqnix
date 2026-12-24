package com.lxq.cloud.module.im.vo;

import java.util.List;

/** 本人的聊天外观与保存所需的版本。 */
public record ImAppearanceVO(String avatarFrameId, String bubbleThemeId, List<String> titleCodes,
                             List<ImTitleVO> titles, long revision)
{
}
