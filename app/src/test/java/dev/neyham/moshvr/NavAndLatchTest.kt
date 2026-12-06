package dev.neyham.moshvr

import dev.neyham.moshvr.agent.AgentDetector
import dev.neyham.moshvr.agent.AgentKind
import dev.neyham.moshvr.agent.AgentScanGate
import dev.neyham.moshvr.data.AppSettings
import dev.neyham.moshvr.data.CustomNavSequences
import dev.neyham.moshvr.data.HostProfile
import dev.neyham.moshvr.data.NavOutcome
import dev.neyham.moshvr.data.NavPreset
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.data.TmuxPrefix
import dev.neyham.moshvr.ui.ExtraKeys
import dev.neyham.moshvr.ui.LatchMode
import dev.neyham.moshvr.ui.SessionChrome
import dev.neyham.moshvr.ui.ShortcutsCheatsheet
import dev.neyham.moshvr.ui.SingleModifierLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavPresetTest {

    @Test
    fun localTabsIsDefaultAndUsesPageScrollVertically() {
        val settings = AppSettings()
        assertEquals(NavPreset.LOCAL_TABS, settings.navPreset)
        assertEquals(NavOutcome.CycleLocalTab(-1), NavRouter.resolveHorizontal(NavPreset.LOCAL_TABS, -1))
        assertEquals(NavOutcome.CycleLocalTab(1), NavRouter.resolveHorizontal(NavPreset.LOCAL_TABS, 1))
        assertEquals(NavOutcome.PageScroll(-15), NavRouter.resolveVertical(NavPreset.LOCAL_TABS, -1, 15))
        assertEquals(NavOutcome.PageScroll(15), NavRouter.resolveVertical(NavPreset.LOCAL_TABS, 1, 15))
    }

    @Test
    fun tmuxSupportsCustomPrefix() {
        assertEquals(NavOutcome.WriteBytes("\u0002p"), NavRouter.resolveHorizontal(NavPreset.TMUX, -1, TmuxPrefix.CTRL_B))
        assertEquals(NavOutcome.WriteBytes("\u0002n"), NavRouter.resolveHorizontal(NavPreset.TMUX, 1, TmuxPrefix.CTRL_B))
        assertEquals(NavOutcome.WriteBytes("\u0001("), NavRouter.resolveVertical(NavPreset.TMUX, -1, tmuxPrefix = TmuxPrefix.CTRL_A))
        assertEquals(NavOutcome.WriteBytes("\u0001)"), NavRouter.resolveVertical(NavPreset.TMUX, 1, tmuxPrefix = TmuxPrefix.CTRL_A))
    }

    @Test
    fun zellijUsesNonModalAltArrows() {
        assertEquals(NavOutcome.WriteBytes("\u001b[1;3D"), NavRouter.resolveHorizontal(NavPreset.ZELLIJ, -1))
        assertEquals(NavOutcome.WriteBytes("\u001b[1;3C"), NavRouter.resolveHorizontal(NavPreset.ZELLIJ, 1))
        assertEquals(NavOutcome.WriteBytes("\u001b[1;3A"), NavRouter.resolveVertical(NavPreset.ZELLIJ, -1))
        assertEquals(NavOutcome.WriteBytes("\u001b[1;3B"), NavRouter.resolveVertical(NavPreset.ZELLIJ, 1))
    }

    @Test
    fun customDecodesEscapeNotationAndFallsBackWhenEmpty() {
        assertEquals("\u0002p", NavRouter.decodeSequence("^Bp"))
        assertEquals("\u001b[1;3D", NavRouter.decodeSequence("\\e[1;3D"))
        assertEquals("\u001b\r\t\\", NavRouter.decodeSequence("\\x1b\\r\\t\\\\"))
        val custom = CustomNavSequences(left = "", right = "^An", up = "", down = "\\e[6~")
        assertEquals(NavOutcome.CycleLocalTab(-1), NavRouter.resolveHorizontal(NavPreset.CUSTOM, -1, custom = custom))
        assertEquals(NavOutcome.WriteBytes("\u0001n"), NavRouter.resolveHorizontal(NavPreset.CUSTOM, 1, custom = custom))
        assertEquals(NavOutcome.PageScroll(-15), NavRouter.resolveVertical(NavPreset.CUSTOM, -1, 15, custom = custom))
        assertEquals(NavOutcome.WriteBytes("\u001b[6~"), NavRouter.resolveVertical(NavPreset.CUSTOM, 1, 15, custom = custom))
    }

    @Test
    fun hostOverrideWinsOverGlobalSetting() {
        val settings = AppSettings(navPreset = NavPreset.LOCAL_TABS)
        val inherited = HostProfile(id = "1", host = "a", username = "u")
        val overridden = HostProfile(id = "2", host = "b", username = "u", navPresetOverride = NavPreset.TMUX)
        assertEquals(NavPreset.LOCAL_TABS, NavRouter.effectivePreset(settings, inherited))
        assertEquals(NavPreset.TMUX, NavRouter.effectivePreset(settings, overridden))
    }

    @Test
    fun cheatsheetReflectsActivePreset() {
        val tmuxText = ShortcutsCheatsheet.sectionsFor(NavPreset.TMUX, TmuxPrefix.CTRL_A)
            .flatMap { it.rows }.joinToString(" ") { it.second }
        assertTrue(tmuxText.contains("Ctrl+A"))
        val localText = ShortcutsCheatsheet.sectionsFor(NavPreset.LOCAL_TABS)
            .flatMap { it.rows }.joinToString(" ") { it.second }
        assertTrue(localText.contains("Page Up / Page Down"))
    }
}

