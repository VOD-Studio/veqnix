package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 对战邀请实体（同房间同一时刻仅一个 PENDING；发出新邀请前旧的先失效）。
 *
 * @author lxq
 */
@Data
@TableName("game_invite")
public class GameInvite implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 游戏类型编码（冗余，列表展示免 JOIN 房间） */
    private String gameType;

    /** 邀请人（房主）用户ID */
    private Long inviterId;

    /** 受邀人用户ID */
    private Long inviteeId;

    /** 状态（GameInviteStatus.code：PENDING/ACCEPTED/REJECTED/EXPIRED/CANCELED） */
    private String status;

    /** 过期时间（PENDING 超过此时间不可接受，查询时惰性置 EXPIRED） */
    private LocalDateTime expireTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
