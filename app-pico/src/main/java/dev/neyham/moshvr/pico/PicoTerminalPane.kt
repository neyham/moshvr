package dev.neyham.moshvr.pico

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.data.SettingsStore
import dev.neyham.moshvr.session.OpenSession
import dev.neyham.moshvr.session.ViewTerminalSessionClient
import dev.neyham.moshvr.ui.ComposerDraft
import dev.neyham.moshvr.ui.ExtraKeyAction
import dev.neyham.moshvr.ui.ExtraKeys
import dev.neyham.moshvr.ui.KeyOrigin
import dev.neyham.moshvr.ui.LatchMode
import dev.neyham.moshvr.ui.MicPermission
import dev.neyham.moshvr.ui.SingleModifierLatch
import dev.neyham.moshvr.ui.StickChrome
import dev.neyham.moshvr.ui.TerminalFonts
import dev.neyham.moshvr.ui.TerminalPointer
import dev.neyham.moshvr.ui.VoicePtt
import dev.neyham.moshvr.voice.SttPolicy
import dev.neyham.moshvr.voice.VoiceInput
import dev.neyham.moshvr.voice.VoiceSession
import kotlin.math.abs

class PicoModifierKeysState {
    private val ctrlLatch = SingleModifierLatch()
    private val altLatch = SingleModifierLatch()

    var ctrlMode by mutableStateOf(LatchMode.OFF)
        private set
    var altMode by mutableStateOf(LatchMode.OFF)
        private set

    val ctrl: Boolean get() = ctrlMode != LatchMode.OFF
    val alt: Boolean get() = altMode != LatchMode.OFF

    fun tapCtrl(nowMs: Long = SystemClock.uptimeMillis()) {
        ctrlMode = ctrlLatch.tap(nowMs)
    }

    fun tapAlt(nowMs: Long = SystemClock.uptimeMillis()) {
        altMode = altLatch.tap(nowMs)
    }

    fun consumeOneShot() {
        ctrlMode = ctrlLatch.consumeOneShot()
        altMode = altLatch.consumeOneShot()
    }
}

private class PicoTerminalViewClient(
    private val context: Context,
    private val keys: PicoModifierKeysState,
    private val fontSizeChanged: (delta: Int) -> Unit,
) : TerminalViewClient {

    var view: TerminalView? = null

    override fun onScale(scale: Float): Float {
        if (scale < 0.9f || scale > 1.1f) {
            fontSizeChanged(if (scale > 1f) 2 else -2)
            return 1.0f
        }
        return scale
    }

    override fun onSingleTapUp(e: MotionEvent) {
        val v = view ?: return
        v.requestFocus()
        val imm = context.getSystemService(InputMethodManager::class.java)
        val emu = v.mEmulator
        val reportClick = TerminalPointer.shouldReportClick(
            mouseTrackingActive = emu?.isMouseTrackingActive == true,
        )
        if (TerminalPointer.shouldShowImeOnTap(reportClick)) {
            imm?.showSoftInput(v, 0)
        } else {
            imm?.hideSoftInputFromWindow(v.windowToken, 0)
        }
    }

    override fun shouldBackButtonBeMappedToEscape() = true
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}

    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        if (StickChrome.dispatchKey(e.source, keyCode, true, e.repeatCount, view, KeyOrigin.isTyped(e))) return true
        return TerminalPointer.shouldSwallowControllerKey(e.source, keyCode)
    }

    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean {
        if (TerminalPointer.shouldSwallowControllerKey(e.source, keyCode)) return true
        if (StickChrome.dispatchKey(e.source, keyCode, false, e.repeatCount, view, KeyOrigin.isTyped(e))) return true
        if (TerminalPointer.shouldConsumeOneShotOnKeyUp(e.source, keyCode, KeyEvent.isModifierKey(keyCode))) {
            keys.consumeOneShot()
        }
        return false
    }

    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = keys.ctrl
    override fun readAltKey() = keys.alt
    override fun readShiftKey() = false
    override fun readFnKey() = false

    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean {
        keys.consumeOneShot()
        return false
    }

    override fun onEmulatorSet() {}
    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
}

