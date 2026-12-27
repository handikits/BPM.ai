package com.autodj.ui

import com.autodj.analysis.AudioFeatures
import com.autodj.model.TrackInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchSongsTest {
    private fun song(title: String, artist: String, genre: String, bpm: Double, language: String? = null) = LibraryItem(
        uri = title, name = "$title.mp3", status = AnalysisStatus.READY, language = language,
        info = TrackInfo(
            uri = title, title = title, artist = artist, genre = genre, genreFamily = genre, genreConfidence = 0.9f, genreSource = "tag",
            durationSec = 200.0, bpm = bpm, downbeatSec = 0.0, phraseOffsetBars = 0, barEnergy = FloatArray(8), introEndBar = 1, outroStartBar = 7,
            dropBars = intArrayOf(), loudnessDb = -10.0, features = AudioFeatures(0.35, 2000.0, 0.95, 0.2, 1.6, 4.0, 0.2), vocalness = FloatArray(8),
            keyPc = 0, keyMinor = false, keyConfidence = 0f, hookBar = -1, tempoMap = FloatArray(0),
        ),
    )

    private val songs = listOf(
        song("Losing It", "FISHER", "Pop & Dance", 125.2),
        song("Atmosphere", "FISHER", "House", 126.0, "English"),
        song("Déjà Vu", "Beyoncé", "Pop & Dance", 104.8, "English"),
        LibraryItem("w", "Waiting Song.mp3", AnalysisStatus.QUEUED),
    )

    private fun found(query: String) = searchSongs(songs, query).map { it.uri }

    @Test
    fun aBlankSearchShowsEverySong() {
        assertEquals(songs, searchSongs(songs, "  "))
    }

    @Test
    fun findsByTitleArtistGenreAndLanguageWhateverTheCaseOrAccents() {
        assertEquals(listOf("Losing It"), found("losing"))
        assertEquals(listOf("Losing It", "Atmosphere"), found("Fisher "))
        assertEquals(listOf("Déjà Vu"), found("beyonce deja"))
        assertEquals(listOf("Atmosphere", "Déjà Vu"), found("english"))
        // Every word has to be there, in any order and any field.
        assertEquals(listOf("Atmosphere"), found("house fisher"))
        assertEquals(emptyList<String>(), found("fisher beyonce"))
    }

    @Test
    fun aNumberFindsTheTempoShown() {
        assertEquals(listOf("Losing It"), found("125"))
        assertEquals(listOf("Déjà Vu"), found("105"))
        assertEquals(emptyList<String>(), found("12"))
    }

    @Test
    fun songsStillWaitingAreFoundByFileName() {
        assertEquals(listOf("w"), found("waiting"))
    }
}
