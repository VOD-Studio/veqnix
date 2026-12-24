package com.lxq.cloud.module.game.rule;

import com.lxq.common.core.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 游戏规则注册表（typeCode → GameRuleService 策略路由）。
 *
 * <p>Spring 注入全部实现自动建表；新增游戏实现加 @Component 即自动接入，无需改本类。
 *
 * @author lxq
 */
@Component
public class GameRuleRegistry
{
    private final Map<String, GameRuleService> rules;

    public GameRuleRegistry(List<GameRuleService> ruleServices)
    {
        this.rules = ruleServices.stream()
                .collect(Collectors.toMap(GameRuleService::typeCode, Function.identity()));
    }

    public GameRuleService require(String typeCode)
    {
        GameRuleService rule = rules.get(typeCode);
        if (rule == null)
        {
            throw new ServiceException("暂不支持该游戏类型");
        }
        return rule;
    }
}
