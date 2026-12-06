package com.lightweight.tvbrowser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import java.io.ByteArrayInputStream

class MainActivity : Activity() {

    private lateinit var rootLayout: FrameLayout
    private lateinit var webView: WebView
    private lateinit var cursorView: CursorView
    private var fullscreenVideoView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    private val targetUrl = "https://theogpiratebot.online/"
    private val emptyBytes = ByteArray(0)

    // Always-on smooth mouse state
    private val handler = Handler(Looper.getMainLooper())
    private var cursorX = 640f
    private var cursorY = 360f
    private var moveUp = false
    private var moveDown = false
    private var moveLeft = false
    private var moveRight = false
    private var holdFrames = 0
    private var isLoopRunning = false
    private var isCursorVisible = true
    private var lastInnerScrollTime = 0L
    private var backLongPressHandled = false
    private var lastBackExitPress = 0L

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
        "cloudflareinsights.com", "disqus.com", "addthis.com", "sharethis.com"
    )

    private val hideCursorRunnable = Runnable {
        isCursorVisible = false
        cursorView.visibility = View.GONE
    }

    private val cursorTickRunnable = object : Runnable {
        override fun run() {
            if (!moveUp && !moveDown && !moveLeft && !moveRight) {
                isLoopRunning = false
                holdFrames = 0
                return
            }

            val maxW = (rootLayout.width.takeIf { it > 0 } ?: 1280).toFloat()
            val maxH = (rootLayout.height.takeIf { it > 0 } ?: 720).toFloat()
            val speed = (7f + holdFrames * 0.9f).coerceAtMost(28f)
            holdFrames++

            if (moveUp) {
                cursorY = (cursorY - speed).coerceAtLeast(0f)
                if (fullscreenVideoView == null && cursorY <= maxH * 0.08f) {
                    scrollPage(-34)
                }
            }
            if (moveDown) {
                cursorY = (cursorY + speed).coerceAtMost(maxH)
                if (fullscreenVideoView == null && cursorY >= maxH * 0.92f) {
                    scrollPage(34)
                }
            }
            if (moveLeft) {
                cursorX = (cursorX - speed).coerceAtLeast(0f)
            }
            if (moveRight) {
                cursorX = (cursorX + speed).coerceAtMost(maxW)
            }

            cursorView.invalidate()
            handler.postDelayed(this, 16L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WebView.setWebContentsDebuggingEnabled(false)

        rootLayout = FrameLayout(this)
        webView = WebView(this)
        cursorView = CursorView(this)

        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false

        rootLayout.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        rootLayout.addView(
            cursorView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootLayout)

        rootLayout.post {
            cursorX = rootLayout.width / 2f
            cursorY = rootLayout.height / 2f
            showCursor()
        }

        configureLowRamWebView()
        webView.loadUrl(targetUrl)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureLowRamWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.userAgentString =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.loadsImagesAutomatically = true
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setGeolocationEnabled(false)

        webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                val path = uri.path?.lowercase() ?: ""
                if (isBlockedHost(uri.host) || path.contains("/popunder") || path.contains("/pagead/")) {
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        ByteArrayInputStream(emptyBytes)
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val req = request ?: return false
                val uri = req.url ?: return false
                val host = uri.host?.lowercase() ?: ""

                if (isBlockedHost(host)) return true
                if (host.endsWith("theogpiratebot.online") || !req.isForMainFrame) return false
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectDebloatScript()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (fullscreenVideoView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                fullscreenVideoView = view
                fullscreenCallback = callback
                webView.visibility = View.GONE
                rootLayout.addView(
                    fullscreenVideoView,
                    0,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }
        }
    }

    private fun isBlockedHost(host: String?): Boolean {
        if (host.isNullOrEmpty()) return false
        var h = host.lowercase()
        while (true) {
            if (blockedHosts.contains(h)) return true
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
        }
    }

    private fun exitFullscreen() {
        val videoView = fullscreenVideoView ?: return
        rootLayout.removeView(videoView)
        fullscreenVideoView = null
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        webView.visibility = View.VISIBLE
    }

    private fun injectDebloatScript() {
        val js = """
            (function() {
                if (!document.getElementById('tv-opt-style')) {
                    var s = document.createElement('style');
                    s.id = 'tv-opt-style';
                    s.textContent = '*:not(video){backdrop-filter:none!important;-webkit-backdrop-filter:none!important;text-shadow:none!important;transition:none!important;animation-duration:0.001ms!important}iframe[src*="ads"],div[id*="ad-"],div[class*="ad-"],.adsbox{display:none!important}';
                    document.head.appendChild(s);
                }
                window.open = function() { return null; };
                if (!window._tvObserver && document.body) {
                    var timer = null;
                    var clean = function() {
                        timer = null;
                        var btns = document.querySelectorAll('button,a,span');
                        for (var i = 0; i < btns.length; i++) {
                            var t = (btns[i].textContent || '').trim().toLowerCase();
                            if (t === "don't show this again" || t === "close window") btns[i].click();
                        }
                        var kids = document.body.children;
                        for (var j = 0; j < kids.length; j++) {
                            var el = kids[j];
                            if (el.tagName === 'DIV' && el.style && el.style.position === 'fixed' && parseInt(el.style.zIndex || '0') > 99999 && el.style.opacity === '0') {
                                el.remove();
                            }
                        }
                    };
                    clean();
                    window._tvObserver = new MutationObserver(function() {
                        if (!timer) timer = setTimeout(clean, 600);
                    });
                    window._tvObserver.observe(document.body, { childList: true, subtree: true });
                }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun showCursor() {
        handler.removeCallbacks(hideCursorRunnable)
        if (!isCursorVisible) {
            isCursorVisible = true
            cursorView.visibility = View.VISIBLE
        }
        cursorView.invalidate()
        handler.postDelayed(hideCursorRunnable, 4000L)
    }

    private fun stopCursorLoop() {
        moveUp = false
        moveDown = false
        moveLeft = false
        moveRight = false
        holdFrames = 0
        isLoopRunning = false
        handler.removeCallbacks(cursorTickRunnable)
    }

    private fun scrollPage(deltaY: Int) {
        val prevY = webView.scrollY
        webView.scrollBy(0, deltaY)
        val now = SystemClock.uptimeMillis()
        if (webView.scrollY == prevY && now - lastInnerScrollTime > 120L) {
            lastInnerScrollTime = now
            val density = resources.displayMetrics.density
            val cssX = cursorX / density
            val cssY = cursorY / density
            val jsDelta = deltaY * 3
            webView.evaluateJavascript(
                "(function(){var e=document.elementFromPoint($cssX,$cssY);while(e&&e!==document.body){if(e.scrollHeight>e.clientHeight){e.scrollTop+=$jsDelta;return;}e=e.parentElement;}window.scrollBy(0,$jsDelta);})();",
                null
            )
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode

        // Reload page on MENU key
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                Toast.makeText(this, "Reloading...", Toast.LENGTH_SHORT).show()
                webView.reload()
            }
            return true
        }

        // Back button: short press navigates back, hold reloads, double-tap on home exits
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 1) {
                    backLongPressHandled = true
                    Toast.makeText(this, "Reloading...", Toast.LENGTH_SHORT).show()
                    webView.reload()
                }
                return true
            } else if (event.action == KeyEvent.ACTION_UP) {
                if (backLongPressHandled) {
                    backLongPressHandled = false
                    return true
                }
                if (fullscreenVideoView != null) {
                    exitFullscreen()
                    return true
                }
                if (webView.canGoBack()) {
                    webView.goBack()
                    return true
                }
                val now = SystemClock.uptimeMillis()
                if (now - lastBackExitPress < 2000L) {
                    finish()
                } else {
                    lastBackExitPress = now
                    Toast.makeText(this, "Press BACK again to exit", Toast.LENGTH_SHORT).show()
                }
                return true
            }
        }

        // Media keys for video playback
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE
        ) {
            if (event.action == KeyEvent.ACTION_UP) {
                webView.evaluateJavascript(
                    "(function(){var v=document.querySelector('video');if(v){v.paused?v.play():v.pause();}})();",
                    null
                )
            }
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD || keyCode == KeyEvent.KEYCODE_MEDIA_REWIND) {
            if (event.action == KeyEvent.ACTION_UP) {
                val shift = if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) 10 else -10
                webView.evaluateJavascript(
                    "(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime+$shift);}})();",
                    null
                )
            }
            return true
        }

        // Always-on D-Pad Mouse Controls
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> moveUp = true
                        KeyEvent.KEYCODE_DPAD_DOWN -> moveDown = true
                        KeyEvent.KEYCODE_DPAD_LEFT -> moveLeft = true
                        KeyEvent.KEYCODE_DPAD_RIGHT -> moveRight = true
                    }
                    showCursor()
                    if (!isLoopRunning) {
                        isLoopRunning = true
                        holdFrames = 0
                        handler.post(cursorTickRunnable)
                    }
                } else if (event.action == KeyEvent.ACTION_UP) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> moveUp = false
                        KeyEvent.KEYCODE_DPAD_DOWN -> moveDown = false
                        KeyEvent.KEYCODE_DPAD_LEFT -> moveLeft = false
                        KeyEvent.KEYCODE_DPAD_RIGHT -> moveRight = false
                    }
                    if (!moveUp && !moveDown && !moveLeft && !moveRight) {
                        stopCursorLoop()
                        handler.postDelayed(hideCursorRunnable, 4000L)
                    }
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    showCursor()
                    simulateTouchClick(cursorX, cursorY)
                }
                return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun simulateTouchClick(x: Float, y: Float) {
        val targetView = fullscreenVideoView ?: webView
        targetView.requestFocus()
        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val upEvent = MotionEvent.obtain(downTime, downTime + 40L, MotionEvent.ACTION_UP, x, y, 0)
        targetView.dispatchTouchEvent(downEvent)
        targetView.dispatchTouchEvent(upEvent)
        downEvent.recycle()
        upEvent.recycle()

        if (fullscreenVideoView == null) {
            val density = resources.displayMetrics.density
            webView.evaluateJavascript(
                "(function(){var e=document.elementFromPoint(${x / density},${y / density});return !!(e&&(e.tagName==='INPUT'||e.tagName==='TEXTAREA'||e.isContentEditable));})();"
            ) { result ->
                if (result == "true") {
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) stopCursorLoop()
    }

    override fun onPause() {
        stopCursorLoop()
        webView.onPause()
        webView.pauseTimers()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.resumeTimers()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            webView.clearCache(false)
        }
    }

    override fun onDestroy() {
        stopCursorLoop()
        handler.removeCallbacks(hideCursorRunnable)
        rootLayout.removeView(webView)
        webView.stopLoading()
        webView.clearHistory()
        webView.clearCache(false)
        webView.destroy()
        super.onDestroy()
    }

    inner class CursorView(context: Activity) : View(context) {
        private val scale = (context.resources.displayMetrics.density * 0.9f).coerceIn(1f, 1.8f)

        private val arrowPath = Path().apply {
            moveTo(0f, 0f)
            lineTo(0f, 24f * scale)
            lineTo(6.5f * scale, 18.5f * scale)
            lineTo(12f * scale, 28f * scale)
            lineTo(15.5f * scale, 26f * scale)
            lineTo(10f * scale, 16.5f * scale)
            lineTo(18f * scale, 16.5f * scale)
            close()
        }

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * scale
            strokeJoin = Paint.Join.ROUND
        }

        override fun hasOverlappingRendering(): Boolean = false

        override fun onDraw(canvas: Canvas) {
            if (!isCursorVisible) return
            canvas.save()
            canvas.translate(cursorX, cursorY)
            canvas.drawPath(arrowPath, fillPaint)
            canvas.drawPath(arrowPath, strokePaint)
            canvas.restore()
        }
    }
}
