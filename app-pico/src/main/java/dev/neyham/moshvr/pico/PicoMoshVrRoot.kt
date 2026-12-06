package dev.neyham.moshvr.pico

import android.os.Bundle
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import dev.neyham.moshvr.data.AppSettings
import dev.neyham.moshvr.data.AuthMethod
import dev.neyham.moshvr.data.CryptoStore
import dev.neyham.moshvr.data.CustomNavSequences
import dev.neyham.moshvr.data.HostProfile
import dev.neyham.moshvr.data.KnownHostEntry
import dev.neyham.moshvr.data.NavOutcome
import dev.neyham.moshvr.data.NavPreset
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.data.ProfileStore
import dev.neyham.moshvr.data.SettingsStore
import dev.neyham.moshvr.data.TmuxPrefix
import dev.neyham.moshvr.session.HostKeyGate
import dev.neyham.moshvr.session.HostKeyPrompt
import dev.neyham.moshvr.session.SessionManager
import dev.neyham.moshvr.ui.ExtraKeys
import dev.neyham.moshvr.ui.HostOnboarding
import dev.neyham.moshvr.ui.KeyOrigin
import dev.neyham.moshvr.ui.MicPermission
import dev.neyham.moshvr.ui.PanelLayout
import dev.neyham.moshvr.ui.SessionChrome
import dev.neyham.moshvr.ui.StickChrome
import dev.neyham.moshvr.ui.VoicePtt
import dev.neyham.moshvr.voice.SpeechProvider
import dev.neyham.moshvr.voice.SttPolicy
import java.util.UUID
import kotlinx.coroutines.delay

