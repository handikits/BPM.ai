package com.autodj.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.autodj.remote.YouTubeStreams

/** Picks the genres and languages the songs after the playing one change to. */
@OptIn(UnstableApi::class)
@Composable
internal fun ChangeSongsSheet(vm: DjViewModel, onClose: () -> Unit) {
    var genres by remember { mutableStateOf(vm.changedTo.value.first) }
    var languages by remember { mutableStateOf(vm.changedTo.value.second) }
    val online = remember { YouTubeStreams.supported() }
    val context = LocalContext.current
    val size = remember { SongsToCheck.now(context) }
    val saving = remember { size != SongsToCheck.picked(context) }
    val picked = genres.isNotEmpty() || languages.isNotEmpty()
    GlassSheet(onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text("Change what's coming up", color = Glass.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
                Text("This song plays on. The ones after it change to your pick.", color = Glass.Muted, fontSize = 13.sp)
            }
            Choices("LANGUAGE", SetMaker.CHANGE_LANGUAGES.toList(), languages) { languages = it }
            Choices("GENRE", SetMaker.GENRES.map { it to it }, genres) { genres = it }
        }
        Text(
            when {
                !picked -> "Pick a language, a genre, or both."
                online -> "New songs come in as they're found: the first take a minute or two. Checks ${size.first} songs${if (saving) ", as you're on mobile data" else ""}: about ${vm.changeMegabytes(genres, languages)} MB. Change that in Settings, Songs to check."
                else -> "From your own music. Finding more needs Android 13 or newer."
            },
            color = Glass.Muted, fontSize = 13.sp, lineHeight = 18.sp,
        )
        StartButton("Change the songs", picked, false, Modifier, { vm.changeSongs(genres, languages); onClose() }, play = false)
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(title: String, choices: List<Pair<String, String>>, picked: Set<String>, onPick: (Set<String>) -> Unit) {
    Column {
        Text(title, color = Glass.EmberText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(bottom = 6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { (id, name) ->
                val on = id in picked
                Box(
                    Modifier.height(44.dp).clip(CircleShape).background(if (on) Glass.FireSelected else Glass.Fill)
                        .border(if (on) 2.dp else 1.dp, if (on) Glass.Ember else Glass.Text.copy(alpha = 0.14f), CircleShape)
                        .toggleable(on, role = Role.Checkbox) { onPick(if (on) picked - id else picked + id) }.padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(name, color = Glass.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
    }
}
