package com.autodj.dj

import com.autodj.model.TrackInfo

/** Working out a set's order once the listener has changed it by hand. */
internal object SetOrder {
    /**
     * The songs to come, in the listener's order [asked]: each once, as the set already knows it ([known]),
     * without those in [heard]. [locked], the song the mix under way leads to, stays first.
     */
    fun arranged(asked: List<TrackInfo>, known: Collection<TrackInfo>, heard: Set<String>, locked: TrackInfo?): List<TrackInfo> {
        val by = known.associateBy { it.uri }
        return (listOfNotNull(locked) + asked.filter { it.uri !in heard || it.uri in by }.map { by[it.uri] ?: it }).distinctBy { it.uri }
    }

    /** [mine], the listener's order, with the songs only [built] has after it, but none they [removed]. */
    fun joined(mine: List<TrackInfo>, built: List<TrackInfo>, heard: Set<String>, removed: Set<String>): List<TrackInfo> =
        (mine + built).filter { it.uri !in heard && it.uri !in removed }.distinctBy { it.uri }

    /**
     * The songs [coming], turned towards the ones the listener added ([seeds], in that order): the first stays,
     * the seeds follow it, then what goes with one of them, [more] from elsewhere included, in the order [plan]
     * makes from the last seed, and then the others as they were.
     */
    fun towards(coming: List<TrackInfo>, seeds: List<TrackInfo>, more: List<TrackInfo>, plan: (TrackInfo, List<TrackInfo>) -> List<TrackInfo>): List<TrackInfo> {
        val own = seeds.mapTo(HashSet()) { it.uri }
        val first = coming.firstOrNull()?.takeIf { it.uri !in own }
        val (near, others) = coming.filter { it != first && it.uri !in own }.partition { goesWith(seeds, it) }
        val songs = (near + more).filter { it.uri !in own && it.uri != first?.uri }.distinctBy { it.uri }
        return listOfNotNull(first) + seeds + plan(seeds.last(), songs) + others
    }

    /**
     * A set started over from [seed]: the [most] of [songs] that go with it best, in the order [plan] makes. With fewer
     * than [enough] of those, the others follow, the most alike first, so the music doesn't run out.
     */
    fun around(seed: TrackInfo, songs: List<TrackInfo>, most: Int, enough: Int, plan: (TrackInfo, List<TrackInfo>) -> List<TrackInfo>): List<TrackInfo> {
        val (like, others) = songs.filter { it.uri != seed.uri }.sortedBy { Alike.distance(seed, it) }.partition { Alike.belongs(seed, it) }
        val order = plan(seed, like.take(most))
        return if (order.size >= enough) order else order + others.take(most - order.size)
    }

    /** [coming] with [t] after the last song that goes with [seeds] like it, or after the first when none does. */
    fun placed(coming: List<TrackInfo>, t: TrackInfo, seeds: List<TrackInfo>): List<TrackInfo> {
        val at = coming.indexOfLast { it in seeds || goesWith(seeds, it) }.coerceAtLeast(0) + 1
        return coming.toMutableList().apply { add(at.coerceAtMost(size), t) }
    }

    private fun goesWith(seeds: List<TrackInfo>, t: TrackInfo) = seeds.any { Alike.belongs(it, t) }

    /** This list with the song at [uri] moved to [to]. */
    fun List<TrackInfo>.moved(uri: String, to: Int): List<TrackInfo> {
        val song = firstOrNull { it.uri == uri } ?: return this
        return (this - song).toMutableList().apply { add(to.coerceIn(0, size), song) }
    }
}
