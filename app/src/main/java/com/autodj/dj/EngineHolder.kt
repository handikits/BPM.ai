package com.autodj.dj

import android.content.Context
import androidx.media3.common.util.UnstableApi
import com.autodj.dj.fx.SfxSamples
import com.autodj.remote.SpotifyTaste
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * One engine per process, shared by the UI and the playback service, so a set keeps going
 * when the activity is destroyed (screen off, app swiped away from recents while playing).
 */
@UnstableApi
object EngineHolder {
    private var engine: MixEngine? = null

    fun get(context: Context): MixEngine =
        engine ?: MixEngine(context.applicationContext, MainScope()).also {
            engine = it
            // The listener's own mixing choices, also when the car starts the first set.
            val prefs = context.applicationContext.getSharedPreferences("library", 0)
            it.tempoPush = prefs.getFloat("tempo_push", -1f).takeIf { p -> p >= 0 }?.toDouble()
            it.mixLength = MixLength.saved(context.applicationContext)
            it.fadeMismatch = prefs.getBoolean("fade_mismatch", true)
            LastStop.check(context.applicationContext)
            // The recorded effects (~1.7 MB), off the main thread; they play silent until loaded.
            val app = context.applicationContext
            Thread { SfxSamples.load(app) }.start()
            Taste.init(app)
            SpotifyTaste.onChange = { LearnedTaste.refresh(app) }
            SpotifyTaste.init(app)
            // What the YouTube sign-in of earlier versions kept.
            app.deleteSharedPreferences("youtube_account")
            // Likes, hidden songs and the survey teach it too, at once.
            CoroutineScope(Dispatchers.IO).launch { Taste.version.collect { LearnedTaste.refresh(app) } }
        }
}
