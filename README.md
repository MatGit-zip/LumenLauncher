# Lumen Launcher

A fully customizable home screen for Amazon Fire TV (also works on Android TV / Google TV).

What changed in each version: see [CHANGELOG.md](CHANGELOG.md). APKs for every version are on the [Releases](https://github.com/MatGit-zip/LumenLauncher/releases) page.

## What you can customize

**Background**
- Solid color, gradient (5 directions incl. radial glow), your own image, an image slideshow, or a looping muted video
- Darken and blur controls

**App tiles**
- Style: TV banners (wide), square icons, or tall posters
- Columns (3–10), corner roundness (square → circle), spacing, icon padding
- Tile background color and opacity
- Zoom on focus, focus border width, focus shadow
- App names on/off

**Per app** (press **Menu ☰** or long-press **OK** on any app)
- Custom artwork (any image), rename, hide, add to favorites, reorder favorites, app info, uninstall

**Text & colors**
- Accent/focus color, text color, 8 fonts, text size, text shadow, separate font for the settings page

**Home screen**
- Greeting (automatic or your own text), clock (12/24h, size), date
- Favorites row and all-apps grid, each with its own title or hidden
- System settings shortcut on/off

**Customize from your phone**
Settings → *Customize from your phone* shows a QR code. Scan it on a phone on the same Wi‑Fi to get a web page where you can change every setting with live preview on the TV, upload backgrounds / videos / slideshow images / app artwork straight from your phone's gallery, reorder favorites, and download/restore a backup. Access needs the key in the link.

## Building

Requirements: JDK 17+ and the Android SDK (platform 35, build-tools 35). Easiest is Android Studio: *Open* this folder and press *Build → Build APK(s)*.

From the command line (with Gradle 8.9+ installed):

```
gradle wrapper          # once, creates ./gradlew
./gradlew assembleRelease
```

The APK is `app/build/outputs/apk/release/app-release.apk` (signed with the debug key so it installs directly).

### Trying changes without touching your launcher

`./gradlew assembleLab` builds **Lumen Lab** (`app/build/outputs/apk/lab/app-lab.apk`, package `com.lumen.launcher.lab`). It installs next to the real launcher: it is not a Home screen, has no Home-button service, keeps its own settings and serves its phone page on port 8766. Open it from the app list or with `adb shell am start -n com.lumen.launcher.lab/com.lumen.launcher.MainActivity`. It also logs timings under the `LumenPerf` tag (`adb logcat -s LumenPerf`).

## Installing on the Fire TV

1. Fire TV: *Settings → My Fire TV → Developer options* → turn on **ADB debugging** and **Apps from Unknown Sources** (on newer Fire OS, tap *About → Fire TV Stick* 7 times to reveal Developer options).
2. Find the TV's IP: *Settings → My Fire TV → About → Network*.
3. From your PC:
   ```
   adb connect <fire-tv-ip>
   adb install -r app-release.apk
   ```
   (Alternatively upload the APK somewhere and install it with the *Downloader* app.)

## Making it your Home screen

Fire OS doesn't let you change the default launcher, so Lumen uses an accessibility service that brings Lumen back whenever the Amazon home screen opens (e.g. when you press Home).

Turn it on in *Settings → Accessibility → Lumen Launcher – Home button*. If it isn't listed there, run:

```
adb shell settings put secure enabled_accessibility_services com.lumen.launcher/com.lumen.launcher.HomeButtonService
adb shell settings put secure accessibility_enabled 1
```

You can switch the takeover off any time in Lumen's settings (*System → Take over the Home button*).

Some Fire OS updates restrict this approach; if Home still lands on Amazon's screen, open Lumen from *Your Apps*, or use a button-remapping app to open it.

## Remote controls

| Button | Home screen | Settings panel |
|---|---|---|
| OK | Open app | Open option / toggle |
| Hold OK or Menu ☰ | App options | – |
| ◀ ▶ | Move | Adjust value |
| Back | – | Back to the categories, then close the panel |
