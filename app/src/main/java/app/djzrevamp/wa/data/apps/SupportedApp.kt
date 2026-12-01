package app.djzrevamp.wa.data.apps

/**
 * Hard-coded set of WhatsApp-family packages the module can hook.
 * Pulled from the manifest `<queries>` and the strings around `apps_section_official`.
 */
enum class SupportedApp(val pkg: String, val displayName: String, val official: Boolean) {
    WhatsApp("com.whatsapp", "WhatsApp", official = true),
    WhatsAppBusiness("com.whatsapp.w4b", "WhatsApp Business", official = true),
    ;

    companion object {
        val byPkg: Map<String, SupportedApp> = entries.associateBy { it.pkg }
    }
}
