package com.autodj.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.autodj.analysis.Camelot
import com.autodj.dj.EngineState
import com.autodj.dj.LearnedTaste
import com.autodj.dj.PickReason
import com.autodj.dj.SetOrder.moved
import com.autodj.model.TrackInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** What the listener can do to the songs a playing set still has to come. */
class QueueActions(
    val playNext: (TrackInfo) -> Unit = {},
    /** Puts the songs to come in this order. */
    val arrange: (List<TrackInfo>) -> Unit = {},
    /** Takes a song out; the list is the order before it, for Undo. */
    val remove: (TrackInfo, List<TrackInfo>) -> Unit = { _, _ -> },
    /** Opens the page to add songs from. */
    val add: () -> Unit = {},
    /** Opens the choice of other genres and languages. */
    val change: () -> Unit = {},
    /** Starts the songs to come over from the one playing. */
    val reset: () -> Unit = {},
    /** The language each song is sung in, by uri, where it is known. */
    val languages: Map<String, String> = emptyMap(),
    /** What other songs are being looked for, or null. */
    val changing: String? = null,
    /** The note about the song just taken out, with Undo, for a list that covers the screen's own. */
    val note: (@Composable () -> Unit)? = null,
)

/** The songs a set has to come, first to last. */
internal fun EngineState.toCome(): List<TrackInfo> = (listOfNotNull(next, afterNext) + set.drop(index + 1)).distinctBy { it.uri }

/**
 * The songs to come in a list, and the one being dragged. The row under the finger is drawn at [top], where
 * the finger has it, whatever slot it is in; the others make way as its middle passes theirs.
 */
@Stable
internal class SongsToCome(val list: LazyListState, private val scope: CoroutineScope) {
    /** The set's own order. */
    var set by mutableStateOf<List<TrackInfo>>(emptyList())

    /** The order while dragging, and until the set has taken it over. */
    var order by mutableStateOf<List<TrackInfo>?>(null)
    var dragged by mutableStateOf<String?>(null)
        private set
    private var top by mutableFloatStateOf(0f)

    /** The first song can't be moved or taken out: the mix into it has begun. */
    var locked by mutableStateOf(false)
    var asked: String? by mutableStateOf(null)
    var queue = QueueActions()

    val shown get() = order ?: set

    /** Why each song fits after the one before it, by uri, in the order shown. */
    var reasons by mutableStateOf<Map<String, String>>(emptyMap())
    val nextReason get() = shown.firstOrNull()?.let { reasons[it.uri] }

