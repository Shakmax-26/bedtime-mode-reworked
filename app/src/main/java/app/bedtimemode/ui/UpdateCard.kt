package app.bedtimemode.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.bedtimemode.BuildConfig
import app.bedtimemode.Diagnostics
import app.bedtimemode.Prefs
import app.bedtimemode.Release
import app.bedtimemode.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Download + install state for one release; shared by the card and the pop-up. */
private class UpdateState {
    var progress by mutableStateOf<Float?>(null)
    var error by mutableStateOf<String?>(null)
    var needsPermission by mutableStateOf(false)
}

@Composable
private fun rememberUpdateState(): UpdateState {
    val ctx = LocalContext.current
    val st = remember { UpdateState() }
    LifecycleResumeEffect(Unit) {
        st.needsPermission = st.needsPermission && !Updater.canInstall(ctx)
        onPauseOrDispose { }
    }
    return st
}

/** Version line, notes, progress and errors. */
@Composable
private fun UpdateBody(r: Release, st: UpdateState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("You have ${Updater.currentVersion}. What's new:", style = MaterialTheme.typography.bodySmall)
        Text(r.notes.ifBlank { "Bug fixes and improvements." }, style = MaterialTheme.typography.bodyMedium)
        st.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        st.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (st.needsPermission) {
            Text(
                "Allow \"Install unknown apps\" for " +
                    androidx.compose.ui.res.stringResource(app.bedtimemode.R.string.app_name) +
                    ", then come back and tap Update again.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun UpdateButton(r: Release, st: UpdateState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Button(enabled = st.progress == null, onClick = {
        if (!Updater.canInstall(ctx)) {
            st.needsPermission = true
            Updater.openInstallPermission(ctx)
            return@Button
        }
        st.error = null
        st.progress = 0f
        scope.launch {
            runCatching {
                val apk = withContext(Dispatchers.IO) { Updater.download(ctx, r) { p -> st.progress = p } }
                withContext(Dispatchers.IO) { Updater.install(ctx, apk) }
            }.onFailure { st.error = "Update failed: ${it.message}" }
            st.progress = null
        }
    }) { Text("Update now") }
}

/**
 * "Save diagnostic log": the system's save dialog (no storage permission), then a .txt file
 * the user can send with a bug report. See [Diagnostics].
 */
@Composable
private fun SaveLogButton() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { Diagnostics.save(ctx, uri) }
            Toast.makeText(ctx, if (ok) "Log saved" else "Couldn't save the log", Toast.LENGTH_SHORT).show()
        }
    }
    TextButton(onClick = { saveAs.launch(Diagnostics.fileName()) }) { Text("Save diagnostic log") }
}

private const val DONATE_URL = "https://buymeacoffee.com/mr.ivan.tymoshenko"

