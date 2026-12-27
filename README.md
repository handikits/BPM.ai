<div align="center">

<img src="Logo.png" alt="BPM.ai app icon" width="140" />

# BPM.ai

### Your AI DJ for every party

A free Android app that mixes your music by itself, on the beat, from the first song to the last.

**[Install](docs/INSTALL.md)** · **[How it works](docs/HOW_IT_WORKS.md)** · **[Report a problem](https://github.com/handikits/BPM.ai/issues)**

**BPM.ai by [Handikits](https://handikits.com/)**

*A modified version of [FireTheDJ](https://github.com/suryablaze02-byte/FireTheDJ) by Surya Vardhan*

</div>

<p align="center">
<img src="screenshots/bpm/mix.png" width="23%" alt="The Mix tab: a House set ready to start" />
<img src="screenshots/bpm/now-playing.png" width="23%" alt="Now Playing, with the next mix shown below the controls" />
<img src="screenshots/bpm/vibe.png" width="23%" alt="Changing the mood and tempo of the set" />
<img src="screenshots/bpm/genre.png" width="23%" alt="Changing the language and genre of the songs coming up" />
</p>

## What it does

BPM.ai listens to each song and works out its tempo, beats, key and structure. Then it picks what
comes next, finds the right moment to leave one song, and brings in the other with real DJ moves:
bass swaps, echo-outs, filter sweeps, loop rolls and more.

You can let it run, or step in whenever you like.

- **Mix from anything.** Songs on your phone, YouTube Music, or Spotify and Apple Music playlist links (played from YouTube).
- **Start from one song.** Pick a song and similar ones follow, new to you or only from your own library.
- **Set the mood.** Choose the mood, tempo range, genre and language, such as Bollywood, Punjabi or house.
- **Two styles.** Smooth for clean blends, Trickster for tricks all through the set.
- **Watch it.** Full-screen visualizers, a two-deck view and casting to a TV.

## What this version adds

These are the main changes made to FireTheDJ in this version:

- **The DJ desk:** set the tempo, tempo push, next song and next mix type by hand.
- **Coming up:** reorder, add or remove songs, change their genre or language, and see why each was picked ("same tempo, same key").
- **Moods and a BPM range** for the whole set, beyond party music.
- **Mix from a song** and **Discover**, for songs like the one playing.
- **Your taste:** it learns from what you like, skip and ask for. Connecting Spotify is optional.
- **Short, Normal or Long mixes**, with blends of 20 to 40 seconds on Long.
- **Sleep timer.**
- **Sync through Google Drive:** settings, likes, playlists and songs played, across your devices.
- **Android Auto**, and support for equalizer apps.
- **Steadier background playback.**

The separate Android TV app isn't part of this version.

## Install

Download the latest APK from [Releases](https://github.com/handikits/BPM.ai/releases/latest)
and open it on your phone. The [install guide](docs/INSTALL.md) has each step.

You need Android 8.0 or newer. Streaming from YouTube Music needs Android 13 or newer.
It installs next to the original FireTheDJ and doesn't replace it.

## Build it yourself

You need JDK 17 and the Android SDK.

```bash
git clone https://github.com/handikits/BPM.ai.git
cd BPM.ai
./gradlew testPhoneFullDebugUnitTest assemblePhoneFullDebug
```

The APK ends up in `app/build/outputs/apk/phoneFull/debug/`. To sign release builds with your own
key, see [Signing release builds](docs/RELEASE_SIGNING.md).

The `desktop` folder holds the original project's Windows app. It hasn't been updated for BPM.ai.

## Credits

BPM.ai exists because of **[FireTheDJ](https://github.com/suryablaze02-byte/FireTheDJ)**, created by
**Surya Vardhan** ([@suryablaze02-byte](https://github.com/suryablaze02-byte)). The mixing engine, the
song analysis, the visualizers and most of the design are Surya's work. If you like this app, please
visit the original project and give it a star.

BPM.ai is a separate, modified version by [Handikits](https://handikits.com/), changed since December 2026. Please report problems
with it [here](https://github.com/handikits/BPM.ai/issues), not to the original project.

Also with thanks to [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor),
[SponsorBlock](https://sponsor.ajay.app), and the [freesound.org](https://freesound.org) artists listed in
[Sound credits](docs/SOUND_CREDITS.md).

## License

[GNU GPL v3](LICENSE), the same as the original. You may use, change and share the app. If you share it,
or your own version of it, you must keep it under the same license, make its source code available and
keep the credits.

BPM.ai is an independent project. It is not affiliated with YouTube, Google, Spotify or Apple. Please
respect copyright law and the terms of the services you stream from.
