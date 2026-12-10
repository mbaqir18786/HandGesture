package com.touchless.voice.utilities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.util.*

class STTManager(private val context: Context) {

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var onResultCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null
    private var onListeningStateChange: ((Boolean) -> Unit)? = null
    private var onPartialResultCallback: ((String) -> Unit)? = null
    private var isInitialized = false
    private var lastPartialText: String = ""
    private var listenGeneration = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val visualizerManager = STTVisualizer(context)

    private var readyWatchdog: Runnable? = null
    private var sessionWatchdog: Runnable? = null

    private fun clearWatchdogs() {
        readyWatchdog?.let { mainHandler.removeCallbacks(it) }
        readyWatchdog = null
        sessionWatchdog?.let { mainHandler.removeCallbacks(it) }
        sessionWatchdog = null
    }

    private fun resetRecognizerSync() {
        try {
            speechRecognizer?.cancel()
        } catch (_: Exception) {}
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {}
        speechRecognizer = null
        isInitialized = false
    }

    private fun createRecognitionListener(generation: Long): RecognitionListener {
        return object : RecognitionListener {
            private fun isStale(): Boolean = generation != listenGeneration

            override fun onReadyForSpeech(params: Bundle?) {
                if (isStale()) return
                readyWatchdog?.let { mainHandler.removeCallbacks(it) }
                readyWatchdog = null
                Log.d("STTManager", "Ready for speech (gen=$generation)")
                isListening = true
                onListeningStateChange?.invoke(true)
            }

            override fun onBeginningOfSpeech() {
                if (isStale()) return
                Log.d("STTManager", "Beginning of speech")
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (isStale()) return
                visualizerManager.onRmsChanged(rmsdB)
            }

            override fun onBufferReceived(buffer: ByteArray?) {
            }

            override fun onEndOfSpeech() {
                if (isStale()) return
                Log.d("STTManager", "End of speech")
                isListening = false
                onListeningStateChange?.invoke(false)
                onPartialResultCallback = null
            }

            override fun onError(error: Int) {
                if (isStale()) return
                clearWatchdogs()
                isListening = false
                onListeningStateChange?.invoke(false)
                visualizerManager.hide()

                if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                    lastPartialText.isNotBlank()
                ) {
                    val recovered = lastPartialText.trim()
                    lastPartialText = ""
                    onPartialResultCallback = null
                    Log.d("STTManager", "Recovered partial speech on timeout/no-match: $recovered")
                    onResultCallback?.invoke(recovered)
                    return
                }

                val errorMessage = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                    SpeechRecognizer.ERROR_CLIENT -> "Client side error"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Insufficient permissions"
                    SpeechRecognizer.ERROR_NETWORK -> "Network error"
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout"
                    SpeechRecognizer.ERROR_NO_MATCH -> "No speech match"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy"
                    SpeechRecognizer.ERROR_SERVER -> "Server error"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Speech timeout"
                    else -> "Unknown error: $error"
                }

                if (error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_AUDIO
                ) {
                    resetRecognizerSync()
                }

                Log.e("STTManager", "Speech recognition error: $errorMessage")
                onErrorCallback?.invoke(errorMessage)
                onPartialResultCallback = null
            }

