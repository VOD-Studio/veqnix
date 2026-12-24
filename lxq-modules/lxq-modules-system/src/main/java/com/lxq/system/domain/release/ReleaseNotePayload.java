package com.lxq.system.domain.release;

import java.util.List;

/** 版本历史及当前用户的未读状态。 */
public record ReleaseNotePayload(String currentVersion, String latestVersion, int unreadCount, List<ReleaseNote> notes)
{
    /** 供部署探测使用的运行版本信息。 */
    public record VersionInfo(String version, String releasedAt) {}
}