@Composable
fun PicoMoshVrRoot(
    sessionManager: SessionManager,
    profileStore: ProfileStore,
    settingsStore: SettingsStore,
    modifier: Modifier = Modifier,
) {
    val spatialNavigator = LocalSpatialNavigator.current
    var profiles by remember { mutableStateOf(profileStore.load()) }
    var settings by remember { mutableStateOf(settingsStore.load()) }
    var showHome by rememberSaveable { mutableStateOf(sessionManager.active == null) }
    var showSettings by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<HostProfile?>(null) }
    var showNewProfile by remember { mutableStateOf(false) }
    var knownHosts by remember { mutableStateOf(sessionManager.knownHosts.list()) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var navHint by remember { mutableStateOf<String?>(null) }
    var navHintSeq by remember { mutableIntStateOf(0) }
    var fontSizePx by rememberSaveable { mutableIntStateOf(PanelLayout.DEFAULT_FONT_PX) }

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

    fun saving(block: () -> Unit) {
        runCatching(block).onFailure { saveError = it.message ?: "Could not save" }
    }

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
            is NavOutcome.WriteBytes -> open.session.write(outcome.payload)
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
        val cycle: (Int) -> Unit = { dir -> dispatchHorizontalNav(dir) }
        val vertical: (Int) -> Unit = { dir -> dispatchVerticalNav(dir) }
        StickChrome.bindCycleTab(cycle)
        StickChrome.bindCycleWorkspace(vertical)
        onDispose {
            StickChrome.unbindCycleTab(cycle)
            StickChrome.unbindCycleWorkspace(vertical)
        }
    }

    val sessions by sessionManager.sessionsFlow.collectAsState()
    val activeSessionId by sessionManager.activeSessionIdFlow.collectAsState()
    val poppedOutIds by sessionManager.poppedOutIdsFlow.collectAsState()
    val active = sessions.firstOrNull { it.id == activeSessionId }
    val activeIsPoppedOut = active != null && active.id in poppedOutIds
    val hostKeyRequest by HostKeyPrompt.currentFlow.collectAsState()
    val modalOpen = showSettings || showShortcuts || showAbout || showNewProfile ||
        editingProfile != null || saveError != null || hostKeyRequest != null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PicoColors.Background)
            .onPreviewKeyEvent { ev ->
                if (modalOpen) return@onPreviewKeyEvent false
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
            },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: tabs + PICO multi-window pop-out + controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PicoColors.Surface)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    sessions.forEach { open ->
                        val title by open.titleFlow.collectAsState()
                        val finished by open.finishedFlow.collectAsState()
                        val agentKind by open.agentKindFlow.collectAsState()
                        val selected = !showHome && activeSessionId == open.id
                        PicoChromeText(
                            label = SessionChrome.tabTitle(title, finished, agentKind?.shortName),
                            color = if (selected) PicoColors.Green else PicoColors.TextSecondary,
                        ) {
                            sessionManager.activeSessionId = open.id
                            showHome = false
                            sessionManager.find(open.id)?.client?.view?.requestFocus()
                        }
                        PicoChromeText("×", PicoColors.TextSecondary) {
                            spatialNavigator.closeWindowContainer(SESSION_WINDOW_ID, open.id)
                            sessionManager.close(open.id)
                        }
                    }
                    PicoChromeText("+", PicoColors.Green) { showHome = true }
                }

                if (!showHome && active != null && !activeIsPoppedOut) {
                    PicoChromeText("[ ↗ POP ]", PicoColors.Green) {
                        sessionManager.markPoppedOut(active.id)
                        spatialNavigator.openWindowContainer(
                            SESSION_WINDOW_ID,
                            active.id,
                            Bundle().apply { putString(ARG_SESSION_ID, active.id) },
                        )
                        showNavHint("Opened in spatial window")
                    }
                }
                PicoChromeText("A-", PicoColors.TextSecondary) { if (fontSizePx > 14) fontSizePx -= 2 }
                PicoChromeText("A+", PicoColors.TextSecondary) { if (fontSizePx < 64) fontSizePx += 2 }
                PicoChromeText("[ ? ]", PicoColors.Green) { showShortcuts = true }
                PicoChromeText("⚙", PicoColors.TextSecondary) {
                    knownHosts = sessionManager.knownHosts.list()
                    showSettings = true
                }
            }

            if (showHome || active == null) {
                PicoConnectionsScreen(
                    profiles = profiles,
                    onConnect = { profile ->
                        sessionManager.open(profile)
                        showHome = false
                    },
                    onNew = { showNewProfile = true },
                    onEdit = { editingProfile = it },
                    onDelete = { saving { profiles = profileStore.delete(it) } },
                    modifier = Modifier.weight(1f),
                )
            } else if (activeIsPoppedOut) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(PicoColors.Background),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "${active.title} is open in an independent spatial window",
                            color = PicoColors.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 15.sp,
                        )
                        Text(
                            text = "Only one window hosts the terminal view at a time to keep PTY size and refresh clean.",
                            color = PicoColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                        PicoChip(label = "Dock back into main window", selected = true, showCheck = false) {
                            sessionManager.markDocked(active.id)
                            spatialNavigator.closeWindowContainer(SESSION_WINDOW_ID, active.id)
                        }
                    }
                }
            } else {
                PicoTerminalPane(
                    open = active,
                    fontSizePx = fontSizePx,
                    keepScreenOn = settings.keepScreenOn,
                    onFontSizeDelta = { delta -> fontSizePx = (fontSizePx + delta).coerceIn(14, 64) },
                    onNavHorizontal = { dir -> dispatchHorizontalNav(dir) },
                    externalHint = navHint,
                    settingsStore = settingsStore,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (showNewProfile || editingProfile != null) {
            PicoProfileEditorModal(
                initial = editingProfile,
                onDismiss = {
                    showNewProfile = false
                    editingProfile = null
                },
                onSave = { saved ->
                    saving {
                        profiles = profileStore.upsert(saved)
                        sessionManager.updateProfile(saved)
                    }
                    showNewProfile = false
                    editingProfile = null
                },
            )
        }

        if (showSettings) {
            PicoSettingsModal(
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

        if (showShortcuts) {
            val activePreset = NavRouter.effectivePreset(settings, active?.profile)
            PicoShortcutsModal(
                preset = activePreset,
                tmuxPrefix = settings.tmuxPrefix,
                onDismiss = { showShortcuts = false },
            )
        }

        if (showAbout) {
            PicoAboutModal(onDismiss = { showAbout = false })
        }

        saveError?.let { msg ->
            PicoInlineModal(
                title = "Not saved",
                onDismiss = { saveError = null },
                confirmLabel = "OK",
                onConfirm = { saveError = null },
            ) {
                Text(text = msg, color = PicoColors.TextSecondary, fontSize = 13.sp)
            }
        }

        hostKeyRequest?.let { req ->
            PicoHostKeyModal(
                request = req,
                onRespond = { accepted -> HostKeyPrompt.respond(req.id, accepted) },
            )
        }
    }
}

@Composable
private fun PicoConnectionsScreen(
    profiles: List<HostProfile>,
    onConnect: (HostProfile) -> Unit,
    onNew: () -> Unit,
    onEdit: (HostProfile) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "${HostOnboarding.HEADLINE} · PICO Spatial",
                    color = PicoColors.Green,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                )
                Text(
                    text = HostOnboarding.LINE1,
                    color = PicoColors.TextSecondary,
                    fontSize = 13.sp,
                )
            }
            PicoChip(label = "+ New host", selected = true, showCheck = false, onClick = onNew)
        }

        if (profiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PicoColors.Surface)
                    .border(1.dp, PicoColors.SurfaceBright, RoundedCornerShape(12.dp))
                    .padding(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(HostOnboarding.LINE2, color = PicoColors.TextPrimary, fontSize = 14.sp)
                    Text(HostOnboarding.NETWORK, color = PicoColors.TextSecondary, fontSize = 13.sp)
                    Text(
                        "Tip: Use [ ↗ POP ] in the top bar to float multiple SSH/Agent sessions side-by-side in Shared Space.",
                        color = PicoColors.GreenDim,
                        fontSize = 13.sp,
                    )
                }
            }
        } else {
            profiles.forEach { profile ->
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(PicoColors.Surface)
                        .border(1.dp, PicoColors.SurfaceBright, shape)
                        .spatialHoverEffect()
                        .clickable { onConnect(profile) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = profile.displayName,
                            color = PicoColors.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                        val proto = if (profile.useMosh) "mosh" else "ssh"
                        val nav = profile.navPresetOverride?.shortLabel?.let { " · nav:$it" }.orEmpty()
                        Text(
                            text = "$proto · ${profile.username}@${profile.host}:${profile.port}$nav",
                            color = PicoColors.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                        )
                    }
                    PicoChip(label = "CONNECT", selected = true, showCheck = false, onClick = { onConnect(profile) })
                    PicoChip(label = "Edit", selected = false, onClick = { onEdit(profile) })
                    PicoChip(label = "Delete", selected = false, danger = true, onClick = { onDelete(profile.id) })
                }
            }
        }
    }
}

