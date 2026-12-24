package com.lxq.yunmenhu

import org.junit.Assert.*
import org.junit.Test

class StartupTest {
    @Test fun lostRendererCanOnlyResumeOnceOnASafePage() {
        val startup = Startup()
        assertEquals(Failure.DOCUMENT, startup.timeout())
        startup.document = true
        assertEquals(Failure.NOT_READY, startup.timeout())
        startup.ready = true
        assertNull(startup.timeout())
        assertFalse(startup.canRebuild(null))
        assertTrue(startup.canRebuild("/jobs"))
        assertFalse(startup.canRebuild("/jobs"))
    }
}
