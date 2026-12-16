package app.bedtimemode

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy
import android.util.Log
import kotlin.reflect.KMutableProperty1

/**
 * Silences the phone and/or turns the screen black & white through app-owned
 * AutomaticZenRules (they show up in the system's Do Not Disturb / Modes settings). It never
 * touches the user's global DND policy, so turning them off leaves everything as it was.
 * Hiding from the shade is the listener's job, not this.
 *
 * Two rules:
 *  - the bedtime rule, on during bedtime ([apply]);
 *  - the grey screen rule, on while the "Grey screen" tile is on ([applyGreyScreen]).
 */
object Dnd {
    fun hasAccess(ctx: Context) = nm(ctx).isNotificationPolicyAccessGranted

    /** Black & white screen is a rule "device effect" (Android 15+), no extra permission. */
    val greySupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    /** Whether the screen should be grey for the session described by [st]. */
    fun wantsGrey(p: Prefs, st: Status) = st.active && (if (st.manual) p.greyOnManual else p.greyOnSchedule)

    /** What a rule does while it is on. */
    data class Effects(
        val mute: Boolean,
        val grey: Boolean,
    ) {
        val on get() = mute || grey
    }

    private val bedtimeRule = ZenRule(
        path = "bedtime",
        summary = "Bedtime",
        name = { it.getString(R.string.app_name) },
        id = Prefs::zenRuleId,
        // Off keeps its last build; before any build, assume the usual muting one.
        offDefault = Effects(mute = true, grey = false),
    )
    private val greyRule = ZenRule(
        path = "grey",
        summary = "Grey screen",
        name = { it.getString(R.string.grey_rule_name) },
        id = Prefs::greyRuleId,
        offDefault = Effects(mute = false, grey = true),
    )

    /** Bedtime rule. Off when neither muting nor grey is wanted. */
    fun apply(ctx: Context, effects: Effects) = bedtimeRule.apply(ctx, effects)

    /** Grey screen rule: black & white only, sounds and notifications untouched. */
    fun applyGreyScreen(ctx: Context, on: Boolean) {
        if (!greySupported) return
        // Never create the rule for people who don't use the tile.
        if (!on && Prefs(ctx).greyRuleId == null) return
        // A tap on our tile is explicit, so it also wins over an earlier "off" from the system's
        // Do Not Disturb controls (which would otherwise keep the rule deactivated).
        greyRule.apply(ctx, Effects(mute = false, grey = on), overrideUser = on)
    }

    /**
     * Turning Do Not Disturb off in ColorOS Quick Settings switches off every active mode,
     * including the grey screen ones that don't silence anything. Called by the listener when
     * DND goes off: put back the grey screen the user asked for (the tile, or bedtime with
     * "Mute sounds" off). A muting bedtime rule is left off: that was the user's choice.
     */
    fun onDndTurnedOff(ctx: Context) {
        if (!greySupported) return
        val p = Prefs(ctx)
        if (p.greyScreenOn && !isGreyScreenOn(ctx)) {
            EventLog.log(ctx, "dnd: turned off by the user; grey screen back on")
            greyRule.apply(ctx, Effects(mute = false, grey = true), overrideUser = true)
        }
        val st = Bedtime.evaluate(p)
        if (st.active && !p.useDnd && wantsGrey(p, st) && !bedtimeRule.isOn(ctx)) {
            EventLog.log(ctx, "dnd: turned off by the user; bedtime grey screen back on")
            bedtimeRule.apply(ctx, Effects(mute = false, grey = true), overrideUser = true)
        }
    }

    /** Whether the grey screen rule is on right now, as the system sees it. */
    fun isGreyScreenOn(ctx: Context): Boolean = greyRule.isOn(ctx)

    /** Re-apply rule settings after the user changes options. */
    fun refreshRule(ctx: Context) {
        bedtimeRule.invalidate()
        Bedtime.sync(ctx, "rule-changed")
    }

    internal fun nm(ctx: Context): NotificationManager = ctx.getSystemService(NotificationManager::class.java)

