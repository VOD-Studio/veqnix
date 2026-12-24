package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.mapper.GameRoomAccessMapper;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GameRoomAccessServiceTest
{
    private static final long OWNER = 1L;
    private static final long FRIEND = 2L;
    private static final long STRANGER = 3L;

    private final GameRoomAccessMapper mapper = mock(GameRoomAccessMapper.class);
    private final GameRoomAccessService service = new GameRoomAccessService(mapper);

    @Test
    void missingModeIsPublicAndUnknownModeIsRejected()
    {
        assertEquals("PUBLIC", GameRoomAccessService.normalize(null));
        assertEquals("CODE", GameRoomAccessService.normalize(" code "));
        assertThrows(ServiceException.class, () -> GameRoomAccessService.normalize("SECRET"));
    }

    @Test
    void codeRoomsNeedTheRoomNumber()
    {
        assertThrows(ServiceException.class, () -> service.requireAllowed("CODE", OWNER, FRIEND, false));
        assertDoesNotThrow(() -> service.requireAllowed("CODE", OWNER, STRANGER, true));
        assertDoesNotThrow(() -> service.requireAllowed("PUBLIC", OWNER, STRANGER, false));
    }

    @Test
    void friendRoomsRejectStrangersEvenWithTheRoomNumber()
    {
        when(mapper.isFriend(OWNER, FRIEND)).thenReturn(true);
        assertDoesNotThrow(() -> service.requireAllowed("FRIEND", OWNER, FRIEND, false));
        assertThrows(ServiceException.class, () -> service.requireAllowed("FRIEND", OWNER, STRANGER, false));
        assertThrows(ServiceException.class, () -> service.requireAllowed("FRIEND", OWNER, STRANGER, true));
    }
}
