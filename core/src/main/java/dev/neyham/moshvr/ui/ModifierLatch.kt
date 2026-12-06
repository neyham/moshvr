package dev.neyham.moshvr.ui

/**
 * Three-state sticky modifier latch (inspired by Moshi & Blink Smart Keys,
 * tuned with a generous 600 ms window for VR ray/pinch clicking):
 *
 * - OFF -> tap -> ARMED (applies to the next single keypress, then clears)
 * - ARMED -> tap within [DOUBLE_TAP_WINDOW_MS] -> LOCKED (stays on until tapped again)
 * - ARMED -> tap after [DOUBLE_TAP_WINDOW_MS] -> OFF
 * - LOCKED -> tap -> OFF
 */
enum class LatchMode {
    OFF,
    ARMED,
    LOCKED,
}

class SingleModifierLatch(
    private val doubleTapWindowMs: Long = DOUBLE_TAP_WINDOW_MS,
) {
    var mode: LatchMode = LatchMode.OFF
        private set

    private var armedAtMs: Long = Long.MIN_VALUE / 2

    val isActive: Boolean get() = mode != LatchMode.OFF
    val isLocked: Boolean get() = mode == LatchMode.LOCKED

    fun tap(nowMs: Long): LatchMode {
        mode = when (mode) {
            LatchMode.OFF -> {
                armedAtMs = nowMs
                LatchMode.ARMED
            }
            LatchMode.ARMED -> {
                if (nowMs - armedAtMs in 0..doubleTapWindowMs) LatchMode.LOCKED else LatchMode.OFF
            }
            LatchMode.LOCKED -> LatchMode.OFF
        }
        return mode
    }

    /** Clears one-shot ARMED state after a keypress; preserves LOCKED state. */
    fun consumeOneShot(): LatchMode {
        if (mode == LatchMode.ARMED) mode = LatchMode.OFF
        return mode
    }

    fun reset() {
        mode = LatchMode.OFF
    }

    companion object {
        const val DOUBLE_TAP_WINDOW_MS = 600L
    }
}
