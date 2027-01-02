package org.geckoos

import android.app.Activity
import android.app.Dialog
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import android.window.OnBackInvokedDispatcher
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.*

private const val PICK_WALLPAPER = 11
private const val MAX_LIVE = 3
private const val SEARCH = "https://duckduckgo.com/?q="

/** url == "" is the native home screen, which needs no engine session. */
private class Tab(var url: String = "", var title: String = "") {
    var session: GeckoSession? = null
    var state: GeckoSession.SessionState? = null
    var canBack = false
    var canForward = false
    var used = 0L
    var crashed = 0L
}

class MainActivity : Activity() {
    companion object { private var runtime: GeckoRuntime? = null }

    private val tabs = mutableListOf<Tab>()
    private lateinit var current: Tab
    private lateinit var view: GeckoView
    private lateinit var address: EditText
    private lateinit var topBar: View
    private lateinit var bottomBar: View
    private lateinit var home: FrameLayout
    private lateinit var wallpaper: ImageView
    private lateinit var count: TextView
    private val prompts by lazy { Prompts(this) }
    private val downloads by lazy { Downloads(this) }
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private var fullScreen = false

    private fun engine() = runtime ?: GeckoRuntime.create(applicationContext,
        GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(prefs.getBoolean("js", true))
            // Tracking protection off. Safe Browsing (malware, phishing) stays on.
            .contentBlocking(ContentBlocking.Settings.Builder()
                .antiTracking(ContentBlocking.AntiTracking.NONE)
                .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.NONE)
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_ALL)
                .cookiePurging(false)
                .build())
            .build()).also { runtime = it }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        useHighestRefreshRate()
        buildUi()
        restoreTabs()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
    }

    private fun useHighestRefreshRate() {
        @Suppress("DEPRECATION") val display = windowManager.defaultDisplay
        val now = display.mode
        val best = display.supportedModes.filter {
            it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight
        }.maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    private fun buildUi() {
        view = GeckoView(this)
        address = EditText(this).apply {
            hint = "Search or enter address"
            setSingleLine()
            setSelectAllOnFocus(true)
            setTextColor(FG)
            setHintTextColor(0x99E9F2D8.toInt())
            background = round(CARD, 28)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setOnEditorActionListener { _, _, event ->
                if (event == null || event.action == KeyEvent.ACTION_DOWN) open(text.toString())
                true
            }
        }
        topBar = LinearLayout(this).apply {
            setPadding(dp(8), dp(6), dp(4), dp(6))
            addView(address, LinearLayout.LayoutParams(0, -2, 1f))
            addView(iconButton(R.drawable.ic_reload, "Reload") { current.session?.reload() })
        }
        count = label("1", 11f)
        val tabsButton = FrameLayout(this).apply {
            addView(iconButton(R.drawable.ic_tabs, "Tabs") { showTabs() })
            addView(count, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        }
        bottomBar = LinearLayout(this).apply {
            val buttons = listOf(
                iconButton(R.drawable.ic_back, "Back") { back() },
                iconButton(R.drawable.ic_forward, "Forward") {
                    if (current.canForward) current.session?.goForward()
                },
                iconButton(R.drawable.ic_add, "New tab") { newTab() },
                tabsButton,
                iconButton(R.drawable.ic_menu, "Menu") { showMenu() })
            for (b in buttons) addView(FrameLayout(context).apply {
                addView(b, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            }, LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        wallpaper = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        home = FrameLayout(this).apply {
            addView(wallpaper, -1, -1)
            addView(grid(3, listOf(
                tile(R.drawable.ic_download, "Downloads") { showDownloads() },
                tile(R.drawable.ic_wallpaper, "Wallpaper") { chooseWallpaper() },
                tile(R.drawable.ic_settings, "Settings") { showSettings() })),
                FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            addView(topBar)
            addView(FrameLayout(context).apply {
                addView(view, -1, -1)
                addView(home, -1, -1)
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bottomBar)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val i = insets.getInsets(WindowInsets.Type.systemBars() or
                        WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                    v.setPadding(i.left, i.top, i.right, i.bottom)
                } else @Suppress("DEPRECATION") v.setPadding(insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop, insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(root)
    }

    // ---- tabs ----

    private fun newSession(tab: Tab): GeckoSession = GeckoSession(
        GeckoSessionSettings.Builder().useTrackingProtection(false).build()
    ).also { s ->
        tab.session = s
        s.promptDelegate = prompts
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tab.canBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tab.canForward = canGoForward }
            override fun onLocationChange(
                session: GeckoSession, url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (url == null || url == "about:blank" || url.startsWith("data:")) return
                tab.url = url
                if (tab === current) address.setText(url)
            }
            override fun onLoadRequest(
                session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny>? {
                val scheme = Uri.parse(request.uri).scheme?.lowercase()
                if (scheme in listOf("tel", "mailto", "sms", "geo", "market")) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(request.uri))) }
                    return GeckoResult.deny()
                }
                return null
            }
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                val child = Tab(uri.ifEmpty { "about:blank" })
                tabs.add(child)
                val opened = newSession(child) // GeckoView opens it; we must not
                select(child)
                view.setSession(opened)
                return GeckoResult.fromValue(opened)
            }
            override fun onLoadError(
                session: GeckoSession, uri: String?, error: WebRequestError
            ): GeckoResult<String> = GeckoResult.fromValue("data:text/html," + Uri.encode(
                "<meta name=viewport content='width=device-width'><body style='font:18px sans-serif;" +
                "text-align:center;padding:15vh 24px'><h1>&#9888;</h1>This page could not be loaded." +
                "<p>Check the address and connection, then reload."))
        }
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
                tab.state = sessionState
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) { tab.title = title ?: "" }
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) = downloads.offer(response)
            override fun onCloseRequest(session: GeckoSession) = closeTab(tab)
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) = setFullScreen(fullScreen)
            override fun onCrash(session: GeckoSession) = recover(tab)
            override fun onKill(session: GeckoSession) = recover(tab)
        }
    }

    private fun recover(tab: Tab) {
        val now = System.currentTimeMillis()
        val loop = now - tab.crashed < 10_000
        tab.crashed = now
        drop(tab)
        if (loop) { tab.url = ""; tab.state = null }
        if (tab === current) show(tab)
    }

    private fun drop(tab: Tab) {
        val s = tab.session ?: return
        if (view.session === s) view.releaseSession()
        s.close()
        tab.session = null
        tab.canBack = false
        tab.canForward = false
    }

    /** Marks a tab current and updates the screen, without loading anything. */
    private fun select(tab: Tab) {
        if (::current.isInitialized && current !== tab) current.session?.let {
            if (it.isOpen) it.setActive(false)
        }
        if (fullScreen) setFullScreen(false)
        current = tab
        tab.used = System.nanoTime()
        val atHome = tab.url.isEmpty()
        address.setText(tab.url)
        address.clearFocus()
        view.visibility = if (atHome) View.GONE else View.VISIBLE
        home.visibility = if (atHome) View.VISIBLE else View.GONE
        if (atHome) showWallpaper() else wallpaper.setImageDrawable(null)
        count.text = tabs.size.toString()
        // Keep only a few engine sessions alive to save RAM.
        tabs.filter { it.session != null && it !== tab }.sortedByDescending { it.used }
            .drop(MAX_LIVE - 1).forEach(::drop)
    }

    private fun show(tab: Tab) {
        select(tab)
        if (tab.url.isEmpty()) { view.releaseSession(); return }
        var fresh = false
        val s = tab.session ?: newSession(tab).also { it.open(engine()); fresh = true }
        view.setSession(s)
        s.setActive(true)
        if (fresh) tab.state?.let(s::restoreState) ?: s.loadUri(tab.url)
    }

    private fun newTab() = Tab().let { tabs.add(it); show(it) }

    private fun closeTab(tab: Tab) {
        val i = tabs.indexOf(tab)
        if (i < 0) return
        drop(tab)
        tabs.removeAt(i)
        if (tabs.isEmpty()) newTab()
        else if (tab === current) show(tabs[minOf(i, tabs.lastIndex)])
        else count.text = tabs.size.toString()
    }

    private fun goHome() {
        drop(current)
        current.url = ""
        current.title = ""
        current.state = null
        show(current)
    }

    private fun back() {
        when {
            fullScreen -> current.session?.exitFullScreen()
            current.canBack -> current.session?.goBack()
            current.url.isNotEmpty() -> goHome()
            tabs.size > 1 -> closeTab(current)
            else -> finish()
        }
    }

    @Deprecated("Used below Android 13")
    override fun onBackPressed() = back()

    private fun open(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") || t.startsWith("about:") -> t
            ' ' !in t && (t.startsWith("localhost") ||
                Regex("""^[^/?#]+\.(\p{L}{2,}|\d+\.\d+\.\d+)(:\d+)?([/?#].*)?$""").matches(t)) -> "https://$t"
            else -> SEARCH + Uri.encode(t)
        }
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(address.windowToken, 0)
        val live = current.session
        current.url = url
        if (live == null) { current.state = null; show(current) }
        else { address.clearFocus(); live.loadUri(url) }
        view.requestFocus()
    }

    private fun setFullScreen(on: Boolean) {
        fullScreen = on
        topBar.visibility = if (on) View.GONE else View.VISIBLE
        bottomBar.visibility = topBar.visibility
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.let {
            if (on) it.hide(WindowInsets.Type.systemBars()) else it.show(WindowInsets.Type.systemBars())
        } else @Suppress("DEPRECATION") run {
            window.decorView.systemUiVisibility = if (on) View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
        }
    }

    // ---- graphical panels ----

    private fun showTabs() {
        var panel: Dialog? = null
        val cards = tabs.map { tab ->
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = round(if (tab === current) 0xFF3D5F2E.toInt() else CARD)
                addView(iconButton(R.drawable.ic_close, "Close tab") {
                    panel?.dismiss(); closeTab(tab); showTabs()
                }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END })
                val host = Uri.parse(tab.url).host?.removePrefix("www.") ?: "Home"
                addView(label(host.take(1).uppercase(), 36f).apply { setTextColor(ACCENT) })
                addView(label(tab.title.ifEmpty { host }).apply {
                    maxLines = 2; minLines = 2; setPadding(dp(8), 0, dp(8), dp(12))
                })
                setOnClickListener { panel?.dismiss(); show(tab) }
            }
        }
        panel = sheet(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(grid(2, cards))
            addView(tile(R.drawable.ic_add, "New tab") { panel?.dismiss(); newTab() })
        })
    }

    private fun showMenu() {
        var panel: Dialog? = null
        fun item(icon: Int, name: String, action: () -> Unit) =
            tile(icon, name) { panel?.dismiss(); action() }
        panel = sheet(grid(3, listOf(
            item(R.drawable.ic_home, "Home") { goHome() },
            item(R.drawable.ic_add, "New tab") { newTab() },
            item(R.drawable.ic_download, "Downloads") { showDownloads() },
            item(R.drawable.ic_wallpaper, "Wallpaper") { chooseWallpaper() },
            item(R.drawable.ic_settings, "Settings") { showSettings() })))
    }

    private fun showSettings() {
        var panel: Dialog? = null
        panel = sheet(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            addView(Switch(context).apply {
                text = "JavaScript"; setTextColor(FG); textSize = 16f
                minHeight = dp(56)
                isChecked = prefs.getBoolean("js", true)
                setOnCheckedChangeListener { _, on ->
                    prefs.edit().putBoolean("js", on).apply()
                    engine().settings.setJavaScriptEnabled(on)
                    current.session?.reload()
                }
            })
            addView(grid(2, listOf(
                tile(R.drawable.ic_close, "Clear browsing data") {
                    panel?.dismiss()
                    engine().storageController.clearData(StorageController.ClearFlags.ALL)
                    tabs.forEach { it.state = null; it.session?.purgeHistory() }
                    prefs.edit().remove("tabs").apply()
                    Toast.makeText(context, "Browsing data cleared", Toast.LENGTH_SHORT).show()
                },
                tile(R.drawable.ic_wallpaper, "Remove wallpaper") {
                    panel?.dismiss()
                    Wallpaper.file(context).delete()
                    wallpaper.setImageDrawable(null)
                })))
            addView(label("Engine: Gecko ${org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION}"))
        })
    }

    private fun showDownloads() {
        runCatching { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
            .onFailure { Toast.makeText(this, "No Downloads app found", Toast.LENGTH_SHORT).show() }
    }

    private fun chooseWallpaper() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        runCatching { startActivityForResult(pick, PICK_WALLPAPER) }
    }

    private fun showWallpaper() {
        if (wallpaper.drawable == null) wallpaper.setImageBitmap(Wallpaper.load(this))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val ok = result == RESULT_OK
        if (request == PICK_FILE) {
            prompts.fileChosen(if (ok) data?.data else null, if (ok) data?.clipData else null)
        }
        val uri = data?.data
        if (request == PICK_WALLPAPER && ok && uri != null) Thread {
            val saved = runCatching { Wallpaper.save(applicationContext, uri) }.isSuccess
            runOnUiThread {
                if (!saved) Toast.makeText(this, "Could not use that image", Toast.LENGTH_SHORT).show()
                else {
                    wallpaper.setImageDrawable(null)
                    if (current.url.isEmpty()) showWallpaper()
                    else Toast.makeText(this, "Wallpaper set. It shows on Home.", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    // ---- lifecycle ----

    private fun restoreTabs() {
        runCatching {
            val a = JSONArray(prefs.getString("tabs", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                tabs.add(Tab(o.getString("url"), o.getString("title")).apply {
                    state = GeckoSession.SessionState.fromString(o.optString("state").ifEmpty { null })
                })
            }
        }
        engine()
        if (tabs.isEmpty()) newTab()
        else show(tabs[prefs.getInt("tab", 0).coerceIn(0, tabs.lastIndex)])
    }

    override fun onStop() {
        val a = JSONArray()
        for (t in tabs) a.put(JSONObject().put("url", t.url).put("title", t.title)
            .put("state", t.state?.toString() ?: ""))
        prefs.edit().putString("tabs", a.toString()).putInt("tab", tabs.indexOf(current)).apply()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) tabs.filter { it !== current }.forEach(::drop)
    }

    override fun onDestroy() {
        tabs.forEach(::drop)
        super.onDestroy()
    }
}
