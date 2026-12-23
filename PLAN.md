# Liquid Station Launcher — V1 Build Plan

## Architecture
- `rust-engine/`: Rust + OpenGL ES 3.0 (`glow` or `gl` + `jni` crate) compiled to `libliquid_station_engine.so` via `cargo-ndk` (`arm64-v8a`).
- `android/`: Kotlin + Jetpack Compose custom launcher (`CATEGORY_HOME`) + `WallpaperService` (EGL surface) + `NotificationListenerService`.
- `.github/workflows/build-apk.yml`: CI pipeline compiling Rust `.so` into `android/app/src/main/jniLibs/arm64-v8a/` and building the debug APK.

## V1 Tickets (Execute Sequentially)

### Ticket 1: Repo Scaffold & CI Build Pipeline
- Create `rust-engine/Cargo.toml` (`cdylib`) and `rust-engine/src/lib.rs` with stubbed JNI functions matching `AGENTS.md`.
- Create `android/` Gradle project (Kotlin, Jetpack Compose, minSdk 29, targetSdk 35) with `NativeBridge.kt` loading `liquid_station_engine`.
- Add `.github/workflows/build-apk.yml` using `cargo-ndk` + Gradle to output a downloadable debug APK.
- **Done when:** CI builds a valid APK with `libliquid_station_engine.so` packaged inside.

### Ticket 2: Rust OpenGL ES 3.0 Live Wallpaper
- Implement `StationWallpaperService.kt` with an `EGL14` OpenGL ES 3.0 render thread calling `NativeBridge`.
- Load `assets/station_bg.png` as a GL texture in Rust.
- Write `water.frag` (animated UV water caustics/ripples restricted to the lower water region + subtle horizontal parallax from `scrollOffset`).
- Add lightweight instanced sakura petals drifting across the upper/mid scene.
- Enforce the 0 / 30 / burst FPS governor.
- **Done when:** Live wallpaper runs smoothly on OPPO K13 (Home & Lock screen) with zero crashes on screen off/on.

### Ticket 3: Payment-Safe Launcher Shell (Page 1)
- Configure `MainLauncherActivity.kt` as `CATEGORY_HOME` with transparent status/nav bars (`enableEdgeToEdge()`).
- Bundle `InterVariable.ttf` and build Page 1 matching the 20:9 mockup:
  - Bold Inter clock + date in the upper sky
  - Two compact clear Liquid Glass pills over the water (Week Calendar + live Battery/RAM rings)
  - Pinned continuous Liquid Glass dock at the bottom (5 user-configurable apps via `PackageManager`)
- **Done when:** Phone boots into Page 1 cleanly and launches the 5 dock apps with zero Accessibility permissions.

### Ticket 4: Dynamic Notch & Morphing Liquid Dock
- Implement `MediaNotchListener.kt` (`NotificationListenerService` + `MediaSessionManager`) to read active track title, artist, album art, playback state, and controls.
- Render the expanded clear Liquid Glass Dynamic Notch pill below the punch-hole with wavy progress bar and play/pause/skip controls.
- Add drag-up on the continuous dock to elastically morph it into a 60%-height Liquid Glass Command Center with bottom-anchored Inter search, all installed apps, and an internal A–Z scrubber.
- **Done when:** Music controls work live and all installed apps are searchable/launchable one-handed.

### Ticket 5: Pages 2 & 3 + Lock Screen Vinyl Card
- Add `HorizontalPager` (3 pages) forwarding `scrollOffset` to Rust for parallax:
  - Page 1: Clean Home
  - Page 2: Nothing-style tactile Sound/Vibrate/Mute toggle, Dot-Matrix Year Progress grid, Live Network Speed
  - Page 3: Agenda/Calendar, Quick Notes, Focus Timer
- Add lock-screen mode in `StationWallpaperService` to render the clear Liquid Glass spinning vinyl music card at the bottom over the water when locked.
- **Done when:** All 3 pages swipe smoothly, dock stays pinned, and lock screen displays the live vinyl card cleanly below the native ColorOS clock.

## Later Polish
- TODO (Later): Add lightweight scrolling cloud texture (256x256) in the wallpaper shader/engine; deferred from Ticket 3.
