# Yogi Dhun

*Dhun (धुन) = tune.* A small, offline music player for the songs and bhajans saved on the phone.
Big text, big buttons, no accounts, no ads, no internet permission at all.

## What it does

- **Songs** – every song on the phone, A to Z, with a search box (song or singer).
- **Folders** – the same songs grouped by the folder they are in (Bhajan, Lok Dohori, WhatsApp Audio …).
- **★ Favourites** – tap the star beside a song to keep it on its own list.
- **Big player** at the bottom: previous, play / pause, next, and a bar to jump inside the song.
- **Shuffle** and **Repeat** (All / One / Off).
- **Sleep timer** – stop the music after 10 to 90 minutes, for listening in bed.
- Keeps playing with the screen off. Controls on the lock screen, in the notification, and from
  headset / Bluetooth buttons.
- Pauses by itself when headphones are pulled out or a phone call comes in, and continues after the call.
- Remembers the last song and where you stopped.

## What it does not do

- No streaming and no downloading. It only plays files already on the phone.
- No playlists (favourites only), no equaliser, no album art, no lyrics.

## Permissions

| Permission | Why |
| --- | --- |
| Music and audio (Storage on older phones) | to find the songs |
| Notifications | the play / pause controls while the screen is off |
| Foreground service, wake lock | to keep playing in the background |

There is **no INTERNET permission**, so nothing can leave the phone.

## Install

Download `YogiDhun.apk` from the [latest release](../../releases/latest), or install it from Yogi Store.
To add songs, copy MP3 files into the phone's `Music` folder.

## Build

Pushing to `main` builds a signed, shrunk release APK with GitHub Actions and publishes it as
release `v<run number>`.

```
gradle wrapper
./gradlew assembleRelease
```

Kotlin, views built in code (no XML layouts), minSdk 21, target 34.
Icons are drawn by `make_icons.py` (needs Pillow).

## Code

| File | What |
| --- | --- |
| `Library.kt` | reads the phone's music index (MediaStore) |
| `PlayerService.kt` | background playback, notification, lock screen and headset controls, sleep timer |
| `MainActivity.kt` | the lists, search, favourites and the bottom player |
| `Ui.kt` | colours, small view helpers, the drawn round buttons |
