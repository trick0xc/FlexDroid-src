package app.flexdroid.data

import android.content.Context
import app.flexdroid.model.Patch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * The shared patch library, kept in a Firebase project (Firestore plus anonymous
 * sign-in) and reached over plain HTTPS. Every call blocks, so use a background thread.
 *
 * The project id and the API key identify the project; they are not secrets.
 * What each device may do is decided by the Firestore security rules.
 */
object Cloud {

    private const val PROJECT = "flexdroid"
    private const val API_KEY = "AIzaSyA85tm2RoOU-SQO9iSKGMpz1OTchAVx0Dw"
    private const val DOCUMENTS = "projects/$PROJECT/databases/(default)/documents"
    private const val FIRESTORE = "https://firestore.googleapis.com/v1/$DOCUMENTS"
    private const val COLLECTION = "patches"
    private const val MAX_LISTED = 300

    /** Largest patch text the rules accept. */
    const val MAX_JSON = 100_000

    class Entry(
        val id: String,
        val name: String,
        val description: String,
        val author: String,
        val packageName: String,
        val appVersion: String,
        val json: String,
        val ownerUid: String,
        val downloads: Long
    )

    class CloudException(message: String) : Exception(message)

    private fun prefs(context: Context) = context.getSharedPreferences("cloud", Context.MODE_PRIVATE)

    /** This device's anonymous id, or null before the first successful call. */
    fun uid(context: Context): String? = prefs(context).getString("uid", null)

    /** The newest patches of every app. */
    fun list(context: Context): List<Entry> {
        val query = JSONObject().put(
            "structuredQuery",
            JSONObject()
                .put("from", JSONArray().put(JSONObject().put("collectionId", COLLECTION)))
                .put(
                    "orderBy",
                    JSONArray().put(
                        JSONObject()
                            .put("field", JSONObject().put("fieldPath", "createdAt"))
                            .put("direction", "DESCENDING")
                    )
                )
                .put("limit", MAX_LISTED)
        )
        val answer = JSONArray(request(context, "POST", "$FIRESTORE:runQuery", query))
        val result = ArrayList<Entry>()
        for (i in 0 until answer.length()) {
            val document = answer.getJSONObject(i).optJSONObject("document") ?: continue
            val fields = document.optJSONObject("fields") ?: continue
            result += Entry(
                id = document.getString("name").substringAfterLast('/'),
                name = text(fields, "name"),
                description = text(fields, "description"),
                author = text(fields, "author"),
                packageName = text(fields, "packageName"),
                appVersion = text(fields, "appVersion"),
                json = text(fields, "json"),
                ownerUid = text(fields, "ownerUid"),
                downloads = fields.optJSONObject("downloads")?.optString("integerValue")?.toLongOrNull() ?: 0
            )
        }
        return result
    }

    /** Sends a copy of the patch. The creation time is filled in by the server. */
    fun publish(context: Context, patch: Patch, appVersion: String) {
        val json = patch.toJson().toString()
        if (json.length > MAX_JSON) throw CloudException("too large")
        val owner = signIn(context).second
        val fields = JSONObject()
            .put("name", string(patch.name.take(60)))
            .put("description", string(patch.description.take(500)))
            .put("author", string(patch.author.take(40)))
            .put("packageName", string(patch.packageName))
            .put("appVersion", string(appVersion.take(60)))
            .put("json", string(json))
            .put("ownerUid", string(owner))
            .put("downloads", JSONObject().put("integerValue", "0"))
        val write = JSONObject()
            .put(
                "update",
                JSONObject().put("name", "$DOCUMENTS/$COLLECTION/${UUID.randomUUID()}").put("fields", fields)
            )
            .put("currentDocument", JSONObject().put("exists", false))
            .put(
                "updateTransforms",
                JSONArray().put(
                    JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME")
                )
            )
        commit(context, write)
    }

    /** Removes a patch this device published. The rules refuse anyone else's. */
    fun delete(context: Context, id: String) {
        request(context, "DELETE", "$FIRESTORE/$COLLECTION/${checked(id)}", null)
    }

