package dev.neyham.moshvr

import android.view.InputDevice
import android.view.KeyEvent
import dev.neyham.moshvr.agent.AgentDetector
import dev.neyham.moshvr.agent.AgentKind
import dev.neyham.moshvr.agent.AgentScanGate
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.session.MoshBootstrap
import dev.neyham.moshvr.session.TerminfoInstaller
import dev.neyham.moshvr.ui.TerminalPointer
import dev.neyham.moshvr.ui.VoicePtt
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreInternalsRegressionTest {

    @Test
    fun startCommandForcesUtf8Locale() {
        assertTrue(MoshBootstrap.SERVER_START_COMMAND.contains("LANG="))
        assertTrue(MoshBootstrap.SERVER_START_COMMAND.contains("LC_ALL="))
        assertTrue(MoshBootstrap.SERVER_START_COMMAND.contains("exec mosh-server new -c 256"))
        assertTrue(MoshBootstrap.SERVER_START_COMMAND.contains("/opt/homebrew/bin"))
        assertTrue(MoshBootstrap.SERVER_START_COMMAND.contains("export PATH=\"\$PATH:"))
    }

    @Test
    fun parseConnectReadsHandshake() {
        val ep = MoshBootstrap.parseConnect("noise\nMOSH CONNECT 60001 8Yu9wVVpYgIAQr05nu8J5Q\n")
        assertNotNull(ep)
        assertEquals(60001, ep!!.port)
        assertEquals("8Yu9wVVpYgIAQr05nu8J5Q", ep.key)
        assertNull(MoshBootstrap.parseConnect("mosh-server needs a UTF-8 native locale"))
    }

    @Test
    fun bootstrapOutputIsBounded() {
        val keep = MoshBootstrap.KEEP_BYTES
        val b = ByteArrayOutputStream()
        repeat(100) {
            b.write(ByteArray(8192) { 'x'.code.toByte() })
            MoshBootstrap.keepTail(b)
            assertTrue(b.size() <= keep * 2)
        }
        b.write("MOSH CONNECT 60001 abcdefghijklmnopqrstuv\n".toByteArray())
        MoshBootstrap.keepTail(b)
        assertTrue(MoshBootstrap.CONNECT_RE.containsMatchIn(b.toString("UTF-8")))
    }

    @Test
    fun terminfoCountsAsInstalledOnlyWhenComplete() {
        val root = Files.createTempDirectory("terminfo").toFile()
        try {
            assertFalse(TerminfoInstaller.complete(root))
            File(root, "x").mkdirs()
            File(root, "x/xterm-256color").writeText("ti")
            assertFalse(TerminfoInstaller.complete(root))
            File(root, "78").mkdirs()
            File(root, "78/xterm-256color").writeText("")
            assertFalse(TerminfoInstaller.complete(root))
            File(root, "78/xterm-256color").writeText("ti")
            assertTrue(TerminfoInstaller.complete(root))
        } finally {
            root.deleteRecursively()
        }
    }
}

class CoreReviewFixesTest {

    @Test
    fun agentScanGateSupportsLeadingAndTrailingEdge() {
        val gate = AgentScanGate(minIntervalMs = 1_200L)
        assertEquals(AgentScanGate.Decision.SCAN_NOW, gate.onActivity(1_000L))
        // Activity inside the cooldown schedules exactly one trailing rescan.
        assertEquals(AgentScanGate.Decision.SCHEDULE_TRAILING, gate.onActivity(1_200L))
        assertEquals(AgentScanGate.Decision.IGNORE, gate.onActivity(1_500L))
        gate.completeTrailing(2_400L)
        assertEquals(AgentScanGate.Decision.SCHEDULE_TRAILING, gate.onActivity(2_500L))
        assertEquals(AgentScanGate.Decision.SCAN_NOW, gate.onActivity(3_700L))
    }