/** "Buy me a coffee" in its own yellow, at the bottom of About. Free app, optional tip. */
@Composable
private fun DonateCard(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFFFFDD00),
        contentColor = Color(0xFF1A1A1A),
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("☕", fontSize = 28.sp)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text("Buy me a coffee", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Like the app? It's free, and a coffee keeps it going.", fontSize = 13.sp)
            }
            Text("›", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun openUrl(ctx: android.content.Context, url: String) =
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/** The update pop-up: notes, Update now, Details, Later. Shared by the open-time prompt and Settings. */
@Composable
private fun UpdateDialog(r: Release, onLater: () -> Unit) {
    val ctx = LocalContext.current
    val st = rememberUpdateState()
    AlertDialog(
        onDismissRequest = { if (st.progress == null) onLater() },
        title = { Text("Update available: ${r.version}") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                UpdateBody(r, st)
                Text(
                    "Want to stay on this version? Tap Later. You can update any time from Settings → Check for updates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { UpdateButton(r, st) },
        dismissButton = {
            Row {
                TextButton(onClick = { openUrl(ctx, r.pageUrl) }) { Text("Details") }
                TextButton(enabled = st.progress == null, onClick = onLater) { Text("Later") }
            }
        },
    )
}

/**
 * When the app opens and a newer release exists, shows the update pop-up. "Later" keeps that
 * version quiet for a week (a newer version, or the "update available" notification, shows it
 * again sooner).
 */
@Composable
fun UpdatePrompt(forceCheck: Boolean, onShown: () -> Unit): Boolean {
    if (!BuildConfig.SELF_UPDATE) return false // the Play build is updated by Google Play
    val ctx = LocalContext.current
    val p = remember { Prefs(ctx) }
    var release by remember { mutableStateOf<Release?>(Updater.cached(ctx)) }
    var forced by remember { mutableStateOf(forceCheck) }
    var hidden by remember { mutableStateOf(false) }

    LaunchedEffect(forceCheck) {
        if (forceCheck) forced = true
        // Check on open (cheap: one small API call) so users see updates without waiting.
        release = withContext(Dispatchers.IO) { Updater.checkNow(ctx) } ?: Updater.cached(ctx)
        if (forceCheck) onShown()
    }

    val r = release ?: return false
    val snoozed = p.updateLaterVersion == r.version && System.currentTimeMillis() - p.updateLaterAt < Updater.REMIND_EVERY
    if (hidden || (snoozed && !forced)) return false
    LaunchedEffect(r.version) { Updater.clearNotification(ctx) }
    UpdateDialog(r) {
        p.updateLaterVersion = r.version
        p.updateLaterAt = System.currentTimeMillis()
        hidden = true
        forced = false
    }
    return true
}

private sealed interface CheckResult {
    data object Checking : CheckResult
    data object UpToDate : CheckResult
    data object Offline : CheckResult
    data class Available(val r: Release) : CheckResult
}

/** Settings section: version + "Check for updates", which answers in a pop-up. */
@Composable
fun AboutCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<CheckResult?>(null) }
    val waiting = remember(result) { if (BuildConfig.SELF_UPDATE) Updater.cached(ctx) else null }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("About", style = MaterialTheme.typography.titleMedium)
            Text("Version ${Updater.currentVersion}", style = MaterialTheme.typography.bodyMedium)
            Text(
                if (BuildConfig.SELF_UPDATE) "Updates are checked automatically." else "Updates come from Google Play.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (BuildConfig.SELF_UPDATE && waiting != null) {
                Button(onClick = { result = CheckResult.Available(waiting) }) { Text("Update to ${waiting.version}") }
            }
            if (BuildConfig.SELF_UPDATE) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = result != CheckResult.Checking, onClick = {
                    result = CheckResult.Checking
                    scope.launch {
                        val latest = withContext(Dispatchers.IO) { Updater.fetchLatest() }
                        val newer = latest?.let { withContext(Dispatchers.IO) { Updater.remember(ctx, it) } }
                        result = when {
                            latest == null -> CheckResult.Offline
                            newer != null -> CheckResult.Available(newer)
                            else -> CheckResult.UpToDate
                        }
                    }
                }) { Text(if (result == CheckResult.Checking) "Checking…" else "Check for updates") }
                TextButton(onClick = { openUrl(ctx, "https://github.com/${BuildConfig.GITHUB_REPO}") }) { Text("GitHub page") }
            }
            SaveLogButton()
            // Required by the license of the parts taken from the original's version 1.5 (see Power).
            Text(
                "Based on Bedtime Mode Reworked by Ivan Tymoshenko. Free for noncommercial use: " +
                    "polyformproject.org/licenses/noncommercial/1.0.0\n" +
                    "Required Notice: Copyright (c) 2026 Ivan Tymoshenko (https://github.com/IvanTymoshenko/bedtime-mode-reworked)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DebugReturnTest()
            DebugMessageTest()
            // GitHub build only: Google Play gets no donation link.
            if (BuildConfig.DONATE) DonateCard(onClick = { openUrl(ctx, DONATE_URL) })
        }
    }

    val dismiss = { result = null }
    when (val r = result) {
        is CheckResult.Available -> UpdateDialog(r.r, onLater = dismiss)
        CheckResult.UpToDate -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("You're up to date") },
            text = { Text("Version ${Updater.currentVersion} is the latest.") },
            confirmButton = { TextButton(onClick = dismiss) { Text("OK") } },
        )
        CheckResult.Offline -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("Couldn't check") },
            text = { Text("Couldn't reach GitHub. Check your internet connection and try again.") },
            confirmButton = { TextButton(onClick = dismiss) { Text("OK") } },
        )
        else -> {}
    }
}
