package com.lxq.cloud.module.im.group.bot.capabilities;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 群机器人工具参数解析辅助类，容错处理大模型返回的字符串、数字、布尔与时间格式。
 */
final class BotArgParser
{
    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ISO_LOCAL_DATE_TIME
    );

    private BotArgParser()
    {
    }

    static String str(Map<String, Object> args, String key)
    {
        if (args == null) return "";
        Object v = args.get(key);
        return v == null ? "" : String.valueOf(v).trim();
    }

    static Integer intVal(Map<String, Object> args, String key, Integer defaultVal)
    {
        if (args == null) return defaultVal;
        Object v = args.get(key);
        if (v == null) return defaultVal;
        if (v instanceof Number n) return n.intValue();
        try
        {
            return Integer.parseInt(String.valueOf(v).trim());
        }
        catch (NumberFormatException e)
        {
            return defaultVal;
        }
    }

    static Long longVal(Map<String, Object> args, String key, Long defaultVal)
    {
        if (args == null) return defaultVal;
        Object v = args.get(key);
        if (v == null) return defaultVal;
        if (v instanceof Number n) return n.longValue();
        try
        {
            return Long.parseLong(String.valueOf(v).trim());
        }
        catch (NumberFormatException e)
        {
            return defaultVal;
        }
    }

    static boolean boolVal(Map<String, Object> args, String key, boolean defaultVal)
    {
        if (args == null) return defaultVal;
        Object v = args.get(key);
        if (v == null) return defaultVal;
        if (v instanceof Boolean b) return b;
        String s = String.valueOf(v).trim().toLowerCase();
        if ("true".equals(s) || "1".equals(s) || "yes".equals(s)) return true;
        if ("false".equals(s) || "0".equals(s) || "no".equals(s)) return false;
        return defaultVal;
    }

    static List<String> stringList(Map<String, Object> args, String key)
    {
        if (args == null) return List.of();
        Object v = args.get(key);
        if (v == null) return List.of();
        List<String> out = new ArrayList<>();
        if (v instanceof Collection<?> col)
        {
            for (Object item : col)
            {
                if (item != null)
                {
                    String s = String.valueOf(item).trim();
                    if (!s.isEmpty()) out.add(s);
                }
            }
            return out;
        }
        String raw = String.valueOf(v).trim();
        if (!raw.isEmpty())
        {
            for (String part : raw.split("[,，\\n|、;；]+"))
            {
                String s = part.trim();
                if (!s.isEmpty()) out.add(s);
            }
        }
        return out;
    }

    static LocalDateTime dateTime(Map<String, Object> args, String key)
    {
        String raw = str(args, key);
        if (raw.isEmpty()) return null;
        for (DateTimeFormatter fmt : DATE_FORMATS)
        {
            try
            {
                return LocalDateTime.parse(raw, fmt);
            }
            catch (Exception ignored)
            {
            }
        }
        return null;
    }
}
