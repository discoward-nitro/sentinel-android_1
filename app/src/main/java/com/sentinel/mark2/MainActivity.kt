package com.sentinel.mark2

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.provider.Settings
import android.text.TextUtils
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import org.json.JSONObject
import org.json.JSONTokener

/**
 * SENTINEL app shell: shows your live SENTINEL web app full-screen and adds the native
 * pieces a browser tab can't do well (microphone permission, speech-to-text, file picker).
 * The brain, memory and personality all stay on your server.
 */
class MainActivity : ComponentActivity() {

    private val appUrl: String = BuildConfig.APP_URL
    private val appHost: String = Uri.parse(BuildConfig.APP_URL).host ?: ""

    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var overlay: LinearLayout
    private lateinit var overlayText: TextView
    private lateinit var retryButton: Button
    private lateinit var browserPanel: LinearLayout
    private lateinit var browserBar: TextView
    private lateinit var browserView: WebView
    private var browserControlAllowed = false

    private var loadFailed = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var recognizer: SpeechRecognizer? = null
    private var pendingLang: String? = null
    private var pendingPartial = false

    private val polyfill: String by lazy {
        assets.open("speech-polyfill.js").bufferedReader().use { it.readText() }
    }

    private val fileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val uris = WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data)
            fileCallback?.onReceiveValue(uris)
            fileCallback = null
        }

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val lang = pendingLang
            pendingLang = null
            if (lang != null) {
                if (granted) {
                    beginListening(lang, pendingPartial)
                } else {
                    sendToJs("error", JSONObject().put("error", "not-allowed"))
                    sendToJs("end", JSONObject())
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply { setBackgroundColor(BG) }

        webView = WebView(this)
        root.addView(
            webView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        root.addView(progress, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))

        // Live browser panel (top half of the screen while it is open)
        browserPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            visibility = View.GONE
            isClickable = true
        }
        val browserTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(8), dp(4))
        }
        browserBar = TextView(this).apply {
            setTextColor(Color.parseColor("#7DD3FC"))
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val browserClose = Button(this).apply {
            text = "Stop / Close"
            setOnClickListener { closeLiveBrowser() }
        }
        browserTop.addView(browserBar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        browserTop.addView(browserClose)
        browserView = WebView(this)
        browserPanel.addView(
            browserTop,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        browserPanel.addView(browserView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(
            browserPanel,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BG)
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        overlayText = TextView(this).apply {
            setTextColor(Color.parseColor("#E8E8F0"))
            textSize = 16f
            gravity = Gravity.CENTER
        }
        retryButton = Button(this).apply {
            text = "Try again"
            minHeight = dp(56)
            visibility = View.GONE
            setOnClickListener { loadApp() }
        }
        overlay.addView(
            overlayText,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        overlay.addView(
            retryButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(24) }
        )
        root.addView(
            overlay,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        setContentView(root)
        setupWebView()
        setupBrowserView()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (browserPanel.visibility == View.VISIBLE) {
                    if (browserView.canGoBack()) browserView.goBack() else closeLiveBrowser()
                } else if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        loadApp()
    }

    private fun loadApp() {
        loadFailed = false
        retryButton.visibility = View.GONE
        showOverlay("Waking SENTINEL up…\n\nThe free server can take up to a minute on first open.")
        webView.loadUrl(appUrl)
    }

    private fun showOverlay(message: String, retry: Boolean = false) {
        overlayText.text = message
        retryButton.visibility = if (retry) View.VISIBLE else View.GONE
        overlay.visibility = View.VISIBLE
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            setSupportZoom(false)
            userAgentString = userAgentString + " SentinelApp/1.0"
        }
        webView.setBackgroundColor(BG)

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.addJavascriptInterface(SpeechBridge(), "SentinelNative")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme == "https" && uri.host == appHost) return false
                // Anything that isn't SENTINEL opens in the normal browser.
                val scheme = uri.scheme?.lowercase()
                if (scheme == "https" || scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: Exception) {
                    }
                }
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                injectSpeechShim(url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                injectSpeechShim(url)
                if (!loadFailed) overlay.visibility = View.GONE
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    loadFailed = true
                    showOverlay(
                        "Couldn't reach SENTINEL.\n\nCheck your internet. If the free server was asleep, wait a few seconds and try again.",
                        retry = true
                    )
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                if (request.isForMainFrame && errorResponse.statusCode >= 500) {
                    loadFailed = true
                    showOverlay(
                        "SENTINEL's server is still starting up (error ${errorResponse.statusCode}).\n\nWait a few seconds and try again.",
                        retry = true
                    )
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            // Lets the web app use the microphone, but only for your own SENTINEL address.
            override fun onPermissionRequest(request: PermissionRequest) {
                val fromUs = request.origin.host == appHost
                val onlyAudio = request.resources.all { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }
                if (fromUs && onlyAudio && hasMic()) request.grant(request.resources) else request.deny()
            }

            // File picker (used by "import backup").
            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    fileLauncher.launch(params.createIntent())
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }
    }

    private fun injectSpeechShim(url: String?) {
        if (Uri.parse(url ?: return).host == appHost) {
            webView.evaluateJavascript(polyfill, null)
        }
    }

    // ---------- Native speech-to-text, exposed to the web app ----------

    inner class SpeechBridge {
        @JavascriptInterface
        fun startListening(lang: String, partial: Boolean) {
            runOnUiThread { requestStart(lang, partial) }
        }

        @JavascriptInterface
        fun stopListening() {
            runOnUiThread { recognizer?.stopListening() }
        }

        @JavascriptInterface
        fun cancelListening() {
            runOnUiThread { recognizer?.cancel() }
        }

        /**
         * Phone actions. The web app calls this only after you tap Approve there, and Android
         * asks you ONE MORE TIME with its own dialog before anything happens.
         * type: open_app | open_url | youtube_search | whatsapp_draft | open_settings
         */
        @JavascriptInterface
        fun runAction(type: String, target: String, extra: String) {
            runOnUiThread { confirmAndRun(type, target, extra) }
        }

        // ----- Live browser: she can see and use a website you log in to yourself -----
        @JavascriptInterface
        fun browserOpen(url: String) {
            runOnUiThread { openLiveBrowser(url) }
        }

        @JavascriptInterface
        fun browserRead(requestId: String) {
            runOnUiThread { liveRead(requestId) }
        }

        @JavascriptInterface
        fun browserAct(requestId: String, actionJson: String) {
            runOnUiThread { liveAct(requestId, actionJson) }
        }

        @JavascriptInterface
        fun browserClose() {
            runOnUiThread { closeLiveBrowser() }
        }
    }

    // ---------- Phone actions (always confirmed on-device) ----------

    private val settingsAllowlist = mapOf(
        "wifi" to Settings.ACTION_WIFI_SETTINGS,
        "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
        "display" to Settings.ACTION_DISPLAY_SETTINGS,
        "sound" to Settings.ACTION_SOUND_SETTINGS,
        "battery" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
        "settings" to Settings.ACTION_SETTINGS
    )

    private fun confirmAndRun(type: String, target: String, extra: String) {
        val t = target.trim().take(300)
        val e = extra.take(1000)
        val description: String = when (type) {
            "open_app" -> if (Regex("^[A-Za-z0-9._]{3,100}$").matches(t)) "Open the app: $t" else return deny("Invalid app name")
            "open_url" -> if (isWebUrl(t)) "Open this link:\n$t" else return deny("Only http/https links are allowed")
            "youtube_search" -> if (t.isNotBlank()) "Search YouTube for:\n$t" else return deny("Empty search")
            "whatsapp_draft" -> if (Regex("^[0-9]{0,15}$").matches(t)) {
                "Open WhatsApp with a DRAFT message (you still press Send yourself):\n\n$e"
            } else return deny("Invalid phone number")
            "open_settings" -> if (settingsAllowlist.containsKey(t.lowercase())) "Open Android settings: $t" else return deny("Settings screen not allowed")
            else -> return deny("Unknown action")
        }
        AlertDialog.Builder(this)
            .setTitle("SENTINEL wants to")
            .setMessage(description)
            .setPositiveButton("Allow") { _, _ -> runAction(type, t, e) }
            .setNegativeButton("Deny", null)
            .show()
    }

    private fun isWebUrl(u: String): Boolean {
        val scheme = Uri.parse(u).scheme?.lowercase()
        return scheme == "https" || scheme == "http"
    }

    private fun deny(reason: String) {
        android.widget.Toast.makeText(this, "Blocked: $reason", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun runAction(type: String, target: String, extra: String) {
        try {
            when (type) {
                "open_app" -> {
                    val launch = packageManager.getLaunchIntentForPackage(target)
                    if (launch == null) deny("App not installed") else startActivity(launch)
                }
                "open_url" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                "youtube_search" -> startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(target)))
                )
                "whatsapp_draft" -> startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + target + "?text=" + Uri.encode(extra)))
                )
                "open_settings" -> settingsAllowlist[target.lowercase()]?.let { startActivity(Intent(it)) }
            }
        } catch (ex: Exception) {
            deny("Couldn't open it")
        }
    }

    // ---------- Live browser (website on top, chat below) ----------

    private val lbReadJs: String by lazy { assets.open("lb-read.js").bufferedReader().use { it.readText() } }
    private val lbActJs: String by lazy { assets.open("lb-act.js").bufferedReader().use { it.readText() } }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupBrowserView() {
        with(browserView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            setSupportZoom(true)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(browserView, true)
        // NOTE: no SentinelNative interface here, so websites can never call into the app.
        browserView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val s = request.url.scheme?.lowercase()
                return !(s == "https" || s == "http")
            }

            override fun onPageFinished(view: WebView, url: String?) {
                updateBrowserBar(url)
            }
        }
    }

    private fun updateBrowserBar(url: String?) {
        browserBar.text = (if (browserControlAllowed) "● SENTINEL can act here · " else "") + (url ?: "")
    }

    private fun openLiveBrowser(url: String) {
        val u = Uri.parse(url)
        if (u.scheme?.lowercase() != "https" || u.host.isNullOrBlank()) {
            deny("Live browser only opens https pages")
            return
        }
        if (browserControlAllowed) {
            showBrowser(url)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Let SENTINEL use the browser?")
            .setMessage(
                "She can read the page and click/type for you while this browser is open.\n\n" +
                    "• She can never type into password fields - you log in yourself.\n" +
                    "• Page text is sent to the AI to decide what to do.\n" +
                    "• Tap Stop / Close any time.\n\nStart page: ${u.host}"
            )
            .setPositiveButton("Allow") { _, _ ->
                browserControlAllowed = true
                showBrowser(url)
            }
            .setNegativeButton("Deny", null)
            .show()
    }

    private fun showBrowser(url: String) {
        val h = (resources.displayMetrics.heightPixels * 0.5).toInt()
        browserPanel.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
            .apply { gravity = Gravity.TOP }
        (webView.layoutParams as FrameLayout.LayoutParams).topMargin = h
        webView.requestLayout()
        browserPanel.visibility = View.VISIBLE
        updateBrowserBar(url)
        browserView.loadUrl(url)
    }

    private fun closeLiveBrowser() {
        browserControlAllowed = false
        browserPanel.visibility = View.GONE
        browserView.loadUrl("about:blank")
        (webView.layoutParams as FrameLayout.LayoutParams).topMargin = 0
        webView.requestLayout()
        webView.evaluateJavascript(
            "window.__sentinelBrowser && window.__sentinelBrowser.onClosed && window.__sentinelBrowser.onClosed();",
            null
        )
    }

    private fun liveReady(requestId: String): Boolean {
        if (browserControlAllowed && browserPanel.visibility == View.VISIBLE) return true
        sendBrowserResult(requestId, "{\"ok\":false,\"error\":\"Live browser is not open or not allowed\"}")
        return false
    }

    private fun liveRead(requestId: String) {
        if (!liveReady(requestId)) return
        browserView.evaluateJavascript(lbReadJs) { raw -> sendBrowserResult(requestId, unquote(raw)) }
    }

    private fun liveAct(requestId: String, actionJson: String) {
        if (!liveReady(requestId)) return
        val obj = try { JSONObject(actionJson) } catch (e: Exception) { null }
        when (obj?.optString("type")) {
            "goto" -> {
                val url = obj.optString("url")
                if (Uri.parse(url).scheme?.lowercase() == "https") {
                    browserView.loadUrl(url)
                    sendBrowserResult(requestId, "{\"ok\":true}")
                } else {
                    sendBrowserResult(requestId, "{\"ok\":false,\"error\":\"only https pages\"}")
                }
            }
            "back" -> {
                if (browserView.canGoBack()) browserView.goBack()
                sendBrowserResult(requestId, "{\"ok\":true}")
            }
            null -> sendBrowserResult(requestId, "{\"ok\":false,\"error\":\"bad action\"}")
            else -> {
                val script = lbActJs.trim().trimEnd(';') + "(" + JSONObject.quote(actionJson) + ")"
                browserView.evaluateJavascript(script) { raw -> sendBrowserResult(requestId, unquote(raw)) }
            }
        }
    }

    private fun unquote(raw: String?): String = try {
        (JSONTokener(raw ?: "null").nextValue() as? String) ?: "{}"
    } catch (e: Exception) {
        "{}"
    }

    private fun sendBrowserResult(requestId: String, json: String) {
        val js = "window.__sentinelBrowser && window.__sentinelBrowser.onResult(" +
            JSONObject.quote(requestId) + ", " + JSONObject.quote(json) + ");"
        runOnUiThread { webView.evaluateJavascript(js, null) }
    }

    private fun hasMic(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestStart(lang: String, partial: Boolean) {
        if (hasMic()) {
            beginListening(lang, partial)
        } else {
            pendingLang = lang
            pendingPartial = partial
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun beginListening(lang: String, partial: Boolean) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            sendToJs("error", JSONObject().put("error", "service-not-allowed"))
            sendToJs("end", JSONObject())
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = sendToJs("start", JSONObject())
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onError(error: Int) {
                    sendToJs("error", JSONObject().put("error", mapError(error)))
                    sendToJs("end", JSONObject())
                }

                override fun onResults(results: Bundle?) {
                    deliver(results, true)
                    sendToJs("end", JSONObject())
                }

                override fun onPartialResults(partialResults: Bundle?) = deliver(partialResults, false)
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, partial)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        recognizer?.startListening(intent)
    }

    private fun deliver(bundle: Bundle?, isFinal: Boolean) {
        val text = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        val confidence = bundle.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()?.toDouble() ?: 0.9
        sendToJs(
            "result",
            JSONObject().put("transcript", text).put("confidence", confidence).put("isFinal", isFinal)
        )
    }

    private fun mapError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no-speech"
        SpeechRecognizer.ERROR_AUDIO -> "audio-capture"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "not-allowed"
        SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "aborted"
        else -> "service-not-allowed"
    }

    private fun sendToJs(type: String, payload: JSONObject) {
        val js = "window.__sentinelSTT && window.__sentinelSTT.dispatch(${JSONObject.quote(type)}, $payload);"
        runOnUiThread { webView.evaluateJavascript(js, null) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        (browserView.parent as? ViewGroup)?.removeView(browserView)
        browserView.destroy()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }

    companion object {
        private val BG = Color.parseColor("#0A0A0E")
    }
}
