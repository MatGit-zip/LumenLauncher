# Changelog

Every version is kept as a git tag and a GitHub release with its APK, so you can install any of them.

| Version | Date | In short |
|---|---|---|
| [1.8](#18--2026-12-22) | 2026-12-22 | Home button gets back to Lumen much sooner on Fire OS 7 |
| [1.7](#17--2026-12-22) | 2026-12-22 | Redesigned Customize menu with categories and icons; choose the font of the settings page |
| [1.6](#16--2026-12-20) | 2026-12-20 | The wallpaper slideshow no longer switches itself off when you pick or add a picture |
| [1.5.1](#151--2026-12-20) | 2026-12-20 | Input switch button sits as close to the customize button as that button is to the clock |
| [1.5](#15--2026-12-20) | 2026-12-20 | Input switch button: sends your Samsung TV to its own home screen |
| [1.4](#14--2026-12-19) | 2026-12-19 | Copy your whole setup (settings, favorites, wallpapers, icons) to another TV over ADB |
| [1.3](#13--2026-12-19) | 2026-12-19 | Settings and network icons switch white/black with the clock; clock, date and icons always match |
| [1.2](#12--2026-12-19) | 2026-12-19 | Clock and date in plain white (black on white wallpapers); slideshow timer that actually cycles; no tile shadow by default |
| [1.1](#11--2026-12-19) | 2026-12-19 | Faster start and Home button, lower memory pressure, side-by-side test build, clock/date and icon fixes |
| [1.0](#10--2026-12-11) | 2026-12-11 | First release: customizable Fire TV home screen with 4K wallpapers and video |

All versions use `versionCode 1`. That's deliberate: Fire OS doesn't let you install an older version over a newer one (for non-debuggable apps), so keeping the same code means you can move between 1.0 and 1.1 freely with `adb install -r`, and your settings, wallpapers, custom icons and favorites are kept either way.

---

## 1.8 — 2026-12-22

### Improved

- **Faster Home button on older Fire TVs (Fire OS 7 and below).** After a Home press, Android holds back apps that try to open themselves for about 5 seconds, so Amazon's home screen stayed up all that time. Lumen now has the system open it instead, which isn't held back. (`HomeButtonService.kt`)
  - Without a network connection, Lumen falls back to the old way: slower, but Home still works.
  - Newer Fire OS versions work as before. No new permissions.

---

## 1.7 — 2026-12-22

### New

- **Redesigned Customize menu.** The single long list of settings is now split into categories, each with its own icon and page: *Wallpaper*, *Home screen*, *App tiles*, *Appearance*, *Apps* and *System*, plus a shortcut to *Customize from your phone*. (`SettingsActivity.kt`)
  - Back goes from a category to the category list, and from there to the home screen.
  - On/off settings show a switch, and number settings show a slider.
  - The button at the top right hides the menu so you can see the whole home screen. Press OK or Back to bring the menu back.
  - A line at the bottom shows what the remote buttons do.
- **Settings page font.** *Settings → Appearance → Settings page font* changes the font of the Customize menu, with the same 8 fonts as the home screen. It is separate from *Font*, which still controls the home screen only, and it can also be changed from the phone page. The default, *Sans*, looks the same as before. Pop-up pickers keep the system font. (`Schema.kt`, `SettingsActivity.kt`)

---

## 1.6 — 2026-12-20

### Fixed

- **The wallpaper stopped changing after you picked a picture.** Choosing a picture in the wallpaper gallery (on the TV or the phone page), or adding a new wallpaper, always switched the background to *Wallpaper (from your gallery)*, a single picture. That quietly turned the slideshow off, so the wallpaper stayed the same until you changed it by hand again. (`Media.kt`)
  - While the slideshow is on, picking or adding a picture now shows it straight away and the slideshow **carries on from that picture**. Its timer restarts, so you get a full interval before the next change.
  - With a single wallpaper (slideshow off), picking a picture works as before.
  - The gallery's hint says which of the two will happen: *"Slideshow is on · OK: show it now (the slideshow carries on from it)"* or *"OK: use only this one · … · Slideshow of all to cycle them"*.
- Tested on a Fire TV Stick 4K Max with a 1-minute slideshow: added pictures showed at once and the slideshow kept changing every minute afterwards.

To turn the slideshow on: Settings → Background → *Background type* → *Slideshow (cycle your gallery)*, or *Slideshow of all* in the wallpaper gallery. *Change wallpaper every* sets the interval.

---

## 1.5.1 — 2026-12-20

### Changed

- **Input switch button spacing.** The gap between the customize button and the input switch button is now the same as the gap between the clock/date and the customize button (46–47 px on a 1080p screen, measured on the TV), instead of almost twice as wide. The two focus circles still don't cover each other's icons.

---

## 1.5 — 2026-12-20

### Added

- **Input switch button (Samsung TV).** A new button with two circular arrows sits on the far right of the header, after the customize button. Press it and Lumen tells your Samsung TV (Tizen, 2016 and newer) to go to its own home screen, so you can switch to another input or a Samsung app without the Samsung remote. (`SamsungRemote.kt`)
  - It uses the TV's local remote-control API (`wss://<tv>:8002`, the same one Samsung's SmartThings app uses), so nothing leaves your network. The TV's self-signed certificate is accepted.
  - **First press:** the Samsung TV asks whether to allow **"Lumen"**. Choose *Allow*. The TV's pairing token is saved, so later presses work at once with no prompt. If you pressed *Deny*, allow it again in the Samsung's *Settings → General → External Device Manager → Device Connection Manager*.
  - A short message on screen says when the TV can't be reached (off, wrong address) or refused the connection.
  - The token is stored apart from your settings, so it's not included when you copy your setup to another TV; that TV pairs on its own.
- Two settings under **Home screen** (TV panel and phone page):
  - **Show input switch button (Samsung TV)**: shows or hides the button, like the network and system-settings buttons. Off by default, so TVs that aren't plugged into a Samsung don't get it.
  - **Samsung TV address**: the TV's IP address. Reserve it in your router so it doesn't change.
- The button turns white or black with the clock and the other header icons, and gets the same focus circle.

### Changed

- New dependency: OkHttp 4.12 (WebSocket and TLS for the Samsung connection).

---

## 1.4 — 2026-12-19

### Added

- **Copy your whole setup to another TV.** Lumen can export everything that makes up your home screen into a single file, and import it on another TV:
  - every setting
  - favorites and their order, plus the all-apps order
  - renamed and hidden apps
  - the wallpaper gallery, the video wallpaper and custom app artwork

  Nothing needs to be pressed on either TV, so the source TV can even be asleep. This is how the living-room setup was copied to a second Fire TV (Fire TV Stick 3rd gen, Fire OS 7). (`Backup.kt`)

  ```
  # on the TV you copy from
  adb shell am broadcast -a com.lumen.launcher.EXPORT -n com.lumen.launcher/.SetupReceiver
  adb pull /sdcard/Download/com.lumen.launcher-setup.zip
  # on the TV you copy to
  adb push com.lumen.launcher-setup.zip /sdcard/Download/
  adb shell pm grant com.lumen.launcher android.permission.READ_EXTERNAL_STORAGE
  adb shell am broadcast -a com.lumen.launcher.IMPORT -n com.lumen.launcher/.SetupReceiver
  ```

  - Settings keep their types, and file paths inside them are rewritten for the new device.
  - The phone-page access key is never copied; each TV keeps its own.
  - Favorites for apps that aren't installed on the new TV are kept but not shown, and appear once the app is installed.
  - Only the ADB shell can trigger an export or import: the receiver requires the `DUMP` permission, which ordinary apps can't get.
  - Import reads a file that ADB put in Download/, which works on Fire OS 5–7 (Android 9 and older) with the storage permission. Android 11 and newer don't allow an app to read that file, but exporting works on every version.
- `--es path <file>` on either broadcast to use another file than `/sdcard/Download/<package>-setup.zip`.

---

## 1.3 — 2026-12-19

### Changed

- **The header icons (network, system settings, launcher settings) now switch between plain white and plain black too**, like the clock. Before, they used the "Text color" setting and were hard to see on bright wallpapers.
- **The clock, date and these icons share one decision**, so they're always the same color. In 1.2 the clock and the date were judged separately, so on a wallpaper that's bright behind the time but darker behind the date (or the other way round), they could end up different colors. Now the launcher averages the wallpaper's brightness behind all of them, after "Darken background", and uses black above 0.8, otherwise white. The greeting on the left still decides on its own. (`MainActivity.updateHeaderContrast()`, `contrastColor()`, `brightnessBehind()`)
- The "Text color" setting no longer affects the header. It still applies to app names and row titles.

---

## 1.2 — 2026-12-19

### Changed

- **The clock, date and greeting are now plain white, or plain black on a (nearly) white wallpaper.** They used to use the "Text color" setting. Each time the wallpaper changes (and when the header moves), the launcher measures the brightness of the wallpaper behind each of the three, at the spot where it sits on screen. It uses the same center-crop as the wallpaper surface and takes the "Darken background" setting into account. Above 0.8 (on a 0 = black to 1 = white scale) the text turns black; otherwise it stays white. Solid colors and gradients are judged by their colors, and video wallpapers always get white. The "Text color" setting still applies to app names, row titles and the header icons. (`MainActivity.updateHeaderContrast()` / `isLightBehind()`)
- **No shadow under app tiles by default.** "Shadow on focus" (App tiles section) now defaults to off, and the "cinematic" and "grid" presets no longer turn it on. You can still switch it on in settings. Existing installs keep their stored value, so if you applied a preset earlier, turn it off under App tiles → Shadow on focus.

### Fixed

- **Slideshow and online wallpapers now change on schedule.** Before, the "Change wallpaper every" timer restarted from zero every time you came back to the home screen, so the picture only changed if you stayed on the home screen for the whole interval. Since you're usually in an app, it hardly ever changed. Now:
  - The time of the last change is saved (`bgChangedAt`).
  - When you come back Home and the interval has passed, the next picture cross-fades in straight away. Otherwise it changes when the remaining time runs out.
  - Changing the interval takes effect at once.
  - This applies to "Slideshow (cycle your gallery)" and to the Bing, Wikimedia, NASA and Reddit sources. (`MainActivity.scheduleRotation()`)
- **The slideshow continues where it left off.** It used to start again from the first picture whenever the launcher restarted or the gallery changed. The current position is now saved (`slideIndex`).

### How to use the slideshow

TV: Settings → Background → **Background type: "Slideshow (cycle your gallery)"**, then **"Change wallpaper every"** (1–240 minutes). It cycles through every picture you've added to your wallpaper gallery from the phone page, from a USB drive or from a link. The phone page has the same two settings.

---

## 1.1 — 2026-12-19

Speed and memory improvements, a test build that installs next to the real launcher, and two visual fixes. Your settings and data carry over unchanged from 1.0.

### Measured results

On a Fire TV Stick 4K Max (Fire OS 8), comparing 1.0 and 1.1 with the same settings and the same test script:

| | 1.0 | 1.1 |
|---|---|---|
| Launcher starting from scratch, until the screen appears | 1.2–1.6 s | **0.5–0.6 s** |
| Time the UI thread is blocked when you press Home | 23–49 ms | **2–7 ms** |
| Memory when the TV asks apps to free memory (while another app is in front) | ~150 MB | ~131 MB |

Normal scrolling was already smooth in 1.0 (no missed frame deadlines), so it didn't change. The first scroll right after the launcher starts drops a few frames in both versions.

### Added

- **Lumen Lab test build** (`./gradlew assembleLab` → `app-lab.apk`). It installs as a separate app, `com.lumen.launcher.lab`, named "Lumen Lab", so you can try changes without touching your installed launcher. It differs from the real launcher in four ways:
  - It isn't registered as a home screen (its `HOME` intent category becomes `DEFAULT` through a manifest placeholder).
  - It has no Home-button accessibility service, which `app/src/lab/AndroidManifest.xml` removes, so it can never take over the Home button.
  - It serves its phone page on port **8766** instead of 8765, so it can't take the real launcher's phone page.
  - It keeps its own settings and logs timings under the `LumenPerf` tag (`adb logcat -s LumenPerf`).
- **Build settings** `BuildConfig.WEB_PORT` and `BuildConfig.PERF_LOG`, set per build type in `app/build.gradle.kts`.
- **Memory release while in the background** (`MainActivity.onTrimMemory`). When the TV runs low on memory while another app is in front, the launcher releases the 4K wallpaper bitmap (~33 MB) and the icon cache, which makes it less likely that Fire OS kills the launcher completely (that would make the next Home press a slow cold start). When you come back it reloads the **same** picture, so a rotating online or slideshow wallpaper doesn't jump to the next image. New `WallpaperSurface.release()`.
- README section "Trying changes without touching your launcher".

### Changed

- **App list and icons load in the background.** In 1.0 every app's artwork (TV banner or icon) was drawn on the UI thread while the first screen was built. Some banners are slow to draw (Disney+ took 150 ms on its own), so the screen took ~1.5 s to appear. Now:
  - The app list is built on a background thread (`MainActivity.rebuildGrid` / `buildItems`).
  - Your favorites' artwork is drawn before the grid is shown, so the first screen is complete.
  - The rest is drawn afterwards in the background, ready before you scroll to it.
- **Pressing Home no longer rebuilds the grid when nothing changed.** 1.0 re-read every installed app and rebound every tile each time you came back. 1.1 compares the new list and tile look with what's on screen (`HomeItem.signature()`, `TileLook.signature()`) and leaves the grid alone if they match. Installing or removing an app, changing a setting or moving a tile still updates it immediately.
- **Tiles never wait for their artwork.** If a tile's picture isn't cached yet, it shows the empty card and fills in when the picture is ready (`IconLoader.peek()`, plus a 2-thread pool in `HomeAdapter`). A late result can't land on a tile that has since been reused for another app.
- **Background threads run at low priority** (`backgroundExecutor()` in `Apps.kt`), so they don't compete with the UI for CPU.
- **Tile drawables are rebuilt only when the look changes.** 1.0 created new background, outline and focus-border drawables every time a tile was shown.
- `TileLook` is now a data class, so two looks can be compared.
- Reading the wallpaper settings reads the settings store once instead of 11 times.
- `versionName` 1.0 → 1.1 (`versionCode` stays 1, see above).

### Fixed

- **Dark boxes behind the clock and date.** The time, date and greeting had a text shadow that showed as dark rectangles behind the text on the TV. These three no longer have a shadow. The "Text shadow" setting still applies to app names and row titles.
- **Angled cut in the "Customize launcher" icon** (the sliders icon at the top right). The outline of the top bar went diagonally from (21,7) to (17,5) instead of straight up to (21,5), leaving a slanted notch. It now has a clean square end (`res/drawable/ic_tune.xml`).

### Removed

- **The black backgrounds on the window and on the home screen's root view.** The wallpaper surface covers the whole screen (and paints black itself when there's no picture), so they were only extra full-screen fills on every frame. The window's black background is still there for the very first frame at startup, then removed.

### Upgrading and going back

- 1.0 → 1.1: `adb install -r app-release.apk`. Everything is kept, including the Home-button service.
- 1.1 → 1.0: install the 1.0 APK from the [v1.0 release](https://github.com/MatGit-zip/LumenLauncher/releases/tag/v1.0) the same way.
- Don't use `adb shell am force-stop com.lumen.launcher`: Fire OS then switches off the Home-button service.

---

## 1.0 — 2026-12-11

First release. A home screen for Amazon Fire TV (also Android TV / Google TV), built in Kotlin with plain Activities and RecyclerView, for Fire OS 5 and newer (minSdk 22).

### Features

- **Backgrounds:**
  - A solid color, a gradient (five directions, including a radial glow), your own image, an image slideshow or a looping muted video.
  - Online wallpapers that need no account: Bing, Wikimedia Picture of the Day and NASA (APOD, then the NASA image library, then the NASA Image of the Day as fallbacks).
  - Reddit wallpapers, using your own Reddit app ID.
  - Darken and blur controls.
- **App tiles:**
  - Styles: TV banners, square icons or posters.
  - Adjustable columns (3–10), corner roundness, spacing, icon padding, and tile color and opacity.
  - Focus zoom, border and glow.
  - App names on or off.
  - Favorites can have their own size and roundness.
- **Per-app menu** (Menu button or long-press OK): open, move, change artwork, add to or remove from favorites, rename, hide, app info, uninstall.
- **Home screen:**
  - Greeting, clock (12/24 h and size) and date.
  - A favorites row and an all-apps grid, each with its own title.
  - "Push apps down" to keep the wallpaper visible.
  - "Show all apps only when you scroll down".
  - Shortcuts for system settings and network.
- **Presets** such as "cinematic" (a big low favorites row with no labels).
- **Phone page:** scan a QR code to change every setting, upload wallpapers, videos and app artwork from your phone, reorder favorites, and back up or restore. Access needs the key in the link.
- **TV settings panel** built from the same settings list as the phone page (`Schema.kt`), so every option appears in both places.
- **Home button on Fire TV:** Fire OS doesn't let you pick another default home app, so an accessibility service opens Lumen whenever Amazon's home screen appears.
- **Setup over ADB:** extras on `MainActivity` (`lumen.preset`, `lumen.settings`, `lumen.wallpaper`, `lumen.favorites`).

### Commits in 1.0

- *Lumen Launcher: customizable home screen for Fire TV* — the launcher itself.
- *Render wallpapers at the TV's native 4K resolution* — Fire OS draws app screens at 1080p and upscales them. The wallpaper now has its own surface at the TV's physical resolution, so photos are shown pixel-for-pixel on 4K TVs. Bing and Wikimedia fetch 4K images.
- *Play video wallpapers at native 4K* — the video wallpaper now decodes straight to its own layer instead of a view inside the 1080p screen, so 4K videos play at 4K.
