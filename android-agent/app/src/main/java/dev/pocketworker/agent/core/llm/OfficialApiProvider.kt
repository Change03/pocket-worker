package dev.pocketworker.agent.core.llm

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.network.Transport
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class OfficialApiProvider(private val store: SecureStore, private val provider: String, private val countCall: suspend () -> Unit = {}) : LLMProvider {
    override suspend fun next(input: JSONObject, jpeg: String?): JSONObject {
        val key = store.get("key." + provider)
        val model = store.get("model." + provider)
        require(key.isNotBlank() && model.matches(Regex("[a-zA-Z0-9._-]{1,120}"))) { tr(R.string.model_config) }
        if (provider == "openai") { countCall(); return responses(key,model,input,jpeg,false) }
        require(provider == "gemini")
        val parts = JSONArray().put(JSONObject().put("text",input.toString()))
        if (jpeg != null) parts.put(JSONObject().put("inlineData",JSONObject().put("mimeType","image/jpeg").put("data",jpeg)))
        val b = JSONObject().put("systemInstruction",JSONObject().put("parts",JSONArray().put(JSONObject().put("text",INSTRUCTIONS))))
            .put("contents",JSONArray().put(JSONObject().put("role","user").put("parts",parts)))
            .put("generationConfig",JSONObject().put("responseMimeType","application/json"))
        val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
            .header("x-goog-api-key",key).post(Transport.jsonBody(b)).build()
        return Transport.read(req) {
            val c = JSONObject(it.body!!.string()).getJSONArray("candidates").getJSONObject(0)
            require(c.optString("finishReason") == "STOP")
            val result = c.getJSONObject("content").getJSONArray("parts")
            strictObject((0 until result.length()).map(result::getJSONObject).filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") })
        }
    }
}