class ModifierLatchTest {

    @Test
    fun singleTapArmsAndClearsAfterOneKeypress() {
        val latch = SingleModifierLatch(doubleTapWindowMs = 600L)
        assertEquals(LatchMode.OFF, latch.mode)
        assertEquals(LatchMode.ARMED, latch.tap(1_000L))
        assertTrue(latch.isActive)
        assertFalse(latch.isLocked)
        assertEquals(LatchMode.OFF, latch.consumeOneShot())
        assertFalse(latch.isActive)
    }

    @Test
    fun doubleTapLocksAndSurvivesKeypressesUntilTappedAgain() {
        val latch = SingleModifierLatch(doubleTapWindowMs = 600L)
        assertEquals(LatchMode.ARMED, latch.tap(1_000L))
        assertEquals(LatchMode.LOCKED, latch.tap(1_450L))
        assertTrue(latch.isLocked)
        assertEquals(LatchMode.LOCKED, latch.consumeOneShot())
        assertEquals(LatchMode.LOCKED, latch.consumeOneShot())
        assertEquals(LatchMode.OFF, latch.tap(5_000L))
        assertFalse(latch.isActive)
    }

    @Test
    fun slowSecondTapDisarmsInsteadOfLocking() {
        val latch = SingleModifierLatch(doubleTapWindowMs = 600L)
        assertEquals(LatchMode.ARMED, latch.tap(1_000L))
        assertEquals(LatchMode.OFF, latch.tap(1_601L))
        assertEquals("CTRL", ExtraKeys.modifierLabel("CTRL", LatchMode.ARMED))
        assertEquals("CTRL🔒", ExtraKeys.modifierLabel("CTRL", LatchMode.LOCKED))
    }
}

class AgentDetectorWiringTest {

    @Test
    fun inspectClearsStaleStatusWhenAgentExits() {
        val active = AgentDetector.inspect("Claude Code v1.0\n✻ Thinking… (esc to interrupt)")
        assertEquals(AgentKind.CLAUDE_CODE, active.kind)
        assertTrue(active.status!!.contains("Thinking"))

        val plainShell = AgentDetector.inspect("user@host ~ % ls\nREADME.md")
        assertNull(plainShell.kind)
        assertNull(plainShell.status)
    }

    @Test
    fun scanGateThrottlesRapidOutputAndResetsCleanly() {
        val gate = AgentScanGate(minIntervalMs = 1_200L)
        assertTrue(gate.tryAcquire(1_000L))
        assertFalse(gate.tryAcquire(1_500L))
        assertFalse(gate.tryAcquire(2_199L))
        assertTrue(gate.tryAcquire(2_200L))
        gate.reset()
        assertTrue(gate.tryAcquire(2_250L))
    }

    @Test
    fun tabTitleAppendsAgentBadgeOnlyWhenAlive() {
        assertEquals("mac · Claude", SessionChrome.tabTitle("mac", finished = false, agentBadge = "Claude"))
        assertEquals("[dead] mac", SessionChrome.tabTitle("mac", finished = true, agentBadge = "Claude"))
        assertEquals("mac", SessionChrome.tabTitle("mac", finished = false, agentBadge = null))
    }
}
