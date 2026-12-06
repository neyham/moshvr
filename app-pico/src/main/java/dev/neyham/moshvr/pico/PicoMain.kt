package dev.neyham.moshvr.pico

import android.annotation.SuppressLint
import android.app.Application
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.launch
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import dev.neyham.moshvr.data.NavOutcome
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.data.ProfileStore
import dev.neyham.moshvr.data.SettingsStore
import dev.neyham.moshvr.session.HostKeyPrompt
import dev.neyham.moshvr.session.SessionManager
import dev.neyham.moshvr.ui.ControllerMotion
import dev.neyham.moshvr.ui.InputGate
import dev.neyham.moshvr.ui.KeyOrigin
import dev.neyham.moshvr.ui.MicPermission
import dev.neyham.moshvr.ui.PanelLayout
import dev.neyham.moshvr.ui.SessionChrome
import dev.neyham.moshvr.ui.StickChrome
import dev.neyham.moshvr.ui.VoicePtt
import dev.neyham.moshvr.voice.VoiceSession

const val SESSION_WINDOW_ID = "MoshVrSessionWindow"
const val ARG_SESSION_ID = "session_id"

@SuppressLint("CustomSplashScreen")
class PicoLaunchActivity : SpatialLaunchActivity() {
    private val inputGate = InputGate()

    override fun onResume() {
        super.onResume()
        inputGate.resumed = true
        inputGate.focused = hasWindowFocus()
    }

    override fun onPause() {
        inputGate.resumed = false
        VoiceSession.abandonFrom(this)
        super.onPause()
    }

    override fun onStop() {
        VoiceSession.abandonFrom(this)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        inputGate.focused = hasFocus
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) VoiceSession.abandonFrom(this)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!inputGate.allowDispatch()) return true
        return super.dispatchTouchEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        MicPermission.onRequestPermissionsResult(this, requestCode, grantResults)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!inputGate.allowDispatch()) return true
        val view = PicoMoshVrApp.instance.sessionManager.active?.client?.view
        if (ControllerMotion.dispatch(view, event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!inputGate.allowDispatch()) return true
        val down = event.action == KeyEvent.ACTION_DOWN
        if ((down || event.action == KeyEvent.ACTION_UP) &&
            VoicePtt.dispatch(event.source, event.keyCode, down, event.repeatCount)
        ) {
            return true
        }
        val view = PicoMoshVrApp.instance.sessionManager.active?.client?.view
        if (StickChrome.dispatchKey(event.source, event.keyCode, down, event.repeatCount, view, KeyOrigin.isTyped(event))) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

class PicoMoshVrApp : Application() {
    lateinit var sessionManager: SessionManager
        private set
    lateinit var profileStore: ProfileStore
        private set
    lateinit var settingsStore: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        sessionManager = SessionManager(this)
        profileStore = ProfileStore(this)
        settingsStore = SettingsStore(this)
        if (BuildConfig.DEBUG) {
            profileStore.importPlaintextIfPresent()
        }
        launch(::picoMainApp)
    }

    companion object {
        lateinit var instance: PicoMoshVrApp
            private set
    }
}

fun picoMainApp(scope: SpatialAppScope) = with(scope) {
    DefaultWindowContainer {
        PicoTheme {
            val app = PicoMoshVrApp.instance
            PicoMoshVrRoot(
                sessionManager = app.sessionManager,
                profileStore = app.profileStore,
                settingsStore = app.settingsStore,
                modifier = Modifier.windowConstraints(minWidth = 800.dp, minHeight = 500.dp),
            )
        }
    }

    // Secondary Planar spatial windows for floating multiple SSH/Agent sessions side-by-side in Shared Space.
    WindowContainer(
        id = SESSION_WINDOW_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 1180.dp, height = 720.dp),
        resizeType = ContainerResizeType.Automatic,
    ) {
        PicoTheme {
            PoppedOutTerminalWindow(
                modifier = Modifier.windowConstraints(minWidth = 640.dp, minHeight = 400.dp),
            )
        }
    }
}

@Composable
private fun WindowContainerScope.PoppedOutTerminalWindow(modifier: Modifier = Modifier) {
    val app = PicoMoshVrApp.instance
    val spatialNavigator = LocalSpatialNavigator.current
    val sessionId = bundle?.getString(ARG_SESSION_ID)
    val sessions by app.sessionManager.sessionsFlow.collectAsState()
    val open = sessions.firstOrNull { it.id == sessionId }
    val hostKeyRequest by HostKeyPrompt.currentFlow.collectAsState()
    var fontSizePx by rememberSaveable { mutableIntStateOf(PanelLayout.DEFAULT_FONT_PX) }
    val keepScreenOn = remember { app.settingsStore.load().keepScreenOn }

    DisposableEffect(sessionId) {
        if (sessionId != null) app.sessionManager.markPoppedOut(sessionId)
        onDispose {
            if (sessionId != null) app.sessionManager.markDocked(sessionId)
        }
    }

    if (open == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(PicoColors.Background)
                .padding(24.dp),
        ) {
            PicoChromeText("Session closed · Close window", PicoColors.TextSecondary) {
                if (sessionId != null) {
                    spatialNavigator.closeWindowContainer(SESSION_WINDOW_ID, sessionId)
                }
            }
        }
        return
    }

    val title by open.titleFlow.collectAsState()
    val finished by open.finishedFlow.collectAsState()
    val agentKind by open.agentKindFlow.collectAsState()

    Box(modifier = modifier.fillMaxSize().background(PicoColors.Background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PicoColors.Surface)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PicoChromeText(
                    label = SessionChrome.tabTitle(title, finished, agentKind?.shortName),
                    color = PicoColors.Green,
                    modifier = Modifier.weight(1f),
                    onClick = { open.client.view?.requestFocus() },
                )
                PicoChromeText("A-", PicoColors.TextSecondary) { if (fontSizePx > 14) fontSizePx -= 2 }
                PicoChromeText("A+", PicoColors.TextSecondary) { if (fontSizePx < 64) fontSizePx += 2 }
                PicoChromeText("[ DOCK ]", PicoColors.TextSecondary) {
                    app.sessionManager.markDocked(open.id)
                    app.sessionManager.activeSessionId = open.id
                    spatialNavigator.closeWindowContainer(SESSION_WINDOW_ID, open.id)
                }
            }
            PicoTerminalPane(
                open = open,
                fontSizePx = fontSizePx,
                keepScreenOn = keepScreenOn,
                onFontSizeDelta = { delta -> fontSizePx = (fontSizePx + delta).coerceIn(14, 64) },
                onNavHorizontal = { dir ->
                    val settings = app.settingsStore.load()
                    val preset = NavRouter.effectivePreset(settings, open.profile)
                    when (val out = NavRouter.resolveHorizontal(preset, dir, settings.tmuxPrefix, settings.customNav)) {
                        is NavOutcome.WriteBytes -> open.session.write(out.payload)
                        is NavOutcome.CycleLocalTab -> app.sessionManager.cycleActive(out.direction)
                        is NavOutcome.PageScroll -> open.client.view?.scrollLines(out.rows)
                    }
                },
                settingsStore = app.settingsStore,
                modifier = Modifier.weight(1f),
            )
        }
        hostKeyRequest?.let { req ->
            PicoHostKeyModal(
                request = req,
                onRespond = { accepted -> HostKeyPrompt.respond(req.id, accepted) },
            )
        }
    }
}
