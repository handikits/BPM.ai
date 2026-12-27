package com.autodj.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.autodj.record.SavedMix
import com.autodj.record.SavedMixPlayer
import com.autodj.record.SavedMixes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private fun say(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

/** The mixes kept for offline: play, share or delete them. */
@UnstableApi
@Composable
fun SavedMixesScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassIconButton("Back", size = 48.dp, onClick = onBack) { Icon(Icons.Filled.KeyboardArrowLeft, null, tint = Glass.Text) }
                Text("Saved mixes", color = Glass.Text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Mixes()
        }
    }
}

@UnstableApi
@RequiresApi(Build.VERSION_CODES.Q)
@Composable
private fun Mixes() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by SavedMixes.version.collectAsStateWithLifecycle()
    val mixes by produceState<List<SavedMix>?>(null, version) { value = withContext(Dispatchers.IO) { runCatching { SavedMixes.list(context) }.getOrDefault(emptyList()) } }
    val player = rememberSavedPlayer()
    var playing by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var at by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var dragged by remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(player) {
        while (player != null) {
            playing = player.currentMediaItem?.mediaId
            isPlaying = player.isPlaying
            at = player.currentPosition
            length = player.duration.coerceAtLeast(0)
            delay(300)
        }
    }
    var deleting by remember { mutableStateOf<SavedMix?>(null) }
    deleting?.let { mix ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this mix?") },
            text = { Text("\"${mix.title}\" is deleted from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    if (playing == mix.uri.toString()) player?.clearMediaItems()
                    scope.launch {
                        if (!withContext(Dispatchers.IO) { SavedMixes.delete(context, mix) }) say(context, "Android didn't allow it. Delete it from your file manager, in the Music folder.")
                    }
                }) { Text("Delete", color = Dj.Warn) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val all = mixes
        if (all != null && all.isEmpty()) item { Text("No saved mixes yet.", color = Glass.Muted, fontSize = 15.sp, modifier = Modifier.padding(8.dp)) }
        items(all.orEmpty(), key = { it.uri.toString() }) { mix ->
            val mine = playing == mix.uri.toString()
            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), if (mine) Glass.FireSelected else Glass.Fill).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = if (mine && isPlaying) "Pause" else "Play") {
                            val p = player ?: return@clickable
                            if (mine) { if (p.isPlaying) p.pause() else p.play() } else {
                                p.setMediaItem(item(mix))
                                p.prepare()
                                p.play()
                            }
                        }.padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(44.dp).background(Glass.Ember, CircleShape), contentAlignment = Alignment.Center) {
                            Text(if (mine && isPlaying) "❚❚" else "▶", color = Glass.OnAccent, fontSize = 14.sp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(mix.title, color = Glass.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${clock(mix.durationMs / 1000)} · ${mix.bytes / 1_000_000} MB · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(mix.savedAt))}", color = Glass.Muted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    GlassIconButton("Share ${mix.title}", onClick = { share(context, mix) }) { Icon(Icons.Filled.Share, null, tint = Glass.Text, modifier = Modifier.size(19.dp)) }
                    GlassIconButton("Delete ${mix.title}", onClick = { deleting = mix }) { Icon(Icons.Filled.Delete, null, tint = Glass.Text, modifier = Modifier.size(19.dp)) }
                }
                if (mine && length > 0) {
                    Slider(
                        value = if (dragged >= 0) dragged else (at.toFloat() / length).coerceIn(0f, 1f),
                        onValueChange = { dragged = it },
                        onValueChangeFinished = {
                            player?.seekTo((dragged * length).toLong())
                            at = (dragged * length).toLong()
                            dragged = -1f
                        },
                        colors = SliderDefaults.colors(thumbColor = Glass.Ember, activeTrackColor = Glass.Ember, inactiveTrackColor = Glass.FillStrong),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Position in the mix" },
                    )
                    Text("${clock((if (dragged >= 0) (dragged * length).toLong() else at) / 1000)} / ${clock(length / 1000)}", color = Glass.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

/** A connection to the service that plays saved mixes; null until it is there. It lets go with the screen, and the mix plays on. */
@UnstableApi
@Composable
private fun rememberSavedPlayer(): Player? {
    val context = LocalContext.current.applicationContext
    var player by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(Unit) {
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, SavedMixPlayer::class.java))).buildAsync()
        future.addListener({ player = runCatching { future.get() }.getOrNull() }, ContextCompat.getMainExecutor(context))
        onDispose {
            player = null
            MediaController.releaseFuture(future)
        }
    }
    return player
}

private fun item(mix: SavedMix) = MediaItem.Builder().setMediaId(mix.uri.toString()).setUri(mix.uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(mix.title).setArtist("BPM.ai").build()).build()

private fun share(context: Context, mix: SavedMix) {
    val send = Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, mix.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(send, "Share the mix").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** "4:05", "1:02:09". */
private fun clock(sec: Long) = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
