package com.lxq.cloud.module.im.event;

/** 提交后的外观缓存失效通知。用户为空表示公开头衔目录变更。 */
public record ImAppearanceChangedEvent(Long userId)
{
    public static ImAppearanceChangedEvent forUser(Long userId)
    {
        return new ImAppearanceChangedEvent(userId);
    }

    public static ImAppearanceChangedEvent forCatalog()
    {
        return new ImAppearanceChangedEvent(null);
    }
}
