package app.flexdroid.data

import android.content.Context
import app.flexdroid.model.Patch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * The shared patch library, kept in a Firebase project (Firestore plus e-mail
 * accounts) and reached over plain HTTPS. Anyone can browse and download;
 * publishing needs an account. Every call blocks, so use a background thread.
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

    private const val IDENTITY = "https://identitytoolkit.googleapis.com/v1/accounts"

    /** Thrown by calls that need an account when nobody is signed in. */
    const val NOT_SIGNED_IN = "NOT_SIGNED_IN"

    private fun prefs(context: Context) = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    /** The id of the signed-in account, or null. */
    fun uid(context: Context): String? = prefs(context).getString("uid", null)

    /** The e-mail of the signed-in account, or null. */
    fun email(context: Context): String? = prefs(context).getString("email", null)

    fun createAccount(context: Context, email: String, password: String) =
        enter(context, "$IDENTITY:signUp", email, password)

    fun signIn(context: Context, email: String, password: String) =
        enter(context, "$IDENTITY:signInWithPassword", email, password)

    /** Asks Firebase to e-mail a link for choosing a new password. */
    fun resetPassword(email: String) {
        http(
            "POST", "$IDENTITY:sendOobCode?key=$API_KEY",
            JSONObject().put("requestType", "PASSWORD_RESET").put("email", email).toString(),
            "application/json", null
        )
    }

    fun signOut(context: Context) = prefs(context).edit().clear().apply()

    /** Only the tokens are kept on the device, never the password. */
    @Synchronized
    private fun enter(context: Context, url: String, email: String, password: String) {
        val answer = JSONObject(
            http(
                "POST", "$url?key=$API_KEY",
                JSONObject().put("email", email).put("password", password).put("returnSecureToken", true).toString(),
                "application/json", null
            )
        )
        val seconds = answer.optString("expiresIn").toLongOrNull() ?: 3600
        prefs(context).edit()
            .putString("token", answer.getString("idToken"))
            .putString("refresh", answer.getString("refreshToken"))
            .putString("uid", answer.getString("localId"))
            .putString("email", answer.optString("email", email))
            .putLong("expires", System.currentTimeMillis() + (seconds - 60) * 1000)
            .apply()
    }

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
        val answer = JSONArray(http("POST", "$FIRESTORE:runQuery", query.toString(), "application/json", null))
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

    /**
     * Sends the patch and returns its id in the library. A patch this account already
     * published (its [Patch.cloudId]) is updated in place; otherwise a new entry is made.
     */
    fun publish(context: Context, patch: Patch, appVersion: String): String {
        val json = patch.copy(cloudId = "").toJson().toString()
        if (json.length > MAX_JSON) throw CloudException("TOO_LARGE")
        val (token, owner) = session(context)
        val fields = JSONObject()
            .put("name", string(patch.name.take(60)))
            .put("description", string(patch.description.take(500)))
            .put("author", string(patch.author.take(40)))
            .put("packageName", string(patch.packageName))
            .put("appVersion", string(appVersion.take(60)))
            .put("json", string(json))

        if (patch.cloudId.isNotEmpty()) {
            val mask = listOf("name", "description", "author", "packageName", "appVersion", "json")
                .joinToString("&") { "updateMask.fieldPaths=$it" }
            val updated = runCatching {
                http(
                    "PATCH", "$FIRESTORE/$COLLECTION/${checked(patch.cloudId)}?$mask&currentDocument.exists=true",
                    JSONObject().put("fields", fields).toString(), "application/json", token
                )
            }
            if (updated.isSuccess) return patch.cloudId
            // Removed from the library in the meantime: publish it again as a new entry.
            if (updated.exceptionOrNull()?.message != "NOT_FOUND") throw updated.exceptionOrNull()!!
        }

        val id = UUID.randomUUID().toString()
        fields.put("ownerUid", string(owner)).put("downloads", JSONObject().put("integerValue", "0"))
        val write = JSONObject()
            .put("update", JSONObject().put("name", "$DOCUMENTS/$COLLECTION/$id").put("fields", fields))
            .put("currentDocument", JSONObject().put("exists", false))
            .put(
                "updateTransforms",
                JSONArray().put(
                    JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME")
                )
            )
        commit(write, token)
        return id
    }

    /** Removes a patch this account published. The rules refuse anyone else's. */
    fun delete(context: Context, id: String) {
        http("DELETE", "$FIRESTORE/$COLLECTION/${checked(id)}", null, "application/json", session(context).first)
    }

    /** Adds one to the download counter. Needs no account. */
    fun countDownload(id: String) {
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
        commit(write, null)
    }

    private fun commit(write: JSONObject, token: String?) {
        http(
            "POST", "$FIRESTORE:commit",
            JSONObject().put("writes", JSONArray().put(write)).toString(), "application/json", token
        )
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
     * The token and id of the signed-in account; the token is renewed when it is about to expire.
     * @throws CloudException with [NOT_SIGNED_IN] when nobody is signed in
     */
    @Synchronized
    private fun session(context: Context): Pair<String, String> {
        val prefs = prefs(context)
        val uid = prefs.getString("uid", null)
        val refresh = prefs.getString("refresh", null)
        if (uid == null || refresh == null) throw CloudException(NOT_SIGNED_IN)
        val token = prefs.getString("token", null)
        if (token != null && System.currentTimeMillis() < prefs.getLong("expires", 0)) return Pair(token, uid)

        val answer = JSONObject(
            http(
                "POST", "https://securetoken.googleapis.com/v1/token?key=$API_KEY",
                "grant_type=refresh_token&refresh_token=" + java.net.URLEncoder.encode(refresh, "UTF-8"),
                "application/x-www-form-urlencoded", null
            )
        )
        val newToken = answer.getString("id_token")
        prefs.edit()
            .putString("token", newToken)
            .putString("refresh", answer.getString("refresh_token"))
            // Renewed a minute early, so a token never expires halfway through a call.
            .putLong("expires", System.currentTimeMillis() + (answer.optLong("expires_in", 3600) - 60) * 1000)
            .apply()
        return Pair(newToken, uid)
    }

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
