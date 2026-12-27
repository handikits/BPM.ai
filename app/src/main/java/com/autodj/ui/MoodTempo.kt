package com.autodj.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodj.dj.SetEnergy
import com.autodj.dj.TempoRange
import kotlin.math.roundToInt

/** One mood to pick, by name and a few words. */
@Composable
internal fun MoodCard(mood: SetEnergy, on: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.heightIn(min = 72.dp)
            .glass(shape, if (on) Glass.FireSelected else Glass.Fill, if (on) SolidColor(Glass.Ember) else Glass.Edge, if (on) 2.dp else 1.dp)
            .selectable(on, role = Role.RadioButton, onClick = onPick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(mood.moodName, color = Glass.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(mood.hint, color = Glass.Muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The tempo range: a slider with two handles, and common ranges to tap. */
@Composable
internal fun TempoPicker(tempo: TempoRange, onChange: (TempoRange) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tempo.label, color = Glass.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        RangeSlider(
            value = tempo.min.toFloat()..tempo.max.toFloat(),
            onValueChange = { r ->
                val min = r.start.roundToInt()
                val max = r.endInclusive.roundToInt()
                // Too narrow a range could never fill a set.
                if (max - min >= NARROWEST) onChange(TempoRange(min, max))
            },
            valueRange = TempoRange.LOWEST.toFloat()..TempoRange.HIGHEST.toFloat(),
            colors = SliderDefaults.colors(thumbColor = Glass.Ember, activeTrackColor = Glass.Ember, inactiveTrackColor = Glass.FillStrong),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Tempo range, ${tempo.label}" },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PRESETS.forEach { (name, range) ->
                val on = range == tempo
                Box(
                    Modifier.weight(1f).height(40.dp).clip(CircleShape).background(if (on) Glass.FireSelected else Glass.Fill, CircleShape)
                        .border(if (on) 2.dp else 1.dp, if (on) Glass.Ember else Glass.Text.copy(alpha = 0.14f), CircleShape)
                        .selectable(on, role = Role.RadioButton) { onChange(range) },
                    contentAlignment = Alignment.Center,
                ) { Text(name, color = Glass.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
    }
}

/** The set card's way in to mood and tempo, showing what is chosen. */
@Composable
internal fun MoodRow(mood: SetEnergy, onMood: (SetEnergy) -> Unit, tempo: TempoRange, onTempo: (TempoRange) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().height(60.dp).clip(shape).background(Glass.FillSelected, shape).border(1.dp, Glass.Text.copy(alpha = 0.2f), shape)
            .clickable(role = Role.Button, onClickLabel = "Change the mood and tempo") { open = true }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Mood & tempo", color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("${mood.moodName} · ${tempo.label}", color = Glass.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.KeyboardArrowRight, null, tint = Glass.Muted)
    }
    if (open) GlassSheet({ open = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Mood", color = Glass.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            SetEnergy.MOODS.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { MoodCard(it, it == mood, Modifier.weight(1f)) { onMood(it) } }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text("Tempo", color = Glass.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp))
            TempoPicker(tempo, onTempo)
        }
    }
}

private const val NARROWEST = 8

private val PRESETS = listOf(
    "Any" to TempoRange.ANY, "Slow" to TempoRange(max = 95), "Medium" to TempoRange(95, 120), "Fast" to TempoRange(120, 145), "Rapid" to TempoRange(min = 145),
)
