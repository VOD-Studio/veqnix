package com.lxq.cloud.module.game.dto;

import lombok.Data;

import java.util.List;

/**
 * 牛马杀应答请求（活跃询问应答与收集制提交统一入口）。
 *
 * @author lxq
 */
@Data
public class NmsReplyRequest
{
    /** yes/no */
    private String choice;

    /** 响应牌 uid（无所d谓/请假/已读不回/护盾弃牌/拼点选牌等） */
    private List<Long> cardUids;

    /** 载荷座位（投票目标/OKR 追加目标/老板裁决/追加罚款对象） */
    private Integer payloadSeat;

    /** 技能编码（团队协作救援标记） */
    private String skillCode;

    /** 装备槽（备用） */
    private String slot;
}
