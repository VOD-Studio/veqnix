package com.lxq.cloud.module.game.vo;

import com.lxq.cloud.module.game.werewolf.engine.WerewolfRuleConfig;
import lombok.Data;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 大厅/历史房间卡片（SQL 带出 rule_json 原文,服务层解析为 rule；不出接口）。
 *
 * @author lxq
 */
@Data
public class WerewolfRoomItemVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** 谁能加入（PUBLIC/FRIEND/CODE） */
    private String accessMode;

    private String gameType;

    private String status;

    /** 规则 JSON 原文（SQL 带出,服务层解析；不出接口） */
    @JsonIgnore
    private String ruleJson;

    /** 房间板子（解析自 rule_json；大厅卡片如实展示） */
    private WerewolfRuleConfig rule;

    private String ruleSummary;

    /** 板子人数（列表筛选/满员判断） */
    private Integer playerCount;

    private String result;

    private String resultLabel;

    private Integer winnerSeat;

    private Integer moveCount;

    private Integer dayNo;

    private String phase;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private List<WerewolfSeatVO> seats = new ArrayList<>();

    private Integer mySeat;

    private Boolean myWinner;
}
