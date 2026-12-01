package com.waplus.xposed.data.apps

/**
 * Which WhatsApp variants the module hooks into.
 * The UI's app pill at the bottom of the Features screen is driven by this.
 */
enum class TargetApp(val packageName: String, val displayName: String) {
    Global(packageName = "*", displayName = "Global"),
    WhatsApp(packageName = "com.whatsapp", displayName = "WhatsApp"),
    WhatsAppBusiness(packageName = "com.whatsapp.w4b", displayName = "WhatsApp Business"),
    ;

    companion object {
        val hookedPackages: Set<String> = setOf(WhatsApp.packageName, WhatsAppBusiness.packageName)
        fun byPackage(pkg: String): TargetApp? = entries.firstOrNull { it.packageName == pkg }
    }
}
