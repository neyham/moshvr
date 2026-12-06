package dev.neyham.moshvr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import dev.neyham.moshvr.data.NavOutcome
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.data.ProfileStore
import dev.neyham.moshvr.data.SettingsStore
import dev.neyham.moshvr.session.HostKeyPrompt
import dev.neyham.moshvr.session.SessionManager

/**
 * The whole app UI, shared verbatim between the 2D panel activity and the
 * immersive panel (hybrid app pattern).
 */
@Composable
fun MoshVrRoot(
    inputAllowed: () -> Boolean,
    sessionManager: SessionManager,
    profileStore: ProfileStore,
    settingsStore: SettingsStore,
    modeSwitchLabel: String,
    onModeSwitch: () -> Unit,
    extraTopBarContent: (@Composable () -> Unit)? = null,
    /** 2D home already rounds the window; clipping again punches gray/white corners. */
    clipCorners: Boolean = true,
    initialFontSizePx: Int = PanelLayout.DEFAULT_FONT_PX,
    startOnHome: Boolean = true,
    spatialDialogs: Boolean = false,
    onSpatialDialogChanged: (Boolean) -> Unit = {},
) {
    var spatialDialogOpen by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf(profileStore.load()) }
    var settings by remember { mutableStateOf(settingsStore.load()) }
    var showHome by rememberSaveable { mutableStateOf(startOnHome) }
    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    var knownHosts by remember { mutableStateOf(sessionManager.knownHosts.list()) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var navHint by remember { mutableStateOf<String?>(null) }
    var navHintSeq by remember { mutableIntStateOf(0) }
    fun showNavHint(message: String) {
        navHint = message
        navHintSeq++
    }
    LaunchedEffect(navHintSeq) {
        if (navHint != null) {
            delay(1_800)
            navHint = null
        }
    }
    // Stores refuse to overwrite a file they could not read or set aside; tell the user.
    fun saving(block: () -> Unit) {
        runCatching(block).onFailure { saveError = it.message ?: "Could not save" }
    }
    var fontSizePx by rememberSaveable { mutableIntStateOf(initialFontSizePx) }

    fun applyNavOutcome(outcome: NavOutcome) {
        val open = sessionManager.active ?: return
        when (outcome) {
            is NavOutcome.CycleLocalTab -> {
                if (sessionManager.sessions.size <= 1) {
                    showNavHint("1 tab · tap + to add")
                } else {
                    sessionManager.cycleActive(outcome.direction)
                    sessionManager.active?.client?.view?.requestFocus()
                }
            }
            is NavOutcome.PageScroll -> {
                open.client.view?.scrollLines(outcome.rows)
                showNavHint(if (outcome.rows < 0) "PgUp" else "PgDn")
            }
            is NavOutcome.WriteBytes -> {
                open.session.write(outcome.payload)
            }
        }
    }

    fun dispatchHorizontalNav(dir: Int) {
        if (!VoicePtt.hasTerminal()) return
        val preset = NavRouter.effectivePreset(settings, sessionManager.active?.profile)
        applyNavOutcome(NavRouter.resolveHorizontal(preset, dir, settings.tmuxPrefix, settings.customNav))
    }

    fun dispatchVerticalNav(dir: Int) {
        if (!VoicePtt.hasTerminal()) return
        val preset = NavRouter.effectivePreset(settings, sessionManager.active?.profile)
        applyNavOutcome(
            NavRouter.resolveVertical(preset, dir, ExtraKeys.PAGE_ROWS, settings.tmuxPrefix, settings.customNav),
        )
    }

    DisposableEffect(sessionManager, settings) {
        // Only while a terminal is on screen, not into a session hidden behind the connections list.
        val cycle: (Int) -> Unit = { dir -> dispatchHorizontalNav(dir) }
        val vertical: (Int) -> Unit = { dir -> dispatchVerticalNav(dir) }
        StickChrome.bindCycleTab(cycle)
        StickChrome.bindCycleWorkspace(vertical)
        // 2D↔VR handoff disposes the old root after the new one binds; don't unbind the new one.
        onDispose {
            StickChrome.unbindCycleTab(cycle)
            StickChrome.unbindCycleWorkspace(vertical)
        }
    }

    MoshVrTheme {
        PanelDialogHost(spatialDialogs, onOpenChanged = {
            spatialDialogOpen = it
            onSpatialDialogChanged(it)
        }) {
            val rootModifier =
                if (clipCorners) {
                    Modifier.fillMaxSize().clip(PanelShape).background(MoshVrColors.Background)
                } else {
                    Modifier.fillMaxSize().background(MoshVrColors.Background)
                }.pointerInput(inputAllowed) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (!inputAllowed()) event.changes.forEach { it.consume() }
                        }
                    }
                }.onPreviewKeyEvent { ev ->
                    if (!inputAllowed()) return@onPreviewKeyEvent true
                    if (spatialDialogOpen) return@onPreviewKeyEvent false
                    val code = when (ev.key) {
                        Key.DirectionUp -> android.view.KeyEvent.KEYCODE_DPAD_UP
                        Key.DirectionDown -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
                        Key.DirectionLeft -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
                        Key.DirectionRight -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                        else -> return@onPreviewKeyEvent false
                    }
                    StickChrome.dispatchKey(
                        0,
                        code,
                        ev.type == KeyEventType.KeyDown,
                        0,
                        sessionManager.active?.client?.view,
                        KeyOrigin.isTyped(ev.nativeKeyEvent),
                    )
                }

            val sessions by sessionManager.sessionsFlow.collectAsState()
            val activeSessionId by sessionManager.activeSessionIdFlow.collectAsState()
            val active = sessions.firstOrNull { it.id == activeSessionId }

            Column(modifier = rootModifier) {
                // Top bar: tabs + actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MoshVrColors.Surface)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        sessions.forEach { open ->
                            val title by open.titleFlow.collectAsState()
                            val finished by open.finishedFlow.collectAsState()
                            val agentKind by open.agentKindFlow.collectAsState()
                            val selected = !showHome && activeSessionId == open.id
                            ChromeText(
                                SessionChrome.tabTitle(title, finished, agentKind?.shortName),
                                if (selected) MoshVrColors.Green else MoshVrColors.TextSecondary,
                            ) {
                                sessionManager.activeSessionId = open.id
                                showHome = false
                                sessionManager.find(open.id)?.client?.view?.requestFocus()
                            }
                            ChromeText("×", MoshVrColors.TextSecondary) { sessionManager.close(open.id) }
                        }
                        ChromeText("+", MoshVrColors.Green) { showHome = true }
                    }
                    ChromeText("A-", MoshVrColors.TextSecondary) { if (fontSizePx > 14) fontSizePx -= 2 }
                    ChromeText("A+", MoshVrColors.TextSecondary) { if (fontSizePx < 64) fontSizePx += 2 }
                    ChromeText("[ ? ]", MoshVrColors.Green) { showShortcuts = true }
                    ChromeText("⚙", MoshVrColors.TextSecondary) {
                        // Hosts accepted since the last look must show up (and be forgettable).
                        knownHosts = sessionManager.knownHosts.list()
                        showSettings = true
                    }
                    extraTopBarContent?.invoke()
                    ChromeText(modeSwitchLabel, MoshVrColors.Green, onClick = onModeSwitch)
                }

                if (showHome || active == null) {
                    ConnectionsScreen(
                        profiles = profiles,
                        onConnect = { profile ->
                            sessionManager.open(profile)
                            showHome = false
                        },
                        onSave = {
                            saving {
                                profiles = profileStore.upsert(it)
                                sessionManager.updateProfile(it)
                            }
                        },
                        onDelete = { saving { profiles = profileStore.delete(it) } },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    TerminalPane(
                        open = active,
                        fontSizePx = fontSizePx,
                        onFontSizeDelta = { delta -> fontSizePx = (fontSizePx + delta).coerceIn(14, 64) },
                        onNavHorizontal = { dir -> dispatchHorizontalNav(dir) },
                        externalHint = navHint,
                        settingsStore = settingsStore,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            saveError?.let { message ->
                WindowSafeAlertDialog(
                    onDismissRequest = { saveError = null },
                    title = { Text("Not saved") },
                    text = { Text(message, color = MoshVrColors.TextSecondary) },
                    confirmButton = {
                        TextButton(onClick = { saveError = null }) { Text("OK", color = MoshVrColors.Green) }
                    },
                )
            }

            if (showSettings) {
                SettingsDialog(
                    current = settingsStore.load(),
                    knownHosts = knownHosts,
                    onDismiss = { showSettings = false },
                    onSave = { updated ->
                        saving {
                            settingsStore.save(updated)
                            settings = updated
                        }
                        showSettings = false
                    },
                    onForgetHost = { entry ->
                        saving { sessionManager.knownHosts.forget(entry.host, entry.port) }
                        knownHosts = sessionManager.knownHosts.list()
                    },
                    onClearKnownHosts = {
                        saving { sessionManager.knownHosts.clearAll() }
                        knownHosts = sessionManager.knownHosts.list()
                    },
                    onAbout = {
                        showSettings = false
                        showAbout = true
                    },
                )
            }
            if (showAbout) {
                AboutDialog(onDismiss = { showAbout = false })
            }
            if (showShortcuts) {
                val activePreset = NavRouter.effectivePreset(settings, sessionManager.active?.profile)
                ShortcutsDialog(
                    preset = activePreset,
                    tmuxPrefix = settings.tmuxPrefix,
                    onDismiss = { showShortcuts = false },
                )
            }
            val hostKeyRequest by HostKeyPrompt.currentFlow.collectAsState()
            hostKeyRequest?.let { request ->
                HostKeyConfirmDialog(
                    request = request,
                    onRespond = { accepted -> HostKeyPrompt.respond(request.id, accepted) },
                )
            }
        }
    }
}

internal fun Modifier.chromeUnfocusable(): Modifier = focusProperties { canFocus = false }

@Composable
internal fun ChromeText(label: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Text(
        label,
        color = color,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        maxLines = 1,
        modifier = Modifier
            .chromeUnfocusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    )
}