            override fun onResults(results: Bundle?) {
                if (isStale()) return
                clearWatchdogs()
                isListening = false
                onListeningStateChange?.invoke(false)
                visualizerManager.hide()

                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: lastPartialText.takeIf { it.isNotBlank() }
                lastPartialText = ""
                if (best != null) {
                    Log.d("STTManager", "Recognized text: $best")
                    onResultCallback?.invoke(best)
                } else {
                    Log.w("STTManager", "No results from speech recognition")
                    onErrorCallback?.invoke("No speech detected")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (isStale()) return
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val partialText = matches[0]
                    if (partialText.isNotBlank()) {
                        lastPartialText = partialText
                    }
                    Log.d("STTManager", "Partial result: $partialText")
                    onPartialResultCallback?.invoke(partialText)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {
            }
        }
    }

    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
        onListeningStateChange: (Boolean) -> Unit,
        onPartialResult: (String) -> Unit
    ) {
        mainHandler.post {
            clearWatchdogs()
            val myGen = ++listenGeneration
            lastPartialText = ""
            this.onResultCallback = onResult
            this.onErrorCallback = onError
            this.onListeningStateChange = onListeningStateChange
            this.onPartialResultCallback = onPartialResult

            val hadOldRecognizer = speechRecognizer != null
            if (hadOldRecognizer) {
                resetRecognizerSync()
            }

            val startAction = Runnable {
                if (myGen != listenGeneration) return@Runnable
                if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                    onError("Speech recognition not available")
                    return@Runnable
                }
                try {
                    speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
                    speechRecognizer?.setRecognitionListener(createRecognitionListener(myGen))
                    isInitialized = true
                } catch (e: Exception) {
                    Log.e("STTManager", "Failed to initialize speech recognizer", e)
                    isInitialized = false
                    onError("Recognizer busy")
                    return@Runnable
                }

                if (speechRecognizer == null) {
                    onError("Speech recognition not available")
                    return@Runnable
                }

                visualizerManager.show()

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                }

                // Watchdog 1: If onReadyForSpeech stalls silently (>2.5s), recover immediately
                val rWatch = Runnable {
                    if (myGen == listenGeneration && !isListening) {
                        Log.w("STTManager", "Ready watchdog triggered (gen=$myGen) — resetting stalled recognizer")
                        clearWatchdogs()
                        resetRecognizerSync()
                        visualizerManager.hide()
                        onListeningStateChange(false)
                        onError("Recognizer busy")
                    }
                }
                readyWatchdog = rWatch
                mainHandler.postDelayed(rWatch, 2500L)

                // Watchdog 2: Never allow a listening session to stay frozen silently >10s
                val sWatch = Runnable {
                    if (myGen == listenGeneration) {
                        Log.w("STTManager", "Session watchdog triggered (gen=$myGen) — recovering from silent hang")
                        val recovered = lastPartialText.trim()
                        lastPartialText = ""
                        clearWatchdogs()
                        isListening = false
                        resetRecognizerSync()
                        visualizerManager.hide()
                        onListeningStateChange(false)
                        if (recovered.isNotBlank()) {
                            onResult(recovered)
                        } else {
                            onError("Speech timeout")
                        }
                    }
                }
                sessionWatchdog = sWatch
                mainHandler.postDelayed(sWatch, 10_000L)

                try {
                    speechRecognizer?.startListening(intent)
                    Log.d("STTManager", "Started listening (gen=$myGen)")
                } catch (e: Exception) {
                    Log.e("STTManager", "Error starting speech recognition", e)
                    clearWatchdogs()
                    resetRecognizerSync()
                    visualizerManager.hide()
                    onError("Failed to start speech recognition: ${e.message}")
                }
            }

            // Give Android IPC binder 120ms to cleanly unbind the previous recognizer before re-creating
            if (hadOldRecognizer) {
                mainHandler.postDelayed(startAction, 120L)
            } else {
                startAction.run()
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            clearWatchdogs()
            listenGeneration++
            isListening = false
            onListeningStateChange?.invoke(false)
            if (speechRecognizer != null) {
                try {
                    speechRecognizer?.cancel()
                    Log.d("STTManager", "Stopped listening")
                } catch (e: Exception) {
                    Log.e("STTManager", "Error stopping speech recognition", e)
                }
            }
            visualizerManager.hide()
        }
    }

    fun isCurrentlyListening(): Boolean = isListening

    fun shutdown() {
        mainHandler.post {
            clearWatchdogs()
            listenGeneration++
            resetRecognizerSync()
            visualizerManager.hide()
            isListening = false
            Log.d("STTManager", "STT Manager shutdown")
        }
    }
}