@Composable
fun PicoTerminalPane(
    open: OpenSession,
    fontSizePx: Int,
    keepScreenOn: Boolean,
    onFontSizeDelta: (Int) -> Unit,
    onNavHorizontal: (Int) -> Unit,
    externalHint: String? = null,
    settingsStore: SettingsStore,
    modifier: Modifier = Modifier,
) {
    val keys = remember(open.id) { PicoModifierKeysState() }
    var terminalView by remember { mutableStateOf<TerminalView?>(null) }
    var recording by remember { mutableStateOf(false) }
    var transcribing by remember { mutableStateOf(false) }
    var voiceStatus by remember { mutableStateOf<String?>(null) }
    var localDraft by remember(open.id) { mutableStateOf(open.composerDraft) }
    val sharedDraft by open.composerDraftFlow.collectAsState()
    LaunchedEffect(sharedDraft) {
        if (sharedDraft != localDraft) localDraft = sharedDraft
    }
    val currentSession by open.sessionFlow.collectAsState()
    val agentKind by open.agentKindFlow.collectAsState()
    val agentStatus by open.agentStatusFlow.collectAsState()
    var composerOpen by remember { mutableStateOf(false) }
    var inputHint by remember { mutableStateOf<String?>(null) }
    var showSttConsent by remember { mutableStateOf(false) }
    var showMicRationale by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var composerFocusRequests by remember { mutableIntStateOf(0) }

    fun showComposerKeyboard() {
        composerOpen = true
        composerFocusRequests++
    }

    fun toggleComposer() {
        if (composerOpen || (voiceStatus != null && !recording && !transcribing)) {
            composerOpen = false
            if (!recording && !transcribing) voiceStatus = null
            keyboard?.hide()
        } else {
            showComposerKeyboard()
        }
    }

    val voice = remember(open.id) {
        VoiceInput(
            context = context,
            settingsStore = settingsStore,
            scope = scope,
            onResult = { spoken -> open.composerDraft = ComposerDraft.mergeSpoken(open.composerDraft, spoken) },
            onStatus = { voiceStatus = it },
            onRecording = { recording = it },
            onBusy = { transcribing = it },
            onFallbackToKeyboard = { showComposerKeyboard() },
            onNeedConsent = { showSttConsent = true },
        )
    }

    fun beginTalk() {
        if (transcribing) return
        if (voice.needsMic && !voice.hasMicPermission) {
            when (MicPermission.lastDecision) {
                MicPermission.Decision.DontAskAgain -> {
                    voiceStatus = MicPermission.DONT_ASK_AGAIN
                    MicPermission.openAppSettings(context)
                }
                else -> {
                    showMicRationale = true
                    voiceStatus = MicPermission.NEEDED
                }
            }
            return
        }
        voice.start()
    }

    fun toggleTalk() {
        if (recording) voice.stop() else beginTalk()
    }

    DisposableEffect(voice) {
        VoiceSession.attach(voice, context)
        VoicePtt.bind(
            voice,
            toggle = { toggleTalk() },
            cancel = { voice.cancel() },
            enter = {
                val draft = open.composerDraft.trim()
                if (draft.isNotEmpty() && open.session.isRunning) {
                    open.session.write(draft + "\r")
                    open.composerDraft = ""
                    composerOpen = false
                } else {
                    open.session.write("\r")
                }
            },
            keyboard = { toggleComposer() },
            backspace = {
                val draft = open.composerDraft
                if (draft.isNotEmpty()) open.composerDraft = draft.dropLast(1) else open.session.write("\u007f")
            },
            talk = { start -> if (start) { if (!recording) beginTalk() } else if (recording) voice.stop() },
            busy = { recording || transcribing },
        )
        onDispose {
            VoicePtt.unbind(voice)
            voice.release()
        }
    }

    Box(modifier = modifier.background(Color.Black).imePadding()) {
        Column(modifier = Modifier.fillMaxSize()) {
            val stickScroll = rememberScrollableState { delta ->
                if (abs(delta) < 2f) return@rememberScrollableState 0f
                val rows = if (delta > 0) -1 else 1
                terminalView?.scrollLines(rows)
                inputHint = if (rows < 0) "scroll ↑" else "scroll ↓"
                delta
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds()
                    .scrollable(stickScroll, Orientation.Vertical)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val dy = event.changes.fold(0f) { acc, c -> acc + c.scrollDelta.y }
                                if (dy != 0f) {
                                    val rows = if (dy < 0) -1 else 1
                                    terminalView?.scrollLines(rows)
                                    inputHint = if (rows < 0) "scroll ↑" else "scroll ↓"
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    },
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().clipToBounds(),
                    factory = { ctx ->
                        val client = PicoTerminalViewClient(ctx, keys, onFontSizeDelta)
                        val tv = TerminalView(ctx, null).apply {
                            client.view = this
                            setTerminalViewClient(client)
                            setTextSize(fontSizePx)
                            setTypeface(TerminalFonts.load(ctx))
                            setBackgroundColor(android.graphics.Color.BLACK)
                            this.keepScreenOn = keepScreenOn
                            isFocusable = true
                            isFocusableInTouchMode = true
                            tag = fontSizePx
                        }
                        // PICO Spatial Compose does not clip AndroidView's shared canvas before draw(),
                        // so TerminalRenderer.canvas.drawColor() would otherwise wipe sibling chrome above it.
                        object : FrameLayout(ctx) {
                            override fun dispatchDraw(canvas: Canvas) {
                                val saved = canvas.save()
                                canvas.clipRect(0, 0, width, height)
                                super.dispatchDraw(canvas)
                                canvas.restoreToCount(saved)
                            }
                        }.apply {
                            clipChildren = true
                            clipToPadding = true
                            addView(
                                tv,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                ),
                            )
                        }
                    },
                    update = { container ->
                        val v = container.getChildAt(0) as TerminalView
                        terminalView = v
                        v.keepScreenOn = keepScreenOn
                        if (v.tag != fontSizePx) {
                            v.tag = fontSizePx
                            v.setTextSize(fontSizePx)
                        }
                        if (v.mTermSession !== currentSession || open.client.view !== v) {
                            (v.mTermSession?.client as? ViewTerminalSessionClient)?.let { previous ->
                                if (previous !== open.client && previous.view === v) previous.view = null
                            }
                            open.client.view = v
                            v.attachSession(currentSession)
                        }
                        v.onExternalScroll = java.util.function.IntConsumer { rows ->
                            inputHint = if (rows < 0) "scroll ↑" else "scroll ↓"
                        }
                    },
                )
                DisposableEffect(open.id) {
                    onDispose {
                        val v = terminalView
                        if (v != null && open.client.view === v) open.client.view = null
                    }
                }
                LaunchedEffect(open.id, terminalView) {
                    terminalView?.requestFocus()
                }
                if (localDraft.isNotEmpty()) {
                    Text(
                        text = "▸ $localDraft",
                        color = PicoColors.Green,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 18.sp,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .background(Color(0xE6101612))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                val agentHud = agentStatus?.let { status ->
                    val prefix = agentKind?.displayName
                    if (prefix != null) "$prefix · $status" else status
                }
                val hud = when {
                    recording -> "REC  tap STOP"
                    transcribing -> "…"
                    externalHint != null -> externalHint
                    inputHint != null -> inputHint
                    agentHud != null -> agentHud
                    else -> null
                }
                if (hud != null) {
                    Text(
                        text = hud,
                        color = PicoColors.Green,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .background(Color(0xC0101612))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            PicoExtraKeysRow(
                keys = keys,
                micVoice = voice.needsMic,
                recording = recording,
                transcribing = transcribing,
                onWrite = { payload ->
                    val modified = NavRouter.applyModifiersToWrite(payload, keys.ctrl, keys.alt)
                    open.session.write(modified)
                    keys.consumeOneShot()
                },
                onKeyCode = { code ->
                    var keyMod = 0
                    if (keys.ctrl) keyMod = keyMod or KeyHandler.KEYMOD_CTRL
                    if (keys.alt) keyMod = keyMod or KeyHandler.KEYMOD_ALT
                    terminalView?.handleKeyCode(code, keyMod)
                    keys.consumeOneShot()
                },
                onNavHorizontal = onNavHorizontal,
                onMic = { toggleTalk() },
                onCancelVoice = { voice.cancel() },
                onScroll = { rows -> terminalView?.scrollLines(rows) },
                onKeyboard = { toggleComposer() },
            )

            if (composerOpen || localDraft.isNotEmpty() || voiceStatus != null) {
                LaunchedEffect(composerFocusRequests) {
                    if (composerFocusRequests == 0) return@LaunchedEffect
                    withFrameNanos { }
                    runCatching { composerFocus.requestFocus() }
                    keyboard?.show()
                }
                PicoComposerBar(
                    text = localDraft,
                    onTextChange = {
                        localDraft = it
                        open.composerDraft = it
                    },
                    status = voiceStatus,
                    onSend = { text ->
                        val live = open.session.isRunning
                        open.session.write(if (live) text + "\r" else "\r")
                        if (live) composerOpen = false
                        live
                    },
                    focusRequester = composerFocus,
                )
            }
        }

        if (showMicRationale) {
            PicoInlineModal(
                title = "Microphone",
                onDismiss = { showMicRationale = false },
                confirmLabel = "Continue",
                onConfirm = {
                    showMicRationale = false
                    voiceStatus = if (MicPermission.request(context)) {
                        "Allow microphone, then tap MIC again"
                    } else {
                        MicPermission.DENIED
                    }
                },
            ) {
                Text(
                    text = MicPermission.rationale(voice.usesCloudStt),
                    color = PicoColors.TextSecondary,
                    fontSize = 13.sp,
                )
            }
        }

        if (showSttConsent) {
            val consentSettings = remember { settingsStore.load() }
            var adultConfirmed by remember { mutableStateOf(false) }
            PicoInlineModal(
                title = "Cloud speech-to-text",
                onDismiss = { showSttConsent = false },
                confirmLabel = "Agree and record",
                confirmEnabled = adultConfirmed && SttPolicy.isHttps(consentSettings.apiBaseUrl),
                onConfirm = {
                    val current = settingsStore.load()
                    if (current.apiBaseUrl == consentSettings.apiBaseUrl &&
                        current.transcriptionModel == consentSettings.transcriptionModel
                    ) {
                        showSttConsent = false
                        if (runCatching { settingsStore.save(current.withSpeechConsent(adultConfirmed)) }.isSuccess) {
                            voice.start()
                        } else {
                            voiceStatus = "Could not save speech consent."
                        }
                    } else {
                        showSttConsent = false
                        voiceStatus = "Speech settings changed. Tap MIC again."
                    }
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = SttPolicy.disclosure(consentSettings.apiBaseUrl, consentSettings.transcriptionModel),
                        color = PicoColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                    PicoChip(
                        label = "I am 18 or older and eligible to use this provider",
                        selected = adultConfirmed,
                        onClick = { adultConfirmed = !adultConfirmed },
                    )
                }
            }
        }
    }
}

@Composable
private fun PicoExtraKeysRow(
    keys: PicoModifierKeysState,
    micVoice: Boolean,
    recording: Boolean,
    transcribing: Boolean,
    onWrite: (String) -> Unit,
    onKeyCode: (Int) -> Unit,
    onNavHorizontal: (Int) -> Unit,
    onMic: () -> Unit,
    onCancelVoice: () -> Unit,
    onScroll: (Int) -> Unit,
    onKeyboard: () -> Unit,
) {
    fun run(action: ExtraKeyAction) {
        when (action) {
            ExtraKeyAction.Mic -> onMic()
            ExtraKeyAction.Keyboard -> onKeyboard()
            ExtraKeyAction.ToggleCtrl -> keys.tapCtrl()
            ExtraKeyAction.ToggleAlt -> keys.tapAlt()
            is ExtraKeyAction.NavHorizontal -> onNavHorizontal(action.direction)
            is ExtraKeyAction.Write -> onWrite(action.payload)
            is ExtraKeyAction.KeyCode -> onKeyCode(action.code)
            is ExtraKeyAction.Scroll -> onScroll(action.rows)
            ExtraKeyAction.CancelVoice -> onCancelVoice()
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PicoColors.Surface)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExtraKeys.secondary.forEach { spec ->
                val (label, active, locked) = when (spec.action) {
                    ExtraKeyAction.ToggleCtrl -> Triple(
                        ExtraKeys.modifierLabel(spec.label, keys.ctrlMode),
                        keys.ctrl,
                        keys.ctrlMode == LatchMode.LOCKED,
                    )
                    ExtraKeyAction.ToggleAlt -> Triple(
                        ExtraKeys.modifierLabel(spec.label, keys.altMode),
                        keys.alt,
                        keys.altMode == LatchMode.LOCKED,
                    )
                    else -> Triple(spec.label, false, false)
                }
                PicoExtraKey(label = label, active = active, locked = locked) { run(spec.action) }
            }
        }
        if (recording || transcribing) {
            PicoExtraKey(label = "X", active = true, primary = true) { onCancelVoice() }
        }
        ExtraKeys.visiblePrimary(micVoice).forEach { spec ->
            val active = spec.action is ExtraKeyAction.Mic && (recording || transcribing)
            PicoExtraKey(
                label = ExtraKeys.primaryLabel(spec, micVoice, recording, transcribing),
                active = active,
                primary = true,
                minWidth = if (spec.id == "enter") 128.dp else 94.dp,
            ) { run(spec.action) }
        }
    }
}

@Composable
private fun PicoExtraKey(
    label: String,
    active: Boolean = false,
    locked: Boolean = false,
    primary: Boolean = false,
    minWidth: Dp = 44.dp,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(if (primary) 10.dp else 7.dp)
    val edge = if (active || primary) PicoColors.Green else PicoColors.SurfaceBright
    val fill = when {
        locked -> PicoColors.Green
        active -> PicoColors.SurfaceBright
        else -> Color(0xFF0D1410)
    }
    val textColor = when {
        locked -> Color.Black
        active || primary -> PicoColors.Green
        else -> PicoColors.TextSecondary
    }
    Box(
        modifier = Modifier
            .heightIn(min = if (primary) 54.dp else 40.dp)
            .widthIn(min = minWidth)
            .clip(shape)
            .background(fill)
            .border(if (primary || locked) 2.dp else 1.dp, edge, shape)
            .picoUnfocusable()
            .spatialHoverEffect()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontFamily = FontFamily.Monospace,
            fontSize = if (primary) 15.sp else 12.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun PicoComposerBar(
    text: String,
    onTextChange: (String) -> Unit,
    status: String?,
    onSend: (String) -> Boolean,
    focusRequester: FocusRequester,
) {
    fun submit() {
        if (text.isNotBlank()) {
            if (onSend(text.trim())) onTextChange("")
        } else {
            onSend("")
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PicoColors.Surface)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .focusRequester(focusRequester),
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Type or dictate a command, then ENTER",
                        color = PicoColors.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
            )
            PicoChip(label = "SEND", selected = true, showCheck = false, onClick = { submit() })
        }
        if (status != null) {
            Text(
                text = status,
                color = PicoColors.TextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
            )
        }
    }
}
