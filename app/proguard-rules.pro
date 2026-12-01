# Keep Hilt generated classes
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.android.HiltAndroidApp
-keep,allowobfuscation @interface dagger.hilt.android.AndroidEntryPoint
-keep,allowobfuscation @interface dagger.hilt.InstallIn

# DexKit needs its native entry points
-keep class org.luckypray.dexkit.** { *; }

# Compose lambda stability
-keep class androidx.compose.runtime.** { *; }

# Keep BuildConfig
-keep class app.warevamp.BuildConfig { *; }
