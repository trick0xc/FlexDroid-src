package com.waplus.xposed.xposed.hooks

import com.waplus.xposed.data.features.Feature
import com.waplus.xposed.xposed.FeatureHook
import com.waplus.xposed.xposed.HookContext
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

/**
 * Example hook — enable the "chat preview on long-press" flow that WA ships
 * behind an A/B flag. We flip the client-side gate so the long-press menu
 * always offers "Preview".
 *
 * Symbol resolution is deliberately defensive: WA's ABProps/Conversation
 * classes move between releases. We fall back gracefully if we can't find
 * them.
 */
object ChatPreviewHook : FeatureHook {
    override val feature: Feature = Feature.ChatPreview

    override fun install(ctx: HookContext) {
        val abProps = runCatching { XposedHelpers.findClass("com.whatsapp.yo.ABProps", ctx.classLoader) }.getOrNull()
            ?: runCatching { XposedHelpers.findClass("com.whatsapp.ABProps", ctx.classLoader) }.getOrNull()
            ?: run {
                XposedBridge.log("WAplus: ChatPreview — ABProps class not found")
                return
            }

        val previewMethods = abProps.declaredMethods.filter {
            it.returnType == java.lang.Boolean.TYPE &&
                it.name.lowercase().contains("preview") &&
                it.parameterCount == 0
        }

        if (previewMethods.isEmpty()) {
            XposedBridge.log("WAplus: ChatPreview — no preview methods found on ${abProps.name}")
            return
        }

        previewMethods.forEach { method ->
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.result = true
                }
            })
        }
    }
}
