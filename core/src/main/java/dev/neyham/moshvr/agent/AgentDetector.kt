package dev.neyham.moshvr.agent

enum class AgentKind(
    val displayName: String,
    val shortName: String,
) {
    CLAUDE_CODE("Claude Code", "Claude"),
    CODEX("Codex", "Codex"),
    OPENCODE("OpenCode", "OpenCode"),
    GEMINI_CLI("Gemini CLI", "Gemini"),
    AIDER("Aider", "Aider"),
}

data class AgentSnapshot(
    val kind: AgentKind?,
    val status: String?,
)

/**
 * Leading + trailing throttle gate for visible-screen scans so high-throughput PTY output
 * never floods background workers while still guaranteeing a final scan once output settles.
 */
class AgentScanGate(
    private val minIntervalMs: Long = DEFAULT_INTERVAL_MS,
) {
    private var lastScanAtMs: Long = Long.MIN_VALUE / 2
    private var trailingScheduled: Boolean = false

    enum class Decision {
        SCAN_NOW,
        SCHEDULE_TRAILING,
        IGNORE,
    }

    @Synchronized
    fun onActivity(nowMs: Long): Decision {
        if (nowMs - lastScanAtMs >= minIntervalMs) {
            lastScanAtMs = nowMs
            trailingScheduled = false
            return Decision.SCAN_NOW
        }
        if (!trailingScheduled) {
            trailingScheduled = true
            return Decision.SCHEDULE_TRAILING
        }
        return Decision.IGNORE
    }

    @Synchronized
    fun completeTrailing(nowMs: Long) {
        trailingScheduled = false
        lastScanAtMs = nowMs
    }

    @Synchronized
    fun tryAcquire(nowMs: Long): Boolean = onActivity(nowMs) == Decision.SCAN_NOW

    @Synchronized
    fun reset() {
        lastScanAtMs = Long.MIN_VALUE / 2
        trailingScheduled = false
    }

    companion object {
        const val DEFAULT_INTERVAL_MS = 1_200L
    }
}

/**
 * Heuristic detection of AI coding agents from the visible terminal screen.
 * Transport-independent: works over plain SSH, mosh, and inside tmux.
 * Runs strictly on local visible text; never logs or transmits terminal output.
 */
object AgentDetector {

    private data class Signature(val kind: AgentKind, val patterns: List<Regex>)

    private val SPINNER_LINE_RE = Regex("""^[✻✳✶✽·⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏]""")
    private val APPROVAL_LINE_RE = Regex("""(\[y/n\]|allow once|approve|press enter to confirm)""", RegexOption.IGNORE_CASE)

    // Specific tool signatures come before Claude so generic hints like "esc to interrupt"
    // or "? for shortcuts" (used by Codex, Gemini CLI, Antigravity CLI, etc.) never mislabel them.
    private val signatures = listOf(
        Signature(
            AgentKind.CODEX,
            listOf(
                Regex("""openai codex""", RegexOption.IGNORE_CASE),
                Regex("""\bcodex\s+(v?\d|session|is working)""", RegexOption.IGNORE_CASE),
                Regex("""ctrl\+c to exit \| "/" to see commands""", RegexOption.IGNORE_CASE),
            ),
        ),
        Signature(
            AgentKind.OPENCODE,
            listOf(Regex("""\bopencode(\s+v?\d|\.ai|\s+session)""", RegexOption.IGNORE_CASE)),
        ),
        Signature(
            AgentKind.GEMINI_CLI,
            listOf(Regex("""\bgemini[\s-]cli\b|gemini-2\.\d|gemini-3""", RegexOption.IGNORE_CASE)),
        ),
        Signature(
            AgentKind.AIDER,
            listOf(Regex("""\baider\s+v\d""", RegexOption.IGNORE_CASE)),
        ),
        Signature(
            AgentKind.CLAUDE_CODE,
            listOf(
                Regex("""claude\s+code\s+v?\d|welcome to claude code""", RegexOption.IGNORE_CASE),
                Regex("""bypass permissions on|shift\+tab to cycle""", RegexOption.IGNORE_CASE),
                Regex("""[✻✳✶✽·]\s+(Percolating|Musing|Clauding|Thinking|Working|Running)\b.*esc to interrupt""", RegexOption.IGNORE_CASE),
            ),
        ),
    )

    fun detect(screenText: String): AgentKind? {
        for (sig in signatures) {
            if (sig.patterns.any { it.containsMatchIn(screenText) }) return sig.kind
        }
        return null
    }

    /** Returns both the detected agent and its active status; clears stale status when no agent is visible. */
    fun inspect(visibleScreen: String): AgentSnapshot {
        val kind = detect(visibleScreen) ?: return AgentSnapshot(null, null)
        return AgentSnapshot(kind, statusLine(visibleScreen))
    }

    /**
     * Returns a compact active status line only while the agent is visibly working or prompting,
     * returning null when idle so the top-right HUD does not permanently obscure terminal text.
     */
    fun statusLine(screenText: String): String? {
        val lines = screenText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val status = lines.lastOrNull { line ->
            line.contains("esc to interrupt", ignoreCase = true) ||
                SPINNER_LINE_RE.containsMatchIn(line) ||
                APPROVAL_LINE_RE.containsMatchIn(line)
        }
        return status?.take(60)
    }
}
