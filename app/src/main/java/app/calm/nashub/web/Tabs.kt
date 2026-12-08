package app.calm.nashub.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What a web page may ask the app for. Implemented by the activity. */
interface WebHost {
    fun onSslError(tab: Tab, handler: SslErrorHandler, error: SslError)
    fun onHttpAuth(tab: Tab, handler: HttpAuthHandler, host: String, realm: String)
    fun onFileChooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean
    fun onShowFullscreen(view: View, callback: WebChromeClient.CustomViewCallback)
    fun onHideFullscreen()
    fun onDownload(tab: Tab, url: String, userAgent: String, contentDisposition: String?, mimeType: String?)
    fun openExternal(uri: Uri): Boolean
    fun onRenderGone(tab: Tab)
}

/** One open app. Its WebView stays alive while you look at other apps, so nothing reloads when you come back. */
class Tab(val id: Long, val appId: String, val webView: WebView, var homeUrl: String, val startScript: String? = null) {
    var title by mutableStateOf("")
    var url by mutableStateOf(homeUrl)
    var progress by mutableIntStateOf(0)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var favicon by mutableStateOf<Bitmap?>(null)
    var error by mutableStateOf<String?>(null)
    var desktopMode by mutableStateOf(false)
    var lastUsed: Long = System.currentTimeMillis()

    /** Failed login attempts per host, so a wrong saved password doesn't loop forever. */
    val authAttempts = mutableMapOf<String, Int>()

    fun syncNav() {
        canGoBack = webView.canGoBack()
        canGoForward = webView.canGoForward()
    }
}

class TabManager(private val context: Context, private val host: WebHost) {
    val tabs = mutableStateListOf<Tab>()
    var activeId by mutableStateOf<Long?>(null)
    var splitId by mutableStateOf<Long?>(null)
    private var nextId = 1L

    private val defaultUa: String by lazy {
        runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault("")
    }

    /** Chrome's user agent without the "; wv" (WebView) marker: some apps show "unsupported browser" otherwise. */
    private val mobileUa: String get() = defaultUa.replace("; wv)", ")")

    private val desktopUa: String
        get() {
            val chrome = Regex("Chrome/[\\d.]+").find(defaultUa)?.value ?: "Chrome/124.0.0.0"
            return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
        }

    val active: Tab? get() = tabs.firstOrNull { it.id == activeId }
    val split: Tab? get() = tabs.firstOrNull { it.id == splitId }

    fun get(id: Long?): Tab? = tabs.firstOrNull { it.id == id }
    fun forApp(appId: String): Tab? = tabs.firstOrNull { it.appId == appId }

    /**
     * Shows the app, opening it first if needed. [asSplit] puts it in the second pane (tablets).
     * Beyond [maxTabs] the least recently used app that isn't on screen is closed.
     */
    fun open(
        appId: String, url: String, desktop: Boolean, textZoom: Int, maxTabs: Int,
        asSplit: Boolean = false, startScript: String? = null,
    ): Tab {
        val tab = forApp(appId) ?: create(appId, url, desktop, textZoom, startScript).also { tabs.add(it) }
        tab.lastUsed = System.currentTimeMillis()
        if (asSplit) {
            if (activeId == tab.id) activeId = splitId
            splitId = tab.id
        } else {
            if (splitId == tab.id) splitId = activeId
            activeId = tab.id
        }
        if (splitId == activeId) splitId = null
        trim(maxTabs)
        return tab
    }

    fun show(id: Long) {
        val tab = get(id) ?: return
        tab.lastUsed = System.currentTimeMillis()
        if (splitId == id) splitId = activeId
        activeId = id
        if (splitId == activeId) splitId = null
    }

    fun swapPanes() {
        val a = activeId
        activeId = splitId
        splitId = a
    }

    fun closeSplit() {
        splitId = null
    }

    fun close(id: Long) {
        val tab = get(id) ?: return
        tabs.remove(tab)
        if (activeId == id) {
            activeId = splitId
            splitId = null
        }
        if (splitId == id) splitId = null
        destroy(tab)
    }

    fun closeAll() {
        tabs.toList().forEach { destroy(it) }
        tabs.clear()
        activeId = null
        splitId = null
    }

    /** Closes the tab of a deleted app. */
    fun closeApp(appId: String) {
        forApp(appId)?.let { close(it.id) }
    }

    fun trim(maxTabs: Int) {
        while (tabs.size > maxTabs) {
            val victim = tabs.filter { it.id != activeId && it.id != splitId }.minByOrNull { it.lastUsed } ?: return
            close(victim.id)
        }
    }

