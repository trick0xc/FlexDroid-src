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
        val ownerUid: String,
        val downloads: Long,
        val reports: Long,
        /** How many units the patch has and whether any of them carries code. */
        val units: Int,
        val hasCode: Boolean,
        /** Votes from people who downloaded it. */
        val works: Long,
        val fails: Long,
        /** The newest first votes, newest first: '1' for works, '0' for does not. Ten at most. */
        val recent: String,
        /** Downloads on [trendDay], a day in UTC written as the server writes it (2026-12-4). */
        val trendDay: String = "",
        val trend: Long = 0,
        /** "approved", "rejected" or empty while nobody looked at it; who decided and why. */
        val status: String = "",
        val statusBy: String = "",
        val statusNote: String = "",
        /** Entries published before the units moved to their own document still carry them here. */
        val legacyJson: String,
        /** When it was first published and last changed, in milliseconds. */
        val createdAt: Long,
        val updatedAt: Long
    )

    class CloudException(message: String) : Exception(message)

    private const val IDENTITY = "https://identitytoolkit.googleapis.com/v1/accounts"

    /** Thrown by calls that need an account when nobody is signed in. */
    const val NOT_SIGNED_IN = "NOT_SIGNED_IN"

    /** The account's e-mail was not confirmed yet. */
    const val NOT_VERIFIED = "NOT_VERIFIED"

    /** The account has no author name yet. */
    const val NO_NAME = "NO_NAME"
    const val NAME_TAKEN = "NAME_TAKEN"
    const val BAD_NAME = "BAD_NAME"
    const val ALREADY_REPORTED = "ALREADY_REPORTED"

    /** The account already used its downloads for today. */
    const val DAILY_LIMIT = "DAILY_LIMIT"

    /** The patch was removed from the library after the list was loaded. */
    const val GONE = "GONE"

    /** New patches an account can download per day. The rules enforce it; this is for the texts. */
    const val DOWNLOADS_PER_DAY = 10

    /** A patch reported by this many accounts is no longer listed. */
    const val REPORT_LIMIT = 5

    private const val JSON = "application/json"

    private fun prefs(context: Context) = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    /** The id of the signed-in account, or null. */
    fun uid(context: Context): String? = prefs(context).getString("uid", null)

    /** The e-mail of the signed-in account, or null. */
    fun email(context: Context): String? = prefs(context).getString("email", null)

    /** The author name that belongs to the signed-in account, or empty. */
    fun name(context: Context): String = prefs(context).getString("name", "").orEmpty()

    /** Whether the account's e-mail is known to be confirmed. */
    fun verified(context: Context): Boolean = prefs(context).getBoolean("verified", false)

    fun createAccount(context: Context, email: String, password: String) {
        enter(context, "$IDENTITY:signUp", email, password)
        // The account exists even if this e-mail fails; it can be sent again from the settings.
        runCatching { sendVerification(context) }
    }

    fun signIn(context: Context, email: String, password: String) {
        enter(context, "$IDENTITY:signInWithPassword", email, password)
        runCatching { refreshProfile(context) }
    }

    /** E-mails the link that confirms the account's address. */
    fun sendVerification(context: Context) {
        http(
            "POST", "$IDENTITY:sendOobCode?key=$API_KEY",
            JSONObject().put("requestType", "VERIFY_EMAIL").put("idToken", session(context).first).toString(),
            JSON, null
        )
    }

    /** Asks the server whether the e-mail was confirmed and which author name the account has. */
    fun refreshProfile(context: Context) {
        val (token, uid) = session(context)
        if (!verified(context)) {
            val answer = JSONObject(
                http("POST", "$IDENTITY:lookup?key=$API_KEY", JSONObject().put("idToken", token).toString(), JSON, null)
            )
            if (answer.optJSONArray("users")?.optJSONObject(0)?.optBoolean("emailVerified") == true) {
                // The token in use was issued before the confirmation; force a new one.
                prefs(context).edit().putBoolean("verified", true).putLong("expires", 0).apply()
            }
        }
        if (name(context).isEmpty()) {
            val found = runCatching { http("GET", "$FIRESTORE/users/${checked(uid)}", null, JSON, null) }
            if (found.isSuccess) {
                val fields = JSONObject(found.getOrThrow()).optJSONObject("fields") ?: JSONObject()
                prefs(context).edit().putString("name", text(fields, "name")).apply()
            } else if (found.exceptionOrNull()?.message != "NOT_FOUND") {
                throw found.exceptionOrNull()!!
            }
        }
    }

    /**
     * Takes an author name for the account. A name belongs to one account only and an
     * account keeps its name for good.
     */
    fun claimName(context: Context, name: String) {
        if (!name.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]{2,23}"))) throw CloudException(BAD_NAME)
        val (token, uid) = verifiedSession(context)
        if (name(context).isNotEmpty()) return
        val key = name.lowercase(java.util.Locale.ROOT)
        val taken = runCatching { http("GET", "$FIRESTORE/authors/$key", null, JSON, null) }
        if (taken.isSuccess) throw CloudException(NAME_TAKEN)
        if (taken.exceptionOrNull()?.message != "NOT_FOUND") throw taken.exceptionOrNull()!!
        fun create(path: String, fields: JSONObject) = JSONObject()
            .put("update", JSONObject().put("name", "$DOCUMENTS/$path").put("fields", fields))
            .put("currentDocument", JSONObject().put("exists", false))
        commit(
            listOf(
                create("authors/$key", JSONObject().put("uid", string(uid)).put("name", string(name))),
                create("users/$uid", JSONObject().put("name", string(name)))
            ),
            token
        )
        prefs(context).edit().putString("name", name).apply()
    }

    /** Like [session], for calls the rules only accept from a confirmed e-mail. */
    private fun verifiedSession(context: Context): Pair<String, String> {
        session(context)
        if (!verified(context) || name(context).isEmpty()) refreshProfile(context)
        if (!verified(context)) throw CloudException(NOT_VERIFIED)
        return session(context)
    }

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
                ownerUid = text(fields, "ownerUid"),
                downloads = number(fields, "downloads"),
                reports = number(fields, "reports"),
                units = number(fields, "units").toInt(),
                hasCode = fields.optJSONObject("hasCode")?.optBoolean("booleanValue") == true,
                works = number(fields, "works"),
                fails = number(fields, "fails"),
                recent = text(fields, "recent"),
                trendDay = text(fields, "trendDay"),
                trend = number(fields, "trend"),
                status = text(fields, "status"),
                statusBy = text(fields, "statusBy"),
                statusNote = text(fields, "statusNote"),
                legacyJson = text(fields, "json"),
                createdAt = time(fields, "createdAt"),
                // Entries published before the field existed only have the first date.
                updatedAt = time(fields, "updatedAt").takeIf { it > 0 } ?: time(fields, "createdAt")
            )
        }
        return result
    }

    /**
     * Sends the patch and returns its id in the library. A patch this account already
     * published (its [Patch.cloudId]) is updated in place; otherwise a new entry is made.
     * The description goes to the public list; the units go to a separate document that
     * only accounts that downloaded the patch can read.
     */
    fun publish(context: Context, patch: Patch, appVersion: String): String {
        val json = patch.copy(cloudId = "", sourceId = "", sourceStamp = 0).toJson().toString()
        if (json.length > MAX_JSON) throw CloudException("TOO_LARGE")
        val (token, owner) = verifiedSession(context)
        val author = name(context)
        if (author.isEmpty()) throw CloudException(NO_NAME)
        val fields = JSONObject()
            .put("name", string(patch.name.take(60)))
            .put("description", string(patch.description.take(500)))
            .put("author", string(author))
            .put("packageName", string(patch.packageName))
            .put("appVersion", string(appVersion.take(60)))
            .put("units", integer(patch.units.size))
            .put("hasCode", JSONObject().put("booleanValue", patch.units.any { it.script.isNotBlank() }))
        fun stamp(vararg names: String) = JSONArray().apply {
            names.forEach { put(JSONObject().put("fieldPath", it).put("setToServerValue", "REQUEST_TIME")) }
        }
        fun contents(id: String) = JSONObject().put(
            "update",
            JSONObject().put("name", "$DOCUMENTS/contents/$id")
                .put("fields", JSONObject().put("json", string(json)).put("ownerUid", string(owner)))
        )

        if (patch.cloudId.isNotEmpty()) {
            val there = runCatching { http("GET", "$FIRESTORE/$COLLECTION/${checked(patch.cloudId)}", null, JSON, null) }
            if (there.isSuccess) {
                // "json" is in the mask without a value: entries from before the units moved
                // to their own document lose the copy they had in the public list.
                val mask = JSONArray(
                    listOf("name", "description", "author", "packageName", "appVersion", "units", "hasCode", "json")
                )
                val write = JSONObject()
                    .put("update", JSONObject().put("name", "$DOCUMENTS/$COLLECTION/${patch.cloudId}").put("fields", fields))
                    .put("updateMask", JSONObject().put("fieldPaths", mask))
                    .put("currentDocument", JSONObject().put("exists", true))
                    .put("updateTransforms", stamp("updatedAt"))
                commit(listOf(write, contents(patch.cloudId)), token)
                return patch.cloudId
            }
            // Removed from the library in the meantime: publish it again as a new entry.
            if (there.exceptionOrNull()?.message != "NOT_FOUND") throw there.exceptionOrNull()!!
        }

        val id = UUID.randomUUID().toString()
        fields.put("ownerUid", string(owner))
            .put("downloads", integer(0)).put("reports", integer(0))
            .put("works", integer(0)).put("fails", integer(0)).put("recent", string(""))
        val write = JSONObject()
            .put("update", JSONObject().put("name", "$DOCUMENTS/$COLLECTION/$id").put("fields", fields))
            .put("currentDocument", JSONObject().put("exists", false))
            .put("updateTransforms", stamp("createdAt", "updatedAt"))
        commit(listOf(write, contents(id)), token)
        return id
    }

    /** What a download gives: the patch as text and how many new downloads are left today (null: not counted). */
    class Download(val json: String, val leftToday: Int?)

    /**
     * Gets the units of a patch. The first download of a patch by an account spends one of
     * its [DOWNLOADS_PER_DAY] daily tickets; later ones (to update it, or on another
     * device) do not, and neither does one's own patch. The rules enforce all of this.
     * @throws CloudException with [DAILY_LIMIT] when today's tickets are used up
     */
    fun download(context: Context, entry: Entry): Download {
        val (token, uid) = verifiedSession(context)
        val id = checked(entry.id)
        var left: Int? = null
        // The list on screen may be older than a removal.
        val there = runCatching { http("GET", "$FIRESTORE/$COLLECTION/$id", null, JSON, null) }
        if (there.exceptionOrNull()?.message == "NOT_FOUND") throw CloudException(GONE)
        val fresh = runCatching { JSONObject(there.getOrThrow()).optJSONObject("fields") }.getOrNull() ?: JSONObject()
        val granted = entry.ownerUid == uid ||
            runCatching { http("GET", "$FIRESTORE/grants/${uid}_$id", null, JSON, token) }.isSuccess
        if (!granted) {
            val day = serverDay()
            val counted = countedWrite(id, fresh, day)
            if (premiumNow(context, uid, token)) {
                // Premium: no daily limit, a grant with no ticket at all.
                val grant = createDoc(
                    "grants/${uid}_$id",
                    JSONObject().put("uid", string(uid)).put("patchId", string(id)).put("ticket", string("premium"))
                )
                val withTrend = runCatching { commit(listOf(grant, counted), token) }
                if (withTrend.isFailure) commit(listOf(grant, increment(id, "downloads", 1)), token)
                left = null
            } else {
                var slot = -1
                for (candidate in 0 until DOWNLOADS_PER_DAY) {
                    val used = runCatching { http("GET", "$FIRESTORE/tickets/${uid}_${day}_$candidate", null, JSON, token) }
                    if (used.isSuccess) continue
                    if (used.exceptionOrNull()?.message != "NOT_FOUND") throw used.exceptionOrNull()!!
                    slot = candidate
                    break
                }
                if (slot < 0) throw CloudException(DAILY_LIMIT)
                val ticketId = "${uid}_${day}_$slot"
                val ticket = createDoc(
                    "tickets/$ticketId",
                    JSONObject().put("uid", string(uid)).put("patchId", string(id)).put("slot", string(slot.toString()))
                )
                val grant = createDoc(
                    "grants/${uid}_$id",
                    JSONObject().put("uid", string(uid)).put("patchId", string(id)).put("ticket", string(ticketId))
                )
                val withTrend = runCatching { commit(listOf(ticket, grant, counted), token) }
                // Someone else downloading at the same moment makes the day's count stale: the
                // download still goes through, counted only in the total.
                if (withTrend.isFailure) commit(listOf(ticket, grant, increment(id, "downloads", 1)), token)
                left = DOWNLOADS_PER_DAY - 1 - slot
            }
        }
        val contents = runCatching { http("GET", "$FIRESTORE/contents/$id", null, JSON, token) }
        if (contents.isSuccess) {
            val document = JSONObject(contents.getOrThrow())
            return Download(text(document.optJSONObject("fields") ?: JSONObject(), "json"), left)
        }
        // An entry in the old format has no contents document: its units are in the entry itself.
        if (entry.legacyJson.isNotBlank()) return Download(entry.legacyJson, left)
        val reason = contents.exceptionOrNull()?.message
        throw if (reason == "NOT_FOUND" || reason == "PERMISSION_DENIED") CloudException(GONE)
        else contents.exceptionOrNull()!!
    }

    /**
     * Today's date for the server, as the rules write it in ticket ids. Taken from the
     * server's own clock so that a wrong clock on the device does not get a download refused.
     */
    private fun serverDay(): String {
        val connection = URL("$FIRESTORE/$COLLECTION?pageSize=1&mask.fieldPaths=name").openConnection() as HttpURLConnection
        val millis = try {
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.responseCode
            connection.getHeaderFieldDate("Date", System.currentTimeMillis())
        } catch (e: java.io.IOException) {
            System.currentTimeMillis()
        } finally {
            connection.disconnect()
        }
        val date = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC)
        return "${date.year}-${date.monthValue}-${date.dayOfMonth}"
    }

    /** This account's vote on a patch: true for "works", false for "does not work", null for none. */
    fun myVote(context: Context, id: String): Boolean? {
        val (token, uid) = session(context)
        val found = runCatching { http("GET", "$FIRESTORE/votes/${checked(id)}_$uid", null, JSON, token) }
        if (found.isFailure) return null
        val fields = JSONObject(found.getOrThrow()).optJSONObject("fields") ?: return null
        return fields.optJSONObject("works")?.optBoolean("booleanValue")
    }

    /**
     * Votes on a patch the account downloaded, or changes the vote it gave.
     * @return the vote the account had before, or null when this is its first
     */
    fun vote(context: Context, id: String, works: Boolean): Boolean? {
        val (token, uid) = verifiedSession(context)
        val before = myVote(context, id)
        if (before == works) return before
        val vote = JSONObject()
            .put(
                "update",
                JSONObject().put("name", "$DOCUMENTS/votes/${checked(id)}_$uid").put(
                    "fields",
                    JSONObject().put("uid", string(uid)).put("patchId", string(id))
                        .put("works", JSONObject().put("booleanValue", works))
                )
            )
            .put(
                "updateTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "updatedAt").put("setToServerValue", "REQUEST_TIME"))
            )
        val side = if (works) "works" else "fails"
        val other = if (works) "fails" else "works"
        // A changed vote leaves the side it was on; both counters go in a single write.
        val changes = JSONArray().apply {
            put(JSONObject().put("fieldPath", side).put("increment", integer(1)))
            if (before != null) put(JSONObject().put("fieldPath", other).put("increment", integer(-1)))
        }
        val counters = if (before != null) {
            JSONObject().put(
                "transform",
                JSONObject().put("document", "$DOCUMENTS/$COLLECTION/$id").put("fieldTransforms", changes)
            )
        } else {
            // A first vote also goes to the front of the newest votes, which the rules check
            // against the list as it is on the server.
            val now = JSONObject(http("GET", "$FIRESTORE/$COLLECTION/$id", null, JSON, null))
            val recent = ((if (works) "1" else "0") + text(now.optJSONObject("fields") ?: JSONObject(), "recent")).take(10)
            JSONObject()
                .put(
                    "update",
                    JSONObject().put("name", "$DOCUMENTS/$COLLECTION/$id")
                        .put("fields", JSONObject().put("recent", string(recent)))
                )
                .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("recent")))
                .put("updateTransforms", changes)
        }
        commit(listOf(vote, counters), token)
        return before
    }

    /** Tells whoever looks after the library that something is wrong with a patch. Once per account. */
    fun report(context: Context, id: String, reason: String) {
        val (token, uid) = verifiedSession(context)
        val reportId = "${checked(id)}_$uid"
        val before = runCatching { http("GET", "$FIRESTORE/reports/$reportId", null, JSON, token) }
        if (before.isSuccess) throw CloudException(ALREADY_REPORTED)
        if (before.exceptionOrNull()?.message != "NOT_FOUND") throw before.exceptionOrNull()!!
        val fields = JSONObject()
            .put("patchId", string(id)).put("uid", string(uid)).put("reason", string(reason.take(300)))
        val report = JSONObject()
            .put("update", JSONObject().put("name", "$DOCUMENTS/reports/$reportId").put("fields", fields))
            .put("currentDocument", JSONObject().put("exists", false))
            .put(
                "updateTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME"))
            )
        commit(listOf(report, increment(id, "reports", 1)), token)
    }

    class Comment(
        val id: String,
        val uid: String,
        val author: String,
        val text: String,
        val createdAt: Long,
        /** How many accounts found the comment useful. */
        val points: Long,
        /** Taken back by its writer, who still sees it and can put it back. */
        val deleted: Boolean = false,
        /** The comment this one answers, or empty. */
        val parent: String = ""
    )

    /** The newest comments on a patch. Needs no account. */
    fun comments(id: String): List<Comment> {
        val answer = JSONObject(
            http(
                "GET", "$FIRESTORE/$COLLECTION/${checked(id)}/comments?pageSize=100&orderBy=createdAt%20desc",
                null, JSON, null
            ).ifBlank { "{}" }
        )
        val documents = answer.optJSONArray("documents") ?: return emptyList()
        val result = ArrayList<Comment>()
        for (i in 0 until documents.length()) {
            val document = documents.getJSONObject(i)
            val fields = document.optJSONObject("fields") ?: continue
            result += Comment(
                id = document.getString("name").substringAfterLast('/'),
                uid = text(fields, "uid"),
                author = text(fields, "author"),
                text = text(fields, "text"),
                createdAt = time(fields, "createdAt"),
                points = number(fields, "points"),
                deleted = fields.optJSONObject("deleted")?.optBoolean("booleanValue") == true,
                parent = text(fields, "parent")
            )
        }
        return result
    }

    /**
     * The account's own points on these comments: 1 for, -1 against. Comments it gave
     * nothing to are left out. One request for all of them.
     */
    fun myLikes(context: Context, id: String, commentIds: List<String>): Map<String, Int> {
        if (commentIds.isEmpty()) return emptyMap()
        val (token, uid) = session(context)
        val names = JSONArray()
        commentIds.forEach { names.put("$DOCUMENTS/$COLLECTION/${checked(id)}/comments/${checked(it)}/likes/$uid") }
        val answer = JSONArray(
            http("POST", "$FIRESTORE:batchGet", JSONObject().put("documents", names).toString(), JSON, token)
        )
        val result = HashMap<String, Int>()
        for (i in 0 until answer.length()) {
            val found = answer.getJSONObject(i).optJSONObject("found") ?: continue
            val comment = found.getString("name").substringBeforeLast("/likes/").substringAfterLast('/')
            val down = found.optJSONObject("fields")?.optJSONObject("down")?.optBoolean("booleanValue") == true
            result[comment] = if (down) -1 else 1
        }
        return result
    }

    /**
     * Sets the account's point on a comment: [want] is 1, -1 or 0 to take it back;
     * [had] is what it was. The total changes in the same commit, or nothing does.
     */
    fun voteComment(context: Context, id: String, commentId: String, want: Int, had: Int) {
        if (want == had) return
        val (token, uid) = verifiedSession(context)
        val comment = "$DOCUMENTS/$COLLECTION/${checked(id)}/comments/${checked(commentId)}"
        val like = "$comment/likes/$uid"
        val first = if (want == 0) {
            JSONObject().put("delete", like).put("currentDocument", JSONObject().put("exists", true))
        } else {
            JSONObject()
                .put(
                    "update",
                    JSONObject().put("name", like).put(
                        "fields",
                        if (want < 0) JSONObject().put("down", JSONObject().put("booleanValue", true)) else JSONObject()
                    )
                )
                .put("currentDocument", JSONObject().put("exists", had != 0))
                .put(
                    "updateTransforms",
                    JSONArray().put(JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME"))
                )
        }
        val points = JSONObject().put(
            "transform",
            JSONObject().put("document", comment).put(
                "fieldTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "points").put("increment", integer(want - had)))
            )
        )
        commit(listOf(first, points), token)
    }

    /** The profile picture of an account as a small JPEG in Base64, or null. Needs no account. */
    fun avatar(uid: String): String? = runCatching {
        JSONObject(http("GET", "$FIRESTORE/avatars/${checked(uid)}", null, JSON, null))
            .optJSONObject("fields")?.optJSONObject("photo")?.optString("stringValue")?.ifEmpty { null }
    }.getOrNull()

    fun setAvatar(context: Context, photo: String) {
        val (token, uid) = verifiedSession(context)
        val write = JSONObject()
            .put(
                "update",
                JSONObject().put("name", "$DOCUMENTS/avatars/$uid").put("fields", JSONObject().put("photo", string(photo)))
            )
            .put(
                "updateTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "updatedAt").put("setToServerValue", "REQUEST_TIME"))
            )
        commit(listOf(write), token)
    }

    /** Sends the account's e-mail a link to choose a new password. */
    fun resetPassword(context: Context) {
        val address = email(context) ?: throw CloudException(NOT_SIGNED_IN)
        http(
            "POST", "$IDENTITY:sendOobCode?key=$API_KEY",
            JSONObject().put("requestType", "PASSWORD_RESET").put("email", address).toString(), JSON, null
        )
    }

    /** Adds a comment under the account's author name. */
    fun addComment(context: Context, id: String, comment: String, parent: String = "") {
        val (token, uid) = verifiedSession(context)
        val author = name(context)
        if (author.isEmpty()) throw CloudException(NO_NAME)
        val fields = JSONObject()
            .put("uid", string(uid)).put("author", string(author)).put("text", string(comment.take(500)))
            .put("points", integer(0))
        if (parent.isNotEmpty()) fields.put("parent", string(checked(parent)))
        val path = "$DOCUMENTS/$COLLECTION/${checked(id)}/comments/${UUID.randomUUID()}"
        val write = JSONObject()
            .put("update", JSONObject().put("name", path).put("fields", fields))
            .put("currentDocument", JSONObject().put("exists", false))
            .put(
                "updateTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME"))
            )
        commit(listOf(write), token)
    }

    /** Takes one's own comment back, or puts it back. The rules refuse anyone else's. */
    fun setCommentDeleted(context: Context, id: String, commentId: String, deleted: Boolean) {
        val path = "$DOCUMENTS/$COLLECTION/${checked(id)}/comments/${checked(commentId)}"
        val fields = JSONObject().put("deleted", JSONObject().put("booleanValue", deleted))
        val write = JSONObject()
            .put("update", JSONObject().put("name", path).put("fields", fields))
            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("deleted")))
            .put("currentDocument", JSONObject().put("exists", true))
        commit(listOf(write), session(context).first)
    }

    /** Whether this account is the one that moderates the library. The rules decide for real. */
    fun isModerator(context: Context): Boolean = name(context).equals(APP_OWNER, true)

    /** Approves a patch, or rejects it with a reason. Only the moderator's writes are accepted. */
    fun moderate(context: Context, id: String, approve: Boolean, note: String) {
        val fields = JSONObject()
            .put("status", string(if (approve) "approved" else "rejected"))
            .put("statusBy", string(name(context).take(40)))
            .put("statusNote", string(note.take(300)))
        val write = JSONObject()
            .put("update", JSONObject().put("name", "$DOCUMENTS/$COLLECTION/${checked(id)}").put("fields", fields))
            .put(
                "updateMask",
                JSONObject().put("fieldPaths", JSONArray().put("status").put("statusBy").put("statusNote"))
            )
            .put("currentDocument", JSONObject().put("exists", true))
        commit(listOf(write), session(context).first)
    }

    /** Today in UTC, written as the server writes days (no leading zeros). Blocks: asks the server's clock. */
    fun today(): String = serverDay()

    /** The name of the account that writes the app's update notes. */
    const val APP_OWNER = "dhg0x"

    class Update(val version: String, val notes: String, val createdAt: Long, val downloads: Long)

    /** What changed in each version of the app, newest first. Needs no account. */
    fun updates(): List<Update> {
        val answer = JSONObject(
            http("GET", "$FIRESTORE/updates?pageSize=50&orderBy=createdAt%20desc", null, JSON, null).ifBlank { "{}" }
        )
        val documents = answer.optJSONArray("documents") ?: return emptyList()
        val result = ArrayList<Update>()
        for (i in 0 until documents.length()) {
            val fields = documents.getJSONObject(i).optJSONObject("fields") ?: continue
            result += Update(
                text(fields, "version"), text(fields, "notes"), time(fields, "createdAt"), number(fields, "downloads")
            )
        }
        return result
    }

    private fun updatePath(version: String) = "$DOCUMENTS/updates/${checked(version.replace('.', '-'))}"

    /** Writes the notes of a version. The rules only let the app's owner do it. */
    fun publishUpdate(context: Context, version: String, notes: String) {
        val fields = JSONObject().put("version", string(version)).put("notes", string(notes.take(4000)))
        val write = JSONObject()
            .put("update", JSONObject().put("name", updatePath(version)).put("fields", fields))
            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("version").put("notes")))
            .put(
                "updateTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME"))
            )
        commit(listOf(write), session(context).first)
    }

    /** Counts one download of a version installed from inside the app. */
    fun countUpdate(context: Context, version: String) {
        val count = JSONObject().put(
            "transform",
            JSONObject().put("document", updatePath(version)).put(
                "fieldTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "downloads").put("increment", integer(1)))
            )
        )
        // The account's mark goes in the same write: the rules count each account once per version.
        val (token, uid) = verifiedSession(context)
        val mark = JSONObject()
            .put("update", JSONObject().put("name", updatePath(version) + "/installs/$uid").put("fields", JSONObject()))
            .put("currentDocument", JSONObject().put("exists", false))
            .put(
                "updateTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME"))
            )
        commit(listOf(mark, count), token)
    }

    /** Removes a patch this account published. The rules refuse anyone else's. */
    fun delete(context: Context, id: String) {
        val token = session(context).first
        http("DELETE", "$FIRESTORE/$COLLECTION/${checked(id)}", null, JSON, token)
        // The units go too; a failure here leaves nothing anyone else can read.
        runCatching { http("DELETE", "$FIRESTORE/contents/$id", null, JSON, token) }
    }

    /** The premium price, the Pix key, the contact and the Cloud Functions base URL. */
    class PremiumInfo(val price: String, val pix: String, val contact: String, val fn: String)

    /** Reads config/premium. Needs no account; falls back to the built-in defaults. */
    fun premiumInfo(): PremiumInfo {
        val found = runCatching { http("GET", "$FIRESTORE/config/premium", null, JSON, null) }
        val fields = found.getOrNull()?.let { JSONObject(it).optJSONObject("fields") } ?: JSONObject()
        return PremiumInfo(
            price = text(fields, "price").ifBlank { DEFAULT_PRICE },
            pix = text(fields, "pix").ifBlank { DEFAULT_PIX },
            contact = text(fields, "contact"),
            fn = text(fields, "fn").ifBlank { DEFAULT_FN }
        )
    }

    /** A Pix charge made by the server: the copia-e-cola code and a QR image (PNG, Base64). */
    class PixCharge(val code: String, val qrBase64: String, val paymentId: String, val alreadyPremium: Boolean)

    /**
     * Asks the Cloud Function for a Pix charge for this account. Once it is paid, the
     * Mercado Pago webhook makes the account premium on its own; the app only polls.
     * @throws CloudException when the automatic payment is not set up or the call fails
     */
    fun createPix(context: Context, base: String): PixCharge {
        val (token, _) = verifiedSession(context)
        val answer = JSONObject(http("POST", "${base.trimEnd('/')}/createPix", "{}", JSON, token))
        if (answer.optBoolean("premium")) {
            prefs(context).edit().putBoolean("premium", true).apply()
            return PixCharge("", "", "", true)
        }
        return PixCharge(
            answer.optString("code"),
            answer.optString("qrBase64"),
            answer.optString("paymentId"),
            false
        )
    }

    /** The owner's account id. The rules pin it too, so this is only for showing owner tools. */
    const val OWNER_UID = "54B1fdwVfqbbqrwJ8JLbAL0JPlq1"
    private const val DEFAULT_PRICE = "R$ 19,90"
    private const val DEFAULT_PIX = "12696264694"
    private const val DEFAULT_FN = "https://us-central1-flexdroid.cloudfunctions.net"

    /** Whether this is the owner's account. The server decides for real; this is for the UI. */
    fun isOwner(context: Context): Boolean = uid(context) == OWNER_UID

    /** Someone who tapped "I paid" and is waiting to be made premium. */
    class PaidRequest(val uid: String, val name: String, val createdAt: Long)

    /** Everyone waiting to be made premium, newest first. Only the owner may read this. */
    fun premiumRequests(context: Context): List<PaidRequest> {
        val (token, _) = session(context)
        val answer = JSONObject(
            http("GET", "$FIRESTORE/premiumRequests?pageSize=200", null, JSON, token).ifBlank { "{}" }
        )
        val documents = answer.optJSONArray("documents") ?: return emptyList()
        val result = ArrayList<PaidRequest>()
        for (i in 0 until documents.length()) {
            val document = documents.getJSONObject(i)
            val fields = document.optJSONObject("fields") ?: continue
            result += PaidRequest(
                document.getString("name").substringAfterLast('/'),
                text(fields, "name"),
                time(fields, "createdAt")
            )
        }
        return result.sortedByDescending { it.createdAt }
    }

    /** Makes an account premium (or turns it off), and clears its "I paid" note. Owner only. */
    fun setPremium(context: Context, targetUid: String, active: Boolean) {
        val token = session(context).first
        val set = JSONObject()
            .put(
                "update",
                JSONObject().put("name", "$DOCUMENTS/premium/${checked(targetUid)}")
                    .put("fields", JSONObject().put("active", JSONObject().put("booleanValue", active)))
            )
            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("active")))
        commit(listOf(set), token)
        // The request is done with once the account is premium.
        if (active) runCatching { http("DELETE", "$FIRESTORE/premiumRequests/$targetUid", null, JSON, token) }
    }

    /** The last answer the server gave about this account being premium. */
    fun premiumCached(context: Context): Boolean = prefs(context).getBoolean("premium", false)

    /** Asks the server whether the signed-in account is premium and remembers the answer. */
    fun isPremium(context: Context): Boolean {
        val (token, uid) = session(context)
        return premiumNow(context, uid, token)
    }

    private fun premiumNow(context: Context, uid: String, token: String): Boolean {
        val found = runCatching { http("GET", "$FIRESTORE/premium/$uid", null, JSON, token) }
        val fields = found.getOrNull()?.let { JSONObject(it).optJSONObject("fields") }
        val active = fields?.optJSONObject("active")?.optBoolean("booleanValue") == true
        prefs(context).edit().putBoolean("premium", active).apply()
        return active
    }

    /** Leaves a note for the owner that this account paid, so it can be made premium. */
    fun requestPremium(context: Context) {
        val (token, uid) = verifiedSession(context)
        val who = name(context)
        val write = JSONObject()
            .put(
                "update",
                JSONObject().put("name", "$DOCUMENTS/premiumRequests/$uid")
                    .put("fields", JSONObject().put("uid", string(uid)).put("name", string(who.take(40))))
            )
            .put(
                "updateTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME"))
            )
        commit(listOf(write), token)
    }

    /** A new document with a "createdAt" set to the server's clock, for tickets and grants. */
    private fun createDoc(path: String, fields: JSONObject) = JSONObject()
        .put("update", JSONObject().put("name", "$DOCUMENTS/$path").put("fields", fields))
        .put("currentDocument", JSONObject().put("exists", false))
        .put(
            "updateTransforms",
            JSONArray().put(JSONObject().put("fieldPath", "createdAt").put("setToServerValue", "REQUEST_TIME"))
        )

    /** The write that adds one to a patch's downloads and to today's trend. */
    private fun countedWrite(id: String, fresh: JSONObject, day: String): JSONObject {
        val sameDay = text(fresh, "trendDay") == day
        return JSONObject()
            .put(
                "update",
                JSONObject().put("name", "$DOCUMENTS/$COLLECTION/$id").put(
                    "fields",
                    JSONObject().put("trendDay", string(day))
                        .put("trend", integer(if (sameDay) number(fresh, "trend").toInt() + 1 else 1))
                )
            )
            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("trendDay").put("trend")))
            .put("currentDocument", JSONObject().put("exists", true))
            .put(
                "updateTransforms",
                JSONArray().put(JSONObject().put("fieldPath", "downloads").put("increment", integer(1)))
            )
    }

    private fun increment(id: String, field: String, by: Int) = JSONObject().put(
        "transform",
        JSONObject()
            .put("document", "$DOCUMENTS/$COLLECTION/${checked(id)}")
            .put(
                "fieldTransforms",
                JSONArray().put(JSONObject().put("fieldPath", field).put("increment", integer(by)))
            )
    )

    private fun integer(value: Int) = JSONObject().put("integerValue", value.toString())

    private fun commit(writes: List<JSONObject>, token: String?) {
        http("POST", "$FIRESTORE:commit", JSONObject().put("writes", JSONArray(writes)).toString(), JSON, token)
    }

    /** Document ids come from the server; accept only the characters an id may have in a URL. */
    private fun checked(id: String): String {
        if (!id.matches(Regex("[A-Za-z0-9_-]{1,100}"))) throw CloudException("bad id")
        return id
    }

    private fun string(value: String) = JSONObject().put("stringValue", value)

    private fun text(fields: JSONObject, name: String): String =
        fields.optJSONObject(name)?.optString("stringValue").orEmpty()

    private fun number(fields: JSONObject, name: String): Long =
        fields.optJSONObject(name)?.optString("integerValue")?.toLongOrNull() ?: 0

    private fun time(fields: JSONObject, name: String): Long = runCatching {
        java.time.Instant.parse(fields.getJSONObject(name).getString("timestampValue")).toEpochMilli()
    }.getOrDefault(0)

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
