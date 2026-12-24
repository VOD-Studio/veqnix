package com.lxq.yunmenhu

import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    @Test fun oldOrMissingEnginesNeverLoadThePortal() {
        assertEquals(Engine.UPDATE, Engine.check("52.0.2743.100", true))
        assertEquals(Engine.UPDATE, Engine.check("124.0", false))
        assertEquals(Engine.PROBE, Engine.check(null, true))
        assertEquals(Engine.PROBE, Engine.check("111.0", true))
    }
}
