package com.autodj.dj

import android.content.Context

/** How long mixes take, as the listener likes them. The quick cuts are as short in each: that is what they are. */
enum class MixLength(val label: String, val about: String) {
    SHORT("Short", "Quick changes: the songs overlap for about 8 to 16 seconds."),
    NORMAL("Normal", "The DJ's own lengths: what suits the genre, with effects of a few seconds."),
    LONG("Long", "Most songs play together for 20 to 40 seconds (house and techno for a minute or more), and echo, reverb and filters build up slowly. Fewer quick cuts. When beats don't match it's 15 to 20 seconds, so they don't clash.");

    companion object {
        const val KEY = "mix_length"

        fun saved(context: Context) = context.getSharedPreferences("library", 0).getString(KEY, null).let { s -> entries.firstOrNull { it.name == s } } ?: LONG

        fun save(context: Context, length: MixLength) = context.getSharedPreferences("library", 0).edit().putString(KEY, length.name).apply()
    }
}

/** What a [MixLength] comes to in bars, for an outgoing song with bars of [barSec]. */
internal class MixTiming(val length: MixLength, private val barSec: Double) {
    val long get() = length == MixLength.LONG

    /** A long overlap: whole phrases or half ones, 20 to 40 seconds of them. */
    val overlapBars = listOf(16, 12).firstOrNull { it * barSec <= MOST_SEC } ?: 8

    /** Two beats that can't be locked drift apart the longer they are heard together. */
    val looseBars = if (!long) 4 else if (8 * barSec <= MOST_LOOSE_SEC) 8 else 6

    /** How long an effect builds before the new song comes in. */
    val buildBars = if (!long) 2 else if (8 * barSec <= MOST_BUILD_SEC) 8 else 4

    val rampBars = if (long && 8 * barSec <= MOST_BUILD_SEC) 8 else 4

    /** Bars of overlap to try for a cut: an echo-out and a reverb wash become blends under their effect. */
    fun cutOverlaps(recipe: Recipe, beatmatched: Boolean): List<Int> =
        if (long && beatmatched && recipe in SOAKED) listOf(overlapBars, 8, 0).distinct() else listOf(0)

    /** Bars of A a cut needs before B comes in, with [mix] bars of overlap after that. */
    fun preBars(recipe: Recipe, mix: Int): Int = when {
        recipe == Recipe.LOOP_RAMP -> rampBars
        !long -> recipe.preBars
        recipe in SOAKED -> if (mix > 0) SOAK_LEAD_BARS else buildBars
        recipe == Recipe.GATE_BUILD -> buildBars
        recipe == Recipe.DROP_SWAP -> 4
        else -> recipe.preBars
    }

    /** And after. */
    fun tailBars(recipe: Recipe, mix: Int): Int = if (!long) recipe.tailBars else maxOf(recipe.tailBars, mix + 2)

    /** What a mix of [mix] bars loses for being over sooner than a long one should be. */
    fun shortfall(recipe: Recipe, mix: Int, beatmatched: Boolean): Double = when {
        !long || !beatmatched -> 0.0
        recipe.cut && recipe !in SOAKED -> 0.0
        mix * barSec < LEAST_SEC -> SHORT_COST
        else -> 0.0
    }

    companion object {
        private const val SHORT_COST = 4.5
        private const val LEAST_SEC = 20.0
        private const val MOST_SEC = 40.0
        private const val MOST_LOOSE_SEC = 22.0
        private const val MOST_BUILD_SEC = 20.0

        /** The effect is already heard this long before B comes in under it. */
        const val SOAK_LEAD_BARS = 4
        val SOAKED = setOf(Recipe.ECHO_OUT, Recipe.REVERB_WASH)

        /** Over in a moment, whatever the length: Long plays fewer of them. */
        val QUICK = setOf(
            Recipe.HARD_CUT, Recipe.BACKSPIN_DROP, Recipe.SCRATCH_CUT, Recipe.BRAKE_STOP, Recipe.POWER_CUT, Recipe.DRUM_FILL_CUT, Recipe.DROP_SWAP,
        )
    }
}
