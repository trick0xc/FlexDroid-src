package app.flexdroid.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to chat models through the "chat completions" interface that most providers offer.
 * The user pastes one key; which platform it is from is found out here.
 */
object Ai {
    /**
     * A platform a key can be from. [prefixes] are how its keys start when that tells it apart
     * from every other; a platform without them is found by asking it whether it takes the key.
     */
    class Provider(val id: String, val name: String, val url: String, val model: String, val prefixes: List<String> = emptyList())

    val PROVIDERS = listOf(
        Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/free", listOf("sk-or-")),
        Provider("anthropic", "Anthropic", "https://api.anthropic.com/v1", "", listOf("sk-ant-")),
        Provider("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", listOf("sk-proj-", "sk-svcacct-")),
        Provider("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", listOf("gsk_")),
        Provider("google", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash", listOf("AIza")),
        Provider("cerebras", "Cerebras", "https://api.cerebras.ai/v1", "llama-3.3-70b", listOf("csk-")),
        Provider("nvidia", "NVIDIA", "https://integrate.api.nvidia.com/v1", "meta/llama-3.3-70b-instruct", listOf("nvapi-")),
        Provider("xai", "xAI", "https://api.x.ai/v1", "", listOf("xai-")),
        Provider("huggingface", "Hugging Face", "https://router.huggingface.co/v1", "", listOf("hf_")),
        Provider("fireworks", "Fireworks", "https://api.fireworks.ai/inference/v1", "", listOf("fw_")),
        Provider("perplexity", "Perplexity", "https://api.perplexity.ai", "sonar", listOf("pplx-")),
        Provider("github", "GitHub Models", "https://models.github.ai/inference", "openai/gpt-4o-mini", listOf("github_pat_", "ghp_")),
        Provider("chutes", "Chutes", "https://llm.chutes.ai/v1", "", listOf("cpk_")),
        Provider("together", "Together", "https://api.together.xyz/v1", "", listOf("tgp_")),
        // From here on the key does not say whose it is: each of these is asked.
        Provider("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        Provider("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        Provider("mistral", "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest"),
        Provider("together", "Together", "https://api.together.xyz/v1", ""),
        Provider("moonshot", "Moonshot", "https://api.moonshot.ai/v1", ""),
        Provider("zai", "Z.AI", "https://api.z.ai/api/paas/v4", ""),
        Provider("opencode", "OpenCode Zen", "https://opencode.ai/zen/v1", ""),
        Provider("cohere", "Cohere", "https://api.cohere.ai/compatibility/v1", ""),
        Provider("sambanova", "SambaNova", "https://api.sambanova.ai/v1", ""),
        Provider("deepinfra", "DeepInfra", "https://api.deepinfra.com/v1/openai", ""),
        Provider("nebius", "Nebius", "https://api.studio.nebius.com/v1", ""),
        Provider("hyperbolic", "Hyperbolic", "https://api.hyperbolic.xyz/v1", ""),
        Provider("novita", "Novita", "https://api.novita.ai/v3/openai", ""),
        Provider("siliconflow", "SiliconFlow", "https://api.siliconflow.com/v1", ""),
        Provider("alibaba", "Alibaba Model Studio", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", ""),
        Provider("venice", "Venice", "https://api.venice.ai/api/v1", "")
    )

    /** A model a provider offers; [free] when the provider says it costs nothing. */
    class ModelChoice(val id: String, val free: Boolean, val price: String = "")

    /** Platforms that let a key be used without paying, within a daily or monthly allowance. */
    private val FREE_PLAN = setOf("groq", "google", "cerebras", "nvidia", "mistral", "github", "huggingface", "sambanova", "cohere")

    /** Platforms that tell, model by model, which ones cost nothing. */
    private val TELLS_PRICE = setOf("openrouter", "opencode", "custom")

    const val PLAN_FREE = "free"
    const val PLAN_PAID = "paid"
    const val PLAN_MIXED = "mixed"

    /** What using the connected platform costs: nothing within an allowance, always, or it depends on the model. */
    fun plan(context: Context): String = when (id(context)) {
        in FREE_PLAN -> PLAN_FREE
        in TELLS_PRICE -> PLAN_MIXED
        else -> PLAN_PAID
    }

    /** Whether the model in use is one that costs nothing; null when the platform does not tell. */
    fun modelIsFree(context: Context): Boolean? = when (plan(context)) {
        PLAN_FREE -> true
        PLAN_PAID -> false
        else -> model(context).let { if (it.isEmpty()) null else looksFree(it) }
    }

    private fun looksFree(model: String) = model.endsWith(":free") || model.endsWith("-free") || model == "openrouter/free"

    /** A price per token as platforms give it, told per million tokens. */
    private fun perMillion(perToken: String): String? {
        val value = perToken.toDoubleOrNull() ?: return null
        if (value < 0) return null
        val million = value * 1_000_000
        return "$" + (if (million >= 10) "%.0f" else "%.2f").format(java.util.Locale.US, million)
    }


    class AiException(message: String) : Exception(message)

    const val NO_KEY = "NO_KEY"
    const val NO_MODEL = "NO_MODEL"

    private fun prefs(context: Context) = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    /** One key at a time is kept, with the platform it turned out to be from. */
    private fun kept(context: Context): android.content.SharedPreferences {
        val prefs = prefs(context)
        // Versions with one key per provider: the one in use becomes the key.
        if (!prefs.contains("key")) {
            val old = PROVIDERS.firstOrNull { it.id == prefs.getString("active", "openrouter") }
            val key = old?.let { prefs.getString("key_" + it.id, "") }.orEmpty()
            val edit = prefs.edit().putString("key", key)
            if (old != null && key.isNotEmpty()) {
                edit.putString("id", old.id).putString("name", old.name).putString("url", old.url)
                    .putString("model", prefs.getString("model_" + old.id, old.model))
            }
            edit.apply()
        }
        return prefs
    }

    fun key(context: Context): String = kept(context).getString("key", "").orEmpty()

    /** The name of the platform the key is from, empty when there is no key. */
    fun name(context: Context): String = if (key(context).isEmpty()) "" else kept(context).getString("name", "").orEmpty()

    private fun id(context: Context): String = kept(context).getString("id", "").orEmpty()

    private fun url(context: Context): String = kept(context).getString("url", "").orEmpty()

    fun model(context: Context): String = kept(context).getString("model", "").orEmpty()

    fun setModel(context: Context, model: String) = kept(context).edit().putString("model", model.trim()).apply()

    fun disconnect(context: Context) = kept(context).edit().putString("key", "").apply()

    class Connection(val name: String, val models: List<ModelChoice>)

    const val UNKNOWN_KEY = "UNKNOWN_KEY"

    /**
     * Finds out which platform [typed] is a key of and keeps it. Most keys say so by how they
     * start; one that does not is offered to the platforms without a mark of their own, and
     * the first to take it is the one. An address before the key ("https://… key") names any
     * other platform that speaks the same interface.
     */
    fun connect(context: Context, typed: String): Connection {
        val words = typed.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val address = words.firstOrNull { it.startsWith("https://") }?.trimEnd('/')
            ?.removeSuffix("/chat/completions")?.removeSuffix("/models")
        val key = words.lastOrNull { !it.startsWith("http") }?.removePrefix("Bearer")?.trim().orEmpty()
        if (key.isEmpty()) throw AiException(NO_KEY)

        var models: List<ModelChoice> = emptyList()
        val provider: Provider = if (address != null) {
            Provider("custom", URL(address).host, address, "")
        } else {
            val marked = PROVIDERS.filter { it.prefixes.any { prefix -> key.startsWith(prefix) } }
                .maxByOrNull { it.prefixes.filter { prefix -> key.startsWith(prefix) }.maxOf { prefix -> prefix.length } }
            marked ?: run {
                val asked = PROVIDERS.filter { it.prefixes.isEmpty() }
                val pool = java.util.concurrent.Executors.newFixedThreadPool(asked.size)
                try {
                    val answers = asked.map { candidate -> pool.submit<List<ModelChoice>?> { taken(candidate, key) } }
                    val at = answers.indexOfFirst { runCatching { it.get() }.getOrNull() != null }
                    if (at < 0) throw AiException(UNKNOWN_KEY)
                    models = answers[at].get().orEmpty()
                    asked[at]
                } finally {
                    pool.shutdownNow()
                }
            }
        }
        if (models.isEmpty()) models = runCatching { parseModels(call(provider.url, key, provider.id, "GET", "/models", null, 20_000)) }.getOrDefault(emptyList())
        val model = when {
            provider.model.isNotEmpty() && (models.isEmpty() || models.any { it.id == provider.model }) -> provider.model
            else -> models.firstOrNull()?.id.orEmpty()
        }
        kept(context).edit().putString("key", key).putString("id", provider.id).putString("name", provider.name)
            .putString("url", provider.url).putString("model", model).apply()
        return Connection(provider.name, models)
    }

    private val refusedKey = Regex("api.?key|unauthori|authenticat|credential|token|forbidden|permission", RegexOption.IGNORE_CASE)

    /** The platform's models when it takes the key, null when it does not. */
    private fun taken(provider: Provider, key: String): List<ModelChoice>? {
        val models = runCatching { parseModels(call(provider.url, key, provider.id, "GET", "/models", null, 8_000)) }.getOrNull() ?: return null
        // Some platforms show their models to anyone: a question only a real key may ask settles it.
        val probe = JSONObject().put("model", "flexdroid-key-check").put("max_tokens", 1)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
        val refusal = runCatching { call(provider.url, key, provider.id, "POST", "/chat/completions", probe.toString(), 8_000) }
            .exceptionOrNull()?.message ?: return models
        val wrongKey = refusal.startsWith("HTTP 401") || refusal.startsWith("HTTP 403") || !refusal.startsWith("HTTP") ||
            refusedKey.containsMatchIn(refusal)
        return if (wrongKey) null else models
    }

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

    /** The models the platform lists for the key, the free ones first. */
    fun models(context: Context): List<ModelChoice> = parseModels(request(context, "GET", "/models", null))

    private fun parseModels(answer: String): List<ModelChoice> {
        val trimmed = answer.trimStart()
        val list = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).let { it.optJSONArray("data") ?: it.optJSONArray("models") ?: JSONArray() }
        val found = ArrayList<ModelChoice>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val name = item.optString("id").ifEmpty { item.optString("name") }.removePrefix("models/")
            if (name.isEmpty()) continue
            val pricing = item.optJSONObject("pricing")
            val asked = pricing?.optString("prompt").orEmpty()
            val answered = pricing?.optString("completion").orEmpty()
            val free = looksFree(name) || (pricing != null && asked.toDoubleOrNull() == 0.0 && answered.toDoubleOrNull() == 0.0)
            // What is read and what is written are charged apart.
            val price = if (free) "" else listOfNotNull(perMillion(asked), perMillion(answered)).joinToString(" / ")
            found += ModelChoice(name, free, price)
        }
        return found.sortedWith(compareByDescending<ModelChoice> { it.free }.thenBy { it.id })
    }

    /**
     * Sends the conversation and gives back the model's next message, which is either text or
     * a request to call some of the [tools]. A busy provider is tried again; a model that
     * cannot use tools is asked without them, and [onNotice] is told so.
     */
    fun chat(
        context: Context, messages: JSONArray, tools: JSONArray, onNotice: (String) -> Unit = {},
        /** Given the answer's words so far, each time more of them arrive. */
        onText: ((String) -> Unit)? = null
    ): JSONObject {
        val id = id(context)
        val model = model(context)
        if (key(context).isEmpty()) throw AiException(NO_KEY)
        if (model.isEmpty()) throw AiException(NO_MODEL)
        fun body(withTools: Boolean, useModel: String) = JSONObject().put("model", useModel).put("messages", messages)
            .also { if (withTools && tools.length() > 0) it.put("tools", tools) }

        var withTools = true
        var useModel = model
        var lastError: AiException? = null
        for (attempt in 0 until 4) {
            try {
                if (onText != null) {
                    return normalized(streamed(context, body(withTools, useModel).put("stream", true).toString(), onText))
                }
                val answer = request(context, "POST", "/chat/completions", body(withTools, useModel).toString())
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

    /**
     * Asks for the answer piece by piece and puts the pieces together into the message a plain
     * request would have given. A platform that answers in one piece all the same is understood too.
     */
    private fun streamed(context: Context, body: String, onText: (String) -> Unit): JSONObject {
        val key = key(context)
        if (key.isEmpty()) throw AiException(NO_KEY)
        val base = url(context)
        if (!base.startsWith("https://")) throw AiException("The address must start with https://")
        val connection = URL("$base/chat/completions").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 180_000
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("X-Title", "FlexDroid")
            connection.setRequestProperty("Accept", "text/event-stream")
            if (id(context) == "anthropic") {
                connection.setRequestProperty("x-api-key", key)
                connection.setRequestProperty("anthropic-version", "2023-06-01")
            }
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            if (code !in 200..299) {
                val answer = connection.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                throw AiException(errorText(answer, code))
            }
            val content = StringBuilder()
            val calls = java.util.TreeMap<Int, JSONObject>()
            val whole = StringBuilder()
            var pieces = false
            connection.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (!line.startsWith("data:")) {
                        if (!pieces) whole.append(line)
                        continue
                    }
                    pieces = true
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val json = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    if (json.has("error") && !json.isNull("error")) throw AiException(errorText(data, 200))
                    val delta = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: continue
                    if (!delta.isNull("content")) {
                        val piece = delta.optString("content")
                        if (piece.isNotEmpty()) {
                            content.append(piece)
                            onText(content.toString())
                        }
                    }
                    val asked = delta.optJSONArray("tool_calls") ?: continue
                    for (i in 0 until asked.length()) {
                        val part = asked.optJSONObject(i) ?: continue
                        val call = calls.getOrPut(part.optInt("index", i)) {
                            JSONObject().put("id", "").put("type", "function")
                                .put("function", JSONObject().put("name", "").put("arguments", ""))
                        }
                        if (call.optString("id").isEmpty() && part.optString("id").isNotEmpty()) call.put("id", part.optString("id"))
                        val function = part.optJSONObject("function") ?: continue
                        val kept = call.getJSONObject("function")
                        // The name comes whole, once; the arguments come in pieces.
                        if (kept.optString("name").isEmpty() && !function.isNull("name")) kept.put("name", function.optString("name"))
                        if (!function.isNull("arguments")) kept.put("arguments", kept.optString("arguments") + function.optString("arguments"))
                    }
                }
            }
            if (!pieces) {
                val message = runCatching {
                    JSONObject(whole.toString()).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                }.getOrNull() ?: throw AiException(errorText(whole.toString(), 200))
                return message
            }
            val message = JSONObject().put("role", "assistant")
            message.put("content", if (content.isEmpty() && calls.isNotEmpty()) JSONObject.NULL else content.toString())
            if (calls.isNotEmpty()) message.put("tool_calls", JSONArray(calls.values.filter { it.getJSONObject("function").optString("name").isNotEmpty() }))
            if (content.isEmpty() && calls.isEmpty()) throw AiException("No answer")
            return message
        } catch (e: java.io.IOException) {
            throw AiException(e.message ?: e.javaClass.simpleName)
        } finally {
            connection.disconnect()
        }
    }

    private fun request(context: Context, method: String, path: String, body: String?): String {
        val key = key(context)
        if (key.isEmpty()) throw AiException(NO_KEY)
        return call(url(context), key, id(context), method, path, body, 180_000)
    }

    private fun call(base: String, key: String, id: String, method: String, path: String, body: String?, patience: Int): String {
        if (!base.startsWith("https://")) throw AiException("The address must start with https://")
        val connection = URL(base + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = minOf(patience, 20_000)
            connection.readTimeout = patience
            if (id == "anthropic") {
                connection.setRequestProperty("x-api-key", key)
                connection.setRequestProperty("anthropic-version", "2023-06-01")
            }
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
