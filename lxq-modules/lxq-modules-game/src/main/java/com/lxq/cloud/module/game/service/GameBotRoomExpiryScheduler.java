package com.lxq.cloud.module.game.service;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** 机器人代开的空房间统一清理器，五分钟内无人入座即解散。 */
@Component
@RequiredArgsConstructor
public class GameBotRoomExpiryScheduler
{
    private final GameRoomService gomoku;
    private final DdzRoomService ddz;
    private final MahjongRoomService mahjong;
    private final NmsRoomService nms;
    private final WerewolfRoomService werewolf;

    @Scheduled(fixedDelay = 60_000L)
    public void sweep()
    {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(5);
        gomoku.expireBotOpenRooms();
        ddz.expireBotOpenRooms(cutoff);
        mahjong.expireBotOpenRooms(cutoff);
        nms.expireBotOpenRooms(cutoff);
        werewolf.expireBotOpenRooms(cutoff);
    }
}
