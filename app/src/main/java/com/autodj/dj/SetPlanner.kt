package com.autodj.dj

import com.autodj.analysis.Genres
import com.autodj.lyrics.TimedLyrics
import com.autodj.model.TrackInfo
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * What the listener wants from the set: how much energy, and for the moods how it should feel.
 * [level] is the energy held throughout (0 = the calmest songs there are, 1 = the biggest);
 * [PLANNED] has none and follows the set's own party arc. A [calm] one is mixed without tricks.
 */
enum class SetEnergy(val label: String, val hint: String, val level: Double? = null, val calm: Boolean = false) {
    PLANNED("As planned", "Builds, peaks, ends big"),
    WARM_UP("Warm up", "Easy, building slowly", 0.3),
    PEAK("Peak", "Full dancefloor", 0.9),
    WIND_DOWN("Wind down", "Easing off", 0.2),
    BANGERS("Only bangers", "Big songs only, no slow ones", 0.9),
    HAPPY("Feel good", "Bright and sunny", 0.6),
    CHILL("Chill", "Soft and unhurried", 0.15, calm = true),
    FOCUS("Focus", "Steady, little singing", 0.35, calm = true),
    ROMANTIC("Romantic", "Slow songs, sung", 0.2, calm = true),
    MOODY("Moody", "Dark, minor keys", 0.35, calm = true),
    WORKOUT("Workout", "Fast and driving", 0.85),
    ;

    /** Its name where a mood is picked before a set: the set's own arc is the party one. */
    val moodName get() = if (this == PLANNED) "Party" else label

    /** How badly [t] suits the mood, 0..1, by its sound: tempo, key, singing, brightness. 0 where there is no mood. */
    fun mismatch(t: TrackInfo): Double {
        fun over(x: Double, from: Double, to: Double) = ((x - from) / (to - from)).coerceIn(0.0, 1.0)
        val singing = over(t.vocalIn(0, t.barCount), 0.2, 0.6)
        val bright = over(t.features.centroidHz, 1200.0, 3000.0)
        val busy = over(t.features.onsetRate, 2.0, 6.0)
        return when (this) {
            CHILL -> 0.5 * busy + 0.5 * over(t.bpm, 95.0, 130.0)
            FOCUS -> 0.7 * singing + 0.3 * busy
            ROMANTIC -> 0.4 * over(t.bpm, 90.0, 125.0) + 0.3 * busy + 0.3 * (1 - singing)
            HAPPY -> (if (t.keyMinor) 0.6 else 0.0) + 0.4 * (1 - bright)
            MOODY -> (if (t.keyMinor) 0.0 else 0.6) + 0.4 * bright
            WORKOUT -> 0.6 * (1 - over(t.bpm, 105.0, 128.0)) + 0.4 * (1 - busy)
            else -> 0.0
        }
    }

    companion object {
        /** The moods offered before a set starts. */
        val MOODS = listOf(PLANNED, HAPPY, CHILL, FOCUS, ROMANTIC, MOODY, WORKOUT)
    }
}

/** How alike two songs sound, for a mix made around one of them. */
object Alike {
    /** 0 = the same sound; around 1 they have little in common. Rhythm, brightness, tempo (half and double count as equal) and loudness. */
    fun distance(a: TrackInfo, b: TrackInfo): Double {
        val va = a.features.vector()
        val vb = b.features.vector()
        val sound = sqrt(va.indices.sumOf { (va[it] - vb[it]) * (va[it] - vb[it]) })
        return sound * 0.6 + abs(TransitionPlanner.speedFor(a.bpm, b.bpm) - 1) * 2 + abs(a.loudnessDb - b.loudnessDb) / 30
    }

    /** Whether [t] belongs in a mix around [seed]: its genre unless it sounds nothing like it, or another genre that sounds much like it. */
    fun belongs(seed: TrackInfo, t: TrackInfo) = distance(seed, t) < if (t.genreFamily == seed.genreFamily) SAME_GENRE else OTHER_GENRE

    private const val SAME_GENRE = 1.3
    private const val OTHER_GENRE = 0.6
}

/** The tempos a set may use. At either end of the scale that side is open: 60 means 60 and slower. */
data class TempoRange(val min: Int = LOWEST, val max: Int = HIGHEST) {
    val isAny get() = min <= LOWEST && max >= HIGHEST

