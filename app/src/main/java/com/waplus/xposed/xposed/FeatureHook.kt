package com.waplus.xposed.xposed

import com.waplus.xposed.data.features.Feature

/**
 * A single feature's hook. Implementations:
 *  - declare which [Feature] they're bound to (checked once at registration)
 *  - get called on package load only when that feature's toggle is ON
 *  - may fail with `Throwable`s; the registry catches and logs
 */
interface FeatureHook {
    val feature: Feature
    fun install(ctx: HookContext)
}
