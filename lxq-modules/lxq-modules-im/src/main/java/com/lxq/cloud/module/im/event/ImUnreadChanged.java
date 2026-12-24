package com.lxq.cloud.module.im.event;

/** 已读事务提交后也要唤醒读者自己的其他设备。 */
public record ImUnreadChanged(Long userId) {}
