package com.autodj.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autodj.dj.EqualizerLink
import com.autodj.dj.LastStop
import com.autodj.dj.LearnedTaste
import com.autodj.dj.OnTheGo
import com.autodj.dj.SongPick
import com.autodj.remote.SpotifyTaste
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
private fun Small(text: String, color: androidx.compose.ui.graphics.Color = Glass.Muted) = Text(text, color = color, fontSize = 13.sp, lineHeight = 18.sp)

/** The Mix tab's set from what the listener likes. */
@Composable
internal fun MyTasteCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val known by LearnedTaste.profile.collectAsStateWithLifecycle()
    val ready = known.favourites.size >= OnTheGo.TASTE_SEEDS
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).floatingGlass(shape, Glass.FillStrong)
            .clickable(enabled = ready, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Glass.Ember, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Favorite, null, tint = Glass.OnAccent) }
        Column(Modifier.weight(1f)) {
            Text("Mix my taste", color = Glass.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Small(if (ready) "Your favourites, and new songs like them" else "Like a few songs or connect Spotify in Settings first")
        }
        if (ready) Icon(Icons.Filled.KeyboardArrowRight, null, tint = Glass.Muted)
    }
}

/** What to do with a song found on the Stream page. */
@Composable
internal fun SongSheet(p: SongPick, playing: Boolean, onMixFrom: () -> Unit, onPlayNext: () -> Unit, onAddToSet: () -> Unit, onSave: (() -> Unit)?, onMixOwn: (() -> Unit)? = null, onClose: () -> Unit) {
    GlassSheet(onClose) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(displayTitle(p.title, p.artist), color = Glass.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            if (p.artist.isNotBlank()) Small(p.artist)
            @Composable
            fun act(label: String, what: () -> Unit) = Action(label, Modifier.fillMaxWidth()) { onClose(); what() }
            if (playing) {
                act("Play next", onPlayNext)
                act("Add to this set", onAddToSet)
            }
            act(if (playing) "Start a new mix from it" else "Start a mix from it", onMixFrom)
            if (onMixOwn != null) {
                Small("Follows it with new songs of its kind, found online.")
                act("Mix it with my own songs", onMixOwn)
                Small("Only songs of your library that go with it.")
            }
            if (onSave != null) act("Save to my music", onSave)
        }
    }
}

/** Settings › Your taste: whether it learns, what it has learned, and Spotify. */
@Composable
internal fun LearnedTasteSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val known by LearnedTaste.profile.collectAsStateWithLifecycle()
    var on by remember { mutableStateOf(LearnedTaste.isOn(context)) }
    fun again(change: () -> Unit) {
        change()
        scope.launch(Dispatchers.IO) { LearnedTaste.refresh(context) }
    }
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Toggle("Learn my taste", "From what you like, skip and ask for. It decides which songs come next and what is suggested. It stays on this phone, and in your sync file if you use one.", on) {
            on = it
            again { LearnedTaste.setOn(context, it) }
        }
        if (on) {
            if (known.moreOf.isEmpty() && known.lessOf.isEmpty()) Small("Nothing certain yet. Like, skip or pick a few songs.") else {
                if (known.moreOf.isNotEmpty()) Small("More of: ${known.moreOf.joinToString(", ")}", Glass.Text)
                if (known.lessOf.isNotEmpty()) Small("Less of: ${known.lessOf.joinToString(", ")}", Glass.Text)
            }
            if (known.heard > 0) Action("Forget what I played") { again { LearnedTaste.forget(context) } }
        }
    }
    if (on) SpotifyCard()
}

