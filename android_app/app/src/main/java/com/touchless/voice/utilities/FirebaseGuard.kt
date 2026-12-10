package com.touchless.voice.utilities

import com.touchless.voice.MyApplication
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Safely accesses Firebase services only when Firebase has been initialized
 * (i.e. when google-services.json is configured). In standalone local mode
 * without google-services.json, all accessors return null so the app runs offline/standalone.
 */
object FirebaseGuard {
    fun isInitialized(): Boolean = try {
        FirebaseApp.getApps(MyApplication.appContext).isNotEmpty()
    } catch (_: Throwable) {
        false
    }

    fun authOrNull(): FirebaseAuth? = if (isInitialized()) {
        try {
            FirebaseAuth.getInstance()
        } catch (_: Throwable) {
            null
        }
    } else null

    fun firestoreOrNull(): FirebaseFirestore? = if (isInitialized()) {
        try {
            FirebaseFirestore.getInstance()
        } catch (_: Throwable) {
            null
        }
    } else null

    fun analyticsOrNull(): FirebaseAnalytics? = if (isInitialized()) {
        try {
            FirebaseAnalytics.getInstance(MyApplication.appContext)
        } catch (_: Throwable) {
            null
        }
    } else null
}
