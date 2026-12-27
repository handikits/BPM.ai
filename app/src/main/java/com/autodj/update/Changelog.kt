package com.autodj.update

/**
 * What changed in each version, newest first, shipped inside the app so "What's new" shows
 * the installed version's changes offline and straight after an update. The same items go
 * in that version's GitHub release notes; add a [Version] here with every release.
 */
object Changelog {
    class Change(val title: String, val detail: String)

    class Section(val title: String, val changes: List<Change>)

    class Version(val version: String, val summary: String, val sections: List<Section>)

    val versions = listOf(
        Version(
            "3.5.3",
            "Updates from inside the app. No Google sign-in any more. See why each song was picked. Longer mixes and a sleep timer. Sync your devices through Google Drive, and arrange and change the set as it plays.",
            listOf(
                Section(
                    "New",
                    listOf(
                        Change("Check for updates", "At the top of Settings: see whether a newer BPM.ai is out, and install it from there. It also looks once a day by itself."),
                        Change("Why this song", "In Coming up, next to Genre: how the next song fits the one playing, such as same tempo, same key, Hindi. Each song in the list says so too."),
                        Change("Sleep timer", "Tap the moon on Now Playing: the music fades out and pauses after 5 minutes to 2 hours, or after this song."),
                        Change("Short, normal or long mixes", "In Settings and on the DJ desk. Long lets songs play together for 20 to 40 seconds, with slower echo, reverb and filter builds."),
                        Change("Sync with Google Drive", "In Settings: your settings, likes, playlists and songs played, the same on every device, and back on a new one."),
                        Change("Search on the Music tab", "Find a song by title, artist, genre, language or BPM. With a source picked, it looks through that source's songs."),
                        Change("Arrange what's coming up", "Drag a song by its lines to move it, tap × to take it out, or + to add more. On a phone, open Up next."),
                        Change("Bollywood, Punjabi, house…", "Tap Genre over what's coming up, and pick genres and languages: the songs after this one change to them."),
                        Change("Songs to check", "In Settings: how many songs a change of genre listens to, and so how much data it uses. Low by itself on mobile data."),
                        Change("Reset", "Starts what's coming up over from the song playing, with songs like it."),
                        Change("Adding a song turns the set", "Songs like the one you add follow it. Switch it off on the Add songs page to add only the song."),
                        Change("Like and dislike sideways", "Both are next to the record on the two-deck screen."),
                    ),
                ),
                Section(
                    "Changed",
                    listOf(
                        Change("No Google sign-in", "Your YouTube is gone from Stream. Searching, playlists and links from YouTube Music work as before, without an account."),
                    ),
                ),
            ),
        ),
        Version(
            "3.0.0",
            "A new name, mixes from any song of your library, and a list of what's coming that scrolls.",
            listOf(
                Section(
                    "New",
                    listOf(
                        Change("A new name and logo", "The app is now BPM.ai."),
                        Change("Mix from a song in your library", "On the Music tab, tap a song to start a mix from it, with new songs like it or only your own."),
                        Change("Coming up scrolls", "On a big screen the list shows every song waiting in the set. Tap one to play it next."),
                        Change("Your taste", "It learns from what you like, skip and ask for. Mix my taste, on the Mix tab, builds a set from it."),
                        Change("Search songs in Stream", "Not only playlists: find a song, then mix from it or save it."),
                        Change("The DJ desk", "Tempo, tempo push, the next song and the next mix, all by hand."),
                        Change("Equalizer apps", "They can find the player, and shape both decks alike."),
                    ),
                ),
                Section(
                    "Changed",
                    listOf(
                        Change("Keeps playing", "Lost connections, calls and a screen that's off no longer end a set."),
                        Change("A Vibe button", "On Now Playing, upright too."),
                        Change("No more recording", "Mixes saved before are still under Music."),
                    ),
                ),
            ),
        ),
    )

    /** The changes in [version] (the installed one by default), or null if it isn't listed. */
    fun of(version: String): Version? = versions.firstOrNull { it.version == version }
}
