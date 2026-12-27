package com.autodj.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.autodj.dj.EngineHolder
import com.autodj.dj.MixLength

/** Short, Normal or Long mixes: from the next mix on, and for later sets. On the DJ desk and in Settings. */
@OptIn(UnstableApi::class)
@Composable
internal fun MixLengthPicker() {
    val context = LocalContext.current
    var picked by remember { mutableStateOf(MixLength.saved(context)) }
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MixLength.entries.forEach { length ->
            val on = length == picked
            val shape = RoundedCornerShape(16.dp)
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).background(if (on) Glass.FireSelected else Color.Transparent, shape)
                    .border(if (on) 2.dp else 1.dp, if (on) Glass.Ember else Glass.Text.copy(alpha = 0.12f), shape)
                    .selectable(on, role = Role.RadioButton) {
                        picked = length
                        MixLength.save(context, length)
                        EngineHolder.get(context).mixLength = length
                    },
                contentAlignment = Alignment.Center,
            ) { Text(length.label, color = if (on) Glass.Text else Glass.Muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold) }
        }
    }
    Text(picked.about, color = Glass.Muted, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
internal fun MixLengthSettings() {
    GlassHeading("Mix length", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { MixLengthPicker() }
}
