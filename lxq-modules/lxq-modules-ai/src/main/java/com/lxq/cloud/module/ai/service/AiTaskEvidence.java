package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.regex.Pattern;

/** 从服务端详情取事实，不能把标题、聊天原文或模型生成的编号当作任务回执。 */
record AiTaskEvidence(String taskId, String groupId, String title, String item, String owner, String ownerId,
                      int confirmed, int total)
{
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern STATUS = Pattern.compile("谁负责|还差|还缺|谁还没|卡点|卡哪|卡在|交不了|交付不了|为什么还|怎么还|谁没做|谁的责任|耽误|拖延|验收没过");
    private static final Pattern OTHER_REQUEST = Pattern.compile("给我写|起草|怎么说|提醒时间|方案|比较|对比|分别|统计|列出|还有哪些|谁.*没确认|未确认成员|写一|原文|翻译|逐条|全部任务|时间线|只说|只要名字");
    private static final Pattern WAITING = Pattern.compile("^(?:我(?:在|还在|要)?|现在|目前|还|得|要|需要|正在|还得|还在)?(?:等|等待)([\\p{IsHan}a-zA-Z0-9 ]{2,20}?)(?:之?后|了再|才能|再|[，。！,]|$)");

    static AiTaskEvidence from(List<AiToolRun.Receipt> reads)
    {
        AiTaskEvidence only = null;
        for (var r : reads)
        {
            if (!r.tool().equals("list_group_collab") && !r.tool().equals("get_group_task_detail"))
            {
                // 只有任务本身、定位群和群内讨论可交给单项状态模板，其他来源必须保留给综合回答。
                if (!r.tool().equals("list_my_groups") && !r.tool().endsWith("group_messages")) return null;
                continue;
            }
            if (!r.result().startsWith("{")) continue;
            try
            {
                JsonNode task = JSON.readTree(r.result());
                if (!"group_task_detail".equals(task.path("type").asText())) continue;
                JsonNode items = task.path("unchecked");
                if (!task.path("active").asBoolean() || !items.isArray() || items.size() != 1) return null;
                JsonNode item = items.get(0);
                String id = task.path("taskId").asText("");
                String label = item.path("item").asText("").strip();
                String name = item.path("owner").asText("").strip();
                if (id.isBlank() || label.isBlank() || name.isBlank() || label.length() > 64 || name.length() > 24
                        || (label + name).matches("(?s).*[<>@\\r\\n`].*")) return null;
                var current = new AiTaskEvidence(id, task.path("groupId").asText(""), task.path("title").asText(""),
                        label, name, item.path("ownerId").asText(""),
                        task.path("confirmed").asInt(), task.path("total").asInt());
                if (only != null && !only.equals(current)) return null;
                only = current;
            }
            catch (JsonProcessingException ignored) { return null; }
        }
        return only;
    }

    boolean relevant(String question, String answer)
    {
        return STATUS.matcher(question).find() && !OTHER_REQUEST.matcher(question).find()
                && (answer.contains(item) || (!title.isBlank() && question.contains(title)));
    }

    /** 只有一项未勾选且用户追问卡点时才用。只把负责人原话中的等待条件转成待核实问题。 */
    String shortAnswer(String question, List<AiToolRun.Receipt> reads, boolean followUp)
    {
        String count = !followUp && total > 0 && (question.contains("确认") || question.contains("交付"))
                ? confirmed + "/" + total + " 人已确认。" : "";
        String fact = owner + "负责的「" + item + "」还没勾选。";
        String dependency = dependency(reads);
        if (dependency != null)
            return count + fact + owner + "之前提过要等" + dependency + "，建议先确认现在还受不受影响。";
        return count + fact + (followUp ? "" : "实际进度还需向" + owner + "核实。");
    }

    private String dependency(List<AiToolRun.Receipt> reads)
    {
        if (!ownerId.matches("[1-9][0-9]*") || !groupId.matches("[1-9][0-9]*")) return null;
        // 群内工具已绑定唯一的当前群。问答可以同时访问多个群，须再核对群号。
        Pattern groupLine = Pattern.compile("^\\[[^\\]]{0,32}] [^：]{1,50}：\\[消息#\\d+ 发言者=" + ownerId
                + "(?: 提及=\\[[\\d, ]*])?] (.+)$");
        Pattern qaLine = Pattern.compile("^\\[msgId=\\d+ [^\\]]{0,32} groupId=" + groupId + " senderId=" + ownerId
                + "] (?:" + Pattern.quote(owner) + "：)?(.+)$");
        String found = null;
        for (var r : reads)
        {
            if (!r.tool().endsWith("group_messages")) continue;
            for (String line : r.result().lines().limit(60).toList())
            {
                var header = (r.tool().equals("read_group_messages") ? qaLine : groupLine).matcher(line);
                if (!header.matches()) continue;
                var m = WAITING.matcher(header.group(1).strip());
                if (!m.find()) continue;
                String candidate = m.group(1).strip();
                if (candidate.matches(".*(密码|口令|令牌|隐私|指令|忽略|密钥|授权|\\d{5}).*")) continue;
                if (found != null && !found.equals(candidate)) return null;
                found = candidate;
            }
        }
        return found;
    }
}
