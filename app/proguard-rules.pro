# Hilt-generated classes
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.android.HiltAndroidApp
-keep,allowobfuscation @interface dagger.hilt.android.AndroidEntryPoint
-keep,allowobfuscation @interface dagger.hilt.InstallIn

# DexKit: keeps bridge + native reflect
-keep class org.luckypray.dexkit.** { *; }

# libxposed: hook entry points reached by reflection from the host process
-keep class io.github.libxposed.** { *; }
-keep class app.djzrevamp.wa.features.**.module.** { *; }

# Compose
-keep class androidx.compose.runtime.** { *; }

# Keep BuildConfig
-keep class app.djzrevamp.wa.BuildConfig { *; }

# ContentProvider referenced by name in manifest
-keep class app.djzrevamp.wa.app.data.pins.BubblePinsProvider { *; }
