package com.lxq.cloud.module.game.mapper;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DISTINCT 查询严格模式回归（2026-09-18 生产事故）：
 * 生产 MySQL 8.4 开启 ONLY_FULL_GROUP_BY 相关严格行为——SELECT DISTINCT 的 ORDER BY
 * 若引用未出现在 SELECT 列表中的列，直接 error 3065 拒绝执行（本地 3307 未开该模式，
 * 开发期无法暴露；斗地主/牛马杀的 selectActiveByUser 曾同时中招）。
 * 本测试静态扫描 game 模块全部 Mapper 源码的 @Select SQL，固化该约束，不依赖数据库模式。
 *
 * @author lxq
 */
class DistinctOrderByTest
{
    private static final Pattern SELECT_BLOCK = Pattern.compile("@Select\\(\"\"\"(.*?)\"\"\"\\)", Pattern.DOTALL);
    private static final Pattern ORDER_BY_COL = Pattern.compile("ORDER\\s+BY\\s+([\\w.`]+(?:\\s+(?:DESC|ASC))?(?:\\s*,\\s*[\\w.`]+(?:\\s+(?:DESC|ASC))?)*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COLUMN_REF = Pattern.compile("[`\\w]*\\.([\\w`]+)");

    @Test
    void distinctQueriesMustNotOrderByColumnsOutsideSelectList() throws IOException
    {
        Path mapperRoot = Paths.get("src/main/java/com/lxq/cloud/module/game/mapper");
        assertTrue(Files.isDirectory(mapperRoot), "Mapper 源码目录不存在（工作目录应为模块根）");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(mapperRoot))
        {
            files.filter(p -> p.toString().endsWith(".java")).forEach(path ->
            {
                String source;
                try
                {
                    source = Files.readString(path, StandardCharsets.UTF_8);
                }
                catch (IOException exception)
                {
                    throw new IllegalStateException(exception);
                }
                Matcher block = SELECT_BLOCK.matcher(source);
                while (block.find())
                {
                    String sql = block.group(1);
                    if (!sql.toUpperCase().contains("DISTINCT"))
                    {
                        continue;
                    }
                    Matcher order = ORDER_BY_COL.matcher(sql);
                    if (!order.find())
                    {
                        continue;
                    }
                    String orderClause = order.group(1);
                    String selectPart = sql.substring(0, order.start());
                    Matcher col = COLUMN_REF.matcher(orderClause);
                    while (col.find())
                    {
                        String column = col.group(1).replace("`", "");
                        if (!selectPart.contains(column))
                        {
                            violations.add(path.getFileName() + " 的 SQL：DISTINCT 查询 ORDER BY 引用了 SELECT 列表外的列 '" + column + "'（生产严格模式 error 3065）");
                        }
                    }
                }
            });
        }
        assertTrue(violations.isEmpty(),
                "存在违反 MySQL 严格模式的 SQL：\n" + String.join("\n", violations));
    }
}
