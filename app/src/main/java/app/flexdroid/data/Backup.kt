package app.flexdroid.data

import android.content.Context
import app.flexdroid.model.Patch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything worth carrying to another phone in one file: the patches, how the app looks and
 * behaves, and the assistant's profile. The key of the assistant is left out on purpose: a
 * backup gets sent around, and a key in it would go along.
 */
object Backup {

    const val MARK = "flexdroid_backup"

    private val SETTINGS = listOf("theme", "accent", "text_size", "auto_restart", "auto_update", "author")
    private val ASSISTANT = listOf("profile_name", "profile_text")

    private fun copy(context: Context, file: String, keys: List<String>): JSONObject {
        val all = context.getSharedPreferences(file, Context.MODE_PRIVATE).all
        val out = JSONObject()
        for (key in keys) {
            when (val value = all[key]) {
                is String -> out.put(key, value)
                is Boolean -> out.put(key, value)
                is Float -> out.put(key, value.toDouble())
            }
        }
        return out
    }

    fun export(context: Context, patches: List<Patch>): String = JSONObject()
        .put(MARK, 1)
        .put("patches", JSONArray(Patch.listToJson(patches)))
        .put("settings", copy(context, "settings", SETTINGS))
        .put("assistant", copy(context, "ai", ASSISTANT))
        .toString()

    /** The patches of a backup file, or null when [text] is not one. */
    fun patches(text: String): List<Patch>? = runCatching {
        val json = JSONObject(text)
        if (!json.has(MARK)) return null
        Patch.listFromJson(json.optJSONArray("patches")?.toString() ?: "[]")
    }.getOrNull()

    /** Puts the settings of a backup back; true when it had any. */
    fun restoreSettings(context: Context, text: String): Boolean = runCatching {
        val json = JSONObject(text)
        var any = false
        fun put(file: String, section: String, keys: List<String>) {
            val from = json.optJSONObject(section) ?: return
            val edit = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
            for (key in keys) {
                when (val value = from.opt(key)) {
                    is String -> edit.putString(key, value.take(2000))
                    is Boolean -> edit.putBoolean(key, value)
                    is Number -> edit.putFloat(key, value.toFloat())
                    else -> continue
                }
                any = true
            }
            edit.apply()
        }
        put("settings", "settings", SETTINGS)
        put("ai", "assistant", ASSISTANT)
        any
    }.getOrDefault(false)
}
