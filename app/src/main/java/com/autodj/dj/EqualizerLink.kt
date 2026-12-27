package com.autodj.dj

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.util.Log

/**
 * Tells equalizer apps where BPM.ai's sound is. Both decks play in the one audio session, so an
 * equalizer treats the whole mix alike, also while two songs overlap. Saved mixes have their own.
 */
class EqualizerLink(context: Context) {
    private val app = context.applicationContext
    val session: Int = app.getSystemService(AudioManager::class.java).generateAudioSessionId()
    private var open = false

    /** At each start and each resume: an equalizer opened since the last one hears of it too. */
    fun open() {
        if (session <= 0) return
        open = true
        current = session
        announce(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
    }

    fun close() {
        if (!open) return
        open = false
        if (current == session) current = 0
        announce(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
    }

    private fun announce(action: String) {
        val intent = describe(Intent(action), app, session)
        // A running equalizer hears the open broadcast; one that isn't only wakes if addressed by name.
        runCatching { app.sendBroadcast(intent) }
        val sleeping = runCatching { app.packageManager.queryBroadcastReceivers(Intent(action), 0) }.getOrDefault(emptyList())
        sleeping.forEach { r -> runCatching { app.sendBroadcast(Intent(intent).setClassName(r.activityInfo.packageName, r.activityInfo.name)) } }
        Log.i("AutoDJ", "equalizers: ${action.substringAfterLast('.')} session $session, by name to ${sleeping.map { it.activityInfo.packageName }}")
    }

    companion object {
        /** The session playing now, 0 for none. */
        @Volatile private var current = 0

        private fun describe(intent: Intent, context: Context, session: Int) = intent
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session)
            .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)

        private fun panel(context: Context) = describe(Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL), context, current)

        fun hasPanel(context: Context) = panel(context).resolveActivity(context.packageManager) != null

        /** The phone's equalizer, or the equalizer app that takes its place. It must be started for a result to know who asks. */
        fun showPanel(activity: Activity): Boolean = runCatching { @Suppress("DEPRECATION") activity.startActivityForResult(panel(activity), 0) }.isSuccess
    }
}
