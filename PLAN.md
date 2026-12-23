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

## Phase 5 — Low-RAM, Near-Zero-Battery Hybrid Architecture (OPPO K13)

Target: single-process, event-driven "Static-Surface + Dirty-Tile" engine keeping idle Total PSS targeting ~55–85 MiB (verify on-device via `dumpsys meminfo`, never Android *Running Services*), 0 FPS / 0 polling wakeups off-Home, and ~0.03%–0.18%/day estimated incremental drain during 20–30 min/day Home viewing (verify via 24 h `batterystats`).

### Ticket 5.1 (Phase A) — Baseline Measurement & Zero-Polling Cleanup
- Capture and log baseline on current Ticket 4.6 build before modifying code:
  - `adb shell dumpsys meminfo com.liquidstation` (incl. `Native Heap`, `Graphics`, `Native Allocations`/Bitmap breakdown on Android 16+, and Total PSS; never rely on *Running Services* due to shared `gms` attribution).
  - `adb shell dumpsys gfxinfo com.liquidstation framestats` (p50/p90/p95/p99 vs `8.33 ms` 120 Hz budget).
  - Reset/note baseline for `adb shell dumpsys batterystats`.
- Rust `Cargo.toml` release profile: `opt-level = "s"`, `lto = "fat"`, `codegen-units = 1`, `panic = "abort"`, `strip = "symbols"`. Keep Android's default `bionic` allocator and wrap JNI entry points in `std::panic::catch_unwind`.
- Event-driven UI & zero polling when hidden:
  - Clock/Date: `ACTION_TIME_TICK` (1x/min), unregistered in `onStop`.
  - Battery ring: sticky `ACTION_BATTERY_CHANGED` only while visible.
  - RAM / Network speed: read on resume/settle; poll network speed (1–2s) only while Page 2 is settled and screen is on; cancel immediately on swipe/`onStop`.
  - Wave/vinyl/waveform/seekbar timestamps: run strictly while `RESUMED`, visible, and `isPlaying` (timestamps updated 1x/sec while `EXPANDED && isPlaying`).
- `StationNotificationListener` early filter funnel:
  - O(1) `allowedNotchPackages` check on line 1 before reading `extras` or launching coroutines.
  - Reject `FLAG_GROUP_SUMMARY`, non-allowed `FLAG_ONGOING_EVENT`, `CATEGORY_TRANSPORT`, `EXTRA_MEDIA_SESSION`.
  - Copy only truncated primitives (`key`, `packageName`, `title <= 60`, `text <= 100`, `PendingIntent`); never retain `StatusBarNotification` or `Notification` objects.
  - Coalesce bursts per `sbn.key` (~250 ms), cap queue at 6 items, downsample album art off-thread to `<= 160x160 px` (~100 KiB `ARGB_8888`), and clear bitmaps on session exit/`STATE_STOPPED`/`STATE_NONE`/`STATE_ERROR`.
- Lifecycle trim & thermal/power brakes:
  - Evict non-dock caches at `TRIM_MEMORY_UI_HIDDEN` (level 20) and `TRIM_MEMORY_BACKGROUND` (level 40) — do NOT gate cleanup on legacy levels 5/10/15/60/80 (unused/deprecated on Android 14–16+).
  - Wire `PowerManager.isPowerSaveMode` and `PowerManager.addThermalStatusListener` (API 29+) to step down ambient rendering.
- ART/R8 tuning: add app-level Baseline Profile + Startup Profile (`androidx.profileinstaller`), keep R8 full mode + resource shrinking, and A/B test `speed-profile` vs blanket `cmd package compile -m speed` via `dumpsys meminfo`.
- Build/install/launch verification only (skip `mobile-mcp` taps/screenshots).

### Ticket 5.2 (Phase B) — ASTC 6x6, Baked LUTs & Dirty-Region Rust Engine
- Asset compression (mipmaps OFF; ASTC mandatory in OpenGL ES 3.2):
  - Encode `station_bg.png` master (`1080x2400`) to `ASTC 6x6` (sRGB LDR via `astcenc -cs ... 6x6 -medium`, ~1.10 MiB vs ~9.89 MiB `RGBA8888`) in a lightweight `.ktx`/KTX2 container. Visually check sky gradients and thin power lines on the K13; bump only to `ASTC 5x5` (~1.58 MiB) if banding appears.
  - Bake three seamless `256x256` linear LUTs (`astcenc -cl` or raw `RG8`/`R8`): `water_normal` (`RG8`, 128 KiB), `caustics` (`R8`, 64 KiB), and `clouds` (`ASTC 6x6`, ~28.9 KiB or `R8`, 64 KiB) to unlock drifting clouds behind a static sky/wire mask.
