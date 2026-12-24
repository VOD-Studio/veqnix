package com.lxq.cloud.module.im.vo;

import java.util.List;

/** 会话参与者可见的装饰，不包含编辑版本或佩戴编码。 */
public record ImAppearancePublicVO(String avatarFrameId, String bubbleThemeId, List<ImTitleVO> titles)
{
}
