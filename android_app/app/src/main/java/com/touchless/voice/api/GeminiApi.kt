package com.touchless.voice.api

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.touchless.voice.BuildConfig
import com.touchless.voice.MyApplication
import com.touchless.voice.utilities.ApiKeyManager
import com.touchless.voice.utilities.FirebaseGuard
import com.touchless.voice.utilities.GeminiModelResolver
import com.google.ai.client.generativeai.type.ImagePart
import com.google.ai.client.generativeai.type.TextPart
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.touchless.voice.utilities.NetworkConnectivityManager
import com.touchless.voice.utilities.NetworkNotifier
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit

/**
 * Refactored GeminiApi as a singleton object.
 * It now gets a rotated API key from ApiKeyManager for every request
 * and logs all requests and responses to a persistent file.
 */
object GeminiApi {
    private val proxyUrl: String = BuildConfig.GCLOUD_PROXY_URL
    private val proxyKey: String = BuildConfig.GCLOUD_PROXY_URL_KEY

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
    val db: FirebaseFirestore? get() = FirebaseGuard.firestoreOrNull()
    @Volatile var lastErrorMessage: String? = null
        private set

    suspend fun verifyApiKey(apiKey: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) return@withContext false to "API key is empty"
        val (resolvedModel, error) = GeminiModelResolver.resolveAvailableModel(trimmed)
        if (resolvedModel != null) {
            true to "Gemini API key verified! Model: $resolvedModel"
        } else {
            false to (error ?: "Unable to verify Gemini API key")
        }
    }


    suspend fun generateContent(
        chat: List<Pair<String, List<Any>>>,
        images: List<Bitmap> = emptyList(),
        modelName: String = "gemini-2.5-flash", // Updated to a more standard model name
        maxRetry: Int = 3,
        context: Context? = null
    ): String? = withContext(Dispatchers.IO) {
        lastErrorMessage = null
        // Network check before making any calls
        try {
            val appCtx = context ?: MyApplication.appContext
            val isOnline = NetworkConnectivityManager(appCtx).isNetworkAvailable()
            if (!isOnline) {
                lastErrorMessage = "No internet connection detected."
                Log.e("GeminiApi", "No internet connection. Skipping generateContent call.")
                NetworkNotifier.notifyOffline()
                return@withContext null
            }
        } catch (e: Exception) {
            Log.w("GeminiApi", "Network check threw exception, proceeding anyway: ${e.message}")
        }
        // Extract the last user prompt text for logging purposes.
        val lastUserPrompt = chat.lastOrNull { it.first == "user" }
            ?.second
            ?.filterIsInstance<TextPart>()
            ?.joinToString(separator = "\n") { it.text } ?: "No text prompt found"

        val useProxy = proxyUrl.isNotBlank() && proxyKey.isNotBlank()
        if (!useProxy && !ApiKeyManager.hasKeys()) {
            lastErrorMessage = "No Gemini API key configured. Please add your key in Settings."
            Log.e("GeminiApi", lastErrorMessage!!)
            return@withContext null
        }

        var activeModel = GeminiModelResolver.getPreferredModel()
        var attempts = 0
        while (attempts < maxRetry) {
            val currentApiKey = if (ApiKeyManager.hasKeys()) ApiKeyManager.getNextKey() else ""
            Log.d("GeminiApi", "=== GEMINI API REQUEST (Attempt ${attempts + 1}) ===")
            Log.d("GeminiApi", "Mode: ${if (useProxy) "Proxy" else "Direct Gemini API"} | Model: $activeModel")

            val attemptStartTime = System.currentTimeMillis()
            val payload = if (useProxy) {
                buildPayload(chat, activeModel)
            } else {
                buildDirectGeminiPayload(chat, images)
            }

            Log.d("GeminiApi", "Payload: ${payload.toString().take(500)}...")

            try {
                val requestBuilder = Request.Builder()
                if (useProxy) {
                    requestBuilder
                        .url(proxyUrl)
                        .addHeader("X-API-Key", proxyKey)
                } else {
                    val directUrl = "https://generativelanguage.googleapis.com/v1beta/models/$activeModel:generateContent?key=$currentApiKey"
                    requestBuilder.url(directUrl)
                }
                val request = requestBuilder
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .addHeader("Content-Type", "application/json")
                    .build()

                val requestStartTime = System.currentTimeMillis()
                client.newCall(request).execute().use { response ->
                    val responseEndTime = System.currentTimeMillis()
                    val requestTime = responseEndTime - requestStartTime
                    val totalAttemptTime = responseEndTime - attemptStartTime
                    val responseBody = response.body?.string()

                    Log.d("GeminiApi", "=== GEMINI API RESPONSE (Attempt ${attempts + 1}) ===")
                    Log.d("GeminiApi", "HTTP Status: ${response.code}")
                    Log.d("GeminiApi", "Request time: ${requestTime}ms")

                    if (!response.isSuccessful || responseBody.isNullOrEmpty()) {
                        if (!useProxy && response.code == 404 && currentApiKey.isNotEmpty()) {
                            GeminiModelResolver.invalidate()
                            val (fallbackModel, _) = GeminiModelResolver.resolveAvailableModel(currentApiKey)
                            if (fallbackModel != null && fallbackModel != activeModel) {
                                Log.w("GeminiApi", "Model $activeModel returned 404; switching to $fallbackModel")
                                activeModel = fallbackModel
                            }
                        }
                        val errMsg = try {
                            JSONObject(responseBody.orEmpty()).optJSONObject("error")?.optString("message").orEmpty()
                        } catch (_: Exception) { "" }
                        lastErrorMessage = "HTTP ${response.code}${if (errMsg.isNotEmpty()) ": $errMsg" else ""}"
                        Log.e("GeminiApi", "API call failed with HTTP ${response.code}. Response: $responseBody")
                        throw Exception("API Error ${response.code}: $responseBody")
                    }

                    val parsedResponse = if (useProxy) responseBody else (parseSuccessResponse(responseBody) ?: responseBody)

                    val logEntry = createLogEntry(
                        attempt = attempts + 1,
                        modelName = modelName,
                        prompt = lastUserPrompt,
                        imagesCount = images.size,
                        payload = payload.toString(),
                        responseCode = response.code,
                        responseBody = responseBody,
                        responseTime = requestTime,
                        totalTime = totalAttemptTime
                    )
                    saveLogToFile(MyApplication.appContext, logEntry)
                    val logData = createLogDataMap(
                        attempt = attempts + 1,
                        modelName = modelName,
                        prompt = lastUserPrompt,
                        imagesCount = images.size,
                        responseCode = null, // Note: This was null, kept as is
                        responseTime = requestTime,
                        totalTime = totalAttemptTime,
                        responseBody = responseBody,
                        status = "pass",
                    )
                    logToFirestore(logData)


                    return@withContext parsedResponse
                }
            } catch (e: Exception) {
                val attemptEndTime = System.currentTimeMillis()
                val totalAttemptTime = attemptEndTime - attemptStartTime
                if (lastErrorMessage == null) {
                    lastErrorMessage = e.message ?: "Request failed"
                }

                Log.e("GeminiApi", "=== GEMINI API ERROR (Attempt ${attempts + 1}) ===", e)

                // Save the error log entry to a file.
                val logEntry = createLogEntry(
                    attempt = attempts + 1,
                    modelName = modelName,
                    prompt = lastUserPrompt,
                    imagesCount = images.size,
                    payload = payload.toString(), // Log the payload that caused the error
                    responseCode = null,
                    responseBody = null,
                    responseTime = 0,
                    totalTime = totalAttemptTime,
                    error = e.message
                )
                saveLogToFile(MyApplication.appContext, logEntry)
                val logData = createLogDataMap(
                    attempt = attempts + 1,
                    modelName = modelName,
                    prompt = lastUserPrompt,
                    imagesCount = images.size,
                    responseCode = null,
                    responseTime = 0,
                    totalTime = totalAttemptTime,
                    status = "error",
                    responseBody = null,
                    error = e.message
                )
                logToFirestore(logData)

                attempts++
                if (attempts < maxRetry) {
                    val delayTime = 1000L * attempts
                    Log.d("GeminiApi", "Retrying in ${delayTime}ms...")
                    delay(delayTime)
                } else {
                    Log.e("GeminiApi", "Request failed after all ${maxRetry} retries.")
                    return@withContext null
                }
            }
        }
        null
    }

    /**
     * MODIFIED: This function now builds the payload to match the structure required by the proxy in code-2.
     * The new structure is: { "modelName": "...", "messages": [ { "role": "...", "parts": [ { "text": "..." } ] } ] }
     * NOTE: This proxy structure does not support images. ImageParts will be ignored.
     */
    private fun buildPayload(chat: List<Pair<String, List<Any>>>, modelName: String): JSONObject {
        val rootObject = JSONObject()
        rootObject.put("modelName", modelName)

        val messagesArray = JSONArray()
        chat.forEach { (role, parts) ->
            val messageObject = JSONObject()
            messageObject.put("role", role.lowercase())

            val jsonParts = JSONArray()
            parts.forEach { part ->
                when (part) {
                    is TextPart -> {
                        // The structure for a part is {"text": "..."}
                        val partObject = JSONObject().put("text", part.text)
                        jsonParts.put(partObject)
                    }
                    is ImagePart -> {
                        // Log a warning that images are being skipped for the proxy call
                        Log.w("GeminiApi", "ImagePart found but skipped. The proxy payload format does not support images.")
                    }
                }
            }

            // Only add the message to the array if it contains text parts
            if (jsonParts.length() > 0) {
                messageObject.put("parts", jsonParts)
                messagesArray.put(messageObject)
            }
        }

        rootObject.put("messages", messagesArray)
        return rootObject
    }

    private fun buildDirectGeminiPayload(chat: List<Pair<String, List<Any>>>, extraImages: List<Bitmap>): JSONObject {
        val rootObject = JSONObject()
        val contentsArray = JSONArray()

        chat.forEachIndexed { index, (role, parts) ->
            val contentObj = JSONObject()
            val mappedRole = if (role.equals("model", ignoreCase = true) || role.equals("assistant", ignoreCase = true)) "model" else "user"
            contentObj.put("role", mappedRole)

            val jsonParts = JSONArray()
            parts.forEach { part ->
                when (part) {
                    is TextPart -> jsonParts.put(JSONObject().put("text", part.text))
                    is ImagePart -> {
                        val bos = ByteArrayOutputStream()
                        part.image.compress(Bitmap.CompressFormat.JPEG, 85, bos)
                        val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                        jsonParts.put(
                            JSONObject().put(
                                "inline_data",
                                JSONObject().put("mime_type", "image/jpeg").put("data", b64)
                            )
                        )
                    }
                }
            }
            if (index == chat.lastIndex && extraImages.isNotEmpty()) {
                extraImages.forEach { bmp ->
                    val bos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos)
                    val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                    jsonParts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject().put("mime_type", "image/jpeg").put("data", b64)
                        )
                    )
                }
            }

            if (jsonParts.length() > 0) {
                contentObj.put("parts", jsonParts)
                contentsArray.put(contentObj)
            }
        }

        rootObject.put("contents", contentsArray)
        rootObject.put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        return rootObject
    }

    /**
     * This function parses the standard response from the Gemini API.
     * It is assumed the proxy forwards this response structure without modification.
     */
    private fun parseSuccessResponse(responseBody: String): String? {
        return try {
            val json = JSONObject(responseBody)
            // Handle cases where the proxy might return a simplified text response directly
            if (json.has("text")) {
                return json.getString("text")
            }
            // Standard Gemini API response parsing
            if (!json.has("candidates")) {
                Log.w("GeminiApi", "API response has no 'candidates'. It was likely blocked. Full response: $responseBody")
                // Check for proxy-specific error format
                if (json.has("error")) {
                    Log.e("GeminiApi", "Proxy returned an error: ${json.getString("error")}")
                }
                return null
            }
            val candidates = json.getJSONArray("candidates")
            if (candidates.length() == 0) {
                Log.w("GeminiApi", "API response has an empty 'candidates' array. Full response: $responseBody")
                return null
            }
            val firstCandidate = candidates.getJSONObject(0)
            if (!firstCandidate.has("content")) {
                Log.w("GeminiApi", "First candidate has no 'content' object. Full response: $responseBody")
                return null
            }
            val content = firstCandidate.getJSONObject("content")
            if (!content.has("parts")) {
                Log.w("GeminiApi", "Content object has no 'parts' array. Full response: $responseBody")
                return null
            }
            val parts = content.getJSONArray("parts")
            if (parts.length() == 0) {
                Log.w("GeminiApi", "Parts array is empty. Full response: $responseBody")
                return null
            }
            parts.getJSONObject(0).getString("text")
        } catch (e: Exception) {
            Log.e("GeminiApi", "Failed to parse successful response: $responseBody", e)
            // As a fallback, if parsing fails but there was a response, return the raw string.
            // The proxy might be configured to return plain text on success.
            responseBody
        }
    }


    private fun saveLogToFile(context: Context, logEntry: String) {
        try {
            val logDir = File(context.filesDir, "gemini_logs")
            if (!logDir.exists()) {
                logDir.mkdirs()
            }
            // Use a single, rolling log file for simplicity.
            val logFile = File(logDir, "gemini_api_log.txt")

            FileWriter(logFile, true).use { writer ->
                writer.append(logEntry)
            }
            Log.d("GeminiApi", "Log entry saved to: ${logFile.absolutePath}")

        } catch (e: Exception) {
            Log.e("GeminiApi", "Failed to save log to file", e)
        }
    }
    private fun logToFirestore(logData: Map<String, Any?>) {
        val firestore = db ?: return
        val timestamp = System.currentTimeMillis()
        val promptSnippet = (logData["prompt"] as? String)?.take(40) ?: "log"
        val sanitizedPrompt = promptSnippet.replace(Regex("[^a-zA-Z0-9]"), "_")
        val documentId = "${timestamp}_$sanitizedPrompt"

        firestore.collection("gemini_logs")
            .document(documentId)
            .set(logData)
            .addOnSuccessListener {
                Log.d("GeminiApi", "Log sent to Firestore with ID: $documentId")
            }
            .addOnFailureListener { e ->
                Log.e("GeminiApi", "Error sending log to Firestore", e)
            }
    }
    private fun createLogEntry(
        attempt: Int,
        modelName: String,
        prompt: String,
        imagesCount: Int,
        payload: String,
        responseCode: Int?,
        responseBody: String?,
        responseTime: Long,
        totalTime: Long,
        error: String? = null
    ): String {
        return buildString {
            appendLine("=== GEMINI API DEBUG LOG ===")
            appendLine("Timestamp: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(Date())}")
            appendLine("Attempt: $attempt")
            appendLine("Model: $modelName")
            appendLine("Images count: $imagesCount")
            appendLine("Prompt length: ${prompt.length}")
            appendLine("Prompt: $prompt")
            appendLine("Payload: $payload")
            appendLine("Response code: $responseCode")
            appendLine("Response time: ${responseTime}ms")
            appendLine("Total time: ${totalTime}ms")
            if (error != null) {
                appendLine("Error: $error")
            } else {
                appendLine("Response body: $responseBody")
            }
            appendLine("=== END LOG ===")
        }
    }
    private fun createLogDataMap(
        attempt: Int,
        modelName: String,
        prompt: String,
        imagesCount: Int,
        responseCode: Int?,
        responseTime: Long,
        totalTime: Long,
        status: String,
        responseBody: String?,
        error: String? = null
    ): Map<String, Any?> {
        return mapOf(
            "timestamp" to FieldValue.serverTimestamp(), // Use server time
            "status" to status,
            "attempt" to attempt,
            "model" to modelName,
            "prompt" to prompt,
            "imagesCount" to imagesCount,
            "responseCode" to responseCode,
            "responseTimeMs" to responseTime,
            "totalTimeMs" to totalTime,
            "llmReply" to responseBody,
            "error" to error
        )
    }
}