    private fun slot(uri: String) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == KEY + uri }

    /** How far from its slot the dragged row is drawn. */
    fun shift(uri: String): Float = if (uri == dragged) slot(uri)?.let { top - it.offset } ?: 0f else 0f

    fun start(uri: String) {
        val at = slot(uri) ?: return
        order = shown
        top = at.offset.toFloat()
        dragged = uri
    }

    fun drag(by: Float) {
        top += by
        makeWay()
    }

    private fun makeWay() {
        val uri = dragged ?: return
        val songs = order ?: return
        val rows = list.layoutInfo.visibleItemsInfo.filter { (it.key as? String)?.startsWith(KEY) == true }
        // Rows still where they were before the last move: wait for them.
        val places = songs.withIndex().associate { (i, t) -> KEY + t.uri to i }
        if (rows.zipWithNext().any { (a, b) -> (places[a.key] ?: return) > (places[b.key] ?: return) }) return
        val mine = rows.firstOrNull { it.key == KEY + uri } ?: return
        val middle = top + mine.size / 2f
        val over = (if (middle < mine.offset + mine.size / 2f) rows.firstOrNull { it.index < mine.index && middle < it.offset + it.size / 2f }
        else rows.lastOrNull { it.index > mine.index && middle > it.offset + it.size / 2f }) ?: return
        val to = places.getValue(over.key as String).coerceAtLeast(if (locked) 1 else 0)
        if (to == places[KEY + uri]) return
        // The list holds on to its first row by its key: if that one moves, it would scroll along.
        val first = list.firstVisibleItemIndex
        if (mine.index == first || over.index == first) list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
        order = songs.moved(uri, to)
    }

    /** At the list's edges the dragged row scrolls it, faster the further out it is. */
    suspend fun scrollAtEdges() {
        while (dragged != null) {
            withFrameNanos { }
            val size = dragged?.let(::slot)?.size ?: continue
            val info = list.layoutInfo
            val over = when {
                top < info.viewportStartOffset -> top - info.viewportStartOffset
                top + size > info.viewportEndOffset -> top + size - info.viewportEndOffset
                else -> 0f
            }
            if (over != 0f) {
                list.scrollBy((over * 0.2f).coerceIn(-size * 0.25f, size * 0.25f))
                makeWay()
            }
        }
    }

    fun drop() {
        dragged = null
        order?.let { if (it != set) queue.arrange(it) }
    }

    fun move(uri: String, by: Int) {
        val to = shown.indexOfFirst { it.uri == uri } + by
        if (to < (if (locked) 1 else 0) || to > shown.lastIndex) return
        order = shown.moved(uri, to)
        drop()
    }

    fun remove(t: TrackInfo) {
        val before = shown
        order = null
        queue.remove(t, before)
    }

    /** Back to the top, where the chosen song then is. */
    fun playNext(t: TrackInfo) {
        queue.playNext(t)
        scope.launch { list.animateScrollToItem(0) }
    }

    companion object {
        const val KEY = "next:"
    }
}

@Composable
internal fun rememberSongsToCome(state: EngineState, queue: QueueActions): SongsToCome {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val songs = remember(list) { SongsToCome(list, scope) }
    val toCome = remember(state.set, state.index, state.next, state.afterNext) { state.toCome() }
    if (songs.set != toCome) songs.set = toCome
    songs.locked = !state.canChooseNext
    songs.asked = state.afterNext?.uri
    val playing = state.set.getOrNull(state.index)
    val shown = songs.shown
    val reasons = remember(playing, shown, state.next, state.nextChosen, state.nextSharesLyric, state.afterNext, queue.languages) {
        (listOfNotNull(playing) + shown).zipWithNext().associate { (a, b) ->
            val next = b.uri == state.next?.uri && a.uri == playing?.uri
            b.uri to PickReason.of(
                a, b, queue.languages[a.uri], queue.languages[b.uri],
                chosen = next && state.nextChosen || b.uri == state.afterNext?.uri, sharesLyric = next && state.nextSharesLyric, liking = LearnedTaste.of(b),
            )
        }
    }
    if (songs.reasons != reasons) songs.reasons = reasons
    SideEffect { songs.queue = queue }
    // The set shows the new order a moment after it is asked for; until then the list keeps it.
    LaunchedEffect(songs.order, songs.dragged, songs.set) {
        if (songs.order != null && songs.dragged == null) {
            if (songs.order != songs.set) delay(800)
            songs.order = null
        }
    }
    LaunchedEffect(songs.dragged) { songs.scrollAtEdges() }
    // Other songs altogether (a reset, another genre) are shown from the first; a set that only moved on stays where it was.
    val before = remember { mutableStateOf(toCome) }
    LaunchedEffect(toCome) {
        val was = before.value
        before.value = toCome
        val first = toCome.firstOrNull()?.uri
        if (songs.order == null && songs.dragged == null && was.take(2).none { it.uri == first }) list.scrollToItem(0)
    }
    return songs
}

