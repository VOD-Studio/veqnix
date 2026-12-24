package com.lxq.cloud.module.im.group.bot;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 群机器人可扩展能力注册中心：自动聚合容器中所有 {@link ImGroupBotCapability} Bean。
 *
 * <p>未来新增任何群内功能时，只需新增一个 {@code @Component implements ImGroupBotCapability}，
 * 即可零侵入自动接入机器人工具箱。</p>
 */
@Component
public class ImGroupBotCapabilityRegistry
{
    private final List<ImGroupBotCapability> capabilities;
    private final Map<String, ImGroupBotCapability> byName;

    @Autowired
    public ImGroupBotCapabilityRegistry(@Autowired(required = false) List<ImGroupBotCapability> discovered)
    {
        if (discovered == null || discovered.isEmpty())
        {
            this.capabilities = List.of();
            this.byName = Map.of();
            return;
        }
        List<ImGroupBotCapability> sorted = discovered.stream()
                .filter(c -> c != null && c.name() != null && !c.name().isBlank())
                .sorted(Comparator.comparing(ImGroupBotCapability::name))
                .toList();
        Map<String, ImGroupBotCapability> map = new LinkedHashMap<>();
        for (ImGroupBotCapability cap : sorted)
        {
            map.putIfAbsent(cap.name(), cap);
        }
        this.capabilities = List.copyOf(map.values());
        this.byName = Collections.unmodifiableMap(map);
    }

    public List<ImGroupBotCapability> all()
    {
        return capabilities;
    }

    public ImGroupBotCapability find(String name)
    {
        return name == null ? null : byName.get(name);
    }

    /** 汇总已挂载能力标签，供大模型系统提示词动态感知当前全部群内操作能力。 */
    public String summarizeForPrompt()
    {
        if (capabilities.isEmpty())
        {
            return "暂无额外群操作插件";
        }
        return capabilities.stream()
                .map(c -> c.displayLabel() + "(" + c.name() + ")")
                .collect(Collectors.joining("、"));
    }
}
