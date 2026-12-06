package dev.neyham.moshvr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.neyham.moshvr.data.AppSettings
import dev.neyham.moshvr.data.CryptoStore
import dev.neyham.moshvr.data.CustomNavSequences
import dev.neyham.moshvr.data.KnownHostEntry
import dev.neyham.moshvr.data.NavPreset
import dev.neyham.moshvr.data.NavRouter
import dev.neyham.moshvr.data.TmuxPrefix
import dev.neyham.moshvr.voice.SttPolicy
import dev.neyham.moshvr.voice.SpeechProvider
import androidx.compose.ui.platform.LocalContext

@Composable
fun SettingsDialog(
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
    var saveError by remember { mutableStateOf<String?>(null) }
    // The Android keystore can refuse to encrypt; say so instead of crashing.
    fun sealedKey(): String? =
        runCatching { CryptoStore.encrypt(apiKey.trim()) }
            .onFailure { saveError = "Could not encrypt the API key: ${it.message ?: it.javaClass.simpleName}" }
            .getOrNull()

    WindowSafeAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MoshVrColors.Surface,
        title = { Text("Settings") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                saveError?.let { Text(it, color = MoshVrColors.Error) }
                Text("Speech provider", color = MoshVrColors.TextPrimary)
                SpeechProvider.entries.forEach { choice ->
                    TextButton(onClick = {
                        if (choice != draft.speechProvider) {
                            val key = if (apiKey.isBlank()) draft.encApiKey else sealedKey() ?: return@TextButton
                            draft = draft.copy(
                                encApiKey = key,
                                transcriptionModel = model, apiBaseUrl = baseUrl, speechAppId = appId,
                            ).selectSpeechProvider(choice)
                            apiKey = ""
                            model = draft.transcriptionModel
                            baseUrl = draft.apiBaseUrl
                            appId = draft.speechAppId
                            sttConsent = false
                            adultConfirmed = false
                        }
                    }) { Text((if (draft.speechProvider == choice) "✓ " else "") + choice.label) }
                }
                Text(
                    SttPolicy.disclosure(baseUrl, model),
                    color = MoshVrColors.TextSecondary,
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; sttConsent = false },
                    label = { Text(if (draft.hasApiKey) "API key (unchanged if empty)" else "API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = {
                    apiKey = ""
                    draft = draft.copy(encApiKey = null, speechProfiles = draft.speechProfiles - draft.speechProvider)
                    sttConsent = false
                }) {
                    Text("Clear selected key (apply with Save)", color = MoshVrColors.Error)
                }
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; sttConsent = false },
                    label = { Text(if (draft.speechProvider == SpeechProvider.VOLCENGINE) "Speech resource ID" else "Model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = {
                        baseUrl = it
                        if (SttPolicy.normalizeBaseUrl(it) !=
                            SttPolicy.normalizeBaseUrl(draft.consentedApiBaseUrl.orEmpty())
                        ) {
                            sttConsent = false
                        }
                    },
                    label = { Text("API base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (draft.speechProvider == SpeechProvider.QWEN) {
                    Text("Use the endpoint for your API key region. The default is Beijing.", color = MoshVrColors.TextSecondary)
                }
                if (draft.speechProvider == SpeechProvider.VOLCENGINE) {
                    Text("Use a speech APP Key. For legacy speech accounts, enter App ID below and use Access Token as the key.", color = MoshVrColors.TextSecondary)
                    OutlinedTextField(value = appId, onValueChange = { appId = it; sttConsent = false },
                        label = { Text("Legacy App ID (leave empty for new keys)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = adultConfirmed, onCheckedChange = {
                        adultConfirmed = it
                        if (!it) sttConsent = false
                    })
                    Text("  I am 18 or older and eligible to use this provider", color = MoshVrColors.TextSecondary)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = sttConsent, enabled = adultConfirmed && SttPolicy.isHttps(baseUrl),
                        onCheckedChange = { sttConsent = it })
                    Text("  I consent to cloud speech uploads", color = MoshVrColors.TextSecondary)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = keepScreenOn, onCheckedChange = { keepScreenOn = it })
                    Text("  Keep screen on while the terminal is open", color = MoshVrColors.TextSecondary)
                }
                Text("Navigation preset (stick & ◀TAB / TAB▶)", color = MoshVrColors.TextPrimary)
                NavPreset.entries.forEach { preset ->
                    TextButton(onClick = { navPreset = preset }) {
                        Text(
                            (if (navPreset == preset) "✓ " else "") + preset.label,
                            color = if (navPreset == preset) MoshVrColors.Green else MoshVrColors.TextSecondary,
                        )
                    }
                }
                Text(
                    "← → ${NavRouter.horizontalDescription(navPreset, tmuxPrefix)}\n↑ ↓ ${NavRouter.verticalDescription(navPreset, tmuxPrefix)}",
                    color = MoshVrColors.TextSecondary,
                )
                if (navPreset == NavPreset.TMUX) {
                    Text("tmux prefix", color = MoshVrColors.TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TmuxPrefix.entries.forEach { choice ->
                            TextButton(onClick = { tmuxPrefix = choice }) {
                                Text(
                                    (if (tmuxPrefix == choice) "✓ " else "") + choice.label,
                                    color = if (tmuxPrefix == choice) MoshVrColors.Green else MoshVrColors.TextSecondary,
                                )
                            }
                        }
                    }
                }
                if (navPreset == NavPreset.CUSTOM) {
                    Text(
                        "Use ^A..^Z for Ctrl, \\e for Esc, \\xHH for hex (e.g. ^Bp, \\e[1;3D).",
                        color = MoshVrColors.TextSecondary,
                    )
                    OutlinedTextField(
                        value = customLeft,
                        onValueChange = { customLeft = it },
                        label = { Text("Left (◀TAB / stick ←)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = customRight,
                        onValueChange = { customRight = it },
                        label = { Text("Right (TAB▶ / stick →)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = customUp,
                        onValueChange = { customUp = it },
                        label = { Text("Up (stick ↑)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = customDown,
                        onValueChange = { customDown = it },
                        label = { Text("Down (stick ↓)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("Known hosts", color = MoshVrColors.TextPrimary)
                if (knownHosts.isEmpty()) {
                    Text("None stored.", color = MoshVrColors.TextSecondary)
                } else {
                    knownHosts.forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${entry.host}:${entry.port}  ${entry.algorithm}\n${entry.fingerprint}",
                                color = MoshVrColors.TextSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onForgetHost(entry) }) {
                                Text("Forget", color = MoshVrColors.Error)
                            }
                        }
                    }
                    TextButton(onClick = onClearKnownHosts) {
                        Text("Clear all known hosts", color = MoshVrColors.Error)
                    }
                }
                TextButton(onClick = onAbout) {
                    Text("About / Legal", color = MoshVrColors.Green)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val url = baseUrl.trim().ifBlank { draft.speechProvider.defaultUrl }
                val https = SttPolicy.isHttps(url)
                val key = if (apiKey.isBlank()) draft.encApiKey else sealedKey() ?: return@TextButton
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
            }) { Text("Save", color = MoshVrColors.Green) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = MoshVrColors.TextSecondary) }
        },
    )
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val notices = remember {
        context.assets.list("legal").orEmpty().sorted().joinToString("\n\n") { name ->
            val body = runCatching {
                context.assets.open("legal/$name").bufferedReader().use { it.readText() }
            }.getOrDefault("Unable to load notice")
            "---- $name ----\n$body"
        }
    }
    WindowSafeAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MoshVrColors.Surface,
        title = { Text("${Legal.APP_NAME}  ·  ${Legal.LICENSE}") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(Legal.SOURCE_STATUS, color = MoshVrColors.TextSecondary)
                Text(Legal.THIRD_PARTY, color = MoshVrColors.TextSecondary)
                Text("Privacy: ${Legal.PRIVACY_URL}", color = MoshVrColors.TextSecondary)
                Text("Contact: ${Legal.CONTACT_URL}", color = MoshVrColors.TextSecondary)
                Text(notices, color = MoshVrColors.TextSecondary)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = MoshVrColors.Green) }
        },
    )
}

