package com.lxq.system.service;

import com.lxq.system.domain.release.ReleaseNotePayload;
import com.lxq.system.domain.release.ReleaseNotePayload.VersionInfo;

/** 查询版本公告和确认已读。 */
public interface IReleaseNoteService
{
    VersionInfo getVersion();

    ReleaseNotePayload listNotes(Long userId);

    int acknowledge(Long userId, String version);
}