    /**
     * For the diagnostic log: the bedtime rule as the system stored it, and what the phone actually
     * applies right now. They differ on ColorOS, which uses its own Do Not Disturb settings.
     */
    fun describe(ctx: Context): String = buildString {
        val nm = nm(ctx)
        appendLine("filter now=${nm.currentInterruptionFilter} bedtime rule on=${bedtimeRule.isOn(ctx)}")
        Prefs(ctx).zenRuleId?.let { id ->
            appendLine("bedtime rule as stored: ${runCatching { nm.getAutomaticZenRule(id)?.zenPolicy }.getOrElse { it.message }}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appendLine("applied now: ${runCatching { nm.consolidatedNotificationPolicy }.getOrElse { it.message }}")
        }
    }.trimEnd()

    /**
     * Muting uses the priority filter (that is what Do Not Disturb is). Grey without muting uses
     * the "all" filter (Android 15+), so Do Not Disturb doesn't show as on and turning it off
     * in Quick Settings doesn't take the grey screen with it.
     */
    internal fun buildRule(ctx: Context, name: String, path: String, e: Effects): AutomaticZenRule {
        val p = Prefs(ctx)
        val filter = if (e.mute || !greySupported) NotificationManager.INTERRUPTION_FILTER_PRIORITY
        else NotificationManager.INTERRUPTION_FILTER_ALL
        val policy = when {
            e.mute -> ZenPolicy.Builder()
                .disallowAllSounds()
                .allowAlarms(true)
                // ColorOS ignores this and uses the phone's own DND call settings; stock Android
                // honours it. RepeatCalls rings the rest through itself (chosen contacts, other apps).
                .allowCalls(
                    when (p.callsFrom) {
                        CallsFrom.STARRED -> ZenPolicy.PEOPLE_TYPE_STARRED
                        CallsFrom.CONTACTS -> ZenPolicy.PEOPLE_TYPE_CONTACTS
                        else -> ZenPolicy.PEOPLE_TYPE_NONE
                    },
                )
                .allowRepeatCallers(p.repeatCallers)
                .hideAllVisualEffects()
                .apply {
                    // Apps on the phone's own Do Not Disturb exceptions ("apps that can interrupt",
                    // or a channel set to override Do Not Disturb) would otherwise make their own
                    // sound and vibration through bedtime, whatever "Apps that can still notify"
                    // says (Silent / Vibrate / Sound). During bedtime, the app's own list should
                    // decide. Alarms and calls don't depend on this and are unaffected.
                    // ColorOS ignores this, as it ignores the calls list: on a OnePlus 13 with
                    // ColorOS 17, Google Tasks (its channel overriding Do Not Disturb) still vibrated
                    // while set to Silent, and the applied policy still allowed priority channels
                    // (noteBreakthrough's log entry). There, only the phone's own list helps.
                    val blockExceptions = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
                    if (blockExceptions) allowPriorityChannels(false)
                    // Allowed messages must stay in the shade. ColorOS ignores this rule's visual
                    // effects anyway; stock Android would hide them from the list. Everything else
                    // is hidden by the listener (snoozed), so only the list is kept visible. Our
                    // own status notice stays visible by overriding Do Not Disturb; with that
                    // blocked above, it needs the list kept visible too.
                    if (Messages.inUse(p) || blockExceptions) showInNotificationList(true)
                }
                .build()
            // The "all" filter takes no policy (the system rejects one).
            filter == NotificationManager.INTERRUPTION_FILTER_ALL -> null
            else -> ZenPolicy.Builder().allowAllSounds().showAllVisualEffects().build()
        }
        @Suppress("DEPRECATION")
        val rule = AutomaticZenRule(
            name,
            null,
            ComponentName(ctx, MainActivity::class.java),
            conditionUri(ctx, path),
            policy,
            filter,
            true,
        )
        if (greySupported) {
            rule.deviceEffects = ZenDeviceEffects.Builder().setShouldDisplayGrayscale(e.grey).build()
        }
        return rule
    }

    internal fun conditionUri(ctx: Context, path: String): Uri = Uri.parse("condition://${ctx.packageName}/$path")
}

/** One app-owned zen rule: created on first use, rebuilt only when its effects change. */
private class ZenRule(
    private val path: String,
    /** Status text the system shows while the rule is on. */
    private val summary: String,
    private val name: (Context) -> String,
    private val id: KMutableProperty1<Prefs, String?>,
    private val offDefault: Dnd.Effects,
) {
    /** What the rule was last built with, so [apply] only rebuilds it on change. */
    private var lastBuilt: Dnd.Effects? = null

    fun invalidate() {
        lastBuilt = null
    }

    /** On right now, as the system sees it (Android 15+; older versions report false). */
    fun isOn(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        val ruleId = id.get(Prefs(ctx)) ?: return false
        return runCatching { Dnd.nm(ctx).getAutomaticZenRuleState(ruleId) == Condition.STATE_TRUE }.getOrDefault(false)
    }

    private fun ensure(ctx: Context): String {
        val p = Prefs(ctx)
        val nm = Dnd.nm(ctx)
        id.get(p)?.let { existing ->
            val rule = nm.getAutomaticZenRule(existing)
            if (rule != null) {
                // Keep the rule's visible name in sync after a rename.
                if (rule.name != name(ctx)) {
                    runCatching { nm.updateAutomaticZenRule(existing, Dnd.buildRule(ctx, name(ctx), path, lastBuilt ?: offDefault)) }
                }
                return existing
            }
        }
        val new = nm.addAutomaticZenRule(Dnd.buildRule(ctx, name(ctx), path, offDefault))
        id.set(p, new)
        lastBuilt = offDefault
        EventLog.log(ctx, "dnd: created $path rule")
        return new
    }

    /**
     * [overrideUser]: when the user switched the rule off from the system's own controls, the
     * system ignores "on" from the app until the rule has been off once; send off, then on.
     */
    fun apply(ctx: Context, e: Dnd.Effects, overrideUser: Boolean = false) {
        if (!Dnd.hasAccess(ctx)) {
            if (e.on) Log.w(TAG, "dnd: no policy access, cannot apply $path rule")
            return
        }
        runCatching {
            val ruleId = ensure(ctx)
            val nm = Dnd.nm(ctx)
            // Effects only matter while on; when off keep the last build so nothing flips mid-release.
            val want = if (e.on) e else lastBuilt ?: offDefault
            if (lastBuilt != want) {
                nm.updateAutomaticZenRule(ruleId, Dnd.buildRule(ctx, name(ctx), path, want))
                lastBuilt = want
                Log.i(TAG, "dnd: $path rule rebuilt $want")
            }
            val state = if (e.on) Condition.STATE_TRUE else Condition.STATE_FALSE
            if (overrideUser && e.on) {
                nm.setAutomaticZenRuleState(ruleId, Condition(Dnd.conditionUri(ctx, path), "Off", Condition.STATE_FALSE))
            }
            nm.setAutomaticZenRuleState(ruleId, Condition(Dnd.conditionUri(ctx, path), if (e.on) summary else "Off", state))
            Log.i(TAG, "dnd: $path rule -> ${if (e.on) "ON" else "OFF"}")
        }.onFailure { Log.w(TAG, "dnd: apply $path failed", it) }
    }
}
