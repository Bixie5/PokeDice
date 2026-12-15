package com.pokedice.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import pokedice.data.Api
import pokedice.data.PokedexLoader
import pokedice.data.QuestData
import pokedice.data.Shop
import java.io.File

/**
 * Hosts the web UI (assets/index.html). All game logic runs in Kotlin: the page calls
 * Android.call(method, json) and gets the same JSON replies the desktop preview gets.
 */
class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var api: Api
    private var insetTop = 0
    private var insetBottom = 0

    private inner class Bridge {
        @JavascriptInterface
        fun call(method: String, args: String): String = api.call(method, args)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val read = { name: String -> assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() } }
        val rosterFile = File(filesDir, "roster.json")
        val shop = runCatching { PokedexLoader.loadShop(read("items.json"), read("evoreq.json")) }.getOrDefault(Shop.EMPTY)
        api = Api(PokedexLoader.load(read("species.json"), read("moves.json"), read("forms.json"), read("movelevels.json")), object : Api.Store {
            override fun backup(text: String) { File(filesDir, "roster.json.bak").writeText(text) }
            override fun load(): String? = if (rosterFile.exists()) rosterFile.readText() else null
            override fun save(text: String) {
                // write to a temp file first so a crash mid-save can't corrupt the roster
                val tmp = File(filesDir, "roster.json.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(rosterFile)) { rosterFile.writeText(text); tmp.delete() }
            }
        }, 6, shop, runCatching { PokedexLoader.loadQuest(read("quest.json")) }.getOrDefault(QuestData.EMPTY))

        setupEdgeToEdge()

        web = WebView(this)
        web.setBackgroundColor(Color.TRANSPARENT)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT   // sprites are cached by the WebView after first load
        }
        web.addJavascriptInterface(Bridge(), "Android")
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) = pushInsets()
        }
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
    }

    /** Draw behind the status/navigation bars; the page pads itself using --sat / --sab. */
    @Suppress("DEPRECATION")
    private fun setupEdgeToEdge() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        }
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        if (Build.VERSION.SDK_INT < 30) flags = flags or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (!night) {
            flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.decorView.systemUiVisibility = flags
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.decorView.setOnApplyWindowInsetsListener { v, insets ->
            insetTop = insets.systemWindowInsetTop
            insetBottom = insets.systemWindowInsetBottom
            pushInsets()
            v.onApplyWindowInsets(insets)
        }
    }

    private fun pushInsets() {
        if (!::web.isInitialized) return
        val d = resources.displayMetrics.density
        web.evaluateJavascript(
            "document.documentElement.style.setProperty('--sat','${insetTop / d}px');" +
                "document.documentElement.style.setProperty('--sab','${insetBottom / d}px');", null
        )
    }

    /** Let the page close sheets / go back first; leave the app only from the home screen. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("window.__back ? window.__back() : false") { result ->
            if (result != "true") finish()
        }
    }
}
