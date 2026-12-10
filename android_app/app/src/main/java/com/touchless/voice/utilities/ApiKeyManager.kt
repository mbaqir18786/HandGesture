package com.touchless.voice.utilities

import android.content.Context
import com.touchless.voice.BuildConfig
import com.touchless.voice.MyApplication
import java.util.concurrent.atomic.AtomicInteger

/**
 * A thread-safe, singleton object to manage and rotate a list of API keys.
 * Reads keys from user settings (SharedPreferences) first, then falls back
 * to BuildConfig.GEMINI_API_KEYS from local.properties.
 */
object ApiKeyManager {

    private const val PREFS_NAME = "TouchlessSettings"
    private const val KEY_USER_GEMINI_API_KEYS = "user_gemini_api_keys"

    private val currentIndex = AtomicInteger(0)

    private fun getConfiguredKeys(): List<String> {
        val userKeysRaw = try {
            MyApplication.appContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_USER_GEMINI_API_KEYS, "")
                .orEmpty()
        } catch (_: Throwable) {
            ""
        }

        val userKeys = userKeysRaw.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (userKeys.isNotEmpty()) return userKeys

        return BuildConfig.GEMINI_API_KEYS.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    fun hasKeys(): Boolean = getConfiguredKeys().isNotEmpty()

    fun saveUserApiKey(context: Context, key: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER_GEMINI_API_KEYS, key.trim())
            .apply()
    }

    fun getUserApiKey(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USER_GEMINI_API_KEYS, "")
            .orEmpty()
            .trim()
    }

    /**
     * Gets the next API key from the list in a circular, round-robin fashion.
     * @return The next API key as a String.
     */
    fun getNextKey(): String {
        val keys = getConfiguredKeys()
        if (keys.isEmpty()) {
            throw IllegalStateException("Gemini API key is not set. Add your Gemini API key in Settings.")
        }
        val index = Math.floorMod(currentIndex.getAndIncrement(), keys.size)
        return keys[index]
    }
}
