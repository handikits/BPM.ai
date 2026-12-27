package com.autodj.dj

import com.autodj.analysis.Camelot
import com.autodj.model.TrackInfo
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How a song goes with the one before it, in a few words ("same tempo, same key, Hindi"), from what
 * [SetPlanner] weighs. It says what doesn't fit as well as what does, so an odd pick can be understood.
 */
object PickReason {
    /**
     * @param chosen the listener asked for the song themselves
     * @param sharesLyric it can finish a line of [from], which counts for a lot in a pick
     * @param liking how much the listener likes it, -1..1
     */
    fun of(
        from: TrackInfo, to: TrackInfo, fromLanguage: String? = null, language: String? = null,
        chosen: Boolean = false, sharesLyric: Boolean = false, liking: Double = 0.0,
    ): String = listOfNotNull(
        "your pick".takeIf { chosen },
        "shares a lyric".takeIf { sharesLyric },
        tempo(from, to),
        key(from, to),
        when {
            language == null -> null
            fromLanguage != null && fromLanguage != language -> "$fromLanguage to $language"
            else -> language
        },
        if (from.genreFamily != to.genreFamily) "${from.genreFamily} to ${to.genreFamily}" else to.genreFamily.takeIf { language == null },
        "you like it".takeIf { liking >= LIKED },
    ).joinToString(", ")

    private fun tempo(from: TrackInfo, to: TrackInfo): String {
        if (from.tempoUnsure || to.tempoUnsure) return "tempo unclear"
        // As they'd be mixed: a song at half or double the tempo is in step.
        val change = (1 / TransitionPlanner.speedFor(from.bpm, to.bpm) - 1) * 100
        return when {
            abs(change) < 1 -> if (TransitionPlanner.tempoMultiple(from.bpm, to.bpm) == 1.0) "same tempo" else "tempo in step"
            abs(change) <= CLOSE_PERCENT -> "close tempo"
            else -> "${abs(change).roundToInt()}% ${if (change > 0) "faster" else "slower"}"
        }
    }

    /** Null when either key isn't clear. */
    private fun key(from: TrackInfo, to: TrackInfo): String? = when {
        !TransitionPlanner.keyClear(from) || !TransitionPlanner.keyClear(to) -> null
        Camelot.distance(from.keyPc, from.keyMinor, to.keyPc, to.keyMinor) == 0 -> "same key"
        TransitionPlanner.keyLift(from, 0, to) > 0 -> "key lifts"
        TransitionPlanner.keysFit(from, 0, to) -> "keys fit"
        else -> "keys clash"
    }

    private const val CLOSE_PERCENT = 4.0
    private const val LIKED = 0.3
}
