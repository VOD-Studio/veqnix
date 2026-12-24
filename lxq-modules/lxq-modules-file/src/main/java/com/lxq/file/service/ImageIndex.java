package com.lxq.file.service;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** 由单个后台线程写入。pending=2 在中断后仍需强制重建，普通扫描不能覆盖它。 */
final class ImageIndex
{
    private final JdbcTemplate jdbc;

    ImageIndex(JdbcTemplate jdbc)
    {
        this.jdbc = jdbc;
    }

    void discover(String path, long bytes)
    {
        jdbc.update("INSERT IGNORE INTO sys_image_resource (source_path, original_bytes) VALUES (?, ?)", path, bytes);
    }

    boolean pending(String path)
    {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sys_image_resource WHERE source_path=? AND pending>0",
                Integer.class, path) > 0;
    }

    void remove(String path)
    {
        jdbc.update("DELETE FROM sys_image_resource WHERE source_path=?", path);
    }

    void absent(String path)
    {
        jdbc.update("""
                UPDATE sys_image_resource SET source_absent=TRUE, source_version=NULL, original_bytes=0,
                    original_width=NULL, original_height=NULL, s_bytes=0, m_bytes=0, l_bytes=0, last_error=NULL,
                    pending=0, updated_at=CURRENT_TIMESTAMP(3) WHERE source_path=?
                """, path);
    }

    int plan(boolean retry, boolean rebuild)
    {
        if (rebuild) jdbc.update("UPDATE sys_image_resource SET pending = 2");
        else jdbc.update("UPDATE sys_image_resource SET pending = 1 WHERE pending = 0"
                + (retry ? " AND last_error IS NOT NULL" : ""));
        return jdbc.queryForObject("SELECT COUNT(*) FROM sys_image_resource WHERE pending > 0", Integer.class);
    }

    record Work(String path, boolean force) {}

    List<Work> next()
    {
        return jdbc.query("SELECT source_path, pending FROM sys_image_resource WHERE pending > 0 ORDER BY pending DESC LIMIT 32",
                (rs, row) -> new Work(rs.getString(1), rs.getInt(2) == 2));
    }

    void save(String path, long bytes, ImageVariants.Result result, long small, long medium, long large)
    {
        jdbc.update("""
                UPDATE sys_image_resource SET source_version=?, original_bytes=?, original_width=?, original_height=?,
                    s_bytes=?, m_bytes=?, l_bytes=?, last_error=NULL, source_absent=FALSE,
                    compress_version=2, retry_count=0, pending=0, updated_at=CURRENT_TIMESTAMP(3)
                WHERE source_path=?
                """, result.version(), bytes, result.width(), result.height(), small, medium, large, path);
    }

    void fail(String path, long bytes, String message, long small, long medium, long large)
    {
        jdbc.update("""
                UPDATE sys_image_resource SET source_version=NULL, original_bytes=?, original_width=NULL,
                    original_height=NULL, s_bytes=?, m_bytes=?, l_bytes=?, last_error=?, pending=0,
                    source_absent=FALSE, retry_count=retry_count+1,
                    updated_at=CURRENT_TIMESTAMP(3) WHERE source_path=?
                """, bytes, small, medium, large, message, path);
    }

    List<ImageMaintenance.Failure> errors()
    {
        return jdbc.query("""
                SELECT source_path, last_error FROM sys_image_resource
                WHERE last_error IS NOT NULL ORDER BY updated_at DESC LIMIT 20
                """, (rs, row) -> new ImageMaintenance.Failure(rs.getString(1), rs.getString(2)));
    }

    record Totals(long total, long completed, long failed, long original, long small, long medium, long large, long absent) {}

    Totals totals()
    {
        return jdbc.queryForObject("""
                SELECT COUNT(*), COUNT(source_version), COUNT(last_error), SUM(original_bytes),
                    SUM(s_bytes), SUM(m_bytes), SUM(l_bytes), SUM(CASE WHEN source_absent THEN 1 ELSE 0 END) FROM sys_image_resource
                """, (rs, row) -> new Totals(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
                rs.getLong(5), rs.getLong(6), rs.getLong(7), rs.getLong(8)));
    }
}
