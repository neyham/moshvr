package dev.neyham.moshvr.data

import kotlinx.serialization.Serializable

/**
 * What right-stick pushes and the bottom-bar tab navigation keys do.
 * Defaults to [LOCAL_TABS] so first-time SSH/mosh users get immediate tab switching
 * and page scrolling with zero server-side multiplexer dependencies.
 */
@Serializable
enum class NavPreset(
    val label: String,
    val shortLabel: String,
    val horizontalSummary: String,
    val verticalSummary: String,
) {
    LOCAL_TABS(
        label = "Local tabs (default)",
        shortLabel = "Local",
        horizontalSummary = "Previous / next moshVR tab",
        verticalSummary = "Page Up / Page Down",
    ),
    TMUX(
        label = "tmux",
        shortLabel = "tmux",
        horizontalSummary = "Previous / next tmux window (prefix + p / n)",
        verticalSummary = "Previous / next tmux session (prefix + ( / ))",
    ),
    ZELLIJ(
        label = "Zellij",
        shortLabel = "Zellij",
        horizontalSummary = "Previous / next focus or tab (Alt + ← / →)",
        verticalSummary = "Focus pane up / down (Alt + ↑ / ↓)",
    ),
    HERDR_TUI(
        label = "Herdr TUI (legacy)",
        shortLabel = "Herdr",
        horizontalSummary = "Previous / next herdr tab (Ctrl+B p / n)",
        verticalSummary = "Previous / next herdr workspace (Ctrl+B ↑ / ↓)",
    ),
    CUSTOM(
        label = "Custom sequences",
        shortLabel = "Custom",
        horizontalSummary = "Custom ← / → sequences",
        verticalSummary = "Custom ↑ / ↓ sequences",
    ),
}

@Serializable
enum class TmuxPrefix(val label: String, val payload: String) {
    CTRL_B("Ctrl+B", "\u0002"),
    CTRL_A("Ctrl+A", "\u0001"),
    CTRL_SPACE("Ctrl+Space", "\u0000"),
    CTRL_G("Ctrl+G", "\u0007"),
}

@Serializable
data class CustomNavSequences(
    val left: String = "^Bp",
    val right: String = "^Bn",
    val up: String = "^B\\e[A",
    val down: String = "^B\\e[B",
)

sealed class NavOutcome {
    data class CycleLocalTab(val direction: Int) : NavOutcome()
    data class PageScroll(val rows: Int) : NavOutcome()
    data class WriteBytes(val payload: String) : NavOutcome()
}

object NavRouter {
    const val DEFAULT_PAGE_ROWS = 15

    fun effectivePreset(settings: AppSettings, profile: HostProfile?): NavPreset =
        profile?.navPresetOverride ?: settings.navPreset

    fun resolveHorizontal(
        preset: NavPreset,
        direction: Int,
        tmuxPrefix: TmuxPrefix = TmuxPrefix.CTRL_B,
        custom: CustomNavSequences = CustomNavSequences(),
    ): NavOutcome {
        val prev = direction < 0
        return when (preset) {
            NavPreset.LOCAL_TABS -> NavOutcome.CycleLocalTab(if (prev) -1 else 1)
            NavPreset.TMUX -> NavOutcome.WriteBytes(tmuxPrefix.payload + if (prev) "p" else "n")
            NavPreset.ZELLIJ -> NavOutcome.WriteBytes(if (prev) "\u001b[1;3D" else "\u001b[1;3C")
            NavPreset.HERDR_TUI -> NavOutcome.WriteBytes("\u0002" + if (prev) "p" else "n")
            NavPreset.CUSTOM -> {
                val raw = if (prev) custom.left else custom.right
                val bytes = decodeSequence(raw)
                if (bytes.isEmpty()) NavOutcome.CycleLocalTab(if (prev) -1 else 1)
                else NavOutcome.WriteBytes(bytes)
            }
        }
    }

