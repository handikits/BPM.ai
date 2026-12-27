package com.autodj.ui

import android.content.Context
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
import com.autodj.dj.stems.StemModel

/**
 * How many songs a change of genre listens to: [first] of them, and up to [most] ([mostInTempo] with a tempo range)
 * when too few fit. [songs] of YouTube Music's then join, and a reset looks for [similar].
 */
enum class SongsToCheck(val label: String, val first: Int, val most: Int, val mostInTempo: Int, val songs: Int, val similar: Int, val about: String) {
    LOW("Low", 20, 20, 20, 9, 5, "Checks up to 20 songs, about 100 MB. The least data, and a shorter list."),
    NORMAL("Normal", 60, 90, 150, 18, 12, "Checks 60 songs, about 280 MB, and up to 90 when too few fit (150 with a tempo range)."),
    HIGH("High", 90, 135, 225, 18, 18, "Checks 90 songs, about 390 MB, and up to 135 when too few fit (225 with a tempo range). The most to choose from.");

    companion object {
        private const val KEY = "songs_to_check"
        private const val KEY_MOBILE = "check_low_on_mobile"
        private fun prefs(context: Context) = context.getSharedPreferences("library", 0)

        fun picked(context: Context) = prefs(context).getString(KEY, null).let { saved -> entries.firstOrNull { it.name == saved } } ?: NORMAL
        fun pick(context: Context, size: SongsToCheck) = prefs(context).edit().putString(KEY, size.name).apply()

        fun lowOnMobile(context: Context) = prefs(context).getBoolean(KEY_MOBILE, true)
        fun setLowOnMobile(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_MOBILE, on).apply()

        /** What counts now: Low on mobile data, unless that is switched off. */
        fun now(context: Context) = choose(picked(context), lowOnMobile(context), runCatching { StemModel.metered(context) }.getOrDefault(false))

        internal fun choose(picked: SongsToCheck, lowOnMobile: Boolean, mobile: Boolean) = if (lowOnMobile && mobile) LOW else picked
    }
}

/** In Settings: how many songs to check, and Low by itself on mobile data. */
@Composable
internal fun SongsToCheckSettings() {
    val context = LocalContext.current
    var picked by remember { mutableStateOf(SongsToCheck.picked(context)) }
    var mobile by remember { mutableStateOf(SongsToCheck.lowOnMobile(context)) }
    GlassHeading("Songs to check", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "When you change the genre of what's coming up, songs from YouTube Music are listened to first, to find the ones that fit. More songs, more choice, more data.",
            color = Glass.Muted, fontSize = 13.sp, lineHeight = 18.sp,
        )
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SongsToCheck.entries.forEach { size ->
                val on = size == picked
                val shape = RoundedCornerShape(16.dp)
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).background(if (on) Glass.FireSelected else Color.Transparent, shape)
                        .border(if (on) 2.dp else 1.dp, if (on) Glass.Ember else Glass.Text.copy(alpha = 0.12f), shape)
                        .selectable(on, role = Role.RadioButton) { picked = size; SongsToCheck.pick(context, size) },
                    contentAlignment = Alignment.Center,
                ) { Text(size.label, color = if (on) Glass.Text else Glass.Muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold) }
            }
        }
        Text(picked.about, color = Glass.Text, fontSize = 13.sp, lineHeight = 18.sp)
        Toggle("Low on mobile data", "Whatever is picked above", mobile) { mobile = it; SongsToCheck.setLowOnMobile(context, it) }
    }
}
