package com.touchless.voice.utilities

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import com.touchless.voice.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object AppUpdateManager {

    private const val TAG = "AppUpdateManager"
    private const val UPDATE_METADATA_URL =
        "https://raw.githubusercontent.com/mbaqir18786/HandGesture/main/android_version.json"

    data class UpdateInfo(
        val latestVersionCode: Int,
        val latestVersion: String,
        val apkUrl: String,
        val releaseNotes: String
    )

    private val checkClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun checkForUpdate(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(UPDATE_METADATA_URL)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .get()
                .build()

            checkClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext null

                val json = JSONObject(body)
                val remoteCode = json.optInt("latest_version_code", 0)
                val remoteVer = json.optString("latest_version", "").trim()
                val apkUrl = json.optString("apk_url", "").trim()
                val notes = json.optString("release_notes", "New Touchless update is ready.")

                if (apkUrl.isEmpty()) return@withContext null

                val isNewer = if (remoteCode > 0) {
                    remoteCode > BuildConfig.VERSION_CODE
                } else {
                    isNewerSemver(remoteVer, BuildConfig.VERSION_NAME)
                }

                if (isNewer) {
                    UpdateInfo(
                        latestVersionCode = remoteCode,
                        latestVersion = remoteVer.ifEmpty { "v$remoteCode" },
                        apkUrl = apkUrl,
                        releaseNotes = notes
                    )
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Update check skipped: ${e.message}")
            null
        }
    }

    private fun isNewerSemver(remote: String, current: String): Boolean {
        val rParts = remote.trim().lstripV().split(".").map { it.toIntOrNull() ?: 0 }
        val cParts = current.trim().lstripV().split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun String.lstripV(): String = if (startsWith("v", ignoreCase = true)) substring(1) else this

    fun showUpdateDialog(activity: Activity, info: UpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return

        val dp = activity.resources.displayMetrics.density
        val pad = (18 * dp).toInt()

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, (8 * dp).toInt())
        }

        val notesView = TextView(activity).apply {
            text = "Current: v${BuildConfig.VERSION_NAME}  ->  New: v${info.latestVersion}\n\n${info.releaseNotes}"
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        container.addView(notesView)

        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (14 * dp).toInt()
            }
            layoutParams = lp
        }
        container.addView(progressBar)

        val statusView = TextView(activity).apply {
            text = ""
            setTextColor(Color.LTGRAY)
            textSize = 12f
            visibility = View.GONE
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * dp).toInt()
            }
            layoutParams = lp
        }
        container.addView(statusView)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("Touchless Update Available")
            .setView(container)
            .setPositiveButton("Update Now", null)
            .setNegativeButton("Later", null)
            .create()

        dialog.setOnShowListener {
            val updateBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val laterBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            updateBtn.setTextColor(Color.WHITE)
            laterBtn.setTextColor(Color.LTGRAY)

            updateBtn.setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    !activity.packageManager.canRequestPackageInstalls()
                ) {
                    Toast.makeText(
                        activity,
                        "Please allow 'Install unknown apps' for Touchless, then tap Update Now again.",
                        Toast.LENGTH_LONG
                    ).show()
                    val permIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                    activity.startActivity(permIntent)
                    return@setOnClickListener
                }

                updateBtn.isEnabled = false
                laterBtn.isEnabled = false
                progressBar.visibility = View.VISIBLE
                statusView.visibility = View.VISIBLE
                statusView.text = "Connecting..."

                CoroutineScope(Dispatchers.Main).launch {
                    val apkFile = downloadApk(activity, info.apkUrl) { percent, downloadedMb, totalMb ->
                        activity.runOnUiThread {
                            if (percent >= 0) {
                                progressBar.isIndeterminate = false
                                progressBar.progress = percent
                                statusView.text = "Downloading: $percent% (${String.format("%.1f", downloadedMb)} / ${String.format("%.1f", totalMb)} MB)"
                            } else {
                                progressBar.isIndeterminate = true
                                statusView.text = "Downloading: ${String.format("%.1f", downloadedMb)} MB..."
                            }
                        }
                    }

                    if (apkFile != null) {
                        statusView.text = "Opening installer..."
                        dialog.dismiss()
                        launchApkInstaller(activity, apkFile)
                    } else {
                        updateBtn.isEnabled = true
                        laterBtn.isEnabled = true
                        progressBar.visibility = View.GONE
                        statusView.text = "Download failed. Check internet and try again."
                    }
                }
            }
        }
        dialog.show()
    }

    private suspend fun downloadApk(
        activity: Activity,
        apkUrl: String,
        onProgress: (percent: Int, downloadedMb: Float, totalMb: Float) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "Touchless-update.apk")
            val tempFile = File(updatesDir, "Touchless-update.tmp")

            val req = Request.Builder()
                .url(apkUrl)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .get()
                .build()

            downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body ?: return@withContext null
                val totalBytes = body.contentLength()
                val buf = ByteArray(8192)
                var downloaded = 0L
                var lastReport = -1

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val dlMb = downloaded / (1024f * 1024f)
                            val totMb = if (totalBytes > 0) totalBytes / (1024f * 1024f) else 0f
                            val pct = if (totalBytes > 0) ((downloaded * 100L) / totalBytes).toInt() else -1
                            if (pct != lastReport || pct < 0) {
                                lastReport = pct
                                onProgress(pct, dlMb, totMb)
                            }
                        }
                        output.flush()
                    }
                }
                if (outFile.exists()) outFile.delete()
                if (!tempFile.renameTo(outFile)) {
                    tempFile.copyTo(outFile, overwrite = true)
                    tempFile.delete()
                }
                outFile
            }
        } catch (e: Exception) {
            Log.e(TAG, "APK download failed: ${e.message}", e)
            null
        }
    }

    private fun launchApkInstaller(activity: Activity, apkFile: File) {
        try {
            val uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(installIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch installer: ${e.message}", e)
            Toast.makeText(activity, "Could not launch update installer.", Toast.LENGTH_LONG).show()
        }
    }
}
