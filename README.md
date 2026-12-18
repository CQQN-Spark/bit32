# Bit32

Bit32 runs old 32-bit ARM Android games on phones that no longer support them.
Import an APK, tap it, play. It is a fork of the open-source
[Armbat](https://github.com/dima-xd/armbat) project, rebuilt for Android
13–17 and 64-bit-only devices with a larger, more practical launcher.

Plenty of current phones ship with only `arm64-v8a`: an `armeabi-v7a` or
`armeabi` APK refuses to install, and the Play Store says the game is not
compatible. Bit32 gives those archives somewhere to run inside a normal app.
No root is required, no repackaging is needed, and the original APK stays
unmodified.

## What is different in Bit32?

- **Batch APK import** — pick several APKs at once in the system file picker
  and import them with progress feedback.
- **Favourites, filters and sorting** — hold any game to star it, filter the
  library to favourites, 32-bit games or 64-bit-only apps, and sort by recent,
  name or most recently played.
- **Real 32-bit readiness checks** — every archive reports whether it carries
  `armeabi-v7a` / `armeabi` code, and 64-bit-only archives are clearly marked
  and blocked before launch.
- **Offline community compatibility notes** — 236 games from Armbat's public
  compatibility reports are bundled as an offline database with playable /
  boots / menus / in-game / no-run status and tester notes.
- **Per-game save backup and restore** — snapshot a game's `files`,
  `shared_prefs` and `databases` folders into `/sdcard/bit32/backups` as a zip,
  then restore any snapshot later. Restore validates every path against zip
  slip and limits writes to the game's own data folder.
- **In-app session log viewer** — open the current container log from Settings,
  refresh, copy it to the clipboard or share it without adb.
- **Play history** — each game shows how many times it has been launched and
  when it was last played.
- **Android 17 service callback fix** — host `ServiceConnection` callbacks are
  wrapped before being handed to the platform, so old Unity / Play Billing
  proxies keep working with Android 17's new three-argument callback overload
  (fixes `NoSuchMethodError: ...onServiceConnected(...IBinderSession)`).
- **Bit32 identity** — new package name `com.bit32`, new icon, mascot and
  storage root `/sdcard/bit32`. The upstream self-updater is disabled because
  this is an independent fork.
- Everything from Armbat still works: Dynarmic-based ARM32 translation, JNI,
  Dex and ART execution, sensors, audio, expansion files and per-app settings.

## Requirements

- Android 12 (API 31) or newer on `arm64-v8a`.
- A GPU driver with EGL and GLES 2.0 or newer.
- "All files access" permission so the library and saves can live in
  `/sdcard/bit32`.
- A 32-bit ARM APK: `armeabi-v7a` or the older `armeabi` (ARMv6). 64-bit-only
  APKs and Win32/PC programs are not supported.

## Download and install

Development builds are produced by GitHub Actions for every push to `master`.
Open the [Actions page](https://github.com/CQQN-Spark/bit32/actions), choose the
latest successful `build` run and download its APK artifact. Releases use the
same signing key so newer builds install over older ones.

The package name is `com.bit32` (debug builds use `com.bit32.debug`), so it can
be installed alongside upstream Armbat.

## Storage layout

Everything Bit32 owns lives in one shared folder:

```text
/sdcard/bit32/
  *.apk                              imported game archives
  android/data/<package>/            each game's files, shared_prefs, databases, cache
  android/obb/<package>/             expansion files
  backups/<package>-<timestamp>.zip  save snapshots created by Bit32
  logs/current.log                   native session log
  silence/<package>                  optional protection-SDK skip list
  app-libs/                          staged guest libraries
```

Deleting a game from the library removes its APK from `/sdcard/bit32/` but
leaves its saves, backups and expansion files in place.

## Save backup and restore

Open a game's settings (hold it in the launcher and choose **Settings**) and
find the **Save data** section:

- **Back up save data** zips the game's `files`, `shared_prefs` and `databases`
  folders into `/sdcard/bit32/backups/<package>-<timestamp>.zip`.
- **Restore a backup** lists snapshots newest first. Restoring overwrites files
  that are in the snapshot and leaves newer files the backup does not know
  about untouched.

The zip format and path validation have JVM unit tests in
`app/src/test/java/dev/armbat/GameDataBackupTest.kt`: traversal entries,
absolute paths and files outside the three save folders are skipped.

## Compatibility database

`app/src/main/assets/compatibility.json` is an offline snapshot of Armbat's
public `comp` issue reports. It contains 236 packages with status, report
count, device/build metadata and notes. The game **Info** screen reads this
asset on a background thread and shows the best status plus a short report
excerpt; packages without a report show "No community compatibility report".

## Build from source

The full Android build needs the Android SDK, NDK and CMake versions pinned in
`app/build.gradle.kts`, plus the Dynarmic, Boost and Tracy submodules. CI does
this automatically in `.github/workflows/build.yml`:

```sh
git clone --recurse-submodules https://github.com/CQQN-Spark/bit32.git
cd bit32
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

Release signing uses the repository secrets `ANDROID_KEYSTORE_BASE64`,
`KEYSTORE_PASSWORD`, `KEYSTORE_ALIAS` and `KEY_PASSWORD`. Without them a
throwaway key is generated for testing only.

### Project layout

```text
app/src/main/java/dev/armbat/    Kotlin launcher, guest runtime glue, Bit32 features
app/src/main/assets/             bundled compatibility database
app/src/main/res/                classic launcher resources, strings, Bit32 icon
runtime/                         native ARM32 emulation and guest container
third_party/                     Dynarmic and its vendored dependencies
platform/                        guest NativeActivity shim compiled separately
tests/                           native tests
```

## Credits and license

Bit32 is a fork of **Armbat** by dima-xd and contributors:
[dima-xd/armbat](https://github.com/dima-xd/armbat). Armbat and Bit32 are
licensed under the Apache License, Version 2.0; see [LICENSE](LICENSE) and
[NOTICE](NOTICE) for the preserved upstream notices and bundled third-party
licenses. Bit32 is an independent fork and is not affiliated with the upstream
project.

Upstream documentation is still useful for native runtime details, but paths
and package names in this fork are `/sdcard/bit32` and `com.bit32`. The original
Chinese README is kept as [README.zh.md](README.zh.md) with updated paths.
