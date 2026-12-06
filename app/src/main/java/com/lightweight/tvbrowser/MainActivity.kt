package com.lightweight.tvbrowser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private lateinit var rootLayout: FrameLayout
    private lateinit var focusSink: View
    private lateinit var webContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var dimmerView: View
    private lateinit var progressBarView: View
    private lateinit var cursorView: CursorView
    private lateinit var prefs: SharedPreferences
    private lateinit var choreographer: Choreographer

    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private var fullscreenVideoView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    private val defaultHomeUrl = "https://theogpiratebot.online/"
    private val emptyBytes = ByteArray(0)
    private val blockedHeaders = mapOf("Cache-Control" to "public, max-age=86400")

    private var homeUrl = defaultHomeUrl
    private var activeRootDomain = "theogpiratebot.online"
    private var lastKnownUrl = defaultHomeUrl
    private var lastSavedHistoryUrl = ""
    private var lastSavedHistoryTitle = ""
    private var isLowRam = true
    private var isTypingMode = false

    // Cached lists and O(1) network lookup caches
    private val historyList = ArrayList<Pair<String, String>>(32)
    private val favoritesList = ArrayList<Pair<String, String>>(42)
    private val customSitesList = ArrayList<Pair<String, String>>(16)
    private val allowedRootDomains = ConcurrentHashMap.newKeySet<String>()
    private val hostVerdictCache = ConcurrentHashMap<String, Boolean>(128)

    // User preferences
    @Volatile
    private var adBlockEnabled = true
    private var pointerSpeedMode = 1 // 0 = Slow, 1 = Normal, 2 = Fast
    private var dimmerLevel = 0      // 0 = Off, 1 = 20%, 2 = 40%, 3 = 60%
    private var warmFilter = false
    private var uaMode = 0           // 0 = Desktop, 1 = Android TV, 2 = Mobile
    private var videoFitMode = 0     // 0 = contain, 1 = cover, 2 = fill
    private var playbackSpeed = 1.0f

    // VSYNC-locked pointer and scroll state
    private var cursorX = 640f
    private var cursorY = 360f
    private var moveUp = false
    private var moveDown = false
    private var moveLeft = false
    private var moveRight = false
    private var holdTimeMs = 0f
    private var edgeHoldMs = 0f
    private var scrollAccY = 0f
    private var smoothScrollRemaining = 0f
    private var lastFrameNanos = 0L
    private var isLoopRunning = false
    private var isCursorVisible = true
    private var isHoverActive = false
    private var lastHoverTime = 0L
    private var lastInnerScrollTime = 0L
    private var backLongPressHandled = false
    private var lastBackExitPress = 0L
    private var sleepEndTimeMs = 0L
    private var pendingClickUp: Runnable? = null

    // Reused input objects to prevent GC pauses
    private val hoverProps = arrayOf(
        MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }
    )
    private val hoverCoords = arrayOf(
        MotionEvent.PointerCoords().apply {
            pressure = 0f
            size = 1f
        }
    )
    private val touchProps = arrayOf(
        MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
    )
    private val touchCoords = arrayOf(
        MotionEvent.PointerCoords().apply {
            pressure = 1f
            size = 1f
        }
    )

    private val blockedHosts = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "google-analytics.com",
        "googletagmanager.com", "googleadservices.com", "adservice.google.com",
        "popads.net", "popcash.net", "propellerads.com", "adsterra.com",
        "exoclick.com", "juicyads.com", "clickadu.com", "hilltopads.net",
        "mc.yandex.ru", "facebook.net", "connect.facebook.net",
        "scorecardresearch.com", "outbrain.com", "taboola.com", "adnxs.com",
        "rubiconproject.com", "pubmatic.com", "openx.net", "criteo.com",
        "histats.com", "acscdn.com", "usrpubtrk.com", "trafficjunky.net",
        "tsyndicate.com", "bidgear.com", "galaksion.com", "evadav.com",
        "pushground.com", "richpush.co", "monetag.com", "a-ads.com",
        "onclickalgo.com", "onclkds.com", "alwingulla.com", "plugrush.com",
        "hotjar.com", "clarity.ms", "mixpanel.com", "sentry.io",
        "cloudflareinsights.com", "disqus.com", "addthis.com", "sharethis.com",
        "coinhive.com", "coin-hive.com", "authedmine.com", "cryptoloot.pro",
        "jsecoin.com", "admaven.com", "adcash.com", "bidvertiser.com",
        "mgid.com", "revcontent.com", "propellerclick.com", "ero-advertising.com",
        "juicyads.in", "pushame.com", "notifpush.com", "adspyglass.com",
        "quantserve.com", "amazon-adsystem.com", "adsrvr.org", "casalemedia.com",
        "smartadserver.com", "yieldmo.com", "spotxchange.com", "teads.tv"
    )

    private val hideCursorRunnable = Runnable {
        isCursorVisible = false
        cursorView.visibility = View.GONE
        clearHover()
    }

    private val sleepRunnable = Runnable {
        sleepEndTimeMs = 0L
        runJs("(function(){var v=document.querySelector('video');if(v&&!v.paused)v.pause();})();")
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        savePageVisit(webView.url, webView.title)
        flushCookiesAsync()
        Toast.makeText(this, "Sleep timer ended", Toast.LENGTH_LONG).show()
        finish()
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val dtMs = if (lastFrameNanos == 0L) {
                16.67f
            } else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000f).coerceIn(4f, 40f)
            }
            lastFrameNanos = frameTimeNanos
            val dtScale = dtMs / 16.67f

            var keepRunning = false

            if (moveUp || moveDown || moveLeft || moveRight) {
                keepRunning = true
                val maxW = (rootLayout.width.takeIf { it > 0 } ?: 1280).toFloat()
                val maxH = (rootLayout.height.takeIf { it > 0 } ?: 720).toFloat()
                val speedMult = when (pointerSpeedMode) {
                    0 -> 0.65f
                    2 -> 1.4f
                    else -> 1.0f
                }

                holdTimeMs += dtMs
                val t = (holdTimeMs / 360f).coerceIn(0f, 1f)
                val eased = t * t * (3f - 2f * t)
                val step = ((5f + 20f * eased) * speedMult) * dtScale

                var atEdgeDir = 0
                if (moveUp) {
                    cursorY = (cursorY - step).coerceAtLeast(0f)
                    if (fullscreenVideoView == null && cursorY <= maxH * 0.04f) atEdgeDir = -1
                }
                if (moveDown) {
                    cursorY = (cursorY + step).coerceAtMost(maxH)
                    if (fullscreenVideoView == null && cursorY >= maxH * 0.96f) atEdgeDir = 1
                }
                if (moveLeft) {
                    cursorX = (cursorX - step).coerceAtLeast(0f)
                }
                if (moveRight) {
                    cursorX = (cursorX + step).coerceAtMost(maxW)
                }

                positionCursor()

                if (atEdgeDir != 0) {
                    edgeHoldMs += dtMs
                    if (edgeHoldMs >= 180f) {
                        scrollAccY += (atEdgeDir * 24f * speedMult) * dtScale
                        val dy = scrollAccY.toInt()
                        if (dy != 0) {
                            scrollAccY -= dy
                            scrollPage(dy)
                        }
                    }
                } else {
                    edgeHoldMs = 0f
                    scrollAccY = 0f
                    if (fullscreenVideoView != null) {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastHoverTime >= 50L) {
                            lastHoverTime = now
                            sendHoverMove(cursorX, cursorY)
                        }
                    }
                }
            } else {
                holdTimeMs = 0f
                edgeHoldMs = 0f
                scrollAccY = 0f
            }

            if (abs(smoothScrollRemaining) > 1.5f) {
                keepRunning = true
                val slice = smoothScrollRemaining * (0.28f * dtScale).coerceAtMost(0.6f)
                val stepInt = slice.roundToInt().let {
                    if (it == 0) if (smoothScrollRemaining > 0f) 1 else -1 else it
                }
                smoothScrollRemaining -= stepInt
                scrollPage(stepInt)
            } else {
                smoothScrollRemaining = 0f
            }

            if (keepRunning) {
                choreographer.postFrameCallback(this)
            } else {
                isLoopRunning = false
                lastFrameNanos = 0L
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(null)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WebView.setWebContentsDebuggingEnabled(false)

        choreographer = Choreographer.getInstance()
        prefs = getSharedPreferences("tv_prefs", Context.MODE_PRIVATE)
        loadSavedSettings()
        detectDeviceTier()

        val initialTarget = prefs.getString("last_url", null)
            ?.takeIf { isValidWebUrl(it) && !isHomeUrl(it) }
            ?: homeUrl
        preResolveDnsAsync(initialTarget)

        rootLayout = FrameLayout(this)

        // Inert focus trap so Android TV never highlights WebView links (like the top logo)
        focusSink = View(this).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = false
        }

        webContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        dimmerView = object : View(this) {
            override fun hasOverlappingRendering(): Boolean = false
        }.apply {
            isClickable = false
            isFocusable = false
            visibility = View.GONE
        }

        val barHeight = (resources.displayMetrics.density * 3f).toInt().coerceAtLeast(3)
        progressBarView = View(this).apply {
            setBackgroundColor(Color.parseColor("#00E5FF"))
            pivotX = 0f
            scaleX = 0f
            visibility = View.GONE
            isClickable = false
            isFocusable = false
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }

        cursorView = CursorView(this).apply {
            isClickable = false
            isFocusable = false
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }

        val match = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        rootLayout.addView(focusSink, FrameLayout.LayoutParams(1, 1))
        rootLayout.addView(webContainer, match)
        rootLayout.addView(dimmerView, match)
        rootLayout.addView(
            progressBarView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, barHeight)
        )
        rootLayout.addView(
            cursorView,
            FrameLayout.LayoutParams(cursorView.viewW, cursorView.viewH)
        )
        setContentView(rootLayout)

        applyImmersiveMode()
        applyDimmer()
        initWebView()

        rootLayout.post {
            cursorX = rootLayout.width / 2f
            cursorY = rootLayout.height / 2f
            positionCursor()
            showCursor()
            focusSink.requestFocus()
        }

        if (initialTarget != homeUrl) {
            Toast.makeText(
                this,
                "Resuming where you left off (Hold BACK for TV Menu)",
                Toast.LENGTH_LONG
            ).show()
        }
        loadTargetUrl(initialTarget)
    }

    private fun lockWebViewFocus() {
        isTypingMode = false
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(webView.windowToken, 0)
        webView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false
        focusSink.requestFocus()
        runJs("(function(){var a=document.activeElement;if(a&&a.blur)a.blur();})();")
    }

    private fun enableWebViewTypingFocus() {
        isTypingMode = true
        webView.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun preResolveDnsAsync(url: String) {
        val host = Uri.parse(url).host ?: return
        bgExecutor.execute {
            try {
                InetAddress.getByName(host)
            } catch (_: Exception) {
            }
        }
    }

    private fun loadSavedSettings() {
        homeUrl = prefs.getString("home_url", defaultHomeUrl) ?: defaultHomeUrl
        activeRootDomain = extractRootDomain(Uri.parse(homeUrl).host)
        adBlockEnabled = prefs.getBoolean("adblock", true)
        pointerSpeedMode = prefs.getInt("pointer_speed", 1).coerceIn(0, 2)
        dimmerLevel = prefs.getInt("dimmer_level", 0).coerceIn(0, 3)
        warmFilter = prefs.getBoolean("warm_filter", false)
        uaMode = prefs.getInt("ua_mode", 0).coerceIn(0, 2)
        videoFitMode = prefs.getInt("video_fit", 0).coerceIn(0, 2)

        loadPairList("watch_history", "title", "url", historyList)
        loadPairList("favorites", "title", "url", favoritesList)
        loadPairList("custom_sites", "name", "url", customSitesList)
        rebuildAllowedDomains()
    }

    private fun loadPairList(
        prefKey: String,
        k1: String,
        k2: String,
        target: ArrayList<Pair<String, String>>
    ) {
        target.clear()
        val arr = try {
            JSONArray(prefs.getString(prefKey, "[]"))
        } catch (_: Exception) {
            return
        }
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val v1 = obj.optString(k1).orEmpty()
            val v2 = obj.optString(k2).orEmpty()
            if (v2.isNotEmpty()) target.add(v1 to v2)
        }
    }

    private fun savePairListAsync(
        prefKey: String,
        k1: String,
        k2: String,
        snapshot: List<Pair<String, String>>
    ) {
        bgExecutor.execute {
            val arr = JSONArray()
            for (pair in snapshot) {
                arr.put(JSONObject().apply {
                    put(k1, pair.first)
                    put(k2, pair.second)
                })
            }
            prefs.edit().putString(prefKey, arr.toString()).apply()
        }
    }

    private fun rebuildAllowedDomains() {
        allowedRootDomains.clear()
        allowedRootDomains.add("theogpiratebot.online")
        extractRootDomain(Uri.parse(homeUrl).host).takeIf { it.isNotEmpty() }?.let {
            allowedRootDomains.add(it)
        }
        if (activeRootDomain.isNotEmpty()) allowedRootDomains.add(activeRootDomain)
        for (site in customSitesList) {
            extractRootDomain(Uri.parse(site.second).host).takeIf { it.isNotEmpty() }?.let {
                allowedRootDomains.add(it)
            }
        }
    }

    private fun detectDeviceTier() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        isLowRam = am?.isLowRamDevice == true ||
            (info.totalMem in 1L..(1600L * 1024L * 1024L))
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                )
        }
    }

    private fun applyDimmer() {
        if (dimmerLevel == 0 && !warmFilter) {
            dimmerView.visibility = View.GONE
            return
        }
        val dimAlpha = when (dimmerLevel) {
            1 -> 52
            2 -> 104
            3 -> 156
            else -> 0
        }
        val color = if (warmFilter) {
            val alpha = (dimAlpha + 36).coerceAtMost(185)
            val red = if (dimmerLevel >= 2) 70 else 160
            val green = if (dimmerLevel >= 2) 32 else 78
            Color.argb(alpha, red, green, 0)
        } else {
            Color.argb(dimAlpha, 0, 0, 0)
        }
        dimmerView.setBackgroundColor(color)
        dimmerView.visibility = View.VISIBLE
    }

    private fun updateProgressBar(value: Int) {
        val p = value.coerceIn(0, 100)
        if (p in 1..99) {
            if (progressBarView.visibility != View.VISIBLE) {
                progressBarView.visibility = View.VISIBLE
            }
            progressBarView.scaleX = p / 100f
        } else {
            progressBarView.visibility = View.GONE
            progressBarView.scaleX = 0f
        }
    }

    private fun blockedResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", 204, "No Content", blockedHeaders, ByteArrayInputStream(emptyBytes))

    private fun isFastMediaPath(path: String): Boolean {
        val len = path.length
        if (len < 4) return false
        return path.endsWith(".ts", true) ||
            path.endsWith(".m4s", true) ||
            path.endsWith(".m3u8", true) ||
            path.endsWith(".mp4", true) ||
            path.endsWith(".webm", true) ||
            path.endsWith(".vtt", true) ||
            path.endsWith(".aac", true)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView() {
        fullscreenVideoView = null
        fullscreenCallback = null
        isTypingMode = false
        webContainer.removeAllViews()

        webView = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            // Keep WebView out of Android TV D-pad focus unless typing in a search box
            isFocusable = false
            isFocusableInTouchMode = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        webContainer.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        focusSink.requestFocus()

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.userAgentString = getUserAgent()
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.loadsImagesAutomatically = true
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setGeolocationEnabled(false)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.offscreenPreRaster = false
        settings.setNeedInitialFocus(false)
        settings.safeBrowsingEnabled = false

        webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (!adBlockEnabled) return null
                val uri = request?.url ?: return null
                val host = uri.host ?: return null

                if (isBlockedHostCached(host)) {
                    return blockedResponse()
                }

                val path = uri.path ?: return null
                if (path.length <= 5 || isFastMediaPath(path)) return null

                val lp = path.lowercase()
                if (lp.contains("/popunder") ||
                    lp.contains("/pagead/") ||
                    lp.contains("/ads.js") ||
                    lp.contains("popads") ||
                    lp.contains("/prebid") ||
                    lp.contains("/doubleclick")
                ) {
                    return blockedResponse()
                }
                return null
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val req = request ?: return false
                val uri = req.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme != "http" && scheme != "https") return true

                val host = uri.host?.lowercase().orEmpty()
                if (adBlockEnabled && isBlockedHostCached(host)) return true
                if (!req.isForMainFrame) return false
                if (isAllowedMainHost(host)) return false

                return true
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (isValidWebUrl(url)) {
                    lastKnownUrl = url!!
                    savePageVisit(url, view?.title)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                updateProgressBar(100)
                if (isValidWebUrl(url)) {
                    lastKnownUrl = url!!
                    savePageVisit(url, view?.title)
                }
                if (isTypingMode) lockWebViewFocus()
                flushCookiesAsync()
                injectPageHelpers()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame != true || error == null) return
                val code = error.errorCode
                if (code == ERROR_HOST_LOOKUP ||
                    code == ERROR_CONNECT ||
                    code == ERROR_TIMEOUT ||
                    code == ERROR_IO ||
                    code == ERROR_FAILED_SSL_HANDSHAKE
                ) {
                    val failedUrl = request.url?.toString() ?: lastKnownUrl
                    showOfflinePage(failedUrl, error.description?.toString().orEmpty())
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                if (view !== webView) return false
                val recoverUrl = lastKnownUrl.ifBlank { homeUrl }
                try {
                    webContainer.removeAllViews()
                    webView.destroy()
                } catch (_: Exception) {
                }
                initWebView()
                Toast.makeText(
                    this@MainActivity,
                    "Recovered from low memory, reloading...",
                    Toast.LENGTH_SHORT
                ).show()
                loadTargetUrl(recoverUrl)
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                updateProgressBar(newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                savePageVisit(view?.url, title)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (fullscreenVideoView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                if (isTypingMode) lockWebViewFocus()
                clearHover()
                fullscreenVideoView = view
                fullscreenCallback = callback
                webView.visibility = View.GONE
                webContainer.addView(
                    fullscreenVideoView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                focusSink.requestFocus()
                applyImmersiveMode()
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }
        }
    }

    private fun getUserAgent(): String = when (uaMode) {
        1 -> "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        2 -> "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        else -> "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }

    private fun loadTargetUrl(rawUrl: String) {
        val url = normalizeUrl(rawUrl)
        val root = extractRootDomain(Uri.parse(url).host)
        if (root.isNotEmpty()) {
            activeRootDomain = root
            allowedRootDomains.add(root)
        }
        lastKnownUrl = url
        webView.loadUrl(url)
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return homeUrl
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun isValidWebUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.startsWith("http://", true) || url.startsWith("https://", true)
    }

    private fun extractRootDomain(host: String?): String {
        if (host.isNullOrBlank()) return ""
        val parts = host.lowercase().split('.').filter { it.isNotEmpty() }
        if (parts.size < 2) return host.lowercase()
        val last = parts[parts.size - 1]
        val secondLast = parts[parts.size - 2]
        return if (parts.size >= 3 && last.length == 2 && secondLast.length <= 3) {
            "${parts[parts.size - 3]}.$secondLast.$last"
        } else {
            "$secondLast.$last"
        }
    }

    private fun isAllowedMainHost(host: String): Boolean {
        if (host.isEmpty()) return false
        val root = extractRootDomain(host)
        return allowedRootDomains.contains(root)
    }

    private fun isHomeUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        val u1 = Uri.parse(url)
        val u2 = Uri.parse(homeUrl)
        val sameHost = extractRootDomain(u1.host) == extractRootDomain(u2.host)
        val p1 = u1.path.orEmpty().trimEnd('/')
        val p2 = u2.path.orEmpty().trimEnd('/')
        return sameHost && p1 == p2 && u1.query.isNullOrEmpty() && u1.fragment.isNullOrEmpty()
    }

    private fun showOfflinePage(failedUrl: String, reason: String) {
        val safeUrl = failedUrl
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val safeReason = reason
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .ifBlank { "Check your Wi-Fi connection or try switching sites in the TV Menu." }
        val html = """
            <!DOCTYPE html><html><head><meta charset="utf-8"><style>
            body{margin:0;background:#0d1117;color:#e6edf3;font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;text-align:center}
            .box{max-width:560px;padding:32px;background:#161b22;border:1px solid #30363d;border-radius:14px}
            h2{margin:0 0 10px;font-size:26px}p{color:#8b949e;margin:0 0 22px;font-size:15px}
            a{display:inline-block;padding:12px 28px;background:#238636;color:#fff;text-decoration:none;border-radius:8px;font-weight:bold;font-size:16px}
            </style></head><body><div class="box">
            <h2>Could Not Load Page</h2>
            <p>$safeReason</p>
            <a href="$safeUrl">Retry Now</a>
            <p style="margin-top:18px;font-size:13px">Tip: Hold BACK or press MENU to open TV Menu</p>
            </div></body></html>
        """.trimIndent()
        webView.loadDataWithBaseURL(failedUrl, html, "text/html", "utf-8", failedUrl)
    }

    private fun formatTitle(rawTitle: String?, uri: Uri): String {
        val t = rawTitle?.trim().orEmpty()
        val host = uri.host.orEmpty()
        if (t.isNotEmpty() && !t.startsWith("http", true) && !t.equals(host, true)) {
            return t.take(65)
        }
        val seg = uri.lastPathSegment?.replace('-', ' ')?.replace('_', ' ')?.trim().orEmpty()
        return if (seg.isNotEmpty()) seg.take(65) else host.ifEmpty { "Saved Page" }
    }

    private fun savePageVisit(url: String?, rawTitle: String?) {
        if (!isValidWebUrl(url)) return
        val safeUrl = url ?: return
        prefs.edit().putString("last_url", safeUrl).apply()

        if (isHomeUrl(safeUrl)) return

        val cleanTitle = formatTitle(rawTitle, Uri.parse(safeUrl))
        if (safeUrl == lastSavedHistoryUrl && cleanTitle == lastSavedHistoryTitle) return
        lastSavedHistoryUrl = safeUrl
        lastSavedHistoryTitle = cleanTitle

        historyList.removeAll { it.second == safeUrl }
        historyList.add(0, cleanTitle to safeUrl)
        if (historyList.size > 30) {
            historyList.subList(30, historyList.size).clear()
        }
        savePairListAsync("watch_history", "title", "url", ArrayList(historyList))
    }

    private fun addCurrentToFavorites() {
        val url = webView.url
        if (!isValidWebUrl(url)) {
            Toast.makeText(this, "Nothing to bookmark here", Toast.LENGTH_SHORT).show()
            return
        }
        val safeUrl = url!!
        val title = formatTitle(webView.title, Uri.parse(safeUrl))
        favoritesList.removeAll { it.second == safeUrl }
        favoritesList.add(0, title to safeUrl)
        if (favoritesList.size > 40) {
            favoritesList.subList(40, favoritesList.size).clear()
        }
        savePairListAsync("favorites", "title", "url", ArrayList(favoritesList))
        Toast.makeText(this, "Added to Favorites: $title", Toast.LENGTH_SHORT).show()
    }

    private fun isBlockedHostCached(host: String): Boolean {
        hostVerdictCache[host]?.let { return it }
        var h = host.lowercase()
        var blocked = false
        while (true) {
            if (blockedHosts.contains(h)) {
                blocked = true
                break
            }
            val dot = h.indexOf('.')
            if (dot < 0) break
            h = h.substring(dot + 1)
        }
        if (hostVerdictCache.size > 512) hostVerdictCache.clear()
        hostVerdictCache[host] = blocked
        return blocked
    }

    private fun exitFullscreen() {
        val videoView = fullscreenVideoView ?: return
        clearHover()
        webContainer.removeView(videoView)
        fullscreenVideoView = null
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        webView.visibility = View.VISIBLE
        focusSink.requestFocus()
        applyImmersiveMode()
    }

    private fun runJs(script: String) {
        try {
            webView.evaluateJavascript(script, null)
        } catch (_: Exception) {
        }
    }

    private fun injectPageHelpers() {
        val fitCss = when (videoFitMode) {
            1 -> "cover"
            2 -> "fill"
            else -> "contain"
        }
        val gpuCss = if (isLowRam) {
            "html,body{scroll-behavior:auto!important}*:not(video){backdrop-filter:none!important;-webkit-backdrop-filter:none!important;text-shadow:none!important;box-shadow:none!important}"
        } else {
            "html,body{scroll-behavior:auto!important}*:not(video){backdrop-filter:none!important;-webkit-backdrop-filter:none!important}"
        }
        val adCss = if (adBlockEnabled) {
            """iframe[src*="ads"],div[id*="ad-"],div[class*="ad-"],.adsbox{display:none!important}"""
        } else {
            ""
        }
        val js = """
            (function() {
                var s = document.getElementById('tv-opt-style');
                if (!s) {
                    s = document.createElement('style');
                    s.id = 'tv-opt-style';
                    document.head.appendChild(s);
                }
                s.textContent = '$gpuCss$adCss video{object-fit:$fitCss!important}';
                window.open = function() { return null; };
                try {
                    navigator.sendBeacon = function() { return true; };
                    if (navigator.serviceWorker && navigator.serviceWorker.register) {
                        navigator.serviceWorker.register = function() { return Promise.reject(); };
                    }
                } catch (e) {}

                if (!window._tvFocusGuard) {
                    window._tvFocusGuard = true;
                    var isEditable = function(t) {
                        return t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable);
                    };
                    if (document.activeElement && !isEditable(document.activeElement) && document.activeElement.blur) {
                        document.activeElement.blur();
                    }
                    document.addEventListener('focusin', function(e) {
                        if (e.target && !isEditable(e.target) && e.target.blur) {
                            e.target.blur();
                        }
                    }, true);
                    document.addEventListener('keydown', function(e) {
                        if ((e.key === 'Enter' || e.key === ' ') && !isEditable(e.target)) {
                            e.preventDefault();
                            e.stopPropagation();
                        }
                    }, true);
                }

                var cleanNode = function(root) {
                    if (!root || root.nodeType !== 1) return;
                    if (root.tagName === 'IMG') {
                        root.loading = 'lazy';
                        root.decoding = 'async';
                        return;
                    }
                    if (root.tagName === 'DIV' && root.parentNode === document.body) {
                        var st = root.style;
                        if (st && st.position === 'fixed' && parseInt(st.zIndex || '0', 10) > 99999 && st.opacity === '0') {
                            root.remove();
                            return;
                        }
                    }
                    if (root.getElementsByTagName) {
                        var imgs = root.getElementsByTagName('img');
                        for (var k = 0; k < imgs.length; k++) {
                            imgs[k].loading = 'lazy';
                            imgs[k].decoding = 'async';
                        }
                    }
                    if (root.querySelectorAll) {
                        var btns = root.querySelectorAll('button,a');
                        for (var i = 0; i < btns.length; i++) {
                            var t = (btns[i].textContent || '').trim().toLowerCase();
                            if (t === "don't show this again" || t === "close window") btns[i].click();
                        }
                    }
                };

                if (!window._tvObserver && document.body) {
                    var pending = [];
                    var flushTimer = null;
                    var sweep = function() {
                        flushTimer = null;
                        if (document.fullscreenElement || document.webkitFullscreenElement) {
                            pending.length = 0;
                            return;
                        }
                        var batch = pending.splice(0, 20);
                        for (var b = 0; b < batch.length; b++) {
                            cleanNode(batch[b]);
                        }
                        pending.length = 0;
                    };
                    cleanNode(document.body);
                    window._tvObserver = new MutationObserver(function(mutations) {
                        if (document.fullscreenElement || document.webkitFullscreenElement) return;
                        for (var m = 0; m < mutations.length && pending.length < 25; m++) {
                            var added = mutations[m].addedNodes;
                            for (var n = 0; n < added.length && pending.length < 25; n++) {
                                if (added[n].nodeType === 1) pending.push(added[n]);
                            }
                        }
                        if (pending.length > 0 && !flushTimer) {
                            flushTimer = setTimeout(sweep, 1100);
                        }
                    });
                    window._tvObserver.observe(document.body, { childList: true, subtree: true });
                }

                if (!window._tvResumeHook) {
                    window._tvResumeHook = true;
                    var lastSave = 0;
                    var savePos = function(force) {
                        try {
                            var now = Date.now();
                            if (!force && now - lastSave < 15000) return;
                            var v = document.querySelector('video');
                            if (v && isFinite(v.duration) && v.duration > 120 && v.currentTime > 10) {
                                lastSave = now;
                                var key = 'tv_pos_' + location.pathname + location.search;
                                if (v.currentTime >= v.duration - 30) {
                                    localStorage.removeItem(key);
                                } else {
                                    localStorage.setItem(key, String(Math.floor(v.currentTime)));
                                }
                            }
                        } catch (e) {}
                    };
                    var restorePos = function() {
                        try {
                            var v = document.querySelector('video');
                            if (!v) return;
                            if ($playbackSpeed !== 1.0) v.playbackRate = $playbackSpeed;
                            if (v._tvRestored) return;
                            var key = 'tv_pos_' + location.pathname + location.search;
                            var saved = parseFloat(localStorage.getItem(key) || '0');
                            if (saved > 10 && isFinite(v.duration) && saved < v.duration - 30) {
                                v._tvRestored = true;
                                v.currentTime = saved;
                            }
                        } catch (e) {}
                    };
                    document.addEventListener('loadedmetadata', restorePos, true);
                    document.addEventListener('canplay', restorePos, true);
                    document.addEventListener('pause', function() { savePos(true); }, true);
                    document.addEventListener('ended', function() { savePos(true); }, true);
                    setInterval(function() { savePos(false); }, 15000);
                }
            })();
        """.trimIndent()
        runJs(js)
    }

    private fun applyVideoPrefsNow() {
        val fitCss = when (videoFitMode) {
            1 -> "cover"
            2 -> "fill"
            else -> "contain"
        }
        runJs(
            "(function(){var v=document.querySelector('video');if(v){v.style.objectFit='$fitCss';v.playbackRate=$playbackSpeed;}})();"
        )
        injectPageHelpers()
    }

    private fun focusSearchBar() {
        val js = """
            (function() {
                var inputs = document.querySelectorAll('input[type="search"],input[type="text"],input:not([type])');
                for (var i = 0; i < inputs.length; i++) {
                    var r = inputs[i].getBoundingClient
