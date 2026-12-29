package app.bedtimemode.ui

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.bedtimemode.Alarms
import app.bedtimemode.Bedtime
import app.bedtimemode.BuildConfig
import app.bedtimemode.Format
import app.bedtimemode.Prefs
import app.bedtimemode.R
import app.bedtimemode.Setup

private enum class Step { WELCOME, LISTENER, DND, NOTIFICATIONS, ALARMS, USAGE, BATTERY, BUILT_IN, TILE, SCHEDULE }

/** First-run wizard: one permission per screen, each with plain instructions. */
@Composable
fun Onboarding(onDone: () -> Unit) {
    val ctx = LocalContext.current
    // The name Android shows in its settings lists, so the steps point at this app's entry and
    // not at the original Bedtime Mode Reworked when both are installed.
    val appName = stringResource(R.string.app_name)
    val prefs = remember { Prefs(ctx) }
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var setup by remember { mutableStateOf(Setup.state(ctx)) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        setup = Setup.state(ctx); tick++
        onPauseOrDispose { }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        setup = Setup.state(ctx)
    }

    // "Alarms & reminders" is granted at install in the GitHub build; only ask when it's missing
    // (Google Play build). Decided once so the step list doesn't shift while it's being granted.
    // Usage access is only needed when "Always bring everything back" is off.
    val steps = remember {
        Step.entries.filter { (it != Step.ALARMS || !Alarms.canExact(ctx)) && (it != Step.USAGE || !prefs.bringBackOpened) }
    }
    val n = { s: Step -> steps.indexOf(s) }
    val step = steps[stepIndex]
    val next: () -> Unit = {
        if (stepIndex < steps.lastIndex) {
            stepIndex++
        } else {
            prefs.onboardingDone = true
            Bedtime.sync(ctx, "onboarding-done")
            onDone()
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LinearProgressIndicator(
                    progress = { (stepIndex + 1f) / steps.size },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Step ${stepIndex + 1} of ${steps.size}", style = MaterialTheme.typography.labelLarge)

                when (step) {
                    Step.WELCOME -> StepBody(
                        title = "Welcome to $appName",
                        text = "At night this app hides every notification from your notification shade and " +
                            "keeps the phone silent. In the morning, everything comes back to the shade so " +
                            "you can review it.\n\nIt needs a few permissions. This takes about a minute, " +
                            "one step at a time.",
                    ) {
                        Button(onClick = next, Modifier.fillMaxWidth()) { Text("Let's start") }
                    }

                    Step.LISTENER -> StepBody(
                        title = "${n(Step.LISTENER)}. Notification access",
                        text = "This lets the app hide notifications at bedtime and bring them back in the " +
                            "morning. Nothing is read, stored or sent anywhere.\n\n" +
                            "Tap the button, then turn on \"$appName\".",
                        done = setup.listener,
                    ) {
                        GrantOrNext(setup.listener, "Open notification access", { Setup.openListenerSettings(ctx) }, next)
                        if (!setup.listener) {
                            HintCard(
                                "Switch greyed out or \"Restricted setting\"?",
                                "Android blocks this for apps installed from a downloaded file. To unlock it:\n" +
                                    "1. Tap \"Open App info\" below\n" +
                                    "2. Tap the ⋮ menu (top-right)\n" +
                                    "3. Tap \"Allow restricted settings\" and confirm\n" +
                                    "4. Come back here and tap \"Open notification access\" again",
                            ) { OutlinedButton(onClick = { Setup.openAppDetails(ctx) }) { Text("Open App info") } }
                        }
                    }

                    Step.DND -> StepBody(
                        title = "${n(Step.DND)}. Do Not Disturb access",
                        text = "Used to silence sound, vibration and pop-ups at bedtime. Alarms will still " +
                            "ring.\n\nTap the button, then allow \"$appName\".",
                        done = setup.dnd,
                    ) { GrantOrNext(setup.dnd, "Open Do Not Disturb access", { Setup.openDndSettings(ctx) }, next) }

                    Step.NOTIFICATIONS -> StepBody(
                        title = "${n(Step.NOTIFICATIONS)}. Notifications",
                        text = "Lets the app show a small \"Bedtime is on\" notification while it's active" +
                            if (BuildConfig.SELF_UPDATE) ", and tell you when an app update is available." else ".",
                        done = setup.postNotifications,
                    ) {
                        GrantOrNext(setup.postNotifications, "Allow notifications", {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else Setup.openAppNotificationSettings(ctx)
                        }, next)
                    }

                    Step.ALARMS -> StepBody(
                        title = "${n(Step.ALARMS)}. Alarms & reminders",
                        text = "Lets bedtime start and end exactly on time, even when the phone is asleep." +
                            "\n\nTap the button, then turn on \"$appName\".",
                        done = setup.exactAlarm,
                    ) { GrantOrNext(setup.exactAlarm, "Open Alarms & reminders", { Setup.openExactAlarmSettings(ctx) }, next) }

                    Step.USAGE -> StepBody(
                        title = "${n(Step.USAGE)}. Usage access",
                        text = USAGE_WHY + "\n\nTap the button, then turn on \"$appName\".",
                        done = setup.usageAccess,
                    ) { GrantOrNext(setup.usageAccess, "Open usage access", { Setup.openUsageAccessSettings(ctx) }, next) }

                    Step.BATTERY -> StepBody(
                        title = "${n(Step.BATTERY)}. Keep it running at night",
                        text = "Phones (especially OPPO, OnePlus, Xiaomi, Samsung) close background apps to " +
                            "save battery. That would stop $appName in the middle of the night.",
                        done = setup.battery,
                    ) {
                        if (!setup.battery) {
                            FilledTonalButton(onClick = { Setup.requestBatteryExemption(ctx) }, Modifier.fillMaxWidth()) {
                                Text("Allow unrestricted battery")
                            }
                        }
                        HintCard(
                            "On ColorOS / OxygenOS also:",
                            "• App info → Battery usage → select \"Allow background activity\"\n" +
                                "• If your phone has an \"Auto launch\" setting, turn it on for $appName\n" +
                                "• In Recent apps, lock the $appName card so it isn't cleared",
                        ) { OutlinedButton(onClick = { Setup.openAppDetails(ctx) }) { Text("Open App info") } }
                        Button(onClick = next, Modifier.fillMaxWidth()) { Text(if (setup.battery) "Next" else "Skip for now") }
                    }

                    Step.BUILT_IN -> StepBody(
                        title = "${n(Step.BUILT_IN)}. Turn off the phone's own Bedtime",
                        text = "If your phone's built-in Bedtime / Do Not Disturb schedules are on, they can " +
                            "fight with this app. Turn off their schedules:\n\n" +
                            "• Digital Wellbeing → Bedtime mode → Bedtime routine → None\n" +
                            "• Do Not Disturb → Schedules → turn off old schedules\n" +
                            "• If the original Bedtime Mode Reworked is also installed, turn its schedule " +
                            "off in that app, so the two don't both hide notifications\n\n" +
                            "Keep the \"$appName\" schedule entry ON — that one is this app.",
                    ) {
                        OutlinedButton(onClick = { Setup.openZenSettings(ctx) }, Modifier.fillMaxWidth()) {
                            Text("Open Do Not Disturb settings")
                        }
                        Button(onClick = next, Modifier.fillMaxWidth()) { Text("Next") }
                    }

                    Step.TILE -> StepBody(
                        title = "${n(Step.TILE)}. Quick Settings button",
                        text = "Add a \"Bedtime\" button to the Quick Settings panel (swipe down from the top-right) " +
                            "to turn it on or off anytime, regardless of the schedule.",
                    ) {
                        FilledTonalButton(onClick = { Setup.requestAddTile(ctx) }, Modifier.fillMaxWidth()) {
                            Text("Add Bedtime button")
                        }
                        Button(onClick = next, Modifier.fillMaxWidth()) { Text("Next") }
                    }

                    Step.SCHEDULE -> {
                        val key = tick // re-read after time picker
                        val start = remember(key) { prefs.startMinute }
                        val end = remember(key) { prefs.endMinute }
                        StepBody(
                            title = "${n(Step.SCHEDULE)}. Your bedtime",
                            text = "Bedtime turns on and off automatically every day. You can change days and " +
                                "more later.",
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = {
                                    TimePickerDialog(ctx, { _, h, m -> prefs.startMinute = h * 60 + m; tick++ }, start / 60, start % 60, android.text.format.DateFormat.is24HourFormat(ctx)).show()
                                }, Modifier.weight(1f)) { Text("Starts ${Format.minute(start)}") }
                                OutlinedButton(onClick = {
                                    TimePickerDialog(ctx, { _, h, m -> prefs.endMinute = h * 60 + m; tick++ }, end / 60, end % 60, android.text.format.DateFormat.is24HourFormat(ctx)).show()
                                }, Modifier.weight(1f)) { Text("Ends ${Format.minute(end)}") }
                            }
                            Button(onClick = next, Modifier.fillMaxWidth()) { Text("Finish") }
                        }
                    }
                }

                if (stepIndex > 0) {
                    TextButton(onClick = { stepIndex-- }) { Text("Back") }
                }
            }
        }
    }
}

