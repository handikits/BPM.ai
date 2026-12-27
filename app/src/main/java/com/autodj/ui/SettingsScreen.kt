package com.autodj.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.autodj.dj.Taste
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.ExperimentalFoundationApi
import kotlinx.coroutines.delay
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Phone
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autodj.analysis.AnalysisJobs
import com.autodj.dj.stems.Stems
import com.autodj.dj.stems.StemModel
import com.autodj.update.Changelog
import com.autodj.update.Release
import com.autodj.update.UpdateState
import com.autodj.update.Updates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings: updates, analysis, what's new, and where it comes from. */
@Composable
fun SettingsScreen(onBack: () -> Unit, onEditTaste: () -> Unit = {}, onUnhide: (Taste.Song) -> Unit = { Taste.unhide(it.id) }) {
    val context = LocalContext.current
    val state by Updates.state.collectAsStateWithLifecycle()
    val checked by Updates.lastChecked.collectAsStateWithLifecycle()
    val takenIn by com.autodj.sync.DriveSync.takenIn.collectAsStateWithLifecycle()
    var auto by remember(takenIn) { mutableStateOf(Updates.autoCheckEnabled(context)) }
    BackHandler(onBack = onBack)
    // Opening Settings with nothing known yet looks for an update straight away.
    LaunchedEffect(Unit) { if (state == UpdateState.Idle) Updates.check(context) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            GlassIconButton("Back", onClick = onBack, modifier = Modifier.padding(top = 12.dp)) {
                Icon(Icons.Filled.KeyboardArrowLeft, null, tint = Glass.Text)
            }
            Text("Settings", color = Glass.Text, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp,
                modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 16.dp))
            // The FOSS build gets its updates from its store.
            if (com.autodj.BuildConfig.SELF_UPDATE) {
                GlassHeading("Updates", Modifier.padding(start = 4.dp, bottom = 8.dp))
                // Up to date: one quiet row. An update, a download or a problem: the full card.
                if (state == UpdateState.UpToDate || state == UpdateState.Idle || state == UpdateState.Checking) {
                    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp))) {
                        SettingRow(
                            if (state == UpdateState.UpToDate) "You're up to date" else "Checking for updates…",
                            "BPM.ai ${Updates.current} · ${checkedLabel(checked)}",
                            Modifier.clickable(role = Role.Button, onClickLabel = "Check for updates") { Updates.check(context) },
                            icon = { IconTile(Color(0xFF30D158)) { Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(18.dp)) } },
                        ) { Text("Check now", color = Glass.EmberText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                        Divider()
                        AutoCheckRow(auto) { auto = it; Updates.setAutoCheck(context, it) }
                    }
                } else {
                    UpdateCard(state, checked)
                    Column(Modifier.padding(top = 10.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp))) { AutoCheckRow(auto) { auto = it; Updates.setAutoCheck(context, it) } }
                }
                Spacer(Modifier.height(24.dp))
            }
            GlassHeading("Appearance", Modifier.padding(start = 4.dp, bottom = 8.dp))
            ThemeChoice()
            Text(
                (if (Appearance.matchPhone) "Following your phone: ${if (Appearance.isLight()) "light" else "dark"} now. " else "") +
                    "Now Playing keeps the song's colour either way.",
                color = Glass.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )

            SyncSettings()
            // Read again once a sync has changed them.
            key(takenIn) {
            YourTaste(onEditTaste, onUnhide)
            LearnedTasteSettings()
            BackgroundPlaybackSettings()
            EqualizerSettings()
            MixLengthSettings()
            if (remember { com.autodj.remote.YouTubeStreams.supported() }) SongsToCheckSettings()

            if (remember { Stems.supported(context) }) {
                GlassHeading("Mixing & stems", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
                Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp))) { StemSettings() }
            }
            }

            AnalysisSettings()

            GlassHeading("What's new", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
            WhatsNew()

            GlassHeading("About", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp))) {
                AboutRow("BPM.ai by Handikits", "handikits.com ›") { open(context, "https://handikits.com/") }
                AboutRow("Source code on GitHub", "›") { open(context, "https://github.com/handikits/BPM.ai") }
                AboutRow("Based on FireTheDJ by Surya Vardhan", "›") { open(context, "https://github.com/suryablaze02-byte/FireTheDJ") }
                AboutRow("License", "GPL-3.0", onClick = null)
                // SponsorBlock's data is CC BY-NC-SA 4.0, which asks for this credit.
                AboutRow("Non-music skips", "SponsorBlock ›") { open(context, "https://sponsor.ajay.app") }
                AboutRow("Version", Updates.current, onClick = null)
            }
        }
    }
}

