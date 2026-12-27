package com.autodj.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.autodj.dj.EngineState
import com.autodj.dj.MixEngine
import com.autodj.dj.Recipe
import com.autodj.dj.SongPick
import com.autodj.dj.Taste
import com.autodj.remote.YtMusicSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** What a song searched for is wanted for. */
enum class SongUse { NEXT, ADD, MIX_FROM }

/** Three faders. */
@Composable
internal fun SlidersGlyph(color: Color, size: Dp = 20.dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        listOf(5f to 15f, 12f to 8f, 19f to 13f).forEach { (x, knob) ->
            drawLine(color, Offset(x * u, 3 * u), Offset(x * u, 21 * u), 1.9f * u, StrokeCap.Round)
            drawLine(color, Offset((x - 3) * u, knob * u), Offset((x + 3) * u, knob * u), 3.4f * u, StrokeCap.Round)
        }
    }
}

/** Under the player's controls: into the desk, the vibe, and songs like this one. */
@Composable
internal fun DeskButtons(state: EngineState, onDesk: () -> Unit, onVibe: () -> Unit, onDiscover: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val trim = ((state.tempoTrim - 1) * 100).roundToInt()
        Pill(if (trim == 0) "DJ desk" else "Desk ${"%+d".format(trim)}%", Modifier.weight(1f), onDesk) { SlidersGlyph(Glass.Text, 16.dp) }
        if (state.canChangeVibe) Pill("Vibe", Modifier.weight(1f), onVibe) { FlameGlyph(Glass.EmberText, 17.dp) }
        Pill("Discover", Modifier.weight(1f), onDiscover) { Icon(Icons.Filled.Search, null, tint = Glass.Text, modifier = Modifier.size(17.dp)) }
    }
}