@Composable
private fun StepBody(title: String, text: String, done: Boolean? = null, actions: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    if (done == true) {
        Text("✓ Done", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    }
    Text(text, style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(4.dp))
    actions()
}

@Composable
private fun GrantOrNext(done: Boolean, grantLabel: String, onGrant: () -> Unit, onNext: () -> Unit) {
    if (done) {
        Button(onClick = onNext, Modifier.fillMaxWidth()) { Text("Next") }
    } else {
        Button(onClick = onGrant, Modifier.fillMaxWidth()) { Text(grantLabel) }
        TextButton(onClick = onNext) { Text("Skip (the app won't fully work)") }
    }
}

@Composable
private fun HintCard(title: String, body: String, action: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            action()
        }
    }
}

/** Why the app asks for usage access; shared by onboarding and the pop-up for existing users. */
internal const val USAGE_WHY =
    "When you read a message during bedtime, its app clears the notification. Usage access lets " +
        "this app see that you opened that app, so the message doesn't come back in the " +
        "morning as a copy.\n\nOnly the time you opened each app is checked, on the phone. If an app " +
        "removed a hidden notification, History notes when you had opened that app. Nothing is sent anywhere."

/**
 * Users who set up before usage access existed are asked once after updating; "Not now" asks
 * again in a week. The Permissions card keeps showing it until it's on.
 */
@Composable
fun UsageAccessPrompt(blocked: Boolean) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var granted by remember { mutableStateOf(app.bedtimemode.AppUsage.hasAccess(ctx)) }
    var hidden by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        granted = app.bedtimemode.AppUsage.hasAccess(ctx)
        onPauseOrDispose { }
    }
    val later = System.currentTimeMillis() - prefs.usageAskLaterAt < app.bedtimemode.Updater.REMIND_EVERY
    if (blocked || granted || hidden || later || !prefs.onboardingDone || prefs.bringBackOpened) return
    val notNow = {
        prefs.usageAskLaterAt = System.currentTimeMillis()
        hidden = true
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = notNow,
        title = { Text("New: allow usage access") },
        text = { Text(USAGE_WHY) },
        confirmButton = {
            Button(onClick = { hidden = true; Setup.openUsageAccessSettings(ctx) }) { Text("Allow") }
        },
        dismissButton = { TextButton(onClick = notNow) { Text("Not now") } },
    )
}
