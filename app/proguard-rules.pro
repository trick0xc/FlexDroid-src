# Keep the Xposed hook entry point
-keep class com.waplus.xposed.xposed.XposedEntry { *; }
-keep class com.waplus.xposed.xposed.** { *; }

# Keep Xposed API references
-keep class de.robv.android.xposed.** { *; }
-dontwarn de.robv.android.xposed.**

# Compose runtime
-keep class androidx.compose.runtime.** { *; }

# Prevent R8 from stripping reflection-used feature keys
-keepclassmembers enum com.waplus.xposed.data.features.** { *; }
