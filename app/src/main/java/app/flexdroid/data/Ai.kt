package app.flexdroid.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to chat models through the "chat completions" interface that most providers offer.
 * The user connects the providers they have a key for; a key never leaves this device except
 * in the requests to its own provider.
 */
object Ai {
    /**
     * Only providers with a free tier are offered, so nobody is charged for using the assistant.
     * OpenRouter also sells paid models: there, only the free ones can be chosen.
     */
    fun isFree(providerId: String, model: String): Boolean =
        providerId != "openrouter" || model.endsWith(":free") || model == "openrouter/free"

    /** A provider that can be connected: where its interface is, a model to start with, where keys are made. */
    class Provider(val id: String, val name: String, val url: String, val model: String, val keyPage: String)

    val PROVIDERS = listOf(
        Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/free", "openrouter.ai/keys"),
        Provider("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "console.groq.com/keys"),
        Provider(
            "google", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash",
            "aistudio.google.com/apikey"
        ),
        Provider("cerebras", "Cerebras", "https://api.cerebras.ai/v1", "llama-3.3-70b", "cloud.cerebras.ai"),
        Provider("nvidia", "NVIDIA", "https://integrate.api.nvidia.com/v1", "meta/llama-3.3-70b-instruct", "build.nvidia.com"),
        Provider("mistral", "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest", "console.mistral.ai/api-keys")
    )

    /** A model a provider offers; [free] when the provider says it costs nothing. */
    class ModelChoice(val id: String, val free: Boolean)

    class AiException(message: String) : Exception(message)

    const val NO_KEY = "NO_KEY"
    const val NO_MODEL = "NO_MODEL"

    private fun prefs(context: Context) = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    fun provider(id: String): Provider = PROVIDERS.firstOrNull { it.id == id } ?: PROVIDERS[0]

    /** The provider the conversations use now. */
    fun active(context: Context): Provider = provider(prefs(context).getString("active", PROVIDERS[0].id).orEmpty())

    fun setActive(context: Context, id: String) = prefs(context).edit().putString("active", id).apply()

    fun key(context: Context, id: String = active(context).id): String =
        prefs(context).getString("key_$id", "").orEmpty()

    fun url(context: Context, id: String = active(context).id): String =
        provider(id).url

    fun model(context: Context, id: String = active(context).id): String =
        prefs(context).getString("model_$id", provider(id).model).orEmpty()

    fun connected(context: Context, id: String): Boolean = key(context, id).isNotEmpty()

    /** Keeps a provider's key. An empty key disconnects it. */
    fun connect(context: Context, id: String, key: String) =
        prefs(context).edit().putString("key_$id", key.trim()).apply()

    /** How the user wants the assistant to be: a name and a way of answering. Both may be empty. */
    fun profileName(context: Context): String = prefs(context).getString("profile_name", "").orEmpty()

    fun profileText(context: Context): String = prefs(context).getString("profile_text", "").orEmpty()

    fun setProfile(context: Context, name: String, text: String) =
        prefs(context).edit().putString("profile_name", name.trim().take(40)).putString("profile_text", text.trim().take(2000)).apply()

    /** What the profile adds to the instructions the model starts with. */
    fun profilePrompt(context: Context): String {
        val name = profileName(context)
        val text = profileText(context)
        return (if (name.isEmpty()) "" else "\nYour name is $name.") +
            (if (text.isEmpty()) "" else "\nThe user asked you to be like this, as long as it does not get in the way of the work: $text")
    }

    fun setModel(context: Context, id: String, model: String) =
        prefs(context).edit().putString("model_$id", model.trim()).apply()

    /** The models the provider lists for this key, the free ones first. Also proves the key works. */
    fun models(context: Context, id: String): List<ModelChoice> {
        val answer = request(context, id, "GET", "/models", null)
        val json = JSONObject(answer)
        val list = json.optJSONArray("data") ?: json.optJSONArray("models") ?: JSONArray()
        val found = ArrayList<ModelChoice>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val name = item.optString("id").ifEmpty { item.optString("name") }.removePrefix("models/")
            if (name.isEmpty()) continue
            val pricing = item.optJSONObject("pricing")
            val free = name.endsWith(":free") || name == "openrouter/free" ||
                (pricing != null && pricing.optString("prompt") == "0" && pricing.optString("completion") == "0")
            found += ModelChoice(name, free)
        }
        if (id == "openrouter") found.retainAll { it.free }
        return found.sortedWith(compareByDescending<ModelChoice> { it.free }.thenBy { it.id })
    }