@Composable
fun HostKeyConfirmDialog(
    request: dev.neyham.moshvr.session.HostKeyGate.Request,
    onRespond: (Boolean) -> Unit,
) {
    WindowSafeAlertDialog(
        onDismissRequest = { onRespond(false) },
        containerColor = MoshVrColors.Surface,
        title = {
            Text(if (request.isChange) "Host key changed" else "New SSH host key")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${request.host}:${request.port}", color = MoshVrColors.TextPrimary)
                Text("Algorithm: ${request.algorithm}", color = MoshVrColors.TextSecondary)
                Text("Fingerprint:\n${request.fingerprint}", color = MoshVrColors.TextSecondary)
                if (request.isChange) {
                    Text(
                        "Expected:\n${request.expectedFingerprint}\nThis can mean a server reinstall or a man-in-the-middle.",
                        color = MoshVrColors.Error,
                    )
                }
            }
        },
        confirmButton = {
            if (request.isChange) {
                // A changed key may be an attack: trusting it takes a second, deliberate tap.
                var armed by remember(request.id) { mutableStateOf(false) }
                TextButton(onClick = { if (armed) onRespond(true) else armed = true }) {
                    Text(
                        if (armed) "Tap again to trust" else "Trust new key…",
                        color = if (armed) MoshVrColors.Error else MoshVrColors.TextSecondary,
                    )
                }
            } else {
                TextButton(onClick = { onRespond(true) }) {
                    Text("Trust this host", color = MoshVrColors.Green)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { onRespond(false) }) {
                Text(
                    "Reject",
                    color = if (request.isChange) MoshVrColors.Green else MoshVrColors.Error,
                )
            }
        },
    )
}
