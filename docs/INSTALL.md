# Installing BPM.ai

BPM.ai isn't on the Play Store yet, so you install it from an APK on the
[**Releases**](https://github.com/handikits/BPM.ai/releases/latest) page. It needs **Android 8.0 or newer**. Casting the mix to a Chromecast needs Android 10+, and
YouTube Music streaming needs Android 13+.

- [Phone or tablet](#phone-or-tablet)
- [First launch](#first-launch)
- [Updating](#updating)
- [Troubleshooting](#troubleshooting)

---

## Phone or tablet

1. On your phone, open the [latest release](https://github.com/handikits/BPM.ai/releases/latest) and tap **BPM.ai-vX.Y.Z.apk** under *Assets* to download it.
2. Open the downloaded file from your browser's downloads or the **Files** app.
3. If Android says it can't install apps from this source, tap **Settings**, turn on **Allow from this source**, and go back.
4. Tap **Install**, then **Open**.

> [!NOTE]
> Google Play Protect may warn that it doesn't recognise the app. That's because BPM.ai isn't installed from the Play Store. Tap **More details › Install anyway**. The full source is in this repository if you'd like to check it, or [build it yourself](../README.md#build-it-yourself).

---

## First launch

A short guided tour shows you around. Then add some music:

On the **Music** tab, add a folder from your phone, open **Stream** for YT Music, or paste a YT Music, Spotify, Apple Music, Audius, Jamendo, Internet Archive or M3U link.

BPM.ai analyses every track on the device first (tempo, key, phrases, drops). The count at the top shows how many are still analysing, and genre crates fill in as it goes. Pick a crate and the set starts.

Permissions BPM.ai may ask for:

| Permission | Why |
|---|---|
| Music and audio / storage | to find the songs in the folders you choose |
| Notifications | media controls while the set plays in the background |
| Screen capture and microphone | only when you stream the mix to a Chromecast: Android captures the app's own sound through this; nothing is recorded from the mic |
| Install unknown apps | only when you install an update from inside the app |

## Updating

BPM.ai checks GitHub once a day. When a new version is out you'll see a banner; open **Settings › Updates**, read what's new and tap **Install**. Android asks once to let BPM.ai install apps.

You can also update by hand: install the newer APK over the old one, the same way as above. Your library, crates and settings are kept.

## Troubleshooting

**"App not installed" or "package conflicts with an existing package"**
You have a copy signed with a different key, for example one you built yourself. Uninstall it first, then install the release APK. This also clears your library.

**"There was a problem parsing the package"**
The download didn't finish, or the device is older than Android 8.0. Download it again.

**Songs stay on "analysing" for a long time**
Analysis runs on the device, so a big library can take a while the first time. You can start a set from a crate as soon as it has songs; new tracks join the set as they finish.

**YT Music doesn't work**
It needs Android 13+ and an internet connection. YouTube support uses unofficial interfaces and can break when YouTube changes things; look for a newer release, or [open an issue](https://github.com/handikits/BPM.ai/issues).

Still stuck? [Open an issue](https://github.com/handikits/BPM.ai/issues) with your device, Android version and BPM.ai version (shown in **Settings**).