@Composable
private fun UpdateCard(state: UpdateState, checkedAt: Long) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 18.dp)) {
        val release: Release? = when (state) {
            is UpdateState.Available -> state.release
            is UpdateState.NeedsPermission -> state.release
            is UpdateState.Downloading -> state.release
            is UpdateState.Installing -> state.release
            is UpdateState.Failed -> state.release
            else -> null
        }
        val (title, sub) = when (state) {
            UpdateState.Idle, UpdateState.Checking -> "Checking for updates…" to "You have ${Updates.current}"
            UpdateState.UpToDate -> "You're up to date" to "BPM.ai ${Updates.current} is the latest version"
            is UpdateState.Available -> "Version ${state.release.version} is ready" to "You have ${Updates.current} · ${mb(state.release.sizeBytes)} download"
            is UpdateState.NeedsPermission -> "Allow installing updates" to
                "Android needs you to let BPM.ai install apps. Turn it on, then come back and tap Download again."
            is UpdateState.Downloading -> "Downloading ${state.release.version}" to
                "${mb(state.read)} of ${mb(state.release.sizeBytes)} · the music keeps playing"
            is UpdateState.Installing -> "Installing ${state.release.version}" to
                "Android asks you to confirm. BPM.ai restarts on the new version; your music and settings stay."
            is UpdateState.Failed -> (if (state.release == null) "Couldn't check for updates" else "Update didn't work") to state.reason
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).background(Glass.Fire, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                DownloadGlyph(Glass.OnAccent)
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = Glass.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(sub, color = Glass.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (state is UpdateState.Available && state.release.notes.isNotEmpty()) {
            Text("WHAT'S NEW", color = Glass.EmberText, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp, modifier = Modifier.padding(top = 16.dp))
            state.release.notes.forEach { Text("•  $it", color = Glass.Text.copy(alpha = .88f), fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 4.dp)) }
        }
        if (state is UpdateState.Downloading) {
            val total = state.release.sizeBytes.coerceAtLeast(1)
            LinearProgressIndicator(
                progress = { (state.read.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth().height(8.dp).clip(CircleShape),
                color = Glass.Ember, trackColor = Glass.FillSelected,
            )
        }
        when (state) {
            is UpdateState.Available -> FireButton("Download and install") { Updates.install(context, state.release) }
            is UpdateState.NeedsPermission -> FireButton("Allow installing apps") { Updates.openInstallPermission(context) }
            is UpdateState.Downloading -> GlassButton("Cancel") { Updates.cancel() }
            is UpdateState.Failed -> if (state.release != null) GlassButton("Get it from GitHub") { open(context, Updates.RELEASES_PAGE) }
            else -> Unit
        }
        if (release == null || state is UpdateState.Available) {
            Row(Modifier.padding(top = 10.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(checkedLabel(checkedAt), color = Glass.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(
                    "Check now", color = Glass.EmberText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { Updates.check(context) }.padding(vertical = 12.dp, horizontal = 4.dp),
                )
            }
        }
    }
}

/** The banner on the Mix tab when a new version is out. */
@Composable
fun UpdateBanner(release: Release, onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), Glass.FireSelected, SolidColor(Glass.Ember.copy(alpha = .75f)), 1.5.dp)
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Glass.Text.copy(alpha = .12f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            DownloadGlyph(Glass.Text)
        }
        Column(Modifier.weight(1f)) {
            Text("BPM.ai ${release.version} is out", color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(release.notes.firstOrNull() ?: "See what's new", color = Glass.Text.copy(alpha = .85f), fontSize = 13.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Box(
            Modifier.height(36.dp).background(Color.White, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
                .clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) { Text("See it", color = Color(0xFF120A10), fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDismiss).semantics { contentDescription = "Dismiss" },
            contentAlignment = Alignment.Center,
        ) { Text("✕", color = Glass.Muted, fontSize = 16.sp) }
    }
}

/**
 * A card that shows its [title] and a one-line [summary], and opens on a tap to show [content].
 * Closed until opened; stays as left while Settings is open.
 */
@Composable
private fun Collapsible(title: String, summary: String, modifier: Modifier = Modifier, forceOpen: Boolean = false, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    // The guided tour opens it to show what's inside.
    LaunchedEffect(forceOpen) { if (forceOpen) open = true }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    Column(modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp))) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .clickable(role = Role.Button, onClickLabel = if (open) "Close" else "Open") { open = !open }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title.uppercase(), color = Glass.EmberText, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                Text(summary, color = Glass.Muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 3.dp))
            }
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = Glass.Muted, modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(open) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Glass.Text.copy(alpha = .08f)))
                content()
            }
        }
    }
}