    /**
     * Sends the conversation and gives back the model's next message, which is either text or
     * a request to call some of the [tools]. A busy provider is tried again; a model that
     * cannot use tools is asked without them, and [onNotice] is told so.
     */
    fun chat(context: Context, messages: JSONArray, tools: JSONArray, onNotice: (String) -> Unit = {}): JSONObject {
        val id = active(context).id
        val model = model(context, id)
        if (key(context, id).isEmpty()) throw AiException(NO_KEY)
        if (model.isEmpty()) throw AiException(NO_MODEL)
        fun body(withTools: Boolean, useModel: String) = JSONObject().put("model", useModel).put("messages", messages)
            .also { if (withTools && tools.length() > 0) it.put("tools", tools) }

        var withTools = true
        // A paid model kept from an older version is not used: the free router answers instead.
        var useModel = if (isFree(id, model)) model else "openrouter/free"
        var lastError: AiException? = null
        for (attempt in 0 until 4) {
            try {
                val answer = request(context, id, "POST", "/chat/completions", body(withTools, useModel).toString())
                val message = runCatching {
                    JSONObject(answer).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                }.getOrNull() ?: throw AiException(errorText(answer, 200))
                return normalized(message)
            } catch (e: AiException) {
                lastError = e
                val text = e.message.orEmpty()
                when {
                    // Too many requests, or the provider is having a bad moment: wait and try again.
                    text.startsWith("HTTP 429") || text.startsWith("HTTP 5") -> Thread.sleep(2500L * (attempt + 1))
                    // OpenRouter serves some free models only to certain apps, or retires them: its free router answers.
                    id == "openrouter" && useModel != "openrouter/free" && freeModelGone.containsMatchIn(text) -> {
                        useModel = "openrouter/free"
                        onNotice("openrouter/free")
                    }
                    withTools && toolsRefused.containsMatchIn(text) -> {
                        withTools = false
                        onNotice("no-tools")
                    }
                    else -> throw e
                }
            }
        }
        throw lastError ?: AiException("No answer")
    }

    private val freeModelGone = Regex("only available on|unavailable for free|no endpoints found|not a valid model", RegexOption.IGNORE_CASE)
    private val toolsRefused = Regex("tool|function call", RegexOption.IGNORE_CASE)

    /** Providers differ in small ways; the rest of the app sees one shape. */
    private fun normalized(message: JSONObject): JSONObject {
        // Text given in parts becomes one text.
        val content = message.opt("content")
        if (content is JSONArray) {
            val joined = StringBuilder()
            for (i in 0 until content.length()) {
                val part = content.opt(i)
                joined.append(if (part is JSONObject) part.optString("text") else part?.toString().orEmpty())
            }
            message.put("content", joined.toString())
        }
        val calls = message.optJSONArray("tool_calls")
        if (calls != null) {
            for (i in 0 until calls.length()) {
                val call = calls.optJSONObject(i) ?: continue
                if (call.optString("id").isEmpty()) call.put("id", "call_" + System.nanoTime() + "_" + i)
                if (!call.has("type")) call.put("type", "function")
                val function = call.optJSONObject("function") ?: continue
                // Arguments are text holding JSON; some providers give the object itself.
                val arguments = function.opt("arguments")
                if (arguments is JSONObject) function.put("arguments", arguments.toString())
                else if (arguments == null || arguments == JSONObject.NULL) function.put("arguments", "{}")
            }
            if (calls.length() == 0) message.remove("tool_calls")
        }
        // Left out, some providers refuse the message when it is sent back.
        if (!message.has("role")) message.put("role", "assistant")
        // Extras some providers add and others reject on the way back.
        listOf("reasoning", "reasoning_content", "reasoning_details", "refusal", "annotations", "audio").forEach { message.remove(it) }
        return message
    }

    private fun request(context: Context, id: String, method: String, path: String, body: String?): String {
        val key = key(context, id)
        if (key.isEmpty()) throw AiException(NO_KEY)
        val base = url(context, id)
        if (!base.startsWith("https://")) throw AiException("The address must start with https://")
        val connection = URL(base + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20_000
            connection.readTimeout = 180_000
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("X-Title", "FlexDroid")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val answer = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (code !in 200..299) throw AiException(errorText(answer, code))
            return answer
        } catch (e: java.io.IOException) {
            throw AiException(e.message ?: e.javaClass.simpleName)
        } finally {
            connection.disconnect()
        }
    }

    private fun errorText(answer: String, code: Int): String {
        val told = runCatching {
            val json = if (answer.trimStart().startsWith("[")) JSONArray(answer).getJSONObject(0) else JSONObject(answer)
            val error = json.opt("error")
            if (error is JSONObject) {
                // OpenRouter keeps what the model's own provider said one level down.
                val inner = error.optJSONObject("metadata")?.optString("raw").orEmpty()
                error.optString("message") + if (inner.isBlank()) "" else " ($inner)"
            } else error?.toString() ?: json.optString("message")
        }.getOrNull()
        return "HTTP $code" + if (told.isNullOrBlank()) "" else ": " + told.take(400)
    }
}