    @Test
    fun agentDetectorAvoidsGenericFalsePositivesAndIdleHud() {
        // Generic footer text used by Antigravity CLI / Codex / Gemini CLI must not trigger Claude.
        assertNull(AgentDetector.detect("? for shortcuts\nesc to interrupt"))
        assertEquals(AgentKind.CODEX, AgentDetector.detect("OpenAI Codex v0.9\nesc to interrupt\n? for shortcuts"))
        assertEquals(AgentKind.GEMINI_CLI, AgentDetector.detect("gemini-2.5-pro\n? for shortcuts"))

        // Idle Claude Code screen: badge shown, but status is null so HUD does not obscure terminal.
        val idleClaude = AgentDetector.inspect("Welcome to Claude Code v1.0\n> ")
        assertEquals(AgentKind.CLAUDE_CODE, idleClaude.kind)
        assertNull(idleClaude.status)

        // Working Claude Code screen: active spinner status is shown.
        val busyClaude = AgentDetector.inspect("Claude Code v1.0\n✻ Percolating… (esc to interrupt)")
        assertEquals(AgentKind.CLAUDE_CODE, busyClaude.kind)
        assertTrue(busyClaude.status!!.contains("Percolating"))
    }

    @Test
    fun extraKeyModifiersTransformWrittenPayloads() {
        assertEquals("\u001f", NavRouter.applyModifiersToWrite("/", ctrl = true, alt = false))
        assertEquals("\u001b\r", NavRouter.applyModifiersToWrite("\r", ctrl = false, alt = true))
        assertEquals("\u001b/", NavRouter.applyModifiersToWrite("/", ctrl = false, alt = true))
        assertEquals("\u0001", NavRouter.applyModifiersToWrite("a", ctrl = true, alt = false))
        assertEquals("\u001b", NavRouter.applyModifiersToWrite("\u001b", ctrl = false, alt = true))
    }

    @Test
    fun hexDecoderRejectsNonAsciiBytesAbove0x7F() {
        assertEquals("\u001b", NavRouter.decodeSequence("\\x1b"))
        // 0x80+ must not silently decode into multi-byte UTF-8.
        assertEquals("\\xff", NavRouter.decodeSequence("\\xff"))
    }

    @Test
    fun voicePttStackRestoresMainWindowWhenPopupUnbinds() {
        val mainToken = Any()
        val popupToken = Any()
        var mainHits = 0
        var popupHits = 0
        VoicePtt.bind(mainToken, toggle = { mainHits++ }, cancel = {})
        VoicePtt.bind(popupToken, toggle = { popupHits++ }, cancel = {})
        try {
            val src = InputDevice.SOURCE_GAMEPAD
            assertTrue(VoicePtt.dispatch(src, KeyEvent.KEYCODE_BUTTON_X, true, 0))
            assertEquals(1, popupHits)
            assertEquals(0, mainHits)

            // Closing the popup unbinds it and restores main window ownership cleanly.
            VoicePtt.unbind(popupToken)
            assertTrue(VoicePtt.hasTerminal())
            assertTrue(VoicePtt.dispatch(src, KeyEvent.KEYCODE_BUTTON_X, true, 0))
            assertEquals(1, mainHits)
        } finally {
            VoicePtt.unbind(popupToken)
            VoicePtt.unbind(mainToken)
        }
    }

    @Test
    fun swallowedControllerKeyUpDoesNotClearArmedModifier() {
        // Controller ray-click confirm keys must NOT clear a freshly-armed CTRL/ALT latch.
        assertFalse(TerminalPointer.shouldConsumeOneShotOnKeyUp(InputDevice.SOURCE_MOUSE, KeyEvent.KEYCODE_DPAD_CENTER, false))
        assertFalse(TerminalPointer.shouldConsumeOneShotOnKeyUp(InputDevice.SOURCE_MOUSE, KeyEvent.KEYCODE_ENTER, false))
        assertFalse(TerminalPointer.shouldConsumeOneShotOnKeyUp(InputDevice.SOURCE_GAMEPAD, KeyEvent.KEYCODE_BUTTON_A, false))
        // Modifier keys themselves must NOT clear the latch.
        assertFalse(TerminalPointer.shouldConsumeOneShotOnKeyUp(InputDevice.SOURCE_KEYBOARD, KeyEvent.KEYCODE_CTRL_LEFT, true))
        // Real keyboard non-modifier keys (e.g. Left arrow, Tab) DO consume the one-shot latch.
        assertTrue(TerminalPointer.shouldConsumeOneShotOnKeyUp(InputDevice.SOURCE_KEYBOARD, KeyEvent.KEYCODE_DPAD_LEFT, false))
        assertTrue(TerminalPointer.shouldConsumeOneShotOnKeyUp(InputDevice.SOURCE_KEYBOARD, KeyEvent.KEYCODE_TAB, false))
    }
}