    fun has(bpm: Double) = (min <= LOWEST || bpm >= min - 0.5) && (max >= HIGHEST || bpm <= max + 0.5)

    val label get() = when {
        isAny -> "Any tempo"
        min <= LOWEST -> "Up to $max BPM"
        max >= HIGHEST -> "$min BPM and up"
        else -> "$min–$max BPM"
    }

    companion object {
        const val LOWEST = 60
        const val HIGHEST = 190
        val ANY = TempoRange()
    }
}

/**
 * Chooses what plays next. Each step should be a small move in tempo, genre, sound and
 * energy; across genres it prefers neighbouring families (house → techno, hip-hop → drum &
 * bass at half/double time) and stays in a genre while it still has good matches, so a mixed
 * library plays as a journey rather than a shuffle. The playlist's own order is ignored; the
 * opener is random and near-equal choices are broken at random, so every session differs.
 */
object SetPlanner {
    fun transitionCost(a: TrackInfo, b: TrackInfo): Double {
        // The tempos that actually meet: A near its end, B at its start. A song with a slow
        // intro and a fast drop is not a match for a fast track just because its drop is.
        val meetPct = abs(TransitionPlanner.speedFor(a.endBpm, b.startBpm) - 1) * 100
        val mainPct = abs(TransitionPlanner.speedFor(a.bpm, b.bpm) - 1) * 100
        val tempoPct = maxOf(meetPct, mainPct)
        val tempo = when {
            tempoPct <= 8 -> tempoPct
            // Reachable with a Loop & ramp: costly, but not ruled out.
            tempoPct <= TransitionPlanner.MAX_RAMP * 100 -> 8 + (tempoPct - 8) * 0.6
            else -> 8 + (TransitionPlanner.MAX_RAMP * 100 - 8) * 0.6 + (tempoPct - TransitionPlanner.MAX_RAMP * 100) * 3
        }
        val genre = when (Genres.distance(a.genreFamily, b.genreFamily)) {
            0 -> (1 - Genres.similarity(a.genre, b.genre)) * 3
            1 -> 6.0
            else -> 14.0
        }
        val va = a.features.vector()
        val vb = b.features.vector()
        val sound = sqrt(va.indices.sumOf { (va[it] - vb[it]) * (va[it] - vb[it]) }) * 4
        // Bass weight on its own: a heavy track into a light one feels like the floor dropped out.
        val bass = abs(a.features.lowRatio - b.features.lowRatio) * 20
        val dE = b.loudnessDb - a.loudnessDb
        // Building energy is fine; dropping it suddenly kills a dance floor.
        val energy = if (dE >= 0) dE * 0.3 else -dE * 0.6
        // Harmonic mixing: keys that sit together on the Camelot wheel (songs play in their own keys).
        // Stepping up the wheel into a track that's at least as big lifts the floor, so it's
        // sought out: one step costs less than staying put, two steps (played as a cut) are fine.
        val fits = TransitionPlanner.keysFit(a, 0, b)
        val key = when (TransitionPlanner.keyLift(a, 0, b)) {
            1 -> -0.6
            2 -> 0.6
            else -> if (fits) 0.0 else 2.5
        }
        // A doubted tempo may be far off what it reads (Starboy read 124, plays at 93): a poor
        // tempo match, picked only when nothing better fits.
        val unsure = if (a.tempoUnsure || b.tempoUnsure) UNSURE_TEMPO else 0.0
        return tempo + genre + sound + bass + energy + key + unsure
    }

    private const val UNSURE_TEMPO = 6.0

    /**
     * Any of the set's quieter tracks can open it (with a [shape]: its lowest-energy third), so
     * the same playlist takes a different route every time but never peaks in the first song.
     */
    fun opener(tracks: List<TrackInfo>, random: Random = Random.Default, shape: SetShape? = null, energy: SetEnergy = SetEnergy.PLANNED): TrackInfo =
        openers(tracks, shape, energy).random(random)

