package io.github.libxposed.api

/**
 * Local stub for the published `io.github.libxposed:api` surface. It
 * mirrors the small subset the port touches (`Hooker`, `log`) so the
 * in-process hook classes under `app.djzrevamp.wa.features.*.module.*`
 * compile without the real artifact — which, like `:service`, requires
 * compileSdk 37 and a newer AGP. Replace with the published AAR once the
 * toolchain is bumped.
 */
interface XposedInterface {
    fun log(message: String)

    fun interface Hooker {
        fun beforeInvocation(context: Any?): Any?
    }
}
