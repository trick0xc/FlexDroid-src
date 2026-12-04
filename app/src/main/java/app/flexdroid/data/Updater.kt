package app.flexdroid.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Finds new versions of the app in the releases of the public repository,
 * downloads the APK and installs it with root. Every call blocks.
 */
object Updater {

    private const val REPOSITORY = "dhg0x/FlexDroid"
    private const val LATEST = "https://api.github.com/repos/$REPOSITORY/releases/latest"

    /** Downloads are only taken from the releases of the repository itself. */
    private const val DOWNLOADS = "https://github.com/$REPOSITORY/releases/download/"

    class Release(val version: String, val notes: String, val apkUrl: String, val pageUrl: String)

    /** The newest published release, or null when it carries no APK. */
    fun latest(): Release? {
        val connection = URL(LATEST).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (connection.responseCode != 200) throw java.io.IOException("HTTP ${connection.responseCode}")
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val url = assets.getJSONObject(i).optString("browser_download_url")
                if (url.startsWith(DOWNLOADS) && url.endsWith(".apk")) {
                    return Release(
                        version = json.optString("tag_name").removePrefix("v"),
                        notes = json.optString("body").trim(),
                        apkUrl = url,
                        pageUrl = json.optString("html_url")
                    )
                }
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    class Past(val version: String, val date: String, val notes: String, val time: Long)

    /** The published versions, newest first, for the list of what changed. */
    fun history(): List<Past> {
        val connection = URL("https://api.github.com/repos/$REPOSITORY/releases?per_page=30").openConnection()
            as HttpURLConnection
        try {
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (connection.responseCode != 200) throw java.io.IOException("HTTP ${connection.responseCode}")
            val all = org.json.JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            val result = ArrayList<Past>()
            for (i in 0 until all.length()) {
                val json = all.getJSONObject(i)
                if (json.optBoolean("draft")) continue
                result += Past(
                    version = json.optString("tag_name").removePrefix("v"),
                    date = json.optString("published_at").take(10),
                    notes = json.optString("body").trim(),
                    // The moment itself, so that it is shown as a day of the phone's own time zone.
                    time = runCatching {
                        java.time.Instant.parse(json.optString("published_at")).toEpochMilli()
                    }.getOrDefault(0)
                )
            }
            return result
        } finally {
            connection.disconnect()
        }
    }

    /** Compares the numbers of two versions such as "0.10.1" and "0.9.0 (abc1234)". */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(text: String) = Regex("^[0-9]+(\\.[0-9]+)*").find(text.trim())?.value
            ?.split('.')?.map { it.toIntOrNull() ?: 0 }.orEmpty()
        val a = parts(candidate)
        val b = parts(current)
        if (a.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Saves the release's APK in the cache; [progress] gets 0..100 as it arrives. */
    fun download(context: Context, release: Release, progress: (Int) -> Unit): File {
        val target = File(context.cacheDir, "update.apk")
        val connection = URL(release.apkUrl).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            if (connection.responseCode != 200) throw java.io.IOException("HTTP ${connection.responseCode}")
            val total = connection.contentLengthLong
            var done = 0L
            var shown = -1
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            progress(percent)
                        }
                    }
                }
            }
            return target
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Installs the APK over the running app. The system only accepts it when it is signed
     * like the installed one. On success the app is closed by the system, so this
     * normally only returns when something went wrong.
     */
    fun install(file: File): Pair<Boolean, String> {
        val path = file.absolutePath
        // The path goes into a root shell command; it is the app's own cache file.
        if (!path.matches(Regex("[A-Za-z0-9._/-]+"))) return Pair(false, "bad path")
        return Root.run("cat $path | pm install -r -S ${file.length()}")
    }
}
