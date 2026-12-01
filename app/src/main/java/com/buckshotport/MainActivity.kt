package com.buckshotport

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MainActivity : Activity() {

    companion object {
        private const val REQ_ZIP = 1001
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val TAG = "BuckshotPort"
        private val START_URL = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/game/index.html"

        // 1x1 transparent PNG / blank SVG, used for assets missing from a damaged ZIP
        private const val PNG_BLANK =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII="
        private const val SVG_BLANK =
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"2\" height=\"2\" viewBox=\"0 0 2 2\"></svg>"
    }

    private val ui = Handler(Looper.getMainLooper())
    private val gameDir by lazy { File(filesDir, "game") }

    private lateinit var root: FrameLayout
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var pickButton: Button
    private lateinit var playButton: Button
    private var webView: WebView? = null
    private var importing = false

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        if (ZipImporter.isInstalled(gameDir)) {
            startGame()
        } else {
            showPanel("No game data yet.\n\nPick the game ZIP. It is unpacked once into the app's private storage and reused after that.")
        }
    }

    override fun onResume() { super.onResume(); webView?.onResume() }
    override fun onPause() { webView?.onPause(); super.onPause() }
    override fun onDestroy() { destroyWebView(); super.onDestroy() }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) goImmersive()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (webView?.visibility == View.VISIBLE) showMenu() else super.onBackPressed()
    }

    @Suppress("DEPRECATION")
    private fun goImmersive() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    // ------------------------------------------------------------------ import panel

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        pickButton = Button(this).apply {
            text = "Choose game ZIP"
            setOnClickListener { pickZip() }
        }
        playButton = Button(this).apply {
            text = "Play"
            visibility = View.GONE
            setOnClickListener { startGame() }
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 24, 64, 24)
            addView(status, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(progress, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(pickButton, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(playButton, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        root.addView(panel, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
    }

    private fun showPanel(msg: String, canPlay: Boolean = false) {
        status.text = msg
        progress.visibility = View.GONE
        pickButton.isEnabled = true
        playButton.visibility = if (canPlay) View.VISIBLE else View.GONE
        panel.visibility = View.VISIBLE
        webView?.visibility = View.GONE
    }

    private fun pickZip() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
            )
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_ZIP)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ZIP && resultCode == RESULT_OK) {
            data?.data?.let { runImport(it) }
        }
    }

    private fun runImport(uri: Uri) {
        if (importing) return
        importing = true
        destroyWebView()
        status.text = "Unpacking game files…"
        progress.isIndeterminate = true
        progress.visibility = View.VISIBLE
        pickButton.isEnabled = false
        playButton.visibility = View.GONE
        panel.visibility = View.VISIBLE

        Thread {
            val result = try {
                ZipImporter.import(this, uri, gameDir) { pct ->
                    ui.post {
                        progress.isIndeterminate = pct < 0
                        if (pct >= 0) progress.progress = pct
                    }
                }
            } catch (e: Throwable) {
                ZipImporter.Result(false, 0, 0, 0, e.message ?: e.toString())
            }
            ui.post {
                importing = false
                onImported(result)
            }
        }.start()
    }

    private fun onImported(r: ZipImporter.Result) {
        if (!r.ok) {
            showPanel("Import failed:\n${r.error}", canPlay = ZipImporter.isInstalled(gameDir))
            return
        }
        if (r.missingAssets == 0) {
            startGame()
            return
        }
        val msg = StringBuilder("Imported ${r.files} files.")
        if (r.missingAssets > 0) {
            msg.append("\n\n${r.missingAssets} sprite/sound files are missing from that ZIP (it looks damaged). ")
            msg.append("The game will still start, but those parts will be blank or silent. ")
            msg.append("Re-download the ZIP and import again to fix it.")
        } else {
            msg.append("\n\n(Could not check for missing files.)")
        }
        showPanel(msg.toString(), canPlay = true)
    }

    // ------------------------------------------------------------------ game view

    private fun startGame() {
        panel.visibility = View.GONE
        val wv = webView ?: createWebView().also {
            webView = it
            root.addView(it, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        wv.visibility = View.VISIBLE
        if (wv.url == null) wv.loadUrl(START_URL)
    }

    private fun destroyWebView() {
        webView?.let {
            root.removeView(it)
            it.stopLoading()
            it.clearCache(true)
            it.destroy()
        }
        webView = null
    }

    private fun createWebView(): WebView {
        // Serves <filesDir>/game/* at https://appassets.androidplatform.net/game/*
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/game/", WebViewAssetLoader.InternalStoragePathHandler(this, gameDir))
            .build()

        val wv = WebView(this)
        wv.setBackgroundColor(Color.BLACK)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
        }
        wv.addJavascriptInterface(Bridge(), "Android")

        wv.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                Log.d(TAG, "${m.message()} (${m.sourceId()}:${m.lineNumber()})")
                return true
            }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val r = loader.shouldInterceptRequest(request.url)
                if (r != null) return r
                if (request.url.host == WebViewAssetLoader.DEFAULT_DOMAIN) {
                    return placeholder(request.url.path ?: "")
                }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.host != WebViewAssetLoader.DEFAULT_DOMAIN   // never leave the game

            override fun onPageFinished(view: WebView, url: String?) {
                injectControls(view)
            }
        }
        return wv
    }

    private fun injectControls(view: WebView) {
        try {
            val js = assets.open("touch-controls.js").bufferedReader().use { it.readText() }
            view.evaluateJavascript(js, null)
        } catch (e: Exception) {
            Log.e(TAG, "Could not inject touch controls", e)
        }
    }

    /** Stand-ins for assets missing from a damaged ZIP so the game can still boot. */
    private fun placeholder(path: String): WebResourceResponse? {
        if (!path.startsWith("/game/assets/")) return null
        return when (path.substringAfterLast('.', "").lowercase()) {
            "svg" -> WebResourceResponse("image/svg+xml", "utf-8", ByteArrayInputStream(SVG_BLANK.toByteArray()))
            "png" -> WebResourceResponse("image/png", null, ByteArrayInputStream(Base64.decode(PNG_BLANK, Base64.DEFAULT)))
            "wav" -> WebResourceResponse("audio/wav", null, ByteArrayInputStream(silentWav()))
            else -> null
        }
    }

    private fun silentWav(): ByteArray {
        val rate = 22050
        val samples = 1100
        val dataLen = samples * 2
        val bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + dataLen)
        bb.put("WAVE".toByteArray()); bb.put("fmt ".toByteArray())
        bb.putInt(16); bb.putShort(1); bb.putShort(1)
        bb.putInt(rate); bb.putInt(rate * 2); bb.putShort(2); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(dataLen)
        return bb.array()   // remaining bytes are zero = silence
    }

    // ------------------------------------------------------------------ menu

    private inner class Bridge {
        @JavascriptInterface
        fun openMenu() { ui.post { showMenu() } }
    }

    private fun showMenu() {
        val items = arrayOf(
            "Resume",
            "Show / hide touch buttons",
            "Re-import game ZIP",
            "Clear cached game data",
            "Quit"
        )
        AlertDialog.Builder(this)
            .setTitle("Buckshot Roulette")
            .setItems(items) { _, which ->
                when (which) {
                    1 -> webView?.evaluateJavascript("window.__tc && window.__tc.toggle()", null)
                    2 -> pickZip()
                    3 -> clearCache()
                    4 -> finish()
                }
            }
            .show()
    }

    private fun clearCache() {
        destroyWebView()
        gameDir.deleteRecursively()
        showPanel("Cached game data cleared.")
    }
}
