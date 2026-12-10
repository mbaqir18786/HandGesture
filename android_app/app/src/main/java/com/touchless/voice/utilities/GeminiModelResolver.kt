package com.touchless.voice.utilities

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Dynamically discovers and caches an available Gemini model from /v1beta/models
 * for the active API key so hardcoded deprecated model IDs never cause HTTP 404.
 */
object GeminiModelResolver {

    private const val TAG = "GeminiModelResolver"

    @Volatile
    private var cachedModel: String? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun getPreferredModel(): String = cachedModel ?: "gemini-2.5-flash"

    fun invalidate() {
        cachedModel = null
    }

    fun resolveAvailableModel(apiKey: String): Pair<String?, String?> {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) return null to "API key is empty"

        return try {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?key=$trimmed")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || body.isBlank()) {
                    val err = try {
                        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                    } catch (_: Exception) { "" }
                    return null to "HTTP ${resp.code}: ${err.ifEmpty { "Failed to list Gemini models" }}"
                }

                val models = JSONObject(body).optJSONArray("models")
                    ?: return null to "No models array returned by Gemini"

                val candidates = mutableListOf<String>()
                for (i in 0 until models.length()) {
                    val m = models.getJSONObject(i)
                    val fullName = m.optString("name", "")
                    val shortName = fullName.removePrefix("models/")
                    val methods = m.optJSONArray("supportedGenerationMethods")
                    var supportsGenerate = false
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            if (methods.optString(j) == "generateContent") {
                                supportsGenerate = true
                                break
                            }
                        }
                    }
                    if (!supportsGenerate) continue
                    val lower = shortName.lowercase()
                    if (!lower.contains("gemini")) continue
                    if (lower.contains("embedding") || lower.contains("tts") || lower.contains("image") || lower.contains("robotics")) continue
                    candidates.add(shortName)
                }

                val preferredOrder = listOf(
                    "gemini-2.5-flash",
                    "gemini-2.5-flash-lite",
                    "gemini-2.0-flash",
                    "gemini-flash-latest",
                    "gemini-2.5-pro",
                    "gemini-1.5-flash"
                )
                val chosen = preferredOrder.firstOrNull { pref ->
                    candidates.any { it.equals(pref, ignoreCase = true) }
                } ?: candidates.firstOrNull { it.contains("flash", ignoreCase = true) }
                    ?: candidates.firstOrNull()

                if (chosen != null) {
                    cachedModel = chosen
                    Log.i(TAG, "Resolved available Gemini model: $chosen (from ${candidates.size} candidates)")
                    chosen to null
                } else {
                    null to "No compatible generateContent Gemini model found for this API key"
                }
            }
        } catch (e: Exception) {
            null to "Network error: ${e.message ?: "Unable to reach Gemini"}"
        }
    }
}
