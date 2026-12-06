package app.flexdroid.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to a chat model through the "chat completions" interface that most providers offer.
 * The user picks the provider and gives their own key, which never leaves this device except
 * in the requests to that provider.
 */
object Ai {
    /** A provider to start from: where its interface is and a model that is free to use there. */
    class Preset(val name: String, val url: String, val model: String, val keyPage: String)

    val PRESETS = listOf(
        Preset("OpenRouter", "https://openrouter.ai/api/v1", "openrouter/free", "openrouter.ai/keys"),
        Preset("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "console.groq.com/keys"),
        Preset(
            "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash",
            "aistudio.google.com/apikey"
        )
    )

    class AiException(message: String) : Exception(message)

    const val NO_KEY = "NO_KEY"

    private fun prefs(context: Context) = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    fun url(context: Context): String = prefs(context).getString("url", PRESETS[0].url).orEmpty()
    fun model(context: Context): String = prefs(context).getString("model", PRESETS[0].model).orEmpty()
    fun key(context: Context): String = prefs(context).getString("key", "").orEmpty()

    fun save(context: Context, url: String, model: String, key: String) {
        prefs(context).edit().putString("url", url.trim().trimEnd('/')).putString("model", model.trim())
            .putString("key", key.trim()).apply()
    }

    /**
     * Sends the conversation and gives back the model's next message, which is either text or
     * a request to call some of the [tools].
     */
    fun chat(context: Context, messages: JSONArray, tools: JSONArray): JSONObject {
        val key = key(context)
        if (key.isEmpty()) throw AiException(NO_KEY)
        val base = url(context)
        if (!base.startsWith("https://")) throw AiException("The address must start with https://")
        val body = JSONObject().put("model", model(context)).put("messages", messages)
        if (tools.length() > 0) body.put("tools", tools)

        val connection = URL("$base/chat/completions").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 120_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("X-Title", "FlexDroid")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val answer = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (code !in 200..299) throw AiException(errorText(answer, code))
            val message = runCatching {
                JSONObject(answer).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            }.getOrNull() ?: throw AiException(errorText(answer, code))
            return message
        } finally {
            connection.disconnect()
        }
    }

    private fun errorText(answer: String, code: Int): String {
        val told = runCatching {
            val json = if (answer.trimStart().startsWith("[")) JSONArray(answer).getJSONObject(0) else JSONObject(answer)
            val error = json.opt("error")
            if (error is JSONObject) error.optString("message") else error?.toString()
        }.getOrNull()
        return "HTTP $code" + if (told.isNullOrBlank()) "" else ": " + told.take(300)
    }
}
