# Liquid Station — Ticket 4.6 perf/R8 keep rules

# JNI / Rust native bridge (NativeBridge loads libliquid_station_engine.so;
# native methods are invoked by name from native code and by the JVM via JNI)
-keep class com.liquidstation.engine.NativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# WallpaperService engine is instantiated by the framework by class name
-keep class com.liquidstation.StationWallpaperService { *; }
-keep class com.liquidstation.StationWallpaperService$* { *; }

# Launcher activity is declared in AndroidManifest (framework-instantiated)
-keep class com.liquidstation.MainLauncherActivity { *; }
-keep class com.liquidstation.widget.LiquidClockWidgetProvider { *; }
-keep class com.liquidstation.widget.LiquidDotMatrixWidgetProvider { *; }
-keep class com.liquidstation.widget.LiquidSoundWidgetProvider { *; }
-keep class com.liquidstation.LiquidGlassPrefs { *; }
-keep class com.liquidstation.LiquidRippleBus { *; }

# Compose runtime / coroutines ship their own consumer rules; keep the
# entry points that are reached reflectively or via generated code.
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**
-dontwarn kotlinx.coroutines.**

# Parcelable / Serializable members accessed reflectively (none expected in
# app code today, kept minimal and safe for library models)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