- Split-mesh shader & draw pipeline:
  - Replace per-pixel 3-octave Simplex fBm math in `water.frag` with dual-scroll LUT fetches.
  - Separate static sky/platform/train from contoured water strip, 5 small vertex-displaced sakura branch meshes, and 1 instanced draw (`glDrawArraysInstanced`) for 20–30 petals.
  - Precision split to profile on Adreno 810: `highp` for UVs, `u_time`, vertex positions, wave phase; `mediump` for color tints, alpha masks, lighting scalars, normalized LUT reads.
- Adaptive VSync `Choreographer` governor:
  - Unregister `Choreographer` completely when hidden/screen-off (**0 FPS**; keep lean `1.10 MiB` texture & EGL context warm so resume has zero flash).
  - Measure real VSync period dynamically (median of last 8 callbacks, ignoring `< 2 ms` or `> 100 ms`), use exact integer VSync skip dividers (**15 FPS** Power Save / **20 FPS** idle ambient, **60–120 FPS** burst on touch with ~600 ms decay), and drive animation speed via delta-time (`dt` in seconds) rather than per-frame constants.
  - Call `Surface.setFrameRate()` (API 30+) as a refresh-rate vote (never sole pacing).
  - Prototype `EGL_KHR_partial_update` (`eglSetDamageRegionKHR` before frame draw commands) paired with `EGL_EXT_buffer_age` queried every frame so static sky tiles avoid unnecessary writes.
- Build/install/launch verification only + updated `meminfo`/`gfxinfo` snapshot.

### Ticket 5.3 (Phase C) — Hybrid Edge-Refraction Glass & Bounded Icon Cache
- Hybrid baked edge refraction (0 extra FBO blur passes):
  - Generate a tiny `64x64` or `128x128 RG8` rounded-rect bevel normal map (~8–32 KiB).
  - Pass Page 1 stationary dock & compact pill rects from Compose (`onGloballyPositioned`) into Rust to bend the already-bound `station_bg` texture along outer glass rims inside the single wallpaper pass. Keep crisp single-pass smoked glass + `1.dp` specular rim on scrolling cards and Dynamic Notch.
- Bounded Page 2 icon cache:
  - Rasterize app icons strictly to `144–150 px` (matching ~60 dp tiles on OPPO K13's ~394–395 PPI panel), preferring `Bitmap.Config.HARDWARE` for static read-only icons (or `RGB_565` only on pre-baked opaque backdrops).
  - Cap in-memory `LruCache` at 48–60 icons (~4.12–5.15 MiB `ARGB_8888`) backed by pre-rasterized thumbnails in `context.cacheDir` keyed by `PackageInfo.longVersionCode`.
  - Keep only the 5 dock icons pinned in memory when UI leaves screen (`TRIM_MEMORY_UI_HIDDEN`).
- Compose draw-phase hygiene:
  - Verify `key` + `contentType` on lazy lists, `remember` hoisted `Path`/`Brush`/`Paint` in `WavySeekBar` and dot-matrix canvases (0 per-frame allocations), draw-phase reads (`graphicsLayer`/`drawBehind`), and `derivedStateOf` (or `computedStateOf` on Compose Runtime 1.13+) for scroll/state derivations.
- Build/install/launch verification only + updated `meminfo`/`gfxinfo` snapshot.

### Ticket 5.4 (Phase D) — V2 Lean Features & Final Audit
- Package V2 `train_interior` as lazy-loaded `ASTC 6x6` (~1.10 MiB), uploaded directly via `glCompressedTexImage2D` and evicted on `TRIM_MEMORY_UI_HIDDEN` (keeping dual V2 VRAM at ~2.20 MiB vs ~19.78 MiB `RGBA8888`).
- Add Water-Ripple Radial Pie using 1 analytic GLSL ring uniform (~800 ms active burst, zero extra textures).
- Add Nothing-style dot-matrix Year/Habit progress and tactile Sound/Vibrate/Mute toggle using `drawWithCache` and `graphicsLayer`.
- Re-run full `dumpsys meminfo`, `gfxinfo framestats`, and 24-hour `batterystats` comparison against Ticket 5.1 baseline (wait a few days after any OS update before judging battery drain).

> Note: The custom Dynamic Notch and `StationNotificationListener` were intentionally removed in favor of native ColorOS Live Alerts.