@Composable
internal fun PicoInlineModal(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    dismissLabel: String? = "Cancel",
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PicoColors.OverlayScrim)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(16.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 420.dp, max = 640.dp)
                .heightIn(max = 580.dp)
                .clip(shape)
                .background(PicoColors.Surface)
                .border(1.dp, PicoColors.GreenDim, shape)
                .clickable(enabled = false) {}
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                color = PicoColors.Green,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                content()
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dismissLabel != null) {
                    PicoChromeText(dismissLabel, PicoColors.TextSecondary, onClick = onDismiss)
                    Spacer(Modifier.width(8.dp))
                }
                PicoChip(
                    label = confirmLabel,
                    selected = confirmEnabled,
                    showCheck = false,
                    onClick = { if (confirmEnabled) onConfirm() },
                )
            }
        }
    }
}

@Composable
private fun PicoProfileEditorModal(
    initial: HostProfile?,
    onDismiss: () -> Unit,
    onSave: (HostProfile) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: 22).toString()) }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var authMethod by remember { mutableStateOf(initial?.authMethod ?: AuthMethod.PASSWORD) }
    var password by remember { mutableStateOf("") }
    var privateKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var startupCommand by remember { mutableStateOf(initial?.startupCommand ?: "") }
    var useMosh by remember { mutableStateOf(initial?.useMosh ?: false) }
    var navOverride by remember { mutableStateOf(initial?.navPresetOverride) }
    var error by remember { mutableStateOf<String?>(null) }
    val window = MicPermission.findActivity(LocalContext.current)?.window
    DisposableEffect(showKey) {
        if (showKey) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    PicoInlineModal(
        title = if (initial == null) "New host" else "Edit host",
        onDismiss = onDismiss,
        confirmLabel = "Save",
        onConfirm = {
            if (host.isBlank() || username.isBlank()) {
                error = "Host and username are required"
                return@PicoInlineModal
            }
            val parsedPort = port.trim().ifEmpty { "22" }.toIntOrNull()
            if (parsedPort == null || parsedPort !in 1..65535) {
                error = "Port must be between 1 and 65535"
                return@PicoInlineModal
            }
            val built = runCatching {
                HostProfile(
                    id = initial?.id ?: UUID.randomUUID().toString(),
                    name = name.trim(),
                    host = host.trim(),
                    port = parsedPort,
                    username = username.trim(),
                    authMethod = authMethod,
                    encPassword = when {
                        authMethod != AuthMethod.PASSWORD -> null
                        password.isNotEmpty() -> CryptoStore.encrypt(password)
                        else -> initial?.encPassword
                    },
                    encPrivateKey = when {
                        authMethod != AuthMethod.PUBLIC_KEY -> null
                        privateKey.isNotEmpty() -> CryptoStore.encrypt(privateKey)
                        else -> initial?.encPrivateKey
                    },
                    encKeyPassphrase = when {
                        authMethod != AuthMethod.PUBLIC_KEY -> null
                        passphrase.isNotEmpty() -> CryptoStore.encrypt(passphrase)
                        else -> initial?.encKeyPassphrase
                    },
                    startupCommand = startupCommand.trim().ifBlank { null },
                    useMosh = useMosh,
                    navPresetOverride = navOverride,
                )
            }.getOrElse {
                error = "Could not encrypt credentials: ${it.message ?: it.javaClass.simpleName}"
                return@PicoInlineModal
            }
            onSave(built)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            error?.let { Text(it, color = PicoColors.Error, fontSize = 12.sp) }
            PicoLabeledField("Name (optional)", name, { name = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { PicoLabeledField("Host", host, { host = it.trim() }) }
                Box(Modifier.width(100.dp)) {
                    PicoLabeledField("Port", port, { port = it.filter { c -> c.isDigit() }.take(5) })
                }
            }
            PicoLabeledField("Username", username, { username = it.trim() })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PicoChip("Password", authMethod == AuthMethod.PASSWORD) { authMethod = AuthMethod.PASSWORD }
                PicoChip("SSH key", authMethod == AuthMethod.PUBLIC_KEY) { authMethod = AuthMethod.PUBLIC_KEY }
            }
            if (authMethod == AuthMethod.PASSWORD) {
                PicoLabeledField(
                    if (initial?.encPassword != null) "Password (unchanged if empty)" else "Password",
                    password,
                    { password = it },
                    password = true,
                )
            } else {
                PicoLabeledField(
                    if (initial?.encPrivateKey != null) "Private key (unchanged if empty)" else "Private key (PEM / OpenSSH)",
                    privateKey,
                    { privateKey = it },
                    password = !showKey,
                    singleLine = false,
                )
                PicoChip(if (showKey) "Hide private key" else "Show private key", showKey) { showKey = !showKey }
                PicoLabeledField("Key passphrase (optional)", passphrase, { passphrase = it }, password = true)
            }
            PicoLabeledField("Startup command (e.g. tmux new -As main)", startupCommand, { startupCommand = it })
            PicoChip("Use mosh (roaming UDP)", useMosh) { useMosh = !useMosh }
            Text("Navigation preset override", color = PicoColors.TextPrimary, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PicoChip("Global", navOverride == null) { navOverride = null }
                NavPreset.entries.take(3).forEach { p ->
                    PicoChip(p.shortLabel, navOverride == p) { navOverride = p }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NavPreset.entries.drop(3).forEach { p ->
                    PicoChip(p.shortLabel, navOverride == p) { navOverride = p }
                }
            }
        }
    }
}

@Composable
private fun PicoSettingsModal(
    current: AppSettings,
    knownHosts: List<KnownHostEntry>,
    onDismiss: () -> Unit,
    onSave: (AppSettings) -> Unit,
    onForgetHost: (KnownHostEntry) -> Unit,
    onClearKnownHosts: () -> Unit,
    onAbout: () -> Unit,
) {
    var draft by remember { mutableStateOf(current) }
    var appId by remember { mutableStateOf(current.speechAppId) }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(current.transcriptionModel) }
    var baseUrl by remember { mutableStateOf(current.apiBaseUrl) }
    var keepScreenOn by remember { mutableStateOf(current.keepScreenOn) }
    var navPreset by remember { mutableStateOf(current.navPreset) }
    var tmuxPrefix by remember { mutableStateOf(current.tmuxPrefix) }
    var customLeft by remember { mutableStateOf(current.customNav.left) }
    var customRight by remember { mutableStateOf(current.customNav.right) }
    var customUp by remember { mutableStateOf(current.customNav.up) }
    var customDown by remember { mutableStateOf(current.customNav.down) }
    var sttConsent by remember { mutableStateOf(current.hasSpeechConsent) }
    var adultConfirmed by remember { mutableStateOf(current.hasSpeechConsent) }
    var error by remember { mutableStateOf<String?>(null) }

    fun sealedKey(): String? = runCatching { CryptoStore.encrypt(apiKey.trim()) }
        .onFailure { error = "Could not encrypt API key: ${it.message}" }
        .getOrNull()

    PicoInlineModal(
        title = "Settings",
        onDismiss = onDismiss,
        confirmLabel = "Save",
        onConfirm = {
            val url = baseUrl.trim().ifBlank { draft.speechProvider.defaultUrl }
            val https = SttPolicy.isHttps(url)
            val key = if (apiKey.isBlank()) draft.encApiKey else sealedKey() ?: return@PicoInlineModal
            val edited = draft.copy(
                encApiKey = key,
                transcriptionModel = model.trim().ifBlank { draft.speechProvider.defaultModel },
                apiBaseUrl = if (https) url else draft.apiBaseUrl,
                keepScreenOn = keepScreenOn,
                speechAppId = appId.trim(),
                navPreset = navPreset,
                tmuxPrefix = tmuxPrefix,
                customNav = CustomNavSequences(
                    left = customLeft.trim(),
                    right = customRight.trim(),
                    up = customUp.trim(),
                    down = customDown.trim(),
                ),
            )
            onSave(
                if (!https || !sttConsent || !adultConfirmed) edited.withoutSpeechConsent()
                else if (edited.hasSpeechConsent) edited
                else edited.withSpeechConsent(adultConfirmed),
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            error?.let { Text(it, color = PicoColors.Error, fontSize = 12.sp) }

            Text("Navigation preset (stick & ◀TAB / TAB▶)", color = PicoColors.TextPrimary, fontSize = 13.sp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NavPreset.entries.forEach { preset ->
                    PicoChip(preset.label, navPreset == preset) { navPreset = preset }
                }
            }
            Text(
                "← → ${NavRouter.horizontalDescription(navPreset, tmuxPrefix)}\n↑ ↓ ${NavRouter.verticalDescription(navPreset, tmuxPrefix)}",
                color = PicoColors.TextSecondary,
                fontSize = 12.sp,
            )
            if (navPreset == NavPreset.TMUX) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TmuxPrefix.entries.forEach { choice ->
                        PicoChip(choice.label, tmuxPrefix == choice) { tmuxPrefix = choice }
                    }
                }
            }
            if (navPreset == NavPreset.CUSTOM) {
                PicoLabeledField("Left (^Bp, \\e[1;3D)", customLeft, { customLeft = it })
                PicoLabeledField("Right", customRight, { customRight = it })
                PicoLabeledField("Up", customUp, { customUp = it })
                PicoLabeledField("Down", customDown, { customDown = it })
            }

            Spacer(Modifier.height(4.dp))
            Text("Cloud speech provider (Chinese & English)", color = PicoColors.TextPrimary, fontSize = 13.sp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SpeechProvider.entries.forEach { choice ->
                    PicoChip(choice.label, draft.speechProvider == choice) {
                        if (choice != draft.speechProvider) {
                            val key = if (apiKey.isBlank()) draft.encApiKey else sealedKey() ?: return@PicoChip
                            draft = draft.copy(
                                encApiKey = key,
                                transcriptionModel = model,
                                apiBaseUrl = baseUrl,
                                speechAppId = appId,
                            ).selectSpeechProvider(choice)
                            apiKey = ""
                            model = draft.transcriptionModel
                            baseUrl = draft.apiBaseUrl
                            appId = draft.speechAppId
                            sttConsent = false
                            adultConfirmed = false
                        }
                    }
                }
            }
            Text(
                SttPolicy.disclosure(baseUrl, model),
                color = PicoColors.TextSecondary,
                fontSize = 12.sp,
            )
            PicoLabeledField(
                if (draft.hasApiKey) "API key (unchanged if empty)" else "API key",
                apiKey,
                { apiKey = it; sttConsent = false },
                password = true,
            )
            PicoChip("Clear selected key (apply with Save)", selected = false, danger = true) {
                apiKey = ""
                draft = draft.copy(encApiKey = null, speechProfiles = draft.speechProfiles - draft.speechProvider)
                sttConsent = false
            }
            PicoLabeledField(
                if (draft.speechProvider == SpeechProvider.VOLCENGINE) "Speech resource ID" else "Model",
                model,
                { model = it; sttConsent = false },
            )
            PicoLabeledField(
                "API base URL",
                baseUrl,
                {
                    baseUrl = it
                    if (SttPolicy.normalizeBaseUrl(it) != SttPolicy.normalizeBaseUrl(draft.consentedApiBaseUrl.orEmpty())) {
                        sttConsent = false
                    }
                },
            )
            if (draft.speechProvider == SpeechProvider.VOLCENGINE) {
                PicoLabeledField("Legacy App ID (optional)", appId, { appId = it; sttConsent = false })
            }
            PicoChip("I am 18+ and eligible for this provider", adultConfirmed) {
                adultConfirmed = !adultConfirmed
                if (!adultConfirmed) sttConsent = false
            }
            PicoChip("Consent to cloud speech uploads (HTTPS)", sttConsent) {
                if (adultConfirmed && SttPolicy.isHttps(baseUrl)) sttConsent = !sttConsent
            }
            PicoChip("Keep screen on while terminal is open", keepScreenOn) { keepScreenOn = !keepScreenOn }

            Spacer(Modifier.height(4.dp))
            Text("Known hosts (${knownHosts.size})", color = PicoColors.TextPrimary, fontSize = 13.sp)
            knownHosts.forEach { entry ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "${entry.host}:${entry.port}  ${entry.algorithm}",
                        color = PicoColors.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    PicoChip("Forget", selected = false, danger = true) { onForgetHost(entry) }
                }
            }
            if (knownHosts.isNotEmpty()) {
                PicoChip("Clear all known hosts", selected = false, danger = true, onClick = onClearKnownHosts)
            }
            PicoChromeText("About / Legal notices", PicoColors.Green, onClick = onAbout)
        }
    }
}