    fun resolveVertical(
        preset: NavPreset,
        direction: Int,
        pageRows: Int = DEFAULT_PAGE_ROWS,
        tmuxPrefix: TmuxPrefix = TmuxPrefix.CTRL_B,
        custom: CustomNavSequences = CustomNavSequences(),
    ): NavOutcome {
        val up = direction < 0
        return when (preset) {
            NavPreset.LOCAL_TABS -> NavOutcome.PageScroll(if (up) -pageRows else pageRows)
            NavPreset.TMUX -> NavOutcome.WriteBytes(tmuxPrefix.payload + if (up) "(" else ")")
            NavPreset.ZELLIJ -> NavOutcome.WriteBytes(if (up) "\u001b[1;3A" else "\u001b[1;3B")
            NavPreset.HERDR_TUI -> NavOutcome.WriteBytes("\u0002" + if (up) "\u001b[A" else "\u001b[B")
            NavPreset.CUSTOM -> {
                val raw = if (up) custom.up else custom.down
                val bytes = decodeSequence(raw)
                if (bytes.isEmpty()) NavOutcome.PageScroll(if (up) -pageRows else pageRows)
                else NavOutcome.WriteBytes(bytes)
            }
        }
    }

    fun horizontalDescription(preset: NavPreset, tmuxPrefix: TmuxPrefix = TmuxPrefix.CTRL_B): String =
        when (preset) {
            NavPreset.TMUX -> "Previous / next tmux window (${tmuxPrefix.label} p / n)"
            else -> preset.horizontalSummary
        }

    fun verticalDescription(preset: NavPreset, tmuxPrefix: TmuxPrefix = TmuxPrefix.CTRL_B): String =
        when (preset) {
            NavPreset.TMUX -> "Previous / next tmux session (${tmuxPrefix.label} ( / ))"
            else -> preset.verticalSummary
        }

    /**
     * Applies sticky CTRL / ALT modifiers from the extra-key bar to a written payload.
     * - Ctrl + single ASCII letter/`@`/`[`..`_`/`/` -> standard C0 control byte (0x00..0x1F)
     * - Alt + payload -> ESC-prefixed payload (Meta)
     */
    fun applyModifiersToWrite(payload: String, ctrl: Boolean, alt: Boolean): String {
        if ((!ctrl && !alt) || payload.isEmpty()) return payload
        var out = payload
        if (ctrl && out.length == 1) {
            val ch = out[0]
            val ctrlByte = when {
                ch in 'a'..'z' -> ch.code - 'a'.code + 1
                ch in 'A'..'Z' -> ch.code - 'A'.code + 1
                ch == '@' || ch == ' ' -> 0x00
                ch == '[' -> 0x1B
                ch == '\\' -> 0x1C
                ch == ']' -> 0x1D
                ch == '^' -> 0x1E
                ch == '_' || ch == '/' -> 0x1F
                else -> -1
            }
            if (ctrlByte >= 0) out = ctrlByte.toChar().toString()
        }
        if (alt && !out.startsWith("\u001b")) {
            out = "\u001b$out"
        }
        return out
    }

    /**
     * Decodes human-readable terminal escape notation into raw characters:
     * - `^A`..`^Z` -> ASCII 0x01..0x1A, `^@` -> 0x00, `^[` -> ESC
     * - `\e` -> ESC (0x1B), `\r`, `\n`, `\t`, `\\`
     * - `\xHH` -> single 7-bit ASCII byte (`00`..`7F`); values >= 0x80 are ignored to avoid silent UTF-8 expansion
     */
    fun decodeSequence(input: String): String {
        if (input.isEmpty()) return ""
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '^' && i + 1 < input.length) {
                val next = input[i + 1].uppercaseChar()
                when {
                    next in 'A'..'Z' -> {
                        out.append((next.code - 'A'.code + 1).toChar())
                        i += 2
                        continue
                    }
                    next == '@' -> {
                        out.append('\u0000')
                        i += 2
                        continue
                    }
                    next == '[' -> {
                        out.append('\u001b')
                        i += 2
                        continue
                    }
                }
            } else if (ch == '\\' && i + 1 < input.length) {
                when (input[i + 1]) {
                    'e', 'E' -> {
                        out.append('\u001b')
                        i += 2
                        continue
                    }
                    'r' -> {
                        out.append('\r')
                        i += 2
                        continue
                    }
                    'n' -> {
                        out.append('\n')
                        i += 2
                        continue
                    }
                    't' -> {
                        out.append('\t')
                        i += 2
                        continue
                    }
                    '\\' -> {
                        out.append('\\')
                        i += 2
                        continue
                    }
                    'x' -> {
                        if (i + 3 < input.length) {
                            val byte = input.substring(i + 2, i + 4).toIntOrNull(16)
                            if (byte != null && byte in 0x00..0x7F) {
                                out.append(byte.toChar())
                                i += 4
                                continue
                            }
                        }
                    }
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }
}
