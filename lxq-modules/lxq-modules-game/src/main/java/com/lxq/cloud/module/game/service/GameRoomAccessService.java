package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.mapper.GameRoomAccessMapper;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Objects;

/** 多人房间的加入方式。接受房主邀请入座不受限制。 */
@Service
@RequiredArgsConstructor
public class GameRoomAccessService
{
    /** 所有人都能在大厅看到并加入 */
    public static final String PUBLIC = "PUBLIC";

    /** 只有房主的好友能看到并加入 */
    public static final String FRIEND = "FRIEND";

    /** 不在大厅显示，凭房间号加入 */
    public static final String CODE = "CODE";

    private final GameRoomAccessMapper accessMapper;

    public static String normalize(String mode)
    {
        if (mode == null || mode.isBlank())
        {
            return PUBLIC;
        }
        String value = mode.strip().toUpperCase(Locale.ROOT);
        if (!PUBLIC.equals(value) && !FRIEND.equals(value) && !CODE.equals(value))
        {
            throw new ServiceException("加入方式只能是 PUBLIC、FRIEND 或 CODE");
        }
        return value;
    }

    /** byRoomNo 为 true 表示输入房间号加入。 */
    public void requireAllowed(String mode, Long ownerId, Long userId, boolean byRoomNo)
    {
        if (Objects.equals(ownerId, userId))
        {
            return;
        }
        if (CODE.equals(mode) && !byRoomNo)
        {
            throw new ServiceException("该房间需要输入房间号加入");
        }
        if (FRIEND.equals(mode) && !accessMapper.isFriend(ownerId, userId))
        {
            throw new ServiceException("该房间仅限房主的好友加入");
        }
    }
}