    /** The songs a set may open with: the calmest third when the set has an arc (with a mood, the third that suits it best), else any. */
    fun openers(tracks: List<TrackInfo>, shape: SetShape? = null, energy: SetEnergy = SetEnergy.PLANNED): List<TrackInfo> {
        if (shape == null) return tracks
        val mood = energy.takeIf { it in SetEnergy.MOODS }?.level
        return tracks.sortedBy { if (mood == null) shape.energyOf(it) else abs(shape.energyOf(it) - mood) + energy.mismatch(it) }.take(maxOf(1, tracks.size / 3))
    }

    /**
     * The next track from [remaining] after [current]. With [random], picks among the tracks
     * that are nearly as good a match as the best one (within [VARIETY_MARGIN]), so sets vary
     * without taking a worse transition; without it, always the best.
     */
    fun pickNext(
        current: TrackInfo,
        remaining: List<TrackInfo>,
        random: Random? = null,
        /** Timed words per track: a song that can answer a word of [current] is a better next pick. */
        lyrics: (TrackInfo) -> TimedLyrics? = { null },
        /** The set's arc, and how far through the set the next track plays (0..1). */
        shape: SetShape? = null,
        progress: Double = 0.0,
        /** The local hour (0..23) the set is playing at, for the arc; -1 = ignore the clock. */
        hour: Int = -1,
        /** Songs the listener just skipped in a row: the floor wants something else, so steer away. */
        avoid: List<TrackInfo> = emptyList(),
        /** The energy asked for: the arc, or a level the listener chose in Change the vibe. */
        energy: SetEnergy = SetEnergy.PLANNED,
        /** How much the listener likes a song, -1..1 (see [LearnedTaste]). */
        liking: (TrackInfo) -> Double = { 0.0 },
    ): TrackInfo? {
        if (remaining.isEmpty()) return null
        val mine = lyrics(current)
        val target = shape?.let { SetShape.target(progress, hour, energy) }
        val pull = if (energy == SetEnergy.PLANNED) SHAPE_WEIGHT else CHOSEN_ENERGY_WEIGHT
        val keepsFinale = energy == SetEnergy.PLANNED || energy == SetEnergy.BANGERS
        val away = changeOfCourse(avoid, shape)
        val plain = remaining.associateWith {
            transitionCost(current, it) +
                (if (shape != null && target != null) pull * abs(shape.energyOf(it) - target) else 0.0) +
                (if (shape != null && keepsFinale && shape.heldForFinale(it, progress)) FINALE_HOLD else 0.0) +
                MOOD_WEIGHT * energy.mismatch(it) -
                TASTE_WEIGHT * liking(it) +
                away(it)
        }
        // Looking for shared words is slow, so the likeliest songs go first and the search ends at the
        // first song that couldn't be chosen even if it finished a whole phrase.
        val costs = mutableMapOf<TrackInfo, Double>()
        var best = Double.POSITIVE_INFINITY
        for ((track, cost) in plain.entries.sortedBy { it.value }) {
            if (cost - PHRASE_LINK_BONUS > best + VARIETY_MARGIN) break
            val bonus = if (mine != null && wordFriendly(current, track)) wordBonus(WordPlay.sharedWords(mine, current.beatSec, lyrics(track), track.durationSec)) else 0.0
            costs[track] = cost - bonus
            best = minOf(best, cost - bonus)
        }
        if (random == null) return costs.minBy { it.value }.key
        return costs.filterValues { it <= best + VARIETY_MARGIN }.keys.random(random)
    }

    private const val VARIETY_MARGIN = 1.0

    /** How hard the set's arc pulls: a track a whole energy range off target costs about a key clash. */
    private const val SHAPE_WEIGHT = 3.0

    /** An energy the listener asked for pulls harder than the set's own arc. */
    private const val CHOSEN_ENERGY_WEIGHT = 6.0

    /** What a song that is all wrong for the mood costs: more than a key clash, less than a bad tempo jump. */
    private const val MOOD_WEIGHT = 6.0

    /** What the listener's taste is worth: enough to decide between songs that both fit, never a clash. */
    private const val TASTE_WEIGHT = 2.5

    /** Fewer songs than this left to pick from isn't a vibe worth changing to. */
    const val MIN_VIBE_SONGS = 3

    /** What it costs to play a finale track early: more than any ordinary mismatch. */
    private const val FINALE_HOLD = 4.0

