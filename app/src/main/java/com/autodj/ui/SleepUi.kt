package com.autodj.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autodj.dj.SleepTimer
import kotlinx.coroutines.delay

/** The moon on Now Playing: opens the sleep timer, and shows the minutes left while it runs. */
@Composable
internal fun SleepButton(timer: SleepTimer, size: Dp, modifier: Modifier = Modifier) {
    val sleep by timer.state.collectAsStateWithLifecycle()
    val now = rememberNow(sleep)
    var open by remember { mutableStateOf(false) }
    val minutes = sleep?.endsAt?.let { SleepTimer.minutesLeft(it, now) }
    GlassIconButton(
        when {
            minutes != null -> "Sleep timer: $minutes minutes left"
            sleep != null -> "Sleep timer: after this song"
            else -> "Sleep timer"
        },
        size = size, fill = if (sleep != null) Glass.Ember else Glass.Fill, modifier = modifier, onClick = { open = true },
    ) {
        if (minutes != null) Text("$minutes", color = Glass.OnAccent, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        else MoonGlyph(if (sleep != null) Glass.OnAccent else Glass.Text, size * 0.48f)
    }
    if (open) SleepSheet(timer, sleep, now) { open = false }
}

@Composable
private fun rememberNow(sleep: SleepTimer.Sleep?): Long {
    var now by remember(sleep) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(sleep) {
        while (sleep?.endsAt != null) {
            delay(1000)
            now = SystemClock.elapsedRealtime()
        }
    }
    return now
}

@Composable
private fun SleepSheet(timer: SleepTimer, sleep: SleepTimer.Sleep?, now: Long, onClose: () -> Unit) {
    GlassSheet(onClose) {
        // A phone on its side is too short for all of it.
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Sleep timer", color = Glass.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        val ends = sleep?.endsAt
        Text(
            when {
                ends != null -> "Pauses in ${formatTime(((ends - now) / 1000.0).coerceAtLeast(0.0))}, fading out over the last 30 seconds."
                sleep != null -> "Fades out and pauses where this song would mix into the next."
                else -> "The music fades out, then pauses. Press play to carry on from there."
            },
            color = Glass.Muted, fontSize = 14.sp, lineHeight = 20.sp,
        )
        fun pick(minutes: Int) {
            timer.inMinutes(minutes, SystemClock.elapsedRealtime())
            onClose()
        }
        listOf(listOf(5, 15, 30, 45), listOf(60, 90, 120)).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { m -> Choice("$m min", false, Modifier.weight(1f)) { pick(m) } }
            }
        }
        Choice("After this song", sleep != null && ends == null, Modifier.fillMaxWidth()) {
            timer.set(SleepTimer.Sleep(null))
            onClose()
        }
        if (sleep != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ends != null) Action("+ 5 min", Modifier.weight(1f)) { timer.set(SleepTimer.Sleep(ends + 5 * 60_000L)) }
            Action("Turn off", Modifier.weight(1f)) {
                timer.set(null)
                onClose()
            }
        }
        }
    }
}

@Composable
private fun Choice(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier.height(52.dp).clip(shape).background(if (on) Glass.FireSelected else Glass.Fill, shape)
            .border(if (on) 2.dp else 1.dp, if (on) Glass.Ember else Glass.Text.copy(alpha = 0.12f), shape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}
