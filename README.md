<p align="center">
  <img src="docs/assets/banner.jpg" alt="Lunar Keyboard for Android" width="100%">
</p>

<h1 align="center">Lunar Keyboard for Android</h1>

<p align="center">
  <strong>Pointer-friendly, TV-optimized keyboard for Android TV &amp; NVIDIA Shield</strong>
</p>

<p align="center">
  <a href="https://github.com/spaceXrace/lunar-keyboard/releases/latest"><img src="https://img.shields.io/github/v/release/spaceXrace/lunar-keyboard?style=flat-square&color=8ea4ff&label=release" alt="Latest Release"></a>
  <img src="https://img.shields.io/badge/platform-Android%20TV%20(API%2029%2B)-1f2430?style=flat-square" alt="Platform: Android TV">
  <img src="https://img.shields.io/badge/package-dev.lunar.keyboard-1f2430?style=flat-square" alt="Package: dev.lunar.keyboard">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-34d399?style=flat-square" alt="MIT License"></a>
</p>

---

**Lunar Keyboard for Android** is a lightweight, zero-Compose TV input method (`dev.lunar.keyboard`) crafted for living-room screens. It feels equally natural with a standard D-pad and with a Magic Remote or mouse pointer via **Lunar Link**, matching the calm, dark-glass aesthetic of the Lunar ecosystem.

- **Pointer &amp; D-pad First** — Instant hover focus, responsive clicks, and effortless D-pad navigation with generous hit targets.
- **Compact Dark Glass Design** — Unobtrusive, high-contrast frosted layout that leaves your app and search results visible.
- **German (`de_DE`) &amp; English (`en_US`)** — Built-in layouts with offline word and media-title suggestions.
- **Optional Voice Typing** — Quick microphone input powered by `RECORD_AUDIO`.
- **Featherweight &amp; Fast** — Pure Android View + Kotlin IME with R8 shrinking (`minSdk 29`, zero Compose runtime overhead) so it pops up instantly on Android TV hardware.

---

## The Lunar Ecosystem

<p align="center">
  <img src="docs/assets/lunar-ecosystem.jpg" alt="The Lunar Ecosystem" width="100%">
</p>

| Repository | Description |
|---|---|
| [Lunar UI for webOS](https://github.com/spaceXrace/lunar-webos) | Beautiful, Calm &amp; Fluid Interface for webOS. |
| [Lunar Launcher for Android](https://github.com/spaceXrace/lunar-android) | Beautiful, Calm &amp; Fluid Launcher for Android. |
| **[Lunar Keyboard for Android](https://github.com/spaceXrace/lunar-keyboard)** | **Pointer-friendly, TV-optimized keyboard for Android.** *(← you are here)* |
| [Lunar Link](https://github.com/spaceXrace/lunar-link) | Pointer Passthrough from webOS to Android. |

---

## Installation

### Option A: Automatic Setup *(Recommended)*

Lunar Keyboard is installed and enabled automatically by either:

- The **[Lunar Launcher](https://github.com/spaceXrace/lunar-android)** Desktop Installer (Windows, macOS, Linux), or
- **[Lunar UI for webOS](https://github.com/spaceXrace/lunar-webos)** → **Settings → Lunar Launcher** on a rooted LG TV.

### Option B: Manual APK Install (Without ADB)

1. Download [`lunar-keyboard.apk`](https://github.com/spaceXrace/lunar-keyboard/releases/latest/download/lunar-keyboard.apk) from [GitHub Releases](https://github.com/spaceXrace/lunar-keyboard/releases/latest) — or enter **AFTVnews Downloader Code `8989125`** directly on your TV.
2. Sideload it onto your Android TV / NVIDIA Shield (via AFTVnews Downloader, USB drive, or Send Files to TV).
3. Open **Android TV Settings → Device Preferences → Keyboard → Manage Keyboards** (or **Current Keyboard**), then enable and select **Lunar Keyboard**.

### Option C: Manual Install &amp; Enable via ADB

Some newer Android TV and Google TV builds hide third-party keyboards in system Settings. In that case, enable and activate Lunar Keyboard over ADB:

```bash
adb install -r lunar-keyboard.apk
adb shell pm grant dev.lunar.keyboard android.permission.RECORD_AUDIO
adb shell ime enable dev.lunar.keyboard/.LunarImeService
adb shell ime set dev.lunar.keyboard/.LunarImeService
```

*(The `RECORD_AUDIO` grant is optional and only needed for voice typing.)*

---

## Building from Source

Requires JDK 17+ and the Android SDK (`compileSdk 35`):

```bash
./gradlew :app:assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/app-release.apk`.

---

## Credits &amp; Attribution

Part of the **Lunar** ecosystem alongside [Lunar UI for webOS](https://github.com/spaceXrace/lunar-webos), [Lunar Launcher for Android](https://github.com/spaceXrace/lunar-android), and [Lunar Link](https://github.com/spaceXrace/lunar-link). Built with Kotlin and AndroidX Core KTX.

---

## License

Released under the [MIT License](LICENSE).
