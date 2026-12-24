package app.bedtimemode.ui

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bedtimemode.Bedtime
import app.bedtimemode.Format
import app.bedtimemode.Prefs
import java.time.LocalTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/* Fancy look: the big tile with the draggable 24-hour schedule dial and the on/off button. */

private fun duration(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(0)
    return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
}

@Composable
internal fun HeroTile(s: UiState, p: Prefs, onToggle: () -> Unit, onPauseTonight: () -> Unit, onCommit: () -> Unit) {
    val st = s.status
    val now = System.currentTimeMillis()
    // Live drag state (null = not dragging): which handle and its current minute.
    var dragStart by remember(s.startMinute) { mutableIntStateOf(s.startMinute) }
    var dragEnd by remember(s.endMinute) { mutableIntStateOf(s.endMinute) }
    var dragging by remember { mutableStateOf<Boolean?>(null) } // true = start handle, false = end handle

    Tile(radius = 36) {
        Column(
            Modifier.padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                ScheduleDial(
                    start = dragStart, end = dragEnd,
                    nowMinute = LocalTime.now().let { it.hour * 60 + it.minute },
                    enabled = s.scheduleEnabled,
                    onDragHandle = { isStart, m ->
                        dragging = isStart
                        if (isStart) dragStart = m else dragEnd = m
                    },
                    onDragEnd = {
                        dragging = null
                        if (dragStart != s.startMinute || dragEnd != s.endMinute) {
                            p.startMinute = dragStart; p.endMinute = dragEnd; onCommit()
                        }
                    },
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val (label, big, sub) = when {
                        dragging == true -> Triple("Bedtime", Format.minute(dragStart), "drag to change")
                        dragging == false -> Triple("Wake up", Format.minute(dragEnd), "drag to change")
                        st.active && st.endsAt == Bedtime.FOREVER ->
                            Triple("Bedtime is on", "On", if (st.manual) "until you turn it off" else "until you unplug")
                        st.active && st.endsAt != null -> Triple("Sleeping until", Format.time(st.endsAt), "${duration(st.endsAt - now)} left")
                        st.waiting -> Triple("Waiting for charger", "Off", "plug in to start bedtime")
                        st.nextStartAt != null -> Triple(
                            if (st.manual) "Paused · next bedtime" else "Next bedtime",
                            Format.time(st.nextStartAt),
                            if (st.nextStartAt - now < 24 * 3_600_000L) "in ${duration(st.nextStartAt - now)}" else Format.dayTime(st.nextStartAt),
                        )
                        else -> Triple("Schedule is off", "Off", "turn it on in settings")
                    }
                    Text(label, fontSize = 13.sp, color = F.muted)
                    BigTime(big, 44.sp)
                    Text(sub, fontSize = 13.sp, color = F.accent)
                }
            }
            val buttonText = when {
                !st.active -> "Turn on now"
                st.endsAt == Bedtime.FOREVER || st.manual -> "Turn off"
                else -> "Turn off for tonight"
            }
            Button(
                onClick = onToggle,
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(30.dp),
                colors = ButtonDefaults.buttonColors(containerColor = F.accent, contentColor = F.onAccent),
            ) { Text(buttonText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            if (st.waiting) TextButton(onClick = onPauseTonight) { Text("Turn off for tonight", color = F.accent) }
        }
    }
}

/**
 * 24h ring: 00 at the top, clockwise. Amber arc = bedtime. Drag the moon (start) or the dot (end);
 * snaps to 5 minutes. Touches away from the handles fall through so the page still scrolls.
 */
@Composable
private fun ScheduleDial(
    start: Int,
    end: Int,
    nowMinute: Int,
    enabled: Boolean,
    onDragHandle: (isStart: Boolean, minute: Int) -> Unit,
    onDragEnd: () -> Unit,
) {
    val accent = F.accent
    val measurer = rememberTextMeasurer()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val stroke = with(density) { 24.dp.toPx() }
    val handleR = with(density) { 17.dp.toPx() }
    val grab = with(density) { 40.dp.toPx() }
    val curStart by rememberUpdatedState(start)
    val curEnd by rememberUpdatedState(end)
    val onHandle by rememberUpdatedState(onDragHandle)
    val onEnd by rememberUpdatedState(onDragEnd)

    fun angleOf(m: Int) = Math.toRadians(m / 1440.0 * 360.0)

    Canvas(
        Modifier.fillMaxSize().alpha(if (enabled) 1f else 0.4f).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.width / 2f - stroke / 2f - 4f
                fun handlePos(m: Int): Offset {
                    val a = angleOf(m)
                    return Offset(c.x + r * sin(a).toFloat(), c.y - r * cos(a).toFloat())
                }
                val ds = (down.position - handlePos(curStart)).getDistance()
                val de = (down.position - handlePos(curEnd)).getDistance()
                val isStart = when {
                    ds <= grab && ds <= de -> true
                    de <= grab -> false
                    else -> return@awaitEachGesture // not on a handle: let the page scroll
                }
                down.consume()
                var last = if (isStart) curStart else curEnd
                drag(down.id) { change ->
                    change.consume()
                    val d = change.position - c
                    if (hypot(d.x, d.y) < 8f) return@drag
                    var deg = Math.toDegrees(atan2(d.x.toDouble(), -d.y.toDouble()))
                    if (deg < 0) deg += 360.0
                    val m = (((deg / 360.0 * 1440.0) / 5.0).roundToInt() * 5) % 1440
                    if (m != last) {
                        last = m
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onHandle(isStart, m)
                    }
                }
                onEnd()
            }
        },
    ) {
        val c = center
        val r = size.minDimension / 2f - stroke / 2f - 4f
        drawCircle(F.track, radius = r, center = c, style = Stroke(stroke))
        val sweep = ((end - start + 1440) % 1440) / 1440f * 360f
        val topLeft = Offset(c.x - r, c.y - r)
        if (sweep > 0f) {
            drawArc(
                accent, startAngle = start / 1440f * 360f - 90f, sweepAngle = sweep, useCenter = false,
                topLeft = topLeft, size = Size(r * 2, r * 2), style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        // Hour labels inside the ring.
        val labelR = r - stroke / 2f - 16.dp.toPx()
        val hourLabels = if (Format.is24h) listOf(0 to "00", 6 to "06", 12 to "12", 18 to "18")
            else listOf(0, 6, 12, 18).map { it to Format.hourLabel(it) }
        for ((h, t) in hourLabels) {
            val a = angleOf(h * 60)
            val layout = measurer.measure(t, TextStyle(color = F.muted, fontSize = 12.sp))
            val pos = Offset(c.x + labelR * sin(a).toFloat(), c.y - labelR * cos(a).toFloat())
            drawText(layout, topLeft = pos - Offset(layout.size.width / 2f, layout.size.height / 2f))
        }
        fun pos(m: Int, rr: Float = r): Offset {
            val a = angleOf(m)
            return Offset(c.x + rr * sin(a).toFloat(), c.y - rr * cos(a).toFloat())
        }
        // Current time: small light tick on the ring.
        drawCircle(F.text, radius = 3.dp.toPx(), center = pos(nowMinute))
        // Start handle: a moon.
        val ps = pos(start)
        drawCircle(F.surface, radius = handleR, center = ps)
        drawCircle(accent, radius = handleR, center = ps, style = Stroke(3.dp.toPx()))
        drawCircle(accent, radius = 7.dp.toPx(), center = ps)
        drawCircle(F.surface, radius = 6.dp.toPx(), center = ps + Offset(4.dp.toPx(), -3.dp.toPx()))
        // End handle: a dot.
        val pe = pos(end)
        drawCircle(F.surface, radius = handleR, center = pe)
        drawCircle(accent, radius = handleR, center = pe, style = Stroke(3.dp.toPx()))
        drawCircle(accent, radius = 5.dp.toPx(), center = pe)
    }
}

/**
 * A big time label on one line; in 12-hour time the am/pm mark is drawn smaller. Shrinks to fit
 * when the space is too narrow (e.g. "10:00 am" in a half-width tile).
 */
@Composable
internal fun BigTime(text: String, size: TextUnit, color: Color = Color.Unspecified, weight: FontWeight = FontWeight.Bold) {
    var scale by remember(text) { mutableFloatStateOf(1f) }
    val i = text.lastIndexOf(' ')
    val shown = buildAnnotatedString {
        if (Format.is24h || i < 0) append(text)
        else {
            append(text.substring(0, i))
            withStyle(SpanStyle(fontSize = size * scale * 0.45f, fontWeight = FontWeight.SemiBold)) { append(" " + text.substring(i + 1)) }
        }
    }
    Text(
        shown, fontSize = size * scale, fontWeight = weight, color = color, maxLines = 1, softWrap = false,
        onTextLayout = { if (it.didOverflowWidth && scale > 0.5f) scale *= 0.92f },
    )
}