    /** Adds one to the download counter. */
    fun countDownload(context: Context, id: String) {
        val write = JSONObject().put(
            "transform",
            JSONObject()
                .put("document", "$DOCUMENTS/$COLLECTION/${checked(id)}")
                .put(
                    "fieldTransforms",
                    JSONArray().put(
                        JSONObject()
                            .put("fieldPath", "downloads")
                            .put("increment", JSONObject().put("integerValue", "1"))
                    )
                )
        )
        commit(context, write)
    }

    private fun commit(context: Context, write: JSONObject) {
        request(context, "POST", "$FIRESTORE:commit", JSONObject().put("writes", JSONArray().put(write)))
    }

    /** Document ids come from the server; accept only the characters an id may have in a URL. */
    private fun checked(id: String): String {
        if (!id.matches(Regex("[A-Za-z0-9_-]{1,100}"))) throw CloudException("bad id")
        return id
    }

    private fun string(value: String) = JSONObject().put("stringValue", value)

    private fun text(fields: JSONObject, name: String): String =
        fields.optJSONObject(name)?.optString("stringValue").orEmpty()

    /**
     * The token and id of this device's anonymous account, created on first use
     * and renewed when the token is about to expire.
     */
    @Synchronized
    private fun signIn(context: Context): Pair<String, String> {
        val prefs = prefs(context)
        val token = prefs.getString("token", null)
        val uid = prefs.getString("uid", null)
        val refresh = prefs.getString("refresh", null)
        if (token != null && uid != null && System.currentTimeMillis() < prefs.getLong("expires", 0)) {
            return Pair(token, uid)
        }
        val (newToken, newRefresh, newUid, seconds) = if (refresh != null && uid != null) {
            val answer = JSONObject(
                http(
                    "POST", "https://securetoken.googleapis.com/v1/token?key=$API_KEY",
                    "grant_type=refresh_token&refresh_token=" + java.net.URLEncoder.encode(refresh, "UTF-8"),
                    "application/x-www-form-urlencoded", null
                )
            )
            Session(answer.getString("id_token"), answer.getString("refresh_token"), uid, answer.optLong("expires_in", 3600))
        } else {
            val answer = JSONObject(
                http(
                    "POST", "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$API_KEY",
                    JSONObject().put("returnSecureToken", true).toString(), "application/json", null
                )
            )
            Session(
                answer.getString("idToken"), answer.getString("refreshToken"),
                answer.getString("localId"), answer.optString("expiresIn").toLongOrNull() ?: 3600
            )
        }
        prefs.edit()
            .putString("token", newToken)
            .putString("refresh", newRefresh)
            .putString("uid", newUid)
            // Renewed a minute early, so a token never expires halfway through a call.
            .putLong("expires", System.currentTimeMillis() + (seconds - 60) * 1000)
            .apply()
        return Pair(newToken, newUid)
    }

    private data class Session(val token: String, val refresh: String, val uid: String, val seconds: Long)

    private fun request(context: Context, method: String, url: String, body: JSONObject?): String =
        http(method, url, body?.toString(), "application/json", signIn(context).first)

    private fun http(method: String, url: String, body: String?, contentType: String, token: String?): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val answer = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw CloudException(errorText(answer, code))
            return answer
        } catch (e: java.io.IOException) {
            throw CloudException(e.message ?: e.javaClass.simpleName)
        } finally {
            connection.disconnect()
        }
    }

    /** The server's own words for the failure, e.g. PERMISSION_DENIED or CONFIGURATION_NOT_FOUND. */
    private fun errorText(answer: String, code: Int): String = runCatching {
        val trimmed = answer.trim()
        val root = if (trimmed.startsWith("[")) JSONArray(trimmed).getJSONObject(0) else JSONObject(trimmed)
        val error = root.getJSONObject("error")
        error.optString("status").ifEmpty { error.optString("message") }.ifEmpty { "HTTP $code" }
    }.getOrDefault("HTTP $code")
}
