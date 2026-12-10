package com.touchless.voice.utilities

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.touchless.voice.ScreenInteractionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Sub-100ms on-device command router.
 * Executes navigation, app launching, context-aware YouTube/Google search,
 * ordinal clicks, dynamic contact calls, website launch, media, volume,
 * flashlight, scroll, and Slides/PowerPoint controls directly on-device.
 */
object FastCommandRouter {

    private const val TAG = "FastCommandRouter"

    data class FastResult(
        val handled: Boolean,
        val feedback: String = "",
        val shouldCloseOverlay: Boolean = true,
        val speakFeedback: Boolean = false,
        val launchedAppPackage: String? = null,
        val elapsedMs: Long = 0L
    )

    private data class CachedContact(
        val lowerName: String,
        val displayName: String,
        val phoneNumber: String
    )

    private val FAST_APPS = mapOf(
        "youtube" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp",
        "google" to "com.google.android.googlequicksearchbox",
        "chrome" to "com.android.chrome",
        "browser" to "com.android.chrome",
        "playstore" to "com.android.vending",
        "play store" to "com.android.vending",
        "google play" to "com.android.vending",
        "instagram" to "com.instagram.android",
        "spotify" to "com.spotify.music",
        "gmail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "google maps" to "com.google.android.apps.maps",
        "calculator" to "com.google.android.calculator",
        "photos" to "com.google.android.apps.photos",
        "gallery" to "com.google.android.apps.photos",
        "slides" to "com.google.android.apps.docs.editors.slides",
        "google slides" to "com.google.android.apps.docs.editors.slides",
        "powerpoint" to "com.microsoft.office.powerpoint",
        "microsoft powerpoint" to "com.microsoft.office.powerpoint",
        "microsoft ppt" to "com.microsoft.office.powerpoint",
        "ppt" to "com.microsoft.office.powerpoint",
        "office" to "com.microsoft.office.officehubrow",
        "telegram" to "org.telegram.messenger",
        "snapchat" to "com.snapchat.android",
        "facebook" to "com.facebook.katana",
        "netflix" to "com.netflix.mediaclient",
        "phone" to "__PHONE__",
        "dialer" to "__PHONE__",
        "camera" to "__CAMERA__",
        "settings" to "__SETTINGS__"
    )

    private val COMMON_WEBSITES = mapOf(
        "wikipedia" to "https://en.wikipedia.org",
        "github" to "https://github.com",
        "stackoverflow" to "https://stackoverflow.com",
        "reddit" to "https://www.reddit.com",
        "amazon" to "https://www.amazon.com",
        "linkedin" to "https://www.linkedin.com",
        "chatgpt" to "https://chatgpt.com",
        "gemini" to "https://gemini.google.com",
        "bing" to "https://www.bing.com",
        "yahoo" to "https://www.yahoo.com"
    )

    // In-memory cache of launchable app label -> packageName (0ms lookup)
    private val installedAppCache = ConcurrentHashMap<String, String>()
    private val launchIntentCache = ConcurrentHashMap<String, Intent>()
    @Volatile private var cacheReady = false

    // In-memory cache of contacts from ContactsContract (dynamically loaded per device/user)
    private val contactsCache = CopyOnWriteArrayList<CachedContact>()
    @Volatile private var contactsCacheReady = false

    // Remember recent launched app for smooth follow-up context during app transition
    @Volatile private var recentAppPackage: String? = null
    @Volatile private var recentAppTimestampMs: Long = 0L