    /** Skips in a row that mean the floor isn't having it. */
    const val SKIPS_TO_CHANGE = 3

    /**
     * After [SKIPS_TO_CHANGE] skips in a row, a cost for more of the same (the skipped songs'
     * genre, and their energy as ranked by [shape], or their loudness in a set without one), and
     * the usual pull to stay in a genre is relaxed: staying is what wasn't working.
     */
    private fun changeOfCourse(avoid: List<TrackInfo>, shape: SetShape?): (TrackInfo) -> Double {
        if (avoid.size < SKIPS_TO_CHANGE) return { 0.0 }
        val family = avoid.groupingBy { it.genreFamily }.eachCount().maxBy { it.value }.key
        val sameEnergy: (TrackInfo) -> Double = if (shape != null) {
            val e = avoid.map { shape.energyOf(it) }.average();
            { t -> maxOf(0.0, 1 - abs(shape.energyOf(t) - e) / 0.3) }
        } else {
            val db = avoid.map { it.loudnessDb }.average();
            { t -> maxOf(0.0, 1 - abs(t.loudnessDb - db) / 3.0) }
        }
        return { t -> (if (t.genreFamily == family) CHANGE_GENRE else -LEAVE_GENRE) + CHANGE_ENERGY * sameEnergy(t) }
    }

    private const val CHANGE_GENRE = 2.5
    private const val CHANGE_ENERGY = 3.0

    /** Taken off a genre change after the skips (a neighbouring genre normally costs 6). */
    private const val LEAVE_GENRE = 4.0

    /**
     * How much a shared word makes up for. The word comes first: it outweighs a tempo or groove
     * mismatch (the word-play mix bridges those), but only between songs that belong together.
     */
    private const val WORD_LINK_BONUS = 5.0

    /** A whole phrase to finish is rarer than a word, and worth more. */
    private const val PHRASE_LINK_BONUS = 8.0

    private fun wordBonus(shared: Int) = if (shared == 0) 0.0 else if (shared == 1) WORD_LINK_BONUS else PHRASE_LINK_BONUS

    /** The same or a neighbouring genre, and no big drop in loudness: a word never pulls in a stranger. */
    private fun wordFriendly(a: TrackInfo, b: TrackInfo) =
        Genres.distance(a.genreFamily, b.genreFamily) <= 1 && b.loudnessDb >= a.loudnessDb - 3.0

    /** The order the queue would play in from here, for display. */
    /**
     * The order the queue would play in from here, for display: with the set's [shape], the same
     * arc and finale hold as the real picks. [atIndex] is [current]'s place in a set of [setSize].
     */
    fun upcoming(
        current: TrackInfo,
        remaining: List<TrackInfo>,
        shape: SetShape? = null,
        atIndex: Int = 0,
        setSize: Int = 0,
        hour: Int = -1,
        energy: SetEnergy = SetEnergy.PLANNED,
        liking: (TrackInfo) -> Double = { 0.0 },
    ): List<TrackInfo> {
        val left = remaining.toMutableList()
        val result = mutableListOf<TrackInfo>()
        var at = current
        while (left.isNotEmpty()) {
            val progress = (atIndex + result.size + 1).toDouble() / maxOf(1, setSize - 1)
            val next = pickNext(at, left, shape = shape, progress = progress, hour = hour, energy = energy, liking = liking)!!
            left.remove(next)
            result += next
            at = next
        }
        return result
    }

    /** A whole set in advance: greedy from the first track, then 2-opt to remove bad steps. */
    fun order(tracks: List<TrackInfo>): List<TrackInfo> {
        if (tracks.size <= 2) return tracks
        return twoOpt((listOf(tracks.first()) + upcoming(tracks.first(), tracks.drop(1))).toMutableList())
    }

    private fun twoOpt(route: MutableList<TrackInfo>): List<TrackInfo> {
        fun cost(r: List<TrackInfo>) = r.zipWithNext { x, y -> transitionCost(x, y) }.sum()
        var best = cost(route)
        var improved = true
        var passes = 0
        while (improved && passes++ < 20) {
            improved = false
            for (i in 1 until route.size - 1) {
                for (j in i + 1 until route.size) {
                    val candidate = route.subList(0, i) + route.subList(i, j + 1).reversed() + route.subList(j + 1, route.size)
                    val c = cost(candidate)
                    if (c < best - 1e-9) {
                        best = c
                        route.clear()
                        route.addAll(candidate)
                        improved = true
                    }
                }
            }
        }
        return route
    }
}