/** The songs to come as rows: tap to play next, × to take out, the lines to drag. */
internal fun LazyListScope.songsToCome(songs: SongsToCome, artwork: Map<String, String>) {
    itemsIndexed(songs.shown, key = { _, t -> SongsToCome.KEY + t.uri }) { i, t ->
        val dragged = songs.dragged == t.uri
        val held = i == 0 && songs.locked
        Row(
            Modifier.zIndex(if (dragged) 1f else 0f).then(if (dragged) Modifier.graphicsLayer { translationY = songs.shift(t.uri) } else Modifier.animateItem())
                .fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .then(if (dragged) Modifier.background(Glass.Sheet).background(Glass.FillSelected) else Modifier)
                .then(if (i == 0) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Play next") { songs.playNext(t) })
                .semantics {
                    if (!held) customActions = listOf(
                        CustomAccessibilityAction("Move up") { songs.move(t.uri, -1); true },
                        CustomAccessibilityAction("Move down") { songs.move(t.uri, 1); true },
                    )
                }
                .padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(artwork[t.uri], t.uri, t.title, Modifier.size(38.dp), RoundedCornerShape(8.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(displayTitle(t.title, t.artist), color = Glass.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val tag = if (i == 0) "NEXT" else if (songs.asked == t.uri) "THEN" else null
                    if (tag != null) Text(tag, color = DeckBText, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("${t.bpm.roundToInt()} BPM · ${Camelot.code(t.keyPc, t.keyMinor)}", color = Glass.Muted, fontSize = 12.sp, maxLines = 1)
                }
                songs.reasons[t.uri]?.let { Text(it.capitalised(), color = Glass.Muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            if (!held) {
                Box(
                    Modifier.size(36.dp, 44.dp).clip(CircleShape).clickable(role = Role.Button) { songs.remove(t) }
                        .semantics { contentDescription = "Remove ${t.title} from the set" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Close, null, tint = Glass.Muted, modifier = Modifier.size(16.dp)) }
                Box(
                    Modifier.size(36.dp, 44.dp).pointerInput(t.uri) {
                        detectVerticalDragGestures(onDragStart = { songs.start(t.uri) }, onDragEnd = songs::drop, onDragCancel = songs::drop) { change, by ->
                            change.consume()
                            songs.drag(by)
                        }
                    }.semantics { contentDescription = "Drag to move ${t.title}" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Menu, null, tint = Glass.Muted, modifier = Modifier.size(20.dp)) }
            }
        }
    }
}

private fun String.capitalised() = replaceFirstChar { it.uppercase() }

/** Over the songs to come: starting over from the song playing, other genres and languages, why the next song was picked ([reason]), and adding songs. */
@Composable
internal fun SongButtons(queue: QueueActions, reason: String?) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Pill("Reset", "Start over from the song playing", null, queue.reset)
    Pill("Genre", "Change the genre and language", null, queue.change)
    Text(
        reason?.let { "Next: $it" }.orEmpty(), color = Glass.EmberText, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
    )
    Pill(null, "Add songs to the set", Icons.Filled.Add, queue.add)
}

/** The search for other songs, while it runs. */
@Composable
internal fun ChangingSongs(queue: QueueActions, modifier: Modifier = Modifier) {
    if (queue.changing != null) Text(queue.changing, color = Glass.EmberText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun Pill(label: String?, does: String, icon: ImageVector?, onClick: () -> Unit) {
    Row(
        Modifier.height(36.dp).clip(CircleShape).background(Glass.FillStrong).clickable(role = Role.Button, onClickLabel = does, onClick = onClick)
            .padding(start = if (label == null) 9.dp else 11.dp, end = if (label == null) 9.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, does.takeIf { label == null }, tint = Glass.Text, modifier = Modifier.size(if (label == null) 18.dp else 16.dp))
        if (label != null) Text(label, color = Glass.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Every song the set has to come, on a big screen: to scroll, reorder, take out, add to, or tap to play next. */
@Composable
internal fun ComingUp(state: EngineState, artwork: Map<String, String>, queue: QueueActions, modifier: Modifier = Modifier) {
    val songs = rememberSongsToCome(state, queue)
    Card(modifier) {
        Text("COMING UP · ${songs.shown.size}", color = Glass.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
        SongButtons(queue, songs.nextReason)
        ChangingSongs(queue, Modifier.padding(top = 4.dp))
        LazyColumn(Modifier.weight(1f, fill = false).padding(top = 4.dp), state = songs.list) { songsToCome(songs, artwork) }
    }
}
