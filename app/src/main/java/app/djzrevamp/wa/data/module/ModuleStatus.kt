package app.djzrevamp.wa.data.module

/** Three-state module health as surfaced to the UI banner and the Home header. */
enum class ModuleStatus {
    /** Xposed service bound and reported module enabled. */
    Enabled,
    /** Xposed service bound but module disabled in LSPosed UI. */
    Disabled,
    /** LSPosed service is not reachable from this process. */
    Unavailable,
}