@Composable
private fun Pill(label: String, modifier: Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        modifier.height(44.dp).glass(CircleShape, Glass.FillStrong).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        icon()
        Text(label, color = Glass.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A phone on its side is too short for every button on the rail: these open from "More" there. */
@Composable
internal fun MoreSheet(onDiscover: () -> Unit, onVisualizer: () -> Unit, onCast: () -> Unit, onClose: () -> Unit) {
    GlassSheet(onClose) {
        Title("More")
        fun then(open: () -> Unit) = { onClose(); open() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Discover", Modifier.weight(1f), then(onDiscover)) { Icon(Icons.Filled.Search, null, tint = Glass.Text, modifier = Modifier.size(17.dp)) }
            Pill("Visualizer", Modifier.weight(1f), then(onVisualizer)) { ExpandGlyph(Glass.Text) }
            Pill("Cast", Modifier.weight(1f), then(onCast)) {}
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, color = Glass.Text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })

@Composable
private fun Hint(text: String) = Text(text, color = Glass.Muted, fontSize = 13.sp, lineHeight = 18.sp)

@Composable
private fun faderColors() = SliderDefaults.colors(thumbColor = Glass.Ember, activeTrackColor = Glass.Ember, inactiveTrackColor = Glass.FillStrong)

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(40.dp).clip(CircleShape).background(if (on) Glass.Ember else Glass.FillStrong, CircleShape).selectable(on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (on) Glass.OnAccent else Glass.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** The listener's hands on the set: its tempo, the tempo push, the next song and how it is mixed in. */
@OptIn(ExperimentalLayoutApi::class)
@UnstableApi
@Composable
internal fun DeskSheet(vm: DjViewModel, state: EngineState, preparing: String?, onPickNext: () -> Unit, onClose: () -> Unit) {
    val push by vm.tempoPush.collectAsStateWithLifecycle()
    val going by vm.keepGoing.collectAsStateWithLifecycle()
    val fade by vm.fadeMismatch.collectAsStateWithLifecycle()
    // Which kinds these two songs have room for; asked again as the pair, or the time left, changes.
    val choices by produceState<List<Recipe>?>(null, state.current?.uri, state.next?.uri, state.canChooseNext) { value = if (state.canChooseNext) vm.engine.mixChoices() else null }
    GlassSheet(onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val bpm = state.current?.bpm ?: 0.0
            val own = bpm / state.tempoTrim
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Title("Tempo") }
                Text("${"%.1f".format(bpm)} BPM · ${"%+.1f".format((state.tempoTrim - 1) * 100)}%", color = Glass.EmberText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                state.tempoTrim.toFloat(), { vm.engine.setTempo(if (abs(it - 1f) < 0.004f) 1.0 else it.toDouble()) },
                valueRange = (1 - MixEngine.MAX_TRIM).toFloat()..(1 + MixEngine.MAX_TRIM).toFloat(), colors = faderColors(),
                modifier = Modifier.semantics { contentDescription = "Tempo of the set" },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Whole beats a minute from what is heard now.
                Chip("−1 BPM", false) { if (own > 0) vm.engine.setTempo((bpm.roundToInt() - 1) / own) }
                Chip("+1 BPM", false) { if (own > 0) vm.engine.setTempo((bpm.roundToInt() + 1) / own) }
                Chip("Original", state.tempoTrim == 1.0) { vm.engine.setTempo(1.0) }
            }
            Hint("Runs this whole set faster or slower. Keys stay as they are.")

            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Title("Tempo push") }
                Text(push?.let { if (it < 0.0005) "Off" else "+${"%.1f".format(it * 100)}%" } ?: "DJ decides", color = Glass.EmberText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                (push ?: 0.0).toFloat(), { vm.setTempoPush((it * 200).roundToInt() / 200.0) }, valueRange = 0f..MixEngine.MAX_PUSH.toFloat(), colors = faderColors(),
                modifier = Modifier.semantics { contentDescription = "Tempo push" },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("DJ decides", push == null) { vm.setTempoPush(null) }
                Chip("Off", push == 0.0) { vm.setTempoPush(0.0) }
            }
            Hint("How much each song speeds up through its main part. Kept for later sets.")

            Box(Modifier.padding(top = 10.dp)) { Title("Next song") }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).glass(RoundedCornerShape(18.dp), Glass.FillStrong).clip(RoundedCornerShape(18.dp))
                    .clickable(role = Role.Button, onClickLabel = "Choose the next song", onClick = onPickNext).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(state.next?.let { displayTitle(it.title, it.artist) } ?: "Choose a song", color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val under = preparing ?: state.afterNext?.let { "Then ${displayTitle(it.title, it.artist)}" } ?: state.next?.let { listOfNotNull(it.artist.ifBlank { null }, "${it.bpm.roundToInt()} BPM").joinToString(" · ") }
                    if (under != null) Text(under, color = Glass.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("Change", color = Glass.EmberText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            if (state.next != null && !state.canChooseNext) Hint("The mix has begun. A choice now is for the one after.")

            Box(Modifier.padding(top = 10.dp)) { Title("Next mix") }
            val asked = state.askedRecipe
            if (asked != null && state.nextRecipe != null && state.nextRecipe != asked && state.canChooseNext) {
                Text("There's no room for a ${asked.label.lowercase()} between these songs, so the DJ chose a ${state.nextRecipe.label.lowercase()}.", color = Dj.Warn, fontSize = 13.sp, lineHeight = 18.sp)
            }
            // Before a pair is known, or once its mix has begun, any kind can be asked for.
            val offered = choices ?: ANY_PAIR
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(if (asked == null && state.nextRecipe != null) "DJ decides · ${state.nextRecipe.label}" else "DJ decides", asked == null) { vm.engine.chooseMix(null) }
                (offered + listOfNotNull(asked)).distinct().forEach { r -> Chip(r.label, asked == r) { vm.engine.chooseMix(r) } }
            }
            Hint("Only the kinds these two songs have room for are shown. It counts for one mix.")

            Box(Modifier.padding(top = 10.dp)) { Title("Mix length") }
            MixLengthPicker()

            Toggle("Just fade when beats don't match", "Songs too far apart in tempo fade into each other, without tricks.", fade, vm::setFadeMismatch)
            Toggle("Keep the set going", "When few songs are left, more like the one playing are found on YouTube Music.", going, vm::setKeepGoing)
        }
    }
}

@Composable
internal fun Toggle(title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Hint(hint)
        }
        Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = Glass.Ember, checkedThumbColor = Color.White))
    }
}