@Composable
private fun SpotifyCard() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { SpotifyTaste.init(context) }
    val state by SpotifyTaste.state.collectAsStateWithLifecycle()
    var setup by rememberSaveable { mutableStateOf(false) }
    if (setup) SpotifySetup { setup = false }
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Learn from Spotify", color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        when (val s = state) {
            is SpotifyTaste.State.Out -> {
                Small("Reads the songs and artists you play most. BPM.ai can't change anything on Spotify.")
                s.note?.let { Small(it, Dj.Warn) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Action("Connect Spotify", Modifier.weight(1f)) { if (s.hasClient) SpotifyTaste.signIn() else setup = true }
                    if (s.hasClient) Action("Setup") { setup = true }
                }
            }
            is SpotifyTaste.State.Asking -> {
                var pasted by rememberSaveable { mutableStateOf("") }
                Small("Agree on Spotify's page, then come back here.")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Action("Open Spotify's page", Modifier.weight(1f)) { open(context, s.url) }
                    Action("Cancel") { SpotifyTaste.cancel() }
                }
                Small("If the page ends on an error, copy its address and paste it here:")
                OutlinedTextField(pasted, { pasted = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("http://127.0.0.1:8888/callback?…") })
                if (pasted.isNotBlank()) Action("Use this address") { SpotifyTaste.pasted(pasted) }
            }
            SpotifyTaste.State.Reading -> Busy("Reading what you listen to…")
            is SpotifyTaste.State.In -> {
                Small("Knows ${s.songs} of your top songs and ${s.artists} of your top artists. Read again every week.")
                s.problem?.let { Small(it, Dj.Warn) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Action("Read again") { SpotifyTaste.refresh() }
                    Action("Disconnect") { SpotifyTaste.signOut() }
                }
            }
        }
    }
}

@Composable
private fun SpotifySetup(onClose: () -> Unit) {
    val context = LocalContext.current
    var id by rememberSaveable { mutableStateOf("") }
    GlassSheet(onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Set up Spotify", color = Glass.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Small("Spotify asks every app to be registered, and wants the owner to have Premium. You do it once. If you use spotify-cli, its client ID works here too.")
            listOf(
                "Open Spotify's dashboard and choose Create app. Any name will do.",
                "Add this redirect URI, exactly as it is:",
            ).forEachIndexed { i, step -> Text("${i + 1}. $step", color = Glass.Text, fontSize = 14.sp, lineHeight = 20.sp) }
            SelectionContainer { Text("http://127.0.0.1:8888/callback", color = Glass.EmberText, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            Text("3. Choose Web API, save, then paste the app's client ID here. No secret is needed.", color = Glass.Text, fontSize = 14.sp, lineHeight = 20.sp)
            Action("Open Spotify's dashboard", Modifier.fillMaxWidth()) { open(context, "https://developer.spotify.com/dashboard") }
            OutlinedTextField(id, { id = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Client ID") })
            if (id.isNotBlank()) Action("Save and connect", Modifier.fillMaxWidth()) {
                SpotifyTaste.useClient(id)
                onClose()
            }
        }
    }
}

/** Settings › Background playback: the phone's battery saving, which closes apps that play for long, and why the music last stopped. */
@SuppressLint("BatteryLife")
@Composable
internal fun BackgroundPlaybackSettings() {
    val context = LocalContext.current
    fun free() = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    var allowed by remember { mutableStateOf(free()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { allowed = free() }
    val last = remember { LastStop.last(context) }
    GlassHeading("Background playback", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (allowed) "Battery saving leaves BPM.ai alone" else "Battery saving may stop the music", color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Small(
            if (allowed) "If it still stops, look under the phone's battery settings that BPM.ai Mod isn't among the sleeping apps."
            else "Let BPM.ai run without limits, so a long set isn't cut off with the screen off.",
        )
        if (!allowed) Action("Allow it", Modifier.fillMaxWidth()) {
            runCatching { ask.launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))) }
                .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
        }
        last?.let { (why, at) -> Small("Last time it stopped by itself: $why, ${DateUtils.getRelativeTimeSpanString(at)}.") }
    }
}

/** Equalizer apps find the player by themselves; this opens the phone's own, and says what to do when one doesn't. */
@Composable
internal fun EqualizerSettings() {
    val context = LocalContext.current
    val panel = remember { EqualizerLink.hasPanel(context) }
    GlassHeading("Equalizer", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Works with equalizer apps", color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Small("Poweramp Equalizer and others are told when the music starts, and shape both decks alike. If yours doesn't notice, open it, then pause and play here.")
        if (panel) Action("Open equalizer", Modifier.fillMaxWidth()) {
            generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.let(EqualizerLink::showPanel)
        }
    }
}

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
