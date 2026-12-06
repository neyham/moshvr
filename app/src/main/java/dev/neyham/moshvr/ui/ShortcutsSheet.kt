package dev.neyham.moshvr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.neyham.moshvr.data.NavPreset
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.data.TmuxPrefix

/** What every control does, shown from the "?" button. Keep in step with ControllerShortcuts. */
object ShortcutsCheatsheet {
    class Section(val title: String, val rows: List<Pair<String, String>>)

    val sections: List<Section>
        get() = sectionsFor(NavPreset.LOCAL_TABS, TmuxPrefix.CTRL_B)

    fun sectionsFor(
        preset: NavPreset,
        tmuxPrefix: TmuxPrefix = TmuxPrefix.CTRL_B,
    ): List<Section> {
        val hDesc = NavRouter.horizontalDescription(preset, tmuxPrefix)
        val vDesc = NavRouter.verticalDescription(preset, tmuxPrefix)
        return listOf(
            Section(
                "Right controller (VR mode · ${preset.shortLabel})",
                listOf(
                    "Trigger" to "Click",
                    "Grip, hold" to "Talk; release to finish (on-headset speech)",
                    "A" to "Enter (sends the dictated text if any)",
                    "B" to "Backspace; while talking: cancel",
                    "Stick ← →" to hDesc,
                    "Stick ↑ ↓" to vDesc,
                    "Stick press" to "Ctrl+C (stick centred; sent on release)",
                ),
            ),
            Section(
                "Left controller (VR mode)",
                listOf(
                    "Trigger" to "Click",
                    "X" to "Show / hide keyboard",
                    "Y" to "Esc",
                    "Stick ↑ ↓" to "Scroll the terminal (hold to speed up)",
                    "Grip + stick" to "Arrow keys (hold to repeat)",
                    "Stick press" to "Tab",
                ),
            ),
            Section(
                "Hands (VR mode)",
                listOf(
                    "Thumb swipe ← →" to "Previous / next moshVR tab",
                    "Thumb tap" to "Enter / leave the construct",
                ),
            ),
            Section(
                "Bottom bar",
                listOf(
                    "🎤 MIC" to "Talk (tap again to stop)",
                    "⌨ KEYB" to "System keyboard",
                    "⏎ ENTER" to "Enter",
                    "⇧TAB" to "Shift+Tab (cycle Claude Code / Codex / OpenCode mode)",
                    "CTRL / ALT" to "Tap for next key; double-tap to lock",
                    "^C" to "Ctrl+C: stop the running command",
                    "◀TAB / TAB▶" to hDesc,
                    "PgUp / PgDn" to "Scroll a page",
                ),
            ),
            Section(
                "Top bar (VR mode)",
                listOf(
                    "[ MOVE ]" to "Then grip the wall to move it; tap again when done",
                    "[ RECENTER ]" to "Put the wall back in front of you",
                    "[ CONSTRUCT ]" to "Digital-rain world instead of passthrough",
                ),
            ),
        )
    }
}

@Composable
fun ShortcutsDialog(
    preset: NavPreset = NavPreset.LOCAL_TABS,
    tmuxPrefix: TmuxPrefix = TmuxPrefix.CTRL_B,
    onDismiss: () -> Unit,
) {
    WindowSafeAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MoshVrColors.Surface,
        title = { Text("Controls · ${preset.shortLabel}") },
        text = {
            Column(
                modifier = androidx.compose.ui.Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ShortcutsCheatsheet.sectionsFor(preset, tmuxPrefix).forEach { section ->
                    Text(
                        section.title,
                        color = MoshVrColors.Green,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    section.rows.forEach { (control, action) ->
                        Row {
                            Text(
                                control,
                                color = MoshVrColors.Green,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                modifier = androidx.compose.ui.Modifier.width(170.dp),
                            )
                            Text(action, color = MoshVrColors.TextSecondary, fontSize = 13.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = MoshVrColors.Green) }
        },
    )
}
