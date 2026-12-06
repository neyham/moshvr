package dev.neyham.moshvr.pico

import dev.neyham.moshvr.data.NavOutcome
import dev.neyham.moshvr.data.NavPreset
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.ui.LatchMode
import dev.neyham.moshvr.ui.SingleModifierLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PicoAppSmokeTest {

    @Test
    fun picoSharesCoreNavigationAndModifierLatch() {
        assertEquals("MoshVrSessionWindow", SESSION_WINDOW_ID)
        assertEquals("session_id", ARG_SESSION_ID)
        assertEquals(NavOutcome.CycleLocalTab(1), NavRouter.resolveHorizontal(NavPreset.LOCAL_TABS, 1))
        assertEquals(NavOutcome.PageScroll(-15), NavRouter.resolveVertical(NavPreset.LOCAL_TABS, -1, 15))
        val latch = SingleModifierLatch()
        assertEquals(LatchMode.ARMED, latch.tap(100))
        assertEquals(LatchMode.LOCKED, latch.tap(400))
        assertTrue(latch.isLocked)
    }
}
