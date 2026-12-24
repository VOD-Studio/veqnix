package com.lxq.cloud.module.game.nms.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.enums.NmsAskKind;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 牛马杀交互询问与任务载体（全部随 state_json 快照持久化，重启可恢复现场）。
 *
 * @author lxq
 */
public final class NmsInterop
{
    private NmsInterop()
    {
    }

    /** 工作队列任务（kind 分派 + JSON 上下文；引擎内逐个执行，执行中可继续入队） */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NmsTask
    {
        private String kind;

        private JsonNode ctx;

        public NmsTask(Enum<?> kind, JsonNode ctx)
        {
            this.kind = kind.name();
            this.ctx = ctx;
        }
    }

    /** 单活跃询问：同一时刻全桌至多一个，deadline 由服务层定时器驱动 */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NmsAsk
    {
        private String kind;

        /** 被询问座位 */
        private int seat;

        /** 截止时间（epoch 毫秒；0 表示无时限——仅理论存在） */
        private long deadline;

        /** 上下文（来源/目标/卡牌 uid 等小对象） */
        private JsonNode ctx;

        public NmsAsk(Enum<?> kind, int seat, long deadline, JsonNode ctx)
        {
            this.kind = kind.name();
            this.seat = seat;
            this.deadline = deadline;
            this.ctx = ctx;
        }
    }

    /** 多人收集（绩效投票/常驻卡 2 选 1）：并行提交、统一截止、全员交齐或超时按缺省处理 */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NmsCollect
    {
        private String kind;

        private long deadline;

        /** 尚未提交的座位 */
        private List<Integer> pending = new ArrayList<>();

        /** 已提交：seat → payload（投票=目标座位；选卡=技能编码） */
        private Map<Integer, JsonNode> replies = new LinkedHashMap<>();

        /** 收集说明（投票轮次/发放档位等） */
        private JsonNode ctx;
    }

    /** 公开日志行（广播全员；措辞已做身份脱敏——出局前不写身份名） */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NmsLogEntry
    {
        private long no;

        private String text;

        /** 展示分类：action/damage/heal/money/death/system（前端配色） */
        private String tag;
    }

    /** 经济流水（审计用：仅本人视角与公账条目对外可见，他人金额私密） */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NmsEcoLog
    {
        private long no;

        /** -1 表示公司公账 */
        private int seat;

        private int before;

        private int change;

        private int after;

        private String reason;

        private long at;
    }

    /** 桌面出牌记录（公开环形缓冲：谁打出了哪些牌 + 简短动作词；前端只展示当前轮次的牌） */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NmsTablePlay
    {
        private long no;

        /** 出牌时所在轮次（整圈结算后旧轮记录不再展示） */
        private int round;

        private int seat;

        private List<NmsCard> cards;

        private String text;
    }
}