    fun setDesktopMode(tab: Tab, on: Boolean) {
        tab.desktopMode = on
        applyMode(tab.webView.settings, on)
        tab.webView.reload()
    }

    fun setTextZoom(tab: Tab, zoom: Int) {
        tab.webView.settings.textZoom = zoom
    }

    fun goHome(tab: Tab) {
        tab.error = null
        tab.webView.loadUrl(tab.homeUrl)
    }

    /** The NAS moved between its local and remote address: point the app at the new one. */
    fun rebase(appId: String, newHome: String) {
        val tab = forApp(appId) ?: return
        if (tab.homeUrl == newHome) return
        val oldOrigin = origin(tab.homeUrl)
        val newOrigin = origin(newHome)
        tab.homeUrl = newHome
        val current = tab.webView.url ?: return
        if (oldOrigin != null && newOrigin != null && current.startsWith(oldOrigin)) {
            tab.webView.loadUrl(newOrigin + current.removePrefix(oldOrigin))
        }
    }

    private fun origin(url: String): String? = runCatching {
        val u = Uri.parse(url)
        "${u.scheme}://${u.encodedAuthority}"
    }.getOrNull()

    fun pauseAll() {
        tabs.forEach { it.webView.onPause() }
        CookieManager.getInstance().flush()
    }

    fun resumeAll() {
        tabs.forEach { it.webView.onResume() }
    }

    fun destroyAll() {
        closeAll()
    }

    private fun destroy(tab: Tab) {
        (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
        tab.webView.stopLoading()
        tab.webView.destroy()
    }

    private fun applyMode(s: WebSettings, desktop: Boolean) {
        s.userAgentString = if (desktop) desktopUa else mobileUa
        s.useWideViewPort = true
        s.loadWithOverviewMode = desktop
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(appId: String, url: String, desktop: Boolean, textZoom: Int, startScript: String?): Tab {
        val wv = WebView(context)
        val tab = Tab(nextId++, appId, wv, url, startScript)
        tab.desktopMode = desktop
        wv.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            setSupportMultipleWindows(false) // "open in new window" links open in the same app view
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            this.textZoom = textZoom
            applyMode(this, desktop)
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true
        wv.webViewClient = Client(tab)
        wv.webChromeClient = Chrome(tab)
        wv.setDownloadListener { dlUrl, userAgent, contentDisposition, mimeType, _ ->
            host.onDownload(tab, dlUrl, userAgent, contentDisposition, mimeType)
        }
        wv.loadUrl(url)
        return tab
    }

    private inner class Client(private val tab: Tab) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            val scheme = uri.scheme?.lowercase()
            if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "javascript" || scheme == "blob" || scheme == "data") return false
            if (scheme == "intent") {
                val intent = runCatching { Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) }.getOrNull()
                if (intent != null) {
                    intent.addCategory(Intent.CATEGORY_BROWSABLE)
                    intent.component = null
                    intent.selector = null
                    if (host.openExternal(Uri.parse(intent.toUri(Intent.URI_INTENT_SCHEME)))) return true
                    intent.getStringExtra("browser_fallback_url")?.let { view.loadUrl(it); return true }
                }
                return true
            }
            host.openExternal(uri)
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            tab.url = url
            tab.error = null
            if (favicon != null) tab.favicon = favicon
        }

        override fun onPageFinished(view: WebView, url: String) {
            tab.url = url
            tab.syncNav()
            tab.startScript?.let { view.evaluateJavascript(it, null) }
            CookieManager.getInstance().flush()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            tab.url = url
            tab.syncNav()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) tab.error = error.description?.toString()?.ifBlank { null } ?: "Can't load this page"
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            host.onSslError(tab, handler, error)
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
            this@TabManager.host.onHttpAuth(tab, handler, host, realm)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            host.onRenderGone(tab)
            return true
        }
    }

    private inner class Chrome(private val tab: Tab) : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            tab.progress = newProgress
            if (newProgress == 100) tab.syncNav()
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            tab.title = title.orEmpty()
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (icon != null) tab.favicon = icon
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) = host.onShowFullscreen(view, callback)

        override fun onHideCustomView() = host.onHideFullscreen()

        override fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams): Boolean =
            host.onFileChooser(filePathCallback, fileChooserParams)

        // Camera, microphone and location aren't handed to NAS pages.
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) =
            callback.invoke(origin, false, false)

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean = false
    }
}
