package com.lxq.system.domain.release;

import java.util.List;

/** 一次发布的公告内容与当前用户已读状态。 */
public record ReleaseNote(String version, String releasedAt, String title, String summary,
                          boolean read, List<ReleaseNoteSection> sections)
{
    public ReleaseNote
    {
        sections = sections == null ? List.of() : List.copyOf(sections);
    }
}