    fun preloadApps(context: Context) {
        if (cacheReady) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val pm = context.packageManager
                val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
                val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(mainIntent, 0)
                }
                for (ri in activities) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    val label = ri.loadLabel(pm)?.toString()?.lowercase(Locale.ROOT)?.trim().orEmpty()
                    if (label.isNotEmpty()) {
                        installedAppCache.putIfAbsent(label, pkg)
                    }
                    pm.getLaunchIntentForPackage(pkg)?.let { launchIntent ->
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        launchIntentCache.putIfAbsent(pkg, launchIntent)
                    }
                }
                cacheReady = true
                Log.i(TAG, "Preloaded ${installedAppCache.size} launchable apps into memory.")
            } catch (e: Exception) {
                Log.w(TAG, "App preload failed: ${e.message}")
            }
        }
    }

    fun preloadContacts(context: Context, force: Boolean = false) {
        if (contactsCacheReady && !force) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            loadContactsSync(context)
        }
    }

    private fun loadContactsSync(context: Context) {
        try {
            val resolver = context.contentResolver
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val loaded = ArrayList<CachedContact>()
            val seen = HashSet<String>()
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isNotEmpty() && num.isNotEmpty()) {
                        val lower = name.lowercase(Locale.ROOT)
                        val key = "$lower|$num"
                        if (seen.add(key)) {
                            loaded.add(CachedContact(lower, name, num))
                        }
                    }
                }
            }
            contactsCache.clear()
            contactsCache.addAll(loaded)
            contactsCacheReady = true
            Log.i(TAG, "Preloaded ${contactsCache.size} contact phone entries into memory.")
        } catch (e: Exception) {
            Log.w(TAG, "Contact preload failed: ${e.message}")
        }
    }

    fun normalize(raw: String): String {
        var cmd = raw.lowercase(Locale.ROOT).trim()
        // Keep dots inside domains like example.com, strip trailing/standalone punctuation
        cmd = cmd.replace(Regex("[,!?\"']"), " ")
            .replace(Regex("\\.(?=\\s|$)"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        cmd = cmd.replace(Regex("^(?:hey\\s+|ok\\s+|okay\\s+)?(?:touchless|tl|assistant|google|siri)\\s+"), "")
        cmd = cmd.replace(
            Regex("^(?:can\\s+you\\s+(?:please\\s+)?|could\\s+you\\s+(?:please\\s+)?|would\\s+you\\s+(?:please\\s+)?|please\\s+|kindly\\s+|just\\s+)"),
            ""
        )
        cmd = cmd.replace(Regex("\\s+(?:please|now|right\\s+now|quickly)$"), "")

        // Phonetic & common STT fixes
        cmd = cmd.replace(Regex("\\b(?:you\\s+too|you\\s+to|you\\s+two|you\\s+tube|u\\s+tube|u\\s+too|utube|u2|you\\s+tu)\\b"), "youtube")
        cmd = cmd.replace(Regex("\\b(?:whats\\s+app|what\\s+sap|what's\\s+app|watsapp|wats\\s+app)\\b"), "whatsapp")
        cmd = cmd.replace(Regex("\\b(?:play\\s+store|place\\s+door|place\\s+store|google\\s+play|app\\s+store)\\b"), "playstore")
        cmd = cmd.replace(Regex("\\b(?:google\\s+slides|google\\s+slide)\\b"), "slides")
        cmd = cmd.replace(Regex("\\b(?:microsoft\\s+ppt|microsoft\\s+powerpoint|power\\s+point|p\\s+p\\s+t)\\b"), "powerpoint")
        cmd = cmd.replace(Regex("\\b(?:the\\s+flashlight|flash\\s+light)\\b"), "flashlight")
        cmd = cmd.replace(Regex("\\bthe\\s+torch\\b"), "torch")
        cmd = cmd.replace(Regex("\\bprev\\s+pg\\b"), "prev page")
        cmd = cmd.replace(Regex("\\bprevious\\s+pg\\b"), "previous page")
        cmd = cmd.replace(Regex("\\bnext\\s+pg\\b"), "next page")
        cmd = cmd.replace(Regex("\\b(?:next\\s+stage|next\\s+speech|next\\s+pay|next\\s+space|turn\\s+(?:the\\s+)?page|go\\s+next)\\b"), "next page")
        cmd = cmd.replace(Regex("\\b(?:pre\\s+page|prev\\s+pay|previous\\s+stage|previous\\s+speech|last\\s+page|last\\s+slide)\\b"), "prev page")
        cmd = cmd.replace(Regex("\\b(?:come\\s+back|step\\s+back|move\\s+back|go\\s+beck)\\b"), "back")
        cmd = cmd.replace(Regex("\\s+dot\\s+(com|org|net|in|io|co|ai|edu|gov|dev|me|app)\\b"), ".$1")
        cmd = cmd.replace(Regex("\\s+app$"), "")
        cmd = cmd.replace(Regex("^(?:search\\s+youtube\\s+(?:for\\s+)?|youtube\\s+search\\s+(?:for\\s+)?)(.+)$"), "search $1 on youtube")
        cmd = cmd.replace(Regex("^(?:search\\s+google\\s+(?:for\\s+)?|google\\s+search\\s+(?:for\\s+)?)(.+)$"), "search $1 on google")
        return cmd.trim()
    }

    /**
     * Returns true ONLY when a partial STT string is already a complete,
     * unambiguous local fast command safe to execute immediately without waiting for silence.
     */
    fun isInstantPartialCommand(raw: String): Boolean {
        val cmd = normalize(raw)
        if (cmd.isEmpty()) return false

        if (cmd in INSTANT_EXACT_COMMANDS) return true

        // Only fire partial app launch when it uniquely matches a known app AND won't cut off
        // e.g. "open google slides" after "open google" or "open youtube and ..."
        if (cmd.startsWith("open ") || cmd.startsWith("launch ") || cmd.startsWith("start ")) {
            val target = cmd.replaceFirst(Regex("^(?:open|launch|start)\\s+"), "").trim()
            if (target == "google") return false // Could continue to "google slides" or "google maps"
            if (FAST_APPS.containsKey(target) || installedAppCache.containsKey(target)) {
                return true
            }
        }
        return false
    }

    private val INSTANT_EXACT_COMMANDS = setOf(
        "home", "go home", "back", "go back", "recent", "recents", "recent apps", "switch app",
        "notifications", "open notifications", "quick settings", "screenshot", "take screenshot",
        "scroll down", "scroll up", "swipe down", "swipe up",
        "next slide", "previous slide", "prev slide",
        "next page", "previous page", "prev page",
        "present", "present ppt", "present slide", "present slides", "present this",
        "start presentation", "start slideshow", "play slideshow", "present on this device",
        "flashlight on", "torch on", "turn on flashlight",
        "flashlight off", "torch off", "turn off flashlight",
        "volume up", "volume down", "mute", "unmute",
        "pause", "pause video", "play", "resume", "play pause",
        "next song", "next track", "previous song", "previous track",
        "close assistant", "sleep", "stop", "stop listen", "stop listening",
        "stop the listening", "don't listen", "dont listen", "stop assistant",
        "turn off", "shut down", "cancel listening", "exit", "exit assistant",
        "quit", "bye", "goodbye"
    )

    private fun resolveActiveContextPackage(a11y: ScreenInteractionService?, myPkg: String): String {
        val fg = a11y?.getForegroundAppPackageName().orEmpty()
        if (fg.isNotEmpty() && fg != myPkg && !fg.contains("launcher")) {
            return fg
        }
        if (recentAppPackage != null && System.currentTimeMillis() - recentAppTimestampMs < 15_000L) {
            return recentAppPackage.orEmpty()
        }
        return fg
    }

    private fun markLaunchedApp(pkg: String?) {
        if (!pkg.isNullOrEmpty() && !pkg.startsWith("__")) {
            recentAppPackage = pkg
            recentAppTimestampMs = System.currentTimeMillis()
        }
    }

    private fun parseOrdinal(word: String): Int? {
        return when (word.lowercase(Locale.ROOT).trim()) {
            "first", "1st", "one", "1", "this", "current", "top" -> 1
            "second", "2nd", "two", "2" -> 2
            "third", "3rd", "three", "3" -> 3
            "fourth", "4th", "four", "4" -> 4
            "fifth", "5th", "five", "5" -> 5
            "sixth", "6th", "six", "6" -> 6
            "seventh", "7th", "seven", "7" -> 7
            "eighth", "8th", "eight", "8" -> 8
            "ninth", "9th", "nine", "9" -> 9
            "tenth", "10th", "ten", "10" -> 10
            "last" -> -1
            else -> null
        }
    }

    fun tryExecute(context: Context, raw: String): FastResult? {
        val startNs = System.nanoTime()
        val cmd = normalize(raw)
        if (cmd.isEmpty()) return null

        val a11y = ScreenInteractionService.instance
        val fgPkg = resolveActiveContextPackage(a11y, context.packageName)

        fun done(
            feedback: String,
            closeOverlay: Boolean = false,
            speak: Boolean = false,
            launchedPkg: String? = null
        ): FastResult {
            markLaunchedApp(launchedPkg)
            val ms = (System.nanoTime() - startNs) / 1_000_000L
            Log.i(TAG, "Executed '$cmd' -> '$feedback' in ${ms}ms (fg=$fgPkg)")
            return FastResult(
                handled = true,
                feedback = feedback,
                shouldCloseOverlay = closeOverlay,
                speakFeedback = speak,
                launchedAppPackage = launchedPkg,
                elapsedMs = ms
            )
        }

        // 0. Instant On-Device Greetings, Exit & Time/Date (<5ms, zero Gemini)
        when (cmd) {
            "hello", "hi", "hey", "hii", "helo", "good morning", "good afternoon", "good evening" -> {
                return done("Hi! What would you like me to do?", closeOverlay = false, speak = true)
            }
            "how are you", "how r u", "whats up", "what's up" -> {
                return done("Ready and fast! Tell me what to open or do.", closeOverlay = false, speak = true)
            }
            "who are you", "what is your name", "whats your name", "what's your name" -> {
                return done("I'm Touchless, your fast on-device voice assistant.", closeOverlay = false, speak = true)
            }
            "what can you do", "help", "commands" -> {
                return done("Try open YouTube, search songs, open second video, pause, call someone, open Google, scroll down, or slides.", closeOverlay = false, speak = true)
            }
            "what time is it", "whats the time", "what's the time", "time", "current time", "tell me the time" -> {
                val nowTime = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                return done("It's $nowTime.", closeOverlay = false, speak = true)
            }
            "what is the date", "what's the date", "whats the date", "what day is it", "date", "today", "today's date" -> {
                val nowDate = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(Date())
                return done("Today is $nowDate.", closeOverlay = false, speak = true)
            }
            "thank you", "thanks", "thank u" -> {
                return done("You're welcome!", closeOverlay = false, speak = true)
            }
            "stop listen", "stop listening", "stop the listening", "don't listen", "dont listen",
            "stop", "exit", "quit", "turn off", "shut down", "cancel listening",
            "stop assistant", "close assistant", "sleep", "exit assistant" -> {
                return done("Stopped listening", closeOverlay = true, speak = false)
            }
            "bye", "goodbye", "see you" -> {
                return done("Goodbye!", closeOverlay = true, speak = true)
            }
        }

        // 1. Global Navigation & System Actions
        when (cmd) {
            "home", "go home", "home screen" -> {
                a11y?.performHome() ?: return null
                return done("Home", closeOverlay = false)
            }
            "back", "go back" -> {
                a11y?.performBack() ?: return null
                return done("Back", closeOverlay = false)
            }
            "recent", "recents", "recent apps", "switch app" -> {
                a11y?.performRecents() ?: return null
                return done("Recent apps", closeOverlay = false)
            }
            "notifications", "open notifications", "notification" -> {
                a11y?.performNotifications() ?: return null
                return done("Notifications", closeOverlay = false)
            }
            "quick settings" -> {
                a11y?.performQuickSettings() ?: return null
                return done("Quick settings", closeOverlay = false)
            }
            "screenshot", "take screenshot" -> {
                a11y?.performScreenshot() ?: return null
                return done("Screenshot", closeOverlay = false)
            }
        }

        // 2. Scroll, Slides & PowerPoint Controls (<20ms)
        when (cmd) {
            "scroll down", "swipe down", "go down", "scroll down more" -> {
                a11y?.fastScrollDown() ?: return null
                return done("Scrolled down", closeOverlay = false)
            }
            "scroll up", "swipe up", "go up", "scroll up more" -> {
                a11y?.fastScrollUp() ?: return null
                return done("Scrolled up", closeOverlay = false)
            }
            "next slide", "next page" -> {
                a11y?.fastSwipeNext() ?: return null
                return done("Next page", closeOverlay = false)
            }
            "previous slide", "prev slide", "previous page", "prev page" -> {
                a11y?.fastSwipePrev() ?: return null
                return done("Previous page", closeOverlay = false)
            }
            "next", "next one" -> {
                if (fgPkg.contains("slides") || fgPkg.contains("powerpoint") || fgPkg.contains("office") || fgPkg.contains("docs") || fgPkg.contains("wps") || fgPkg.contains("pdf")) {
                    a11y?.fastSwipeNext() ?: return null
                    return done("Next page", closeOverlay = false)
                }
            }
            "prev", "previous", "previous one" -> {
                if (fgPkg.contains("slides") || fgPkg.contains("powerpoint") || fgPkg.contains("office") || fgPkg.contains("docs") || fgPkg.contains("wps") || fgPkg.contains("pdf")) {
                    a11y?.fastSwipePrev() ?: return null
                    return done("Previous page", closeOverlay = false)
                }
            }
            "present", "present ppt", "present this", "present slide", "present slides",
            "start presentation", "start slideshow", "play slideshow", "present on this device" -> {
                if (a11y?.presentSlideshow() == true) {
                    return done("Presenting slides", closeOverlay = false)
                }
            }
        }

        // 3. Hardware Flashlight
        if (cmd == "flashlight on" || cmd == "torch on" || cmd == "turn on flashlight" || cmd == "turn on torch") {
            setFlashlight(context, true)
            return done("Flashlight ON", closeOverlay = false)
        }
        if (cmd == "flashlight off" || cmd == "torch off" || cmd == "turn off flashlight" || cmd == "turn off torch") {
            setFlashlight(context, false)
            return done("Flashlight OFF", closeOverlay = false)
        }

        // 4. Volume & Explicit Media Controls (idempotent Pause vs Play!)
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        when (cmd) {
            "volume up", "increase volume" -> {
                audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                return done("Volume up", closeOverlay = false)
            }
            "volume down", "decrease volume" -> {
                audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                return done("Volume down", closeOverlay = false)
            }
            "mute" -> {
                audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                return done("Muted", closeOverlay = false)
            }
            "unmute" -> {
                audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                return done("Unmuted", closeOverlay = false)
            }
            "pause", "pause it", "pause video", "pause the video", "pause song", "pause music", "stop video", "stop the video", "stop music" -> {
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
                return done("Paused", closeOverlay = false)
            }
            "play", "play it", "resume", "resume it", "resume video", "resume the video", "play video", "play the video" -> {
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
                return done("Playing", closeOverlay = false)
            }
            "play pause" -> {
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                return done("Play / Pause", closeOverlay = false)
            }
            "next song", "next track" -> {
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT))
                return done("Next track", closeOverlay = false)
            }
            "previous song", "previous track" -> {
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
                audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
                return done("Previous track", closeOverlay = false)
            }
        }

        // 5. Dynamic Phone Calling (<10ms from real device contacts; ZERO hardcoded numbers)
        val callMatch = Regex("^(?:call|dial|phone|make\\s+a\\s+call\\s+to|call\\s+to)\\s+(.+)$").matchEntire(cmd)
        if (callMatch != null) {
            val targetName = callMatch.groupValues[1].trim()
            if (targetName.isNotEmpty()) {
                return callContactOrNumber(context, targetName, ::done)
            }
        }

        // 6. Ordinal Screen Selection ("open second video", "open video 2", "open second website", "open this slide file")
        val ordMatch = Regex(
            "^(?:(?:open|play|watch|select|click|tap)\\s+)?(?:the\\s+)?(first|1st|one|second|2nd|two|third|3rd|three|fourth|4th|four|fifth|5th|five|sixth|6th|seventh|7th|eighth|8th|ninth|9th|tenth|10th|last|this|current|top)\\s+(?:the\\s+)?(video|videos|website|site|link|url|result|slide|slides|slide\\s+file|file|presentation|ppt|deck|item)$"
        ).matchEntire(cmd)
            ?: Regex(
                "^(?:(?:open|play|watch|select|click|tap)\\s+)?(?:the\\s+)?(video|videos|website|site|link|url|result|slide|slides|file|presentation|ppt)\\s+(?:number\\s+)?(1|2|3|4|5|6|7|8|9|10|one|two|three|four|five|first|second|third)$"
            ).matchEntire(cmd)?.let { m ->
                // Swap groups below via unified helper
                m
            }
        if (ordMatch != null && a11y != null) {
            val g1 = ordMatch.groupValues[1]
            val g2 = ordMatch.groupValues[2]
            val parsedFirst = parseOrdinal(g1)
            val ordinal = parsedFirst ?: parseOrdinal(g2) ?: 1
            val noun = if (parsedFirst != null) g2 else g1
            val isWeb = noun in setOf("website", "site", "link", "url", "result")
            if (a11y.clickOrdinalItem(ordinal, preferWebLinks = isWeb)) {
                val label = if (ordinal == -1) "last" else "#$ordinal"
                return done("Opened $label $noun", closeOverlay = false)
            }
        }

        // 7. Instant Accessibility Click / Type
        if (cmd.startsWith("click ") || cmd.startsWith("tap ") || cmd.startsWith("press ")) {
            val target = cmd.replaceFirst(Regex("^(?:click|tap|press)\\s+"), "").trim()
            if (target.isNotEmpty() && a11y?.clickByText(target) == true) {
                return done("Tapped $target", closeOverlay = false)
            }
        }
        if (cmd.startsWith("type ") || cmd.startsWith("write ")) {
            val text = cmd.replaceFirst(Regex("^(?:type|write)\\s+"), "")
            if (text.isNotEmpty() && a11y != null) {
                a11y.typeTextInFocusedField(text)
                return done("Typed text", closeOverlay = false)
            }
        }

        // 8. Context-Aware Search (YouTube -> YouTube search; Browser/Google -> Google; other -> in-app UI or Google)
        val ytExplicitMatch = Regex("^(?:search|play|watch|find)\\s+(?:for\\s+)?(.+?)\\s+(?:on|in)\\s+youtube$").matchEntire(cmd)
        if (ytExplicitMatch != null) {
            val query = ytExplicitMatch.groupValues[1].trim()
            openYouTubeSearch(context, query)
            return done("YouTube: $query", closeOverlay = false, launchedPkg = "com.google.android.youtube")
        }

        val googleExplicitMatch = Regex("^(?:search|find|look\\s+up)\\s+(?:for\\s+)?(.+?)\\s+(?:on|in)\\s+(?:google|chrome|browser)$").matchEntire(cmd)
        if (googleExplicitMatch != null) {
            val query = googleExplicitMatch.groupValues[1].trim()
            openUrl(context, "https://www.google.com/search?q=${Uri.encode(query)}")
            return done("Google: $query", closeOverlay = false)
        }

        val searchMatch = Regex("^(?:search\\s+for|search|google|look\\s+up)\\s+(.+)$").matchEntire(cmd)
        if (searchMatch != null) {
            val query = searchMatch.groupValues[1].trim()
            if (query.isNotEmpty()) {
                when {
                    fgPkg.contains("youtube") -> {
                        openYouTubeSearch(context, query)
                        return done("YouTube: $query", closeOverlay = false, launchedPkg = "com.google.android.youtube")
                    }
                    fgPkg == "com.google.android.googlequicksearchbox" || fgPkg.contains("chrome") || fgPkg.contains("browser") -> {
                        openUrl(context, "https://www.google.com/search?q=${Uri.encode(query)}")
                        return done("Google: $query", closeOverlay = false)
                    }
                    a11y != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && fgPkg.isNotEmpty() && a11y.inAppSearchViaUi(query) -> {
                        return done("Searched $query", closeOverlay = false)
                    }
                    else -> {
                        openUrl(context, "https://www.google.com/search?q=${Uri.encode(query)}")
                        return done("Google: $query", closeOverlay = false)
                    }
                }
            }
        }

        // Also allow "play <song/video>" directly when YouTube is open
        if (fgPkg.contains("youtube") && cmd.startsWith("play ")) {
            val query = cmd.removePrefix("play ").trim()
            if (query.isNotEmpty()) {
                openYouTubeSearch(context, query)
                return done("YouTube: $query", closeOverlay = false, launchedPkg = "com.google.android.youtube")
            }
        }

        // 9. Smart Open: App -> On-Screen Slide/File/Link -> Website Domain (<15ms)
        if (cmd.startsWith("open ") || cmd.startsWith("launch ") || cmd.startsWith("start ") || cmd.startsWith("run ")) {
            val rawTarget = cmd.replaceFirst(Regex("^(?:open|launch|start|run)\\s+"), "").trim()
            if (rawTarget.isNotEmpty() && !rawTarget.contains(" and ") && !rawTarget.contains(" then ")) {
                // a) Direct installed / fast-mapped app
                val launchedPkg = launchApp(context, rawTarget)
                if (launchedPkg != null) {
                    return done("Opened $rawTarget", closeOverlay = false, launchedPkg = launchedPkg)
                }

                // b) Click matching visible link / slide file / video title on current screen
                val cleanItemTarget = rawTarget
                    .replace(Regex("^(?:the\\s+)?(?:website|site|slide\\s+file|file|presentation|video)\\s+"), "")
                    .replace(Regex("\\s+(?:website|site|slide\\s+file|file|presentation|video)$"), "")
                    .trim()
                if (cleanItemTarget.isNotEmpty() && a11y?.clickByText(cleanItemTarget) == true) {
                    return done("Opened $cleanItemTarget", closeOverlay = false)
                }

                // c) Explicit website or domain (e.g. "open wikipedia.org", "open github website", "open amazon")
                if (openWebsite(context, rawTarget, cleanItemTarget)) {
                    return done("Opening $cleanItemTarget", closeOverlay = false)
                }
            }
        } else if (FAST_APPS.containsKey(cmd) || installedAppCache.containsKey(cmd)) {
            val launchedPkg = launchApp(context, cmd)
            if (launchedPkg != null) {
                return done("Opened $cmd", closeOverlay = false, launchedPkg = launchedPkg)
            }
        }

        return null
    }

    private fun callContactOrNumber(
        context: Context,
        targetRaw: String,
        done: (String, Boolean, Boolean, String?) -> FastResult
    ): FastResult {
        val target = targetRaw.trim()
        val digitsOnly = target.replace(Regex("[^+0-9]"), "")
        if (digitsOnly.length >= 3 && digitsOnly.count { it.isDigit() } >= 3 && !target.any { it.isLetter() }) {
            return placePhoneCall(context, target, digitsOnly, done)
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            // Fall back to dialer so user can still proceed fast without crash
            try {
                context.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
            return done("Please allow Contacts permission in Touchless to call $target by name.", false, true, null)
        }

        if (!contactsCacheReady || contactsCache.isEmpty()) {
            loadContactsSync(context)
        }

        val needle = target.lowercase(Locale.ROOT)
        val match = contactsCache.firstOrNull { it.lowerName == needle }
            ?: contactsCache.firstOrNull { it.lowerName.startsWith("$needle ") || it.lowerName.startsWith(needle) }
            ?: contactsCache.firstOrNull { it.lowerName.split(" ").any { part -> part == needle || part.startsWith(needle) } }
            ?: contactsCache.firstOrNull { it.lowerName.contains(needle) }

        return if (match != null) {
            placePhoneCall(context, match.displayName, match.phoneNumber, done)
        } else {
            done("No contact named $target found.", false, true, null)
        }
    }

    private fun placePhoneCall(
        context: Context,
        displayName: String,
        number: String,
        done: (String, Boolean, Boolean, String?) -> FastResult
    ): FastResult {
        val hasCallPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return try {
            val intent = Intent(action, Uri.parse("tel:${Uri.encode(number)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            done("Calling $displayName", false, false, null)
        } catch (e: Exception) {
            Log.w(TAG, "Call failed: ${e.message}")
            done("Could not start call to $displayName.", false, true, null)
        }
    }

    private fun launchApp(context: Context, target: String): String? {
        val clean = target.lowercase(Locale.ROOT).trim()
        val fastPkg = FAST_APPS[clean]
        if (fastPkg == "__CAMERA__") {
            return try {
                val i = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
                "__CAMERA__"
            } catch (_: Exception) { null }
        }
        if (fastPkg == "__SETTINGS__") {
            return try {
                val i = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
                "__SETTINGS__"
            } catch (_: Exception) { null }
        }
        if (fastPkg == "__PHONE__") {
            return try {
                val i = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
                "__PHONE__"
            } catch (_: Exception) { null }
        }

        val candidates = ArrayList<String>()
        if (fastPkg != null) candidates.add(fastPkg)
        when (clean) {
            "google" -> candidates.addAll(listOf("com.google.android.googlequicksearchbox", "com.android.chrome"))
            "powerpoint", "ppt", "microsoft ppt", "microsoft powerpoint" -> {
                candidates.addAll(listOf("com.microsoft.office.powerpoint", "com.microsoft.office.officehubrow", "cn.wps.moffice_eng"))
            }
            "slides", "google slides" -> {
                candidates.addAll(listOf("com.google.android.apps.docs.editors.slides", "com.google.android.apps.docs"))
            }
        }
        installedAppCache[clean]?.let { candidates.add(it) }
        installedAppCache.entries.firstOrNull {
            it.key == clean || it.key.startsWith(clean) || (clean.length >= 4 && it.key.contains(clean))
        }?.value?.let { candidates.add(it) }

        for (pkg in candidates.distinct()) {
            val cachedIntent = launchIntentCache[pkg]
                ?: context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    launchIntentCache[pkg] = this
                }
            if (cachedIntent != null) {
                val started = try {
                    context.startActivity(cachedIntent)
                    true
                } catch (_: Exception) { false }
                if (started) return pkg
            }
        }
        return null
    }

    private fun openYouTubeSearch(context: Context, query: String) {
        val searchUri = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
        try {
            val ytIntent = Intent(Intent.ACTION_VIEW, searchUri).apply {
                setPackage("com.google.android.youtube")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(ytIntent)
            return
        } catch (_: Exception) {}
        openUrl(context, searchUri.toString())
    }

    private fun openWebsite(context: Context, rawTarget: String, cleanTarget: String): Boolean {
        val noSpaces = cleanTarget.replace(" ", "")
        if (noSpaces.contains(".") && Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)+(/.*)?$").matches(noSpaces)) {
            openUrl(context, "https://$noSpaces")
            return true
        }
        COMMON_WEBSITES[cleanTarget]?.let { url ->
            openUrl(context, url)
            return true
        }
        val explicitSite = rawTarget.contains("website") || rawTarget.contains("site")
        if (explicitSite && cleanTarget.isNotEmpty()) {
            val url = if (!cleanTarget.contains(" ") && cleanTarget.all { it.isLetterOrDigit() || it == '-' }) {
                "https://www.$cleanTarget.com"
            } else {
                "https://www.google.com/search?q=${Uri.encode(cleanTarget)}"
            }
            openUrl(context, url)
            return true
        }
        if (!cleanTarget.contains(" ") && cleanTarget.length >= 2 && cleanTarget.all { it.isLetterOrDigit() || it == '-' }) {
            openUrl(context, "https://www.$cleanTarget.com")
            return true
        }
        return false
    }

    private fun setFlashlight(context: Context, on: Boolean) {
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            val id = cm.cameraIdList.firstOrNull() ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                cm.setTorchMode(id, on)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Flashlight error: ${e.message}")
        }
    }

    private fun openUrl(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Open URL failed: ${e.message}")
        }
    }
}
