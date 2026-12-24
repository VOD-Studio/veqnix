package com.lxq.cloud.module.game.werewolf.engine;

/**
 * 开局座位输入（服务层从 game_werewolf_seat 装配；机器人由服务层补位并标 bot）。
 *
 * @param userId 座位用户（机器人为负虚拟 ID）
 * @param bot 是否机器人
 * @param nickName 昵称（机器人由服务层起 AI 名）
 * @author lxq
 */
public record WerewolfSeatInit(long userId, boolean bot, String nickName)
{
}
