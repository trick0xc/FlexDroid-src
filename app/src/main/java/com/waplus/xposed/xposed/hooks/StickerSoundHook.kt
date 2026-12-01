package com.waplus.xposed.xposed.hooks

import com.waplus.xposed.data.features.Feature
import com.waplus.xposed.xposed.FeatureHook
import com.waplus.xposed.xposed.HookContext
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

/**
 * Example hook — stickers with embedded audio ship a WA flag that mutes them
 * by default. We look for the "isAnimatedStickerSoundEnabled" getter inside
 * WA's ABProps class and replace it to return true.
 *
 * NOTE: WA obfuscates class names per release, so the class lookup is a
 * best-effort scan. Fail-soft: if the symbol moves we log and move on —
 * the user just gets the vanilla behavior until we update the finder.
 */
object StickerSoundHook : FeatureHook {
    override val feature: Feature = Feature.StickerSound

    override fun install(ctx: HookContext) {
        val candidates = arrayOf(
            "com.whatsapp.stickers.SoundEnabledProvider",
            "com.whatsapp.stickers.sound.StickerSoundConfig",
            "com.whatsapp.media.sticker.AnimatedStickerSound",
        )
        val target = candidates
            .firstNotNullOfOrNull { runCatching { XposedHelpers.findClass(it, ctx.classLoader) }.getOrNull() }
            ?: run {
                XposedBridge.log("WAplus: StickerSound — no candidate class found in ${ctx.packageName}")
                return
            }

        val returnsBoolean = target.declaredMethods.filter {
            it.returnType == java.lang.Boolean.TYPE && it.parameterCount == 0
        }
        if (returnsBoolean.isEmpty()) {
            XposedBridge.log("WAplus: StickerSound — no boolean getters on ${target.name}")
            return
        }
        returnsBoolean.forEach { method ->
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.result = true
                }
            })
        }
    }
}
