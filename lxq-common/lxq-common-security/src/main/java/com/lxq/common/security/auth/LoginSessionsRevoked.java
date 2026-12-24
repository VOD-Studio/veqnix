package com.lxq.common.security.auth;

import java.util.Set;

/** 一批已注销的登录会话，用于关闭本实例持有的实时连接。 */
public record LoginSessionsRevoked(Long userId, Set<String> userKeys)
{
}
