package com.lxq.system.domain.release;

import java.util.List;

/** 公告中按变更类型分组的纯文本条目。 */
public record ReleaseNoteSection(String type, String title, List<String> items)
{
    public ReleaseNoteSection
    {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
