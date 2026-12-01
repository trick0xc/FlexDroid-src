package com.waplus.xposed.xposed

import com.waplus.xposed.data.features.Feature
import com.waplus.xposed.xposed.hooks.ChatPreviewHook
import com.waplus.xposed.xposed.hooks.StickerSoundHook
import de.robv.android.xposed.XposedBridge

/**
 * Central list of hooks. Adding a new feature hook means:
 *   1. write a class implementing [FeatureHook]
 *   2. add it to [all]
 * The registry takes care of toggle checks, exception isolation and logging.
 */
object HookRegistry {

    private val all: List<FeatureHook> = listOf(
        StickerSoundHook,
        ChatPreviewHook,
    )

    /** Hooks whose [FeatureHook.feature] is currently enabled in the UI. */
    fun installEnabled(ctx: HookContext) {
        for (hook in all) {
            if (!ctx.isEnabled(hook.feature)) continue
            runHook(ctx, hook)
        }
    }

    private fun runHook(ctx: HookContext, hook: FeatureHook) {
        try {
            hook.install(ctx)
            XposedBridge.log("WAplus: installed ${hook.feature.key}")
        } catch (t: Throwable) {
            XposedBridge.log("WAplus: ${hook.feature.key} failed — ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** Quick sanity: every hook must be bound to a declared feature. */
    init {
        val keys = Feature.byKey.keys
        for (h in all) check(h.feature.key in keys) { "Hook ${h::class.simpleName} bound to unknown feature ${h.feature.key}" }
    }
}
