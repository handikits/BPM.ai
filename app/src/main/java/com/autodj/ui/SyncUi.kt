package com.autodj.ui

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autodj.sync.DriveSync

/** Settings › Sync: keeping this device and others the same through a file in the listener's Google Drive. */
@Composable
internal fun SyncSettings() {
    val state by DriveSync.state.collectAsStateWithLifecycle()
    val make = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DriveSync.FILE_TYPE)) { it?.let { uri -> DriveSync.link(uri, new = true) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> DriveSync.link(uri, new = false) } }
    GlassHeading("Sync with Google Drive", Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.file == null) {
            Line("The same on every device", strong = true)
            Line("Your settings, likes, playlists, songs played and your taste are kept in one file in your own Google Drive.")
            Line("The next screen may open in Downloads. Tap ☰ at the top left, choose Drive, then My Drive, then Save.")
            Action(if (state.busy) "Starting…" else "Start: make the sync file", Modifier.fillMaxWidth()) { if (!state.busy) make.launch(DriveSync.FILE_NAME) }
            Action("I have one from another device", Modifier.fillMaxWidth()) { if (!state.busy) open.launch(arrayOf("*/*")) }
        } else {
            Line(
                when {
                    state.busy -> "Syncing…"
                    !state.inDrive -> "Not in Google Drive yet"
                    state.syncedAt == 0L -> "Not synced yet"
                    System.currentTimeMillis() - state.syncedAt < DateUtils.MINUTE_IN_MILLIS -> "Synced just now"
                    else -> "Synced ${DateUtils.getRelativeTimeSpanString(state.syncedAt).toString().replaceFirstChar { it.lowercase() }}"
                },
                strong = true,
            )
            if (state.inDrive) Line("“${state.file}” in your Google Drive. It syncs when you open and leave the app, and every 15 minutes in between.")
            else {
                Text("“${state.file}” is on this device, not in Google Drive, so other devices can't get it.", color = Dj.Warn, fontSize = 13.sp, lineHeight = 18.sp)
                Line("Save it again: tap ☰ at the top left, choose Drive, then My Drive, then Save.")
                Action("Save it in Google Drive", Modifier.fillMaxWidth()) { if (!state.busy) make.launch(DriveSync.FILE_NAME) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("Sync now", Modifier.weight(1f)) { DriveSync.sync() }
                Action("Stop syncing", Modifier.weight(1f)) { DriveSync.unlink() }
            }
        }
        state.problem?.let { Text(it, color = Dj.Warn, fontSize = 13.sp, lineHeight = 18.sp) }
        Line("Not synced: your Spotify sign-in, for safety, and music files and folders on the device. Clearing the library on one device clears its online songs and playlists on all.")
    }
}

/** On a fresh install: brings back what another device keeps in Google Drive. [onDone] once that is in. */
@Composable
internal fun RestoreFromDrive(onDone: () -> Unit) {
    val state by DriveSync.state.collectAsStateWithLifecycle()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> DriveSync.link(uri, new = false) { ok -> if (ok) onDone() } } }
    Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Line("Used BPM.ai on another device?", strong = true)
        Action(if (state.busy) "Restoring…" else "Restore from Google Drive", Modifier.fillMaxWidth()) { if (!state.busy) open.launch(arrayOf("*/*")) }
        Line("Pick “${DriveSync.FILE_NAME}”, the file made in Settings there.")
        state.problem?.let { Text(it, color = Dj.Warn, fontSize = 13.sp, lineHeight = 18.sp) }
    }
}

@Composable
private fun Line(text: String, strong: Boolean = false) = Text(
    text, color = if (strong) Glass.Text else Glass.Muted, fontSize = if (strong) 15.sp else 13.sp, lineHeight = if (strong) 20.sp else 18.sp,
    fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
)
