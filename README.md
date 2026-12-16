# J2ME

A J2ME (Java 2 Micro Edition) runtime for Android. It translates feature phone `.jar` games and apps to DEX, so they run directly on Android's own runtime (ART), with no emulated phone or CPU.

Fork of [J2ME-Loader](https://github.com/nikita36078/J2ME-Loader) with a new Flutter interface.

<img src="screenshots/list.png" width="260" alt="Game list"> <img src="screenshots/grid.png" width="260" alt="Game grid"> <img src="screenshots/settings.png" width="260" alt="Per-game settings">

## What's different from J2ME-Loader
- **New interface:** the launcher, settings, profiles, backup and key mapping are rebuilt in Flutter, with light, dark and black themes.
- **Keyboard and gamepad:** move with the D-pad, type to search. On a gamepad, A confirms and Start is the left soft key.
- **Android-style installer:** open a JAR in [File Manager](https://github.com/aesophor/file-manager) and an install popup appears on top of it. From other apps, the JAR opens in J2ME, which asks before installing.
- **Custom fonts:** put `.ttf` or `.otf` files in the `fonts` folder and pick one per game.
- **Better shortcuts:** a game opened from the home screen starts on a plain black screen, and quitting it doesn't bring back another game.

2D and 3D games (including Mascot Capsule), the virtual keyboard and per-game settings work as in J2ME-Loader.

## How it works
1. **Rewrite:** on install, [ASM](https://asm.ow2.io) patches the JAR's Java bytecode where J2ME and Android differ, such as text encoding, timers and resource loading.
2. **Translate:** `dx` converts the patched classes to a DEX file, Android's bytecode format. This happens once per install.
3. **Run:** the DEX is loaded into a separate process and ART runs it like any Android code. The J2ME APIs it calls (`javax.microedition.*` and some phone makers' own) are implemented in this app on top of Android's graphics, sound, input and storage.

## Tips
- Game too slow? Turn off filtering.
- Image flickering? Turn on "Immediate processing mode".

## Build
Needs JDK 21, the Android SDK and NDK, and Flutter. Runs on Android 7.0+.

1. Run `git submodule update --init`.
2. Set `flutter.sdk=/path/to/flutter` in `local.properties`, or have `flutter` on your `PATH`.
3. Run `sh gradlew :app:assembleOpenDebug`.

The APK is written to `app/build/outputs/apk/open/debug/`.

## Credits
- [J2ME-Loader](https://github.com/nikita36078/J2ME-Loader) by Nikita Shakarun, based on [J2meLoader](https://github.com/NaikSoftware/J2meLoader)
- [JL-Mod](https://github.com/woesss/JL-Mod) by woesss: Mascot Capsule 3D, soundbanks and more

## License
Copyright 2017-2026 Nikita Shakarun. Licensed under the [Apache License 2.0](LICENSE).