/** Mixes that work between almost any two songs. */
private val ANY_PAIR = listOf(Recipe.FADE, Recipe.FILTER_FADE, Recipe.ECHO_OUT, Recipe.HARD_CUT, Recipe.REVERB_WASH, Recipe.BASS_SWAP_BLEND, Recipe.BACKSPIN_DROP, Recipe.BRAKE_STOP)

/** The Mix tab's way in to a mix from one song. */
@Composable
internal fun MixFromCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).floatingGlass(shape, Glass.FillStrong).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Glass.Ember, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Search, null, tint = Glass.OnAccent) }
        Column(Modifier.weight(1f)) {
            Text("Mix from a song", color = Glass.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Search one, and songs like it follow", color = Glass.Muted, fontSize = 13.sp)
        }
        Icon(Icons.Filled.KeyboardArrowRight, null, tint = Glass.Muted)
    }
}

/** A page over the tabs: a back button and title, then a list. */
@Composable
private fun Page(title: String, sub: String?, onBack: () -> Unit, top: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassIconButton("Back", size = 48.dp, onClick = onBack) { Icon(Icons.Filled.KeyboardArrowLeft, null, tint = Glass.Text) }
                Column {
                    Text(title, color = Glass.Text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
                    if (sub != null) Text(sub, color = Glass.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            top()
            LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

/** Starts a set from a playlist just added, by its link; null where that isn't offered. */
internal val LocalStartPlaylist = staticCompositionLocalOf<((String) -> Unit)?> { null }

@Composable
internal fun Busy(text: String) {
    Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp), Glass.FillStrong).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(20.dp), color = Glass.Ember, strokeWidth = 2.5.dp)
        Text(text, color = Glass.Text, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

@Composable
internal fun PickRow(p: SongPick, onClick: () -> Unit, clickLabel: String, end: @Composable () -> Unit = {}) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).glass(shape, Glass.Fill).clip(shape).clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(displayTitle(p.title, p.artist), color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(p.artist.ifBlank { null }, p.info?.let { "${it.bpm.roundToInt()} BPM" }, p.info?.genreFamily).joinToString(" · "), color = Glass.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        end()
    }
}

/** Finds one song, in the library and on YouTube Music: the next one of the set, or the one to start a mix from. */
@Composable
internal fun SongSearchScreen(use: SongUse, library: List<LibraryItem>, state: EngineState, preparing: String?, onBack: () -> Unit, follow: Boolean = false, onFollow: (Boolean) -> Unit = {}, onPick: (SongPick) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    val focus = LocalFocusManager.current
    val online by produceState<Loadable<List<SongPick>>>(Loadable.Ready(emptyList()), q) {
        value = Loadable.Ready(emptyList())
        if (q.length < 2) return@produceState
        value = Loadable.Loading
        delay(450)
        value = try {
            Loadable.Ready(withContext(Dispatchers.IO) { YtMusicSearch.songs(q, 20) }.filter { !Taste.isHidden(it.streamUrl, it.title, it.artist) }.map(::SongPick))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Loadable.Failed(e.message ?: "YouTube Music couldn't be reached")
        }
    }
    val mine = remember(q, library, state.index) {
        val ready = searchSongs(library, q).mapNotNull { it.info }.filter { !Taste.isHidden(it) }
        if (q.isEmpty()) {
            // Nothing typed: the songs still to come, or the library.
            (if (use == SongUse.NEXT) state.set.drop(state.index + 1) else ready.sortedBy { it.title.lowercase() }).distinctBy { it.uri }.take(if (use == SongUse.ADD) 1000 else 100)
        } else ready.take(30)
    }
    val found = online
    val action = when (use) { SongUse.NEXT -> "Play next"; SongUse.ADD -> "Add to the set"; SongUse.MIX_FROM -> "Start a mix from it" }
    // Adding stays on this page, for several songs: the ones waiting in the set say so.
    val coming = remember(state.set, state.index) { state.set.drop(state.index).mapTo(HashSet()) { it.uri } }
    val end: @Composable (SongPick) -> Unit = { p ->
        if (use == SongUse.ADD) {
            if (p.uri in coming) Text("In the set", color = Glass.EmberText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            else Icon(Icons.Filled.Add, null, tint = Glass.Text, modifier = Modifier.size(20.dp))
        }
    }
    Page(
        when (use) { SongUse.NEXT -> "Next song"; SongUse.ADD -> "Add songs"; SongUse.MIX_FROM -> "Mix from a song" },
        when (use) { SongUse.NEXT -> null; SongUse.ADD -> "Tap each song you want in this set"; SongUse.MIX_FROM -> "Its genre and sound decide what follows" }, onBack,
        top = {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(26.dp),
                placeholder = { Text("Song or artist", color = Glass.Muted) }, leadingIcon = { Icon(Icons.Filled.Search, null, tint = Glass.Muted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Glass.Text, unfocusedTextColor = Glass.Text, cursorColor = Glass.Ember,
                    focusedContainerColor = Glass.FillStrong, unfocusedContainerColor = Glass.FillStrong,
                    focusedBorderColor = Glass.Ember, unfocusedBorderColor = Glass.Text.copy(alpha = 0.12f),
                ),
            )
            if (use == SongUse.ADD) Box(Modifier.padding(top = 10.dp)) {
                Toggle("Change the set to match", if (follow) "Songs like the one you add follow it" else "Only the song you add joins", follow, onFollow)
            }
            if (preparing != null) Box(Modifier.padding(top = 10.dp)) { Busy(preparing) }
        },
    ) {
        if (mine.isNotEmpty()) {
            item { Title(if (q.isEmpty() && use == SongUse.NEXT) "Coming up in this set" else "In your library") }
            items(mine, key = { "m${it.uri}" }) { t -> PickRow(SongPick(t), { onPick(SongPick(t)) }, action) { end(SongPick(t)) } }
        }
        if (q.length >= 2) {
            item { Title("YouTube Music") }
            when (found) {
                Loadable.Loading -> item { CircularProgressIndicator(Modifier.size(26.dp), color = Glass.Ember, strokeWidth = 3.dp) }
                is Loadable.Failed -> item { Hint("Couldn't search: ${found.reason}") }
                is Loadable.Ready -> {
                    val fresh = found.value.filter { f -> mine.none { it.uri == f.uri } }
                    if (fresh.isEmpty()) item { Hint("No other songs found.") }
                    items(fresh, key = { "y${it.uri}" }) { p -> PickRow(p, { onPick(p) }, action) { end(p) } }
                }
            }
        }
    }
}

/** Songs like the one playing, as YouTube Music suggests them: to play next, add to the set, or start a new mix from. */
@UnstableApi
@Composable
internal fun DiscoverScreen(vm: DjViewModel, state: EngineState, preparing: String?, onMixFrom: (SongPick) -> Unit, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.discover() }
    val shown by vm.discovered.collectAsStateWithLifecycle()
    val d = shown
    val inSet = remember(state.set) { state.set.mapTo(HashSet()) { it.uri } }
    Page(
        "Discover", d?.let { "Because of ${displayTitle(it.seed.title, it.seed.artist)}" }, onBack,
        top = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (preparing != null) Busy(preparing)
                if (d != null && state.current != null && state.current.uri != d.seed.uri) Action("Use the song playing now", Modifier.fillMaxWidth()) { vm.discover() }
            }
        },
    ) {
        when (val s = d?.songs ?: Loadable.Loading) {
            Loadable.Loading -> item { Busy("Asking YouTube Music…") }
            is Loadable.Failed -> item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Hint(s.reason)
                    Action("Try again") { vm.discover() }
                }
            }
            is Loadable.Ready -> {
                val fresh = s.value.filter { it.uri !in inSet }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Add all to this set", Modifier.weight(1f)) { vm.addDiscovered(fresh) }
                        Action("New mix", Modifier.weight(1f)) { onMixFrom(d!!.seed) }
                    }
                }
                item { Hint("Tap a song to play it next, or + to add it to the set.") }
                items(s.value, key = { it.uri }) { p ->
                    PickRow(p, { vm.playNext(p) }, "Play next") {
                        if (p.uri in inSet) Text("In the set", color = Glass.EmberText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        else GlassIconButton("Add ${p.title} to the set", onClick = { vm.addToSet(p) }) { Icon(Icons.Filled.Add, null, tint = Glass.Text, modifier = Modifier.size(20.dp)) }
                    }
                }
            }
        }
    }
}
