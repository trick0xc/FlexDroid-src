package app.djzrevamp.wa.data.root

/**
 * Supported root/Xposed loader apps, matching the manifest `<queries>` block
 * and the `root_*` strings. Each loader has an app package the installer /
 * manager runs under.
 */
enum class RootLoader(val displayName: String, val packages: List<String>) {
    Magisk("Magisk", listOf("com.topjohnwu.magisk", "io.github.huskydg.magisk", "io.github.vvb2060.magisk")),
    KernelSU("KernelSU", listOf("me.weishu.kernelsu", "com.rifsxd.ksunext")),
    APatch("APatch", listOf("me.bmax.apatch", "me.garfieldhan.apatch.next")),
    ;
}
