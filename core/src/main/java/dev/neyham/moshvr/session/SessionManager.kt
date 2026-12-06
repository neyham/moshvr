package dev.neyham.moshvr.session

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import dev.neyham.moshvr.agent.AgentDetector
import dev.neyham.moshvr.agent.AgentKind
import dev.neyham.moshvr.agent.AgentScanGate
import dev.neyham.moshvr.data.HostProfile
import dev.neyham.moshvr.data.KnownHostsStore
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One open terminal tab: a Termux-based session plus UI state. The session object
 * outlives any particular TerminalView (2D panel vs immersive/spatial panels can reattach).
 * State is exposed via pure Kotlin [StateFlow] so both Quest and PICO UI runtimes observe it
 * without sharing Compose runtime versions.
 */
class OpenSession(
    val id: String,
    profile: HostProfile,
    val client: ViewTerminalSessionClient,
    session: TerminalSession,
) {
    private val _profile = MutableStateFlow(profile)
    val profileFlow: StateFlow<HostProfile> = _profile.asStateFlow()
    var profile: HostProfile
        get() = _profile.value
        set(value) { _profile.value = value }

    private val _session = MutableStateFlow(session)
    val sessionFlow: StateFlow<TerminalSession> = _session.asStateFlow()
    /** Replaced in place on reconnect, so the tab keeps its id, title and composer draft. */
    var session: TerminalSession
        get() = _session.value
        set(value) { _session.value = value }

    private val _title = MutableStateFlow(profile.displayName)
    val titleFlow: StateFlow<String> = _title.asStateFlow()
    var title: String
        get() = _title.value
        set(value) { _title.value = value }

    private val _finished = MutableStateFlow(false)
    val finishedFlow: StateFlow<Boolean> = _finished.asStateFlow()
    var finished: Boolean
        get() = _finished.value
        set(value) { _finished.value = value }

    /** Host-key prompt owner of the current connection attempt; new on every reconnect. */
    var connectOwner = ""

    private val _composerDraft = MutableStateFlow("")
    val composerDraftFlow: StateFlow<String> = _composerDraft.asStateFlow()
    /** Unsent composer text; survives 2D↔VR Activity handoff. Never auto-sent. */
    var composerDraft: String
        get() = _composerDraft.value
        set(value) { _composerDraft.value = value }

    private val _agentKind = MutableStateFlow<AgentKind?>(null)
    val agentKindFlow: StateFlow<AgentKind?> = _agentKind.asStateFlow()
    /** Locally detected CLI coding agent on the visible terminal screen (throttled + trailing). */
    var agentKind: AgentKind?
        get() = _agentKind.value
        set(value) { _agentKind.value = value }

    private val _agentStatus = MutableStateFlow<String?>(null)
    val agentStatusFlow: StateFlow<String?> = _agentStatus.asStateFlow()
    var agentStatus: String?
        get() = _agentStatus.value
        set(value) { _agentStatus.value = value }

    internal val agentScanGate = AgentScanGate()
    @Volatile internal var trailingScanJob: Job? = null
}

/**
 * Routes Termux session callbacks to whichever TerminalView is currently attached.
 */
class ViewTerminalSessionClient(
    private val onFinished: () -> Unit,
    private val onTitle: (String?) -> Unit,
    private val onScreenChanged: (TerminalSession) -> Unit = {},
    private val onEnterAfterFinished: (TerminalSession) -> Unit = {},
) : TerminalSessionClient {

    @Volatile
    var view: TerminalView? = null

    override fun onTextChanged(changedSession: TerminalSession) {
        view?.onScreenUpdated()
        onScreenChanged(changedSession)
    }

    override fun onTitleChanged(changedSession: TerminalSession) {
        onTitle(changedSession.title)
    }

    override fun onSessionFinished(finishedSession: TerminalSession) = onFinished()

    override fun onEnterAfterFinished(finishedSession: TerminalSession) = onEnterAfterFinished.invoke(finishedSession)

    override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
        val v = view ?: return
        val clipboard = v.context.getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("terminal", text ?: ""))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val v = view ?: return
        val clipboard = v.context.getSystemService(android.content.ClipboardManager::class.java)
        val text = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(v.context)?.toString()
        if (!text.isNullOrEmpty()) session?.emulator?.paste(text)
    }

    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) {
        view?.onScreenUpdated()
    }

    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) {}
    override fun getTerminalCursorStyle(): Int? = null

    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
}

/** One host-key prompt owner per connection attempt in a tab. */
object ConnectOwner {
    fun next(tabId: String): String = "$tabId#${UUID.randomUUID()}"
}

/** App-wide registry of open sessions, shared across activities and spatial windows. */
class SessionManager(private val appContext: Context) {

    private val _sessions = MutableStateFlow<List<OpenSession>>(emptyList())
    val sessionsFlow: StateFlow<List<OpenSession>> = _sessions.asStateFlow()
    val sessions: List<OpenSession> get() = _sessions.value

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionIdFlow: StateFlow<String?> = _activeSessionId.asStateFlow()
    var activeSessionId: String?
        get() = _activeSessionId.value
        set(value) { _activeSessionId.value = value }

    /** Sessions currently hosted in an independent spatial window (e.g. PICO OS 6 Pop-Out). */
    private val _poppedOutIds = MutableStateFlow<Set<String>>(emptySet())
    val poppedOutIdsFlow: StateFlow<Set<String>> = _poppedOutIds.asStateFlow()
    val poppedOutIds: Set<String> get() = _poppedOutIds.value