/**
 * Analysis: whether it keeps going in the background, how many songs at once, and how many
 * analysed songs have lyrics.
 */
@Composable
private fun AnalysisSettings() {
    val settings by AnalysisJobs.settings.collectAsStateWithLifecycle()
    val results by AnalysisJobs.results.collectAsStateWithLifecycle()
    var lyrics by remember { mutableStateOf(0 to 0) }
    // Counted off the main thread whenever a song finishes (the count reads the lyrics store).
    LaunchedEffect(results) { lyrics = withContext(Dispatchers.IO) { AnalysisJobs.lyricsCount() } }
    val auto = AnalysisJobs.autoSongsAtOnce
    val atOnce = settings.songsAtOnce
    val atOnceLabel = if (atOnce == 0) "Auto" else "$atOnce"
    val idle = if (atOnce == 0) auto else atOnce
    GlassHeading("Analysis", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp))) {
        SettingRow("Analyse in the background", if (settings.background) "Keeps going with the screen off" else "Only while BPM.ai is open",
            icon = { IconTile(Color(0xFF0EA5E9)) { BarsGlyph(Color.White, 18.dp) } }) {
            Switch(
                checked = settings.background,
                onCheckedChange = { AnalysisJobs.setBackground(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = Glass.Ember, checkedThumbColor = Color.White),
            )
        }
        Divider()
        // Tapping steps through Auto, 1, 2, 3, 4.
        SettingRow(
            "Songs at once",
            "$idle when idle · ${minOf(2, idle)} while a set plays",
            Modifier.clickable(role = Role.Button, onClickLabel = "Change") { AnalysisJobs.setSongsAtOnce((atOnce + 1) % (AnalysisJobs.MAX_AT_ONCE + 1)) },
            icon = { IconTile(Color(0xFF14B8A6)) { Icon(Icons.Filled.Settings, null, tint = Color.White, modifier = Modifier.size(18.dp)) } },
        ) {
            Text(atOnceLabel, color = Glass.EmberText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Divider()
        SettingRow("Lyrics", "Fetched and lined up while each song is analysed",
            icon = { IconTile(Color(0xFFF59E0B)) { Icon(Icons.Filled.List, null, tint = Color.White, modifier = Modifier.size(18.dp)) } }) {
            Text("${lyrics.first} of ${lyrics.second}", color = Glass.Muted, fontSize = 15.sp)
        }
    }
}

/**
 * Stem separation, on phones that can run it: download the model, then a switch. With it on,
 * mixes play their bass swaps and vocal swaps from the songs' real stems.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StemSettings() {
    val context = LocalContext.current
    if (!remember { Stems.supported(context) }) return
    val state by StemModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { StemModel.refresh(context) }
    var on by remember { mutableStateOf(Stems.isOn(context)) }
    // A finished download turns stems on (it was asked for), and the switch follows.
    LaunchedEffect(state) { if (state == StemModel.State.Ready) on = Stems.isOn(context) }
    val size = mb(StemModel.SIZE)
    // The guided tour points here: scrolled into view once the section has opened.
    val shown = remember { BringIntoViewRequester() }
    val touring = LocalTour.current?.let { it.active && it.screen == TourScreen.SETTINGS } == true
    LaunchedEffect(touring) { if (touring) { delay(350); shown.bringIntoView() } }
    Column(Modifier.bringIntoViewRequester(shown).tourTarget("stems")) {
    when (val s = state) {
        StemModel.State.Absent, is StemModel.State.Failed -> SettingRow(
            "Stem separation", icon = { IconTile(Color(0xFF7C3AED)) { BarsGlyph(Color.White, 18.dp) } },
            detail =
            (s as? StemModel.State.Failed)?.let { "Download failed: ${it.reason}" }
                ?: ("Real bass swaps and a cappella vocal swaps, from each song's drums, bass, vocals and the rest. " +
                    "Downloads a $size model once" + if (StemModel.metered(context)) " (you're on mobile data)." else "."),
            modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Download the stem model") { StemModel.download(context) },
        ) {
            Text(if (s is StemModel.State.Failed) "Try again" else "Download", color = Glass.EmberText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        is StemModel.State.Downloading -> Column(Modifier.fillMaxWidth()) {
            SettingRow(
                "Stem separation",
                "Downloading the model: ${mb(s.bytes)} of $size",
                Modifier.clickable(role = Role.Button, onClickLabel = "Cancel the download") { StemModel.cancel() },
            ) {
                Text("Cancel", color = Glass.Muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            LinearProgressIndicator(
                progress = { (s.bytes / StemModel.SIZE.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = Glass.Ember, trackColor = Glass.FillSelected,
            )
        }
        StemModel.State.Ready -> {
            SettingRow(
                "Stem separation", icon = { IconTile(Color(0xFF7C3AED)) { BarsGlyph(Color.White, 18.dp) } },
                detail = if (on) "Mixes play bass and vocal swaps from the songs' stems, separated in the background during a set"
                else "Off: mixes use EQ for bass and vocal swaps",
            ) {
                Switch(
                    checked = on,
                    onCheckedChange = { on = it; Stems.setOn(context, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Glass.Ember, checkedThumbColor = Color.White),
                )
            }
            if (on) {
                var tricks by remember { mutableStateOf(Stems.tricksOn(context)) }
                Divider()
                SettingRow(
                    "Stems for tricks", icon = { IconTile(Color(0xFFDB2777)) { FlameGlyph(Color.White, 18.dp) } },
                    detail = if (tricks) "Trickster's bass-kill drops and word loops use stems too, when there's time. Uses more battery"
                    else "Off: only mixes use stems",
                ) {
                    Switch(
                        checked = tricks,
                        onCheckedChange = { tricks = it; Stems.setTricksOn(context, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Glass.Ember, checkedThumbColor = Color.White),
                    )
                }
            }
            Divider()
            SettingRow(
                "Delete the stem model",
                "Frees $size; download it again any time",
                icon = { IconTile(Glass.FillSelected) { Icon(Icons.Filled.Delete, null, tint = Glass.Text, modifier = Modifier.size(18.dp)) } },
                modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Delete the stem model") { StemModel.delete(context); on = false },
            ) {
                Text("Delete", color = Color(0xFFFF6B5E), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    }
}

/** Phone, Light or Dark, each with a little picture of itself; Phone follows the phone's own setting. */
@Composable
private fun ThemeChoice() {
    val context = LocalContext.current
    val picked = when {
        Appearance.matchPhone -> 0
        Appearance.light -> 1
        else -> 2
    }
    Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(10.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Phone", "Light", "Dark").forEachIndexed { i, label ->
            val on = i == picked
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.weight(1f).clip(shape)
                    .background(if (on) Glass.FireSelected else Color.Transparent, shape)
                    .border(if (on) 2.dp else 1.dp, if (on) Glass.Ember else Glass.Text.copy(alpha = 0.12f), shape)
                    .selectable(on, role = Role.RadioButton) {
                        when (i) {
                            0 -> Appearance.setMatchPhone(context, true)
                            1 -> { Appearance.setMatchPhone(context, false); Appearance.setLight(context, true) }
                            else -> { Appearance.setMatchPhone(context, false); Appearance.setLight(context, false) }
                        }
                    }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                val preview = Modifier.size(54.dp, 38.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, Glass.Text.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                when (i) {
                    0 -> Row(preview) { Box(Modifier.weight(1f).fillMaxHeight().background(LightGround)); Box(Modifier.weight(1f).fillMaxHeight().background(DarkGround)) }
                    1 -> Box(preview.background(LightGround))
                    else -> Box(preview.background(DarkGround))
                }
                Text(label, color = if (on) Glass.Text else Glass.Muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold)
            }
        }
    }
}

/** The switch for looking for updates by itself, once a day. */
@Composable
private fun AutoCheckRow(on: Boolean, onChange: (Boolean) -> Unit) {
    SettingRow("Check automatically", "Once a day, when BPM.ai opens",
        icon = { IconTile(Color(0xFF22C55E)) { Icon(Icons.Filled.Refresh, null, tint = Color.White, modifier = Modifier.size(18.dp)) } }) {
        Switch(checked = on, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = Glass.Ember, checkedThumbColor = Color.White))
    }
}

