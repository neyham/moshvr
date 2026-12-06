package dev.neyham.moshvr.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Spatial compose panels have no [androidx.activity.compose.LocalActivityResultRegistryOwner].
 * [androidx.activity.compose.rememberLauncherForActivityResult] crashes there on first compose.
 */
object MicPermission {
    const val RECORD_AUDIO = Manifest.permission.RECORD_AUDIO
    const val REQUEST_CODE = 7101
    const val RATIONALE =
        "The in-app microphone records a short clip so cloud speech-to-text can turn it into text. " +
            "Audio, the model/resource ID, and your API credentials are sent to the HTTPS endpoint you configured. " +
            "The terminal works without a microphone."
    const val ON_DEVICE_RATIONALE =
        "MIC uses the Quest's built-in speech recognizer. Speech is turned into text on the headset; " +
            "moshVR never records, stores or uploads the audio. The text goes into the composer and is sent " +
            "only when you press Enter. The terminal works without a microphone."

    fun rationale(cloud: Boolean): String = if (cloud) RATIONALE else ON_DEVICE_RATIONALE

    const val NEEDED = "Microphone permission needed"
    const val DENIED = "Microphone denied. Tap MIC to see why and try again."
    const val DONT_ASK_AGAIN =
        "Microphone is blocked. Open system Settings → Apps → moshVR → Permissions, enable Microphone, then tap MIC."

    enum class Decision { Idle, Granted, Denied, DontAskAgain }

    private val _lastDecision = MutableStateFlow(Decision.Idle)
    val lastDecisionFlow: StateFlow<Decision> = _lastDecision.asStateFlow()
    val lastDecision: Decision get() = _lastDecision.value

    @Volatile
    var askedOnce: Boolean = false
        private set

    fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return ctx as? Activity
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun classify(granted: Boolean, shouldShowRationale: Boolean, asked: Boolean): Decision = when {
        granted -> Decision.Granted
        asked && !shouldShowRationale -> Decision.DontAskAgain
        else -> Decision.Denied
    }

    fun request(context: Context): Boolean {
        val activity = findActivity(context) ?: return false
        askedOnce = true
        _lastDecision.value = Decision.Idle
        ActivityCompat.requestPermissions(activity, arrayOf(RECORD_AUDIO), REQUEST_CODE)
        return true
    }

    fun onRequestPermissionsResult(
        activity: Activity,
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (requestCode != REQUEST_CODE) return
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        val rationale = ActivityCompat.shouldShowRequestPermissionRationale(activity, RECORD_AUDIO)
        _lastDecision.value = classify(granted, rationale, askedOnce)
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