@Composable
private fun PicoShortcutsModal(
    preset: NavPreset,
    tmuxPrefix: TmuxPrefix,
    onDismiss: () -> Unit,
) {
    PicoInlineModal(
        title = "Controls · ${preset.shortLabel}",
        onDismiss = onDismiss,
        confirmLabel = "Close",
        onConfirm = onDismiss,
        dismissLabel = null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val rows = listOf(
                "Look & Pinch" to "Tap terminal to focus; tap bottom bar keys or [ ↗ POP ]",
                "[ ↗ POP ]" to "Open active session in its own PICO OS 6 spatial window",
                "Stick ← / →" to NavRouter.horizontalDescription(preset, tmuxPrefix),
                "Stick ↑ / ↓" to NavRouter.verticalDescription(preset, tmuxPrefix),
                "⇧TAB" to "Shift+Tab (cycle Claude Code / Codex / OpenCode mode)",
                "CTRL / ALT" to "Tap for next key; double-tap within 600ms to lock",
                "🎤 MIC" to "Speak into composer, review, then press ENTER",
                "Bluetooth Keyboard" to "Full key pass-through; pinch/wheel scrolls terminal",
            )
            rows.forEach { (k, v) ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = k,
                        color = PicoColors.Green,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        modifier = Modifier.width(155.dp),
                    )
                    Text(text = v, color = PicoColors.TextSecondary, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PicoAboutModal(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val notices = remember {
        context.assets.list("legal").orEmpty().sorted().joinToString("\n\n") { name ->
            val body = runCatching {
                context.assets.open("legal/$name").bufferedReader().use { it.readText() }
            }.getOrDefault("Unable to load notice")
            "---- $name ----\n$body"
        }
    }
    PicoInlineModal(
        title = "moshVR for PICO OS 6 · GPLv3",
        onDismiss = onDismiss,
        confirmLabel = "Close",
        onConfirm = onDismiss,
        dismissLabel = null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Version ${BuildConfig.VERSION_NAME} · github.com/neyham/moshvr",
                color = PicoColors.TextPrimary,
                fontSize = 13.sp,
            )
            Text(
                "Vendored Termux terminal-emulator/view (GPLv3), mosh (GPLv3), ConnectBot sshlib (BSD 3-Clause), PICO Spatial SDK (PICO Developer SDK License), OkHttp / AndroidX / kotlinx (Apache 2.0).",
                color = PicoColors.TextSecondary,
                fontSize = 12.sp,
            )
            Text(notices, color = PicoColors.TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun PicoHostKeyModal(
    request: HostKeyGate.Request,
    onRespond: (Boolean) -> Unit,
) {
    var armed by remember(request.id) { mutableStateOf(false) }
    PicoInlineModal(
        title = if (request.isChange) "Host key changed" else "New SSH host key",
        onDismiss = { onRespond(false) },
        confirmLabel = when {
            !request.isChange -> "Trust this host"
            armed -> "Tap again to trust"
            else -> "Trust new key…"
        },
        dismissLabel = "Reject",
        onConfirm = {
            if (!request.isChange || armed) onRespond(true) else armed = true
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${request.host}:${request.port}", color = PicoColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
            Text("Algorithm: ${request.algorithm}", color = PicoColors.TextSecondary, fontSize = 13.sp)
            Text("Fingerprint:\n${request.fingerprint}", color = PicoColors.TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            if (request.isChange) {
                Text(
                    "Expected:\n${request.expectedFingerprint}\nThis can mean a server reinstall or a man-in-the-middle.",
                    color = PicoColors.Error,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun PicoLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    password: Boolean = false,
    singleLine: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = label, color = PicoColors.TextSecondary, fontSize = 12.sp)
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = singleLine,
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        )
    }
}