/** A row's small coloured tile with its icon. */
@Composable
private fun IconTile(color: Color, icon: @Composable () -> Unit) {
    Box(Modifier.size(34.dp).background(color, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { icon() }
}

@Composable
private fun SettingRow(title: String, detail: String, modifier: Modifier = Modifier, icon: (@Composable () -> Unit)? = null, end: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, color = Glass.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Glass.Muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        }
        end()
    }
}

@Composable
private fun Divider() = Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(Glass.Text.copy(alpha = .08f)))

/** Every change in the installed version: its summary, opening to the full list. */
@Composable
private fun WhatsNew() {
    val current = Changelog.of(Updates.current) ?: Changelog.versions.first()
    Collapsible("What's new in ${current.version}", current.summary, Modifier.padding(top = 12.dp)) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp)) { VersionChanges(current) }
    }
}

@Composable
private fun VersionChanges(v: Changelog.Version) {
    v.sections.forEach { section ->
        Text(section.title.uppercase(), color = Glass.EmberText, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp,
            modifier = Modifier.padding(top = 16.dp))
        section.changes.forEach { c ->
            Text(c.title, color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            Text(c.detail, color = Glass.Text.copy(alpha = .78f), fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun AboutRow(label: String, value: String, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Glass.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(value, color = Glass.Muted, fontSize = 15.sp)
    }
}

@Composable
private fun FireButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(top = 18.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(Glass.Fire)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Glass.OnAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun GlassButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(top = 16.dp).fillMaxWidth().height(48.dp).glass(RoundedCornerShape(24.dp), Glass.FillStrong)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_048_576.0)

private fun checkedLabel(at: Long): String {
    if (at == 0L) return "Not checked yet"
    val min = (System.currentTimeMillis() - at) / 60_000
    return when {
        min < 1 -> "Checked just now"
        min < 60 -> "Checked $min min ago"
        min < 24 * 60 -> "Checked ${min / 60} h ago"
        else -> "Checked ${min / (24 * 60)} days ago"
    }
}

/**
 * Your taste: the survey's answers (Edit opens it again), how many songs are liked, and the
 * hidden songs, which never play in any set until unhidden here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun YourTaste(onEdit: () -> Unit, onUnhide: (Taste.Song) -> Unit) {
    val version by Taste.version.collectAsStateWithLifecycle()
    val survey = remember(version) { Taste.survey() }
    val liked = remember(version) { Taste.likedSongs().size }
    val hidden = remember(version) { Taste.hiddenSongs() }
    GlassHeading("Your taste", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp))) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (survey == null || (survey.languages + survey.genres).isEmpty() && survey.artists.isEmpty()) {
                        Text("Tell the DJ what you like", color = Glass.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Languages, genres and artists. It builds a set made for you.", color = Glass.Muted, fontSize = 13.sp, lineHeight = 18.sp)
                    } else {
                        TasteLine("Languages", survey.languages)
                        TasteLine("Genres", survey.genres)
                        if (survey.artists.isNotEmpty()) {
                            Text("ARTISTS", color = Glass.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                                survey.artists.take(6).forEach { a -> TasteAvatar(a) }
                                if (survey.artists.size > 6) {
                                    Box(Modifier.size(36.dp).clip(CircleShape).background(Glass.FillStrong), contentAlignment = Alignment.Center) {
                                        Text("+${survey.artists.size - 6}", color = Glass.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
                Box(
                    Modifier.padding(start = 12.dp).height(36.dp).floatingGlass(RoundedCornerShape(18.dp), Glass.FillStrong, elevation = 2.dp)
                        .clickable(role = Role.Button, onClick = onEdit).padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(if (survey == null) "Start" else "Edit", color = Glass.EmberText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        Divider()
        SettingRow(
            "Liked songs", if (liked == 1) "1 song" else "$liked songs",
            icon = { IconTile(Glass.Ember) { Icon(Icons.Filled.Favorite, null, tint = Glass.OnAccent, modifier = Modifier.size(18.dp)) } },
        ) { Text(if (liked >= 2) "A crate in Mix" else "Like 2 to mix", color = Glass.Muted, fontSize = 13.sp) }
    }
    if (hidden.isNotEmpty()) {
        Collapsible("Hidden songs · ${hidden.size}", "Never played in any set, from any source.", Modifier.padding(top = 12.dp)) {
            Column(Modifier.fillMaxWidth()) {
                hidden.forEachIndexed { i, song ->
                    if (i > 0) Divider()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(song.title, color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val from = if (song.id.startsWith("yt:")) "YouTube" else if (song.id.startsWith("http")) "Stream" else "This phone"
                            Text(listOf(song.artist, from).filter { it.isNotBlank() }.joinToString(" · "), color = Glass.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            "Unhide", color = Glass.EmberText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onUnhide(song) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteLine(label: String, items: List<String>) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label.uppercase(), color = Glass.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEach {
                Box(Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(Glass.FireSelected).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text(it, color = Glass.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun TasteAvatar(a: Taste.Artist) {
    val image = rememberRemoteImage(a.photo)
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(Glass.FillStrong).border(2.dp, Glass.Sheet, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) androidx.compose.foundation.Image(image, a.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text(a.name.take(1).uppercase(), color = Glass.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}
