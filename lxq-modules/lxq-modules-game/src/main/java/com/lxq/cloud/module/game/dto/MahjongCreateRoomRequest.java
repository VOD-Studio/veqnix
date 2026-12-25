package com.lxq.cloud.module.game.dto;

import com.lxq.cloud.module.game.mahjong.engine.MahjongRuleConfig;
import lombok.Data;

/**
 * 红中麻将创建房间请求（rule 为空或部分字段为空时取默认规则；服务端 normalize 后落 rule_json）。
 *
 * @author lxq
 */
@Data
public class MahjongCreateRoomRequest
{
    /** 规则配置（重点 includeHonors：关=112 张，开=136 张） */
    private MahjongRuleConfig rule;

    /** 创建即机器人补满开局（1 人 + 3 机器人单开一桌） */
    private Boolean withBots;

    /** 谁能加入（PUBLIC 所有人 / FRIEND 房主的好友 / CODE 凭房间号，默认 PUBLIC） */
    private String accessMode;

    /** 打几局（4/8/16），不传只打一局 */
    private Integer rounds;
}
