package com.lxq.monomer.local;

import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.security.aspect.InnerAuthAspect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InnerLocalCallsTest
{
    @AfterEach
    void clear()
    {
        SecurityContextHolder.remove();
        InnerAuthAspect.endLocalInner();
    }

    @Test
    void nestedInvokeKeepsOuterInnerFlag()
    {
        boolean stillInner = InnerLocalCalls.invoke(() -> {
            InnerLocalCalls.invoke(() -> "inner");
            return InnerAuthAspect.isLocalInner();
        });
        assertTrue(stillInner, "内层调用结束后外层仍应处于内部调用中");
        assertFalse(InnerAuthAspect.isLocalInner(), "最外层结束后清除");
    }

    @Test
    void invokeAsDoesNotLeakIdentityOntoPooledThread()
    {
        // 池化线程上原本没有身份
        Long seen = InnerLocalCalls.invokeAs(Map.of(SecurityConstants.DETAILS_USER_ID, "5",
                SecurityConstants.DETAILS_USERNAME, "bob"), SecurityContextHolder::getUserId);
        assertEquals(5L, seen);
        assertNull(SecurityContextHolder.getUserId(), "调用结束后不得残留覆盖的身份");
        assertEquals("", SecurityContextHolder.getUserName());
    }

    @Test
    void invokeAsRestoresPreviousIdentity()
    {
        SecurityContextHolder.setUserId("7");
        SecurityContextHolder.setUserName("carol");
        InnerLocalCalls.invokeAs(Map.of(SecurityConstants.DETAILS_USER_ID, "5"), () -> null);
        assertEquals(7L, SecurityContextHolder.getUserId());
        assertEquals("carol", SecurityContextHolder.getUserName());
    }
}
