# Offline Music

A music player for Android that plays the files on your phone. No account, no ads, no internet access.

**[Download the app](https://github.com/TFrogVFX/offline-music/releases/latest/download/Offline-Music.apk)** (Android 10 or newer). Open the file on your phone and allow the installation.

![Song list, player, playlist and the player in light](docs/screens.png)

## What it does

- Finds the music on your phone on its own: MP3, M4A, FLAC, OGG, WAV
- Songs, playlists, albums, artists, search
- Plays in the background and with the screen off. Works with the lock screen, headphones and Bluetooth
- The player takes the colour of the cover. You scrub in the song's real waveform
- Queue you can sort by hand, shuffle, repeat, sleep timer
- Favorites, also from the lock screen
- Dark and light, player colour from the cover or your own

## Adding music

Copy files to the `Music` folder of your phone, share them to the app, or use **Settings, Add files**. They show up on their own. Files without tags that are named `Artist - Title.mp3` are shown correctly.

Voice messages, ringtones and files under 30 seconds are hidden. You can change that in the settings.

## Private

The app doesn't have the internet permission, so it can't load or send anything. Favorites and playlists are stored on the phone only. **Settings, Backup** saves them as a small file.

## For developers

Kotlin, Jetpack Compose and Media3. GitHub builds the app on every push and uses it on an emulated phone (`tools/phone_test.py`). To build it yourself:

```
./gradlew assembleRelease
```

A new version: raise `versionCode` and `versionName` in `app/build.gradle.kts`, change `docs/release-notes.md` and push. When the phone test is green, push a tag like `v1.1.0`. The release with the APK is made on its own.

### Signing

Android only installs an update that is signed with the same key. Without a private key the builds use `public.keystore` from this repository. That's fine for yourself, but anyone could sign a fake update with it. Before many people use the app, make a private key

```
keytool -genkeypair -keystore private.keystore -alias offline-music -keyalg RSA -keysize 2048 -validity 20000
```

and store it in the repository's secrets: `SIGNING_KEY` (the file as Base64) and `SIGNING_PASSWORD`. Keep the file safe and never commit it. Whoever has the old version has to uninstall it once, so save a backup in the app first.

Icons: Material Symbols by Google (Apache 2.0). Font: Archivo by Omnibus-Type (OFL).
