package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 狼人杀座位视图。
 *
 * <p>脱敏红线：role 仅在 本人视角 / 狼人看同伴 / 终局全员亮牌 时填充，其余恒 null；
 * deathCause（毒杀/刀杀区分）只在终局公开，进行中死亡只给 deathDay。
 *
 * @author lxq
 */
@Data
public class WerewolfSeatVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private Integer seatNo;

    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    private Boolean isBot;

    /** 等待期准备标记（仅展示，满员房主即可开始） */
    private Integer ready;
    /** 是否胜方（结算写入；大厅卡片/历史用） */
    private Integer isWinner;

    /** 是否存活（进行中） */
    private Boolean alive;

    /** 身份（脱敏见类注释；枚举名，如 WEREWOLF） */
    private String role;

    /** 身份中文名（与 role 同步填充） */
    private String roleLabel;

    /** 死亡天数（1=第一夜/第一天；存活 0） */
    private Integer deathDay;

    /** 死因（仅终局填充） */
    private String deathCause;

    /** 再来一局意愿 */
    private Integer rematch;
}
