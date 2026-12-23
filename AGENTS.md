# Project Rules: Liquid Station Launcher

## Hard Constraints (NEVER Violate)
1. **100% Payment-Safe:** NEVER add `BIND_ACCESSIBILITY_SERVICE`, `AccessibilityService`, or `SYSTEM_ALERT_WINDOW` to `AndroidManifest.xml`.
2. **Permitted Special Permissions ONLY:** `BIND_NOTIFICATION_LISTENER_SERVICE` (for the Dynamic Notch music player and home-screen notification shade).
3. **Target Device:** OPPO K13 (20:9 aspect ratio, 1080x2400, `arm64-v8a`, Android 14/15 / ColorOS).
4. **Typography:** Bundle and use `InterVariable.ttf` (`res/font/`) everywhere. Bold (700) for main clock, SemiBold (600) with tabular numerals (`tnum`) for timers/metrics, Medium/Regular for labels.
5. **Liquid Glass Aesthetic:** Optically clear, glossy refractive glass with crisp specular rim highlights—NEVER opaque milky frosted cards or heavy full-screen Gaussian blur.
6. **FPS Governor & Battery Budget:** Rust renderer MUST enforce:
   - `0 FPS` when screen is off or launcher/wallpaper is not visible (unregister `Choreographer`; zero polling wakeups off-Home)
   - Adaptive VSync idle ambient (`15 FPS` Power Save / `20 FPS` normal idle, exact integer VSync skip dividers, delta-time driven)
   - `60–120 FPS` burst only during active touch, swipe, or morph animations (decaying after ~600 ms of inactivity)
   - Idle Total PSS target `~55–85 MiB` measured with `dumpsys meminfo` (never Android *Running Services*)

## Phase 5 Engine Rules
- **Event-driven UI:** `ACTION_TIME_TICK` only while started; sticky battery receiver only while visible; network-speed polling only on settled Page 2 with screen on; media timestamps only while `RESUMED`, visible, and playing.
- **Notifications:** Filter by `allowedNotchPackages` before reading extras; reject summaries, non-allowed ongoing events, transport categories, and `EXTRA_MEDIA_SESSION`; retain only truncated primitives, never `StatusBarNotification`/`Notification`; coalesce bursts (~250 ms), queue cap 6, album art `<= 160x160`.
- **Textures & assets:** ASTC 6x6 with mipmaps OFF for scene assets, baked 256x256 LUTs instead of per-pixel fBm, lazy-load/evict non-dock caches on `TRIM_MEMORY_UI_HIDDEN` (level 20) and `TRIM_MEMORY_BACKGROUND` (level 40). Do not gate cleanup on legacy levels 5/10/15/60/80.
- **Icons:** Rasterize to `144–150 px`; prefer `Bitmap.Config.HARDWARE` for static icons; cap in-memory `LruCache` at 48–60 icons with disk thumbnails keyed by `PackageInfo.longVersionCode`; pin only 5 dock icons off-screen.
- **Payments/security:** All Hard Constraints above remain mandatory; no accessibility or overlay permissions.

## Exact Rust ↔ Kotlin JNI Contract
Keep package and method names 100% identical across `NativeBridge.kt` and `rust-engine/src/lib.rs`:
- Kotlin class: `com.liquidstation.engine.NativeBridge`
- Rust crate name: `liquid_station_engine` (`crate-type = ["cdylib"]`)
- Required JNI exports:
  - `Java_com_liquidstation_engine_NativeBridge_nativeInit(env, class, assetManager, width, height)`
  - `Java_com_liquidstation_engine_NativeBridge_nativeResize(env, class, width, height)`
  - `Java_com_liquidstation_engine_NativeBridge_nativeRender(env, class, deltaTimeSec, scrollOffset, drawerProgress)`
  - `Java_com_liquidstation_engine_NativeBridge_nativeOnTouch(env, class, x, y, action)`
  - `Java_com_liquidstation_engine_NativeBridge_nativeDestroy(env, class)`

## Workflow Rules
- Work on **one ticket at a time** from `PLAN.md`. Do not start the next ticket until the current one compiles cleanly.
- After editing Rust, verify with: `cargo check --target aarch64-linux-android` (or `cargo ndk -t arm64-v8a build`).
- After editing Kotlin, verify with: `./gradlew assembleDebug`.
- Keep changes minimal and modular. Do not build V2 features (2.5D train interior, Water-Ripple Radial Pie) during V1.

> Note: The custom Dynamic Notch and `StationNotificationListener` were intentionally removed in favor of native ColorOS Live Alerts; notch/media-notification rules above no longer apply.