/**
 * The arc of a set, the way a DJ builds a night: a calm opening that lets people arrive, a build,
 * the peak through the middle-to-late part, a release that gives the floor room to breathe, and a
 * big finale. Each track's energy (loudness, tempo, how busy and bright it is) is ranked against
 * the rest of the set, 0 = its calmest track, 1 = its biggest, so the arc fits any crate.
 */
class SetShape(tracks: List<TrackInfo>) {
    private val energy: Map<String, Double> = rank(tracks)

    /** 0..1 within the set; a track the set didn't start with sits in the middle. */
    fun energyOf(t: TrackInfo): Double = energy[t.uri] ?: 0.5

    /**
     * The set's biggest tracks (its top tenth), held back for the finale: a DJ keeps a record in
     * the bag for the close instead of spending everything at the peak.
     */
    private val finale: Set<String> = energy.entries.sortedByDescending { it.value }
        .take(maxOf(1, (energy.size + 9) / 10)).mapTo(HashSet()) { it.key }

    fun heldForFinale(t: TrackInfo, progress: Double) = progress < FINALE_FROM && t.uri in finale

    /** One of the set's big songs: its top two-fifths by energy. */
    fun isBanger(t: TrackInfo) = energyOf(t) >= BANGER_FROM

    companion object {
        /** Sets shorter than this have no room for an arc. */
        const val MIN_TRACKS = 6

        /** Where the finale starts, as a share of the set. */
        const val FINALE_FROM = 0.9

        private const val BANGER_FROM = 0.6

        /** Only the big songs of [tracks]; a set too short to rank stays whole. */
        fun bangersOf(tracks: List<TrackInfo>): List<TrackInfo> =
            forSet(tracks)?.let { shape -> tracks.filter(shape::isBanger) } ?: tracks

        fun forSet(tracks: List<TrackInfo>): SetShape? = if (tracks.size >= MIN_TRACKS) SetShape(tracks) else null

        /**
         * The energy the set wants [progress] of the way through (0..1), at the local [hour]
         * (-1 = any time): the same crowd wants a gentler peak at 8 pm than at 1 am, and less
         * again once it's nearly morning.
         */
        fun target(progress: Double, hour: Int = -1, energy: SetEnergy = SetEnergy.PLANNED): Double {
            energy.level?.let { return it }
            val p = progress.coerceIn(0.0, 1.0)
            val arc = when {
                p < 0.2 -> 0.25 // opening: let the room arrive
                p < 0.5 -> 0.3 + (p - 0.2) / 0.3 * 0.5 // build
                p < 0.75 -> 0.9 // peak
                p < 0.9 -> 0.55 // release
                else -> 0.85 // finale
            }
            return when (hour) {
                in 18..21 -> minOf(arc, 0.7) // early evening: people are still arriving
                in 3..5 -> arc * 0.8 // the small hours: winding down
                else -> arc
            }
        }

        private fun rank(tracks: List<TrackInfo>): Map<String, Double> {
            if (tracks.isEmpty()) return emptyMap()
            fun z(values: List<Double>): List<Double> {
                val mean = values.average()
                val sd = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size).takeIf { it > 1e-9 } ?: 1.0
                return values.map { (it - mean) / sd }
            }
            val loud = z(tracks.map { it.loudnessDb })
            val tempo = z(tracks.map { it.bpm })
            val busy = z(tracks.map { it.features.onsetRate })
            val bright = z(tracks.map { it.features.centroidHz })
            val raw = tracks.indices.map { loud[it] + 0.7 * tempo[it] + 0.7 * busy[it] + 0.3 * bright[it] }
            val order = raw.indices.sortedBy { raw[it] }
            val result = HashMap<String, Double>()
            order.forEachIndexed { rank, i -> result[tracks[i].uri] = if (tracks.size == 1) 0.5 else rank.toDouble() / (tracks.size - 1) }
            return result
        }
    }
}
