package com.lxq.cloud.module.game.dto;

import com.lxq.cloud.module.game.werewolf.engine.WerewolfRuleConfig;
import lombok.Data;

/**
 * 狼人杀创建房间请求（rule 为空或部分字段为空时取默认规则；服务端 normalize 后落 rule_json）。
 *
 * @author lxq
 */
@Data
public class WerewolfCreateRoomRequest
{
    /** 板子配置（空取预设板子；服务端 normalize 后落 rule_json） */
    private WerewolfRuleConfig rule;

    /** 创建即机器人补满开局（房主 1 人 + 机器人补满板子人数） */
    private Boolean withBots;

    /** 谁能加入（PUBLIC 所有人 / FRIEND 房主的好友 / CODE 凭房间号，默认 PUBLIC） */
    private String accessMode;
}