    val knownHosts = KnownHostsStore(appContext)
    private val scanScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    val active: OpenSession?
        get() = _sessions.value.firstOrNull { it.id == _activeSessionId.value }

    fun find(id: String): OpenSession? = _sessions.value.firstOrNull { it.id == id }

    fun markPoppedOut(id: String) {
        if (find(id) != null) _poppedOutIds.value = _poppedOutIds.value + id
    }

    fun markDocked(id: String) {
        _poppedOutIds.value = _poppedOutIds.value - id
    }

    /** Updates live sessions matching [updated.id] so Edit Host changes take effect immediately. */
    fun updateProfile(updated: HostProfile) {
        _sessions.value.forEach { open ->
            if (open.profile.id == updated.id) {
                val previousDefault = open.profile.displayName
                open.profile = updated
                if (open.title == previousDefault) {
                    open.title = updated.displayName
                }
            }
        }
    }

    /** Open a session for the profile, choosing the transport it asks for. */
    fun open(profile: HostProfile): OpenSession {
        val id = UUID.randomUUID().toString()
        lateinit var open: OpenSession
        val client = ViewTerminalSessionClient(
            onFinished = {
                open.trailingScanJob?.cancel()
                open.trailingScanJob = null
                open.finished = true
                open.agentKind = null
                open.agentStatus = null
            },
            onTitle = { title -> if (!title.isNullOrBlank()) open.title = title },
            onScreenChanged = { changed -> scheduleAgentScan(open, changed) },
            onEnterAfterFinished = { finished -> if (open.session === finished) reconnect(open.id) },
        )
        val owner = ConnectOwner.next(id)
        open = OpenSession(id, profile, client, newSession(profile, owner, client))
        open.connectOwner = owner
        _sessions.value = _sessions.value + open
        _activeSessionId.value = id
        return open
    }

    private fun scheduleAgentScan(open: OpenSession, changed: TerminalSession) {
        if (open.finished || open.session !== changed) return
        when (open.agentScanGate.onActivity(SystemClock.uptimeMillis())) {
            AgentScanGate.Decision.SCAN_NOW -> runAgentScan(open, changed)
            AgentScanGate.Decision.SCHEDULE_TRAILING -> {
                open.trailingScanJob?.cancel()
                open.trailingScanJob = scanScope.launch {
                    delay(AgentScanGate.DEFAULT_INTERVAL_MS)
                    open.agentScanGate.completeTrailing(SystemClock.uptimeMillis())
                    runAgentScan(open, changed)
                }
            }
            AgentScanGate.Decision.IGNORE -> Unit
        }
    }

    private fun runAgentScan(open: OpenSession, target: TerminalSession) {
        val snapshotOnMain = Runnable {
            if (open.finished || open.session !== target) return@Runnable
            val emu = target.emulator ?: return@Runnable
            val visible = runCatching {
                emu.getSelectedText(0, 0, emu.mColumns, emu.mRows)
            }.getOrNull() ?: return@Runnable
            scanScope.launch {
                val snap = AgentDetector.inspect(visible)
                mainHandler.post {
                    if (!open.finished && open.session === target) {
                        open.agentKind = snap.kind
                        open.agentStatus = snap.status
                    }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            snapshotOnMain.run()
        } else {
            mainHandler.post(snapshotOnMain)
        }
    }

    /** Start a fresh connection in an existing tab whose session has ended. */
    fun reconnect(id: String) {
        val open = find(id) ?: return
        if (open.session.isRunning) return
        // Cancelling an owner is permanent, so the retry gets a fresh one and can prompt again.
        HostKeyPrompt.cancelOwner(open.connectOwner)
        runCatching { open.session.finishIfRunning() }
        open.trailingScanJob?.cancel()
        open.trailingScanJob = null
        open.finished = false
        open.agentKind = null
        open.agentStatus = null
        open.agentScanGate.reset()
        open.title = open.profile.displayName
        val owner = ConnectOwner.next(id)
        open.connectOwner = owner
        // The attached TerminalView sees the new session and attaches it, which starts the connect.
        open.session = newSession(open.profile, owner, open.client)
    }

    private fun newSession(profile: HostProfile, owner: String, client: ViewTerminalSessionClient): TerminalSession =
        if (profile.useMosh) {
            MoshTerminalSession(appContext, profile, knownHosts, owner, client)
        } else {
            TransportTerminalSession(SshTransport(profile, knownHosts, owner), profile.startupCommand, client)
        }

    /** Cycle the active session tab. */
    fun cycleActive(direction: Int) {
        val list = _sessions.value
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == _activeSessionId.value }
        val next = dev.neyham.moshvr.ui.SessionChrome.cycleIndex(index, list.size, direction)
        if (next >= 0) _activeSessionId.value = list[next].id
    }

    fun close(id: String) {
        val list = _sessions.value
        val open = list.firstOrNull { it.id == id } ?: return
        open.trailingScanJob?.cancel()
        open.trailingScanJob = null
        HostKeyPrompt.cancelOwner(open.connectOwner)
        runCatching { open.session.finishIfRunning() }
        _poppedOutIds.value = _poppedOutIds.value - id
        val remaining = list.filterNot { it.id == id }
        _sessions.value = remaining
        if (_activeSessionId.value == id) {
            _activeSessionId.value = remaining.lastOrNull()?.id
        }
    }

    fun closeAll() {
        _sessions.value.toList().forEach { close(it.id) }
    }
}
