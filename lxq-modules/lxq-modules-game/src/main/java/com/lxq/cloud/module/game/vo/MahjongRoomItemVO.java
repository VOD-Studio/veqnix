package com.lxq.cloud.module.game.vo;

import com.lxq.cloud.module.game.mahjong.engine.MahjongRuleConfig;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 大厅/历史房间卡片。
 *
 * @author lxq
 */
@Data
public class MahjongRoomItemVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** 谁能加入（PUBLIC/FRIEND/CODE） */
    private String accessMode;

    /** 约定总局数，单局为空 */
    private Integer matchRounds;

    /** 当前第几局，单局为空 */
    private Integer matchRound;

    private String gameType;

    private String status;

    private Integer includeHonors;

    /** 规则 JSON 原文（SQL 带出，服务层解析为 rule；不出接口） */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String ruleJson;

    /** 房间规则（解析自 rule_json；大厅卡片如实展示） */
    private MahjongRuleConfig rule;

    /** 牌池总张数 112/136 */
    private Integer poolSize;

    private String ruleSummary;

    private String result;

    private String resultLabel;

    private Integer winnerSeat;

    private Integer moveCount;

    private Integer turnNo;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private List<MahjongSeatVO> seats = new ArrayList<>();

    private Integer mySeat;

    private Boolean myWinner;

    private Integer myScore;
}
