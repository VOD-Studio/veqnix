package com.lxq.system.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;

/** 版本公告已读记录。 */
public interface SysReleaseNoteReadMapper
{
    List<String> selectReadVersions(@Param("userId") Long userId);

    int insertIgnore(@Param("userId") Long userId, @Param("version") String version);

    int insertIgnoreBatch(@Param("userId") Long userId, @Param("versions") List<String> versions);
}
