package app.calm.nashub

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import app.calm.nashub.data.CertStore
import app.calm.nashub.ui.Root
import app.calm.nashub.web.Downloads
import app.calm.nashub.web.Tab
import app.calm.nashub.web.TabManager
import app.calm.nashub.web.WebHost
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** Questions from web pages, answered in the app's own dialogs. */
sealed interface WebDialog {
    data class Certificate(val host: String, val fingerprint: String, val problem: String, val onTrust: () -> Unit, val onCancel: () -> Unit) : WebDialog
    data class Login(val host: String, val realm: String, val failed: Boolean, val onLogin: (String, String, Boolean) -> Unit, val onCancel: () -> Unit) : WebDialog
}

class MainActivity : FragmentActivity(), WebHost {
    val vm: MainViewModel by viewModels()
    lateinit var tabs: TabManager
        private set

    var webDialog by mutableStateOf<WebDialog?>(null)
    var locked by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)

    /** An app to open, from a home-screen shortcut. Consumed by the UI. */
    var pendingOpen by mutableStateOf<String?>(null)

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var pendingDownload: (() -> Unit)? = null
    private var backgroundedAt = 0L
    private var expectingReturn = false

    private val fullscreenBack = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            fullscreenCallback?.onCustomViewHidden()
            onHideFullscreen()
        }
    }

    private val fileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileCallback
        fileCallback = null
        val data = res.data
        val uris: Array<Uri>? = if (res.resultCode == RESULT_OK && data != null) {
            val clip = data.clipData
            if (clip != null && clip.itemCount > 0) Array(clip.itemCount) { clip.getItemAt(it).uri }
            else data.data?.let { arrayOf(it) }
        } else null
        cb?.onReceiveValue(uris)
    }

    private val storagePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val run = pendingDownload
        pendingDownload = null
        if (granted) run?.invoke() else Toast.makeText(this, "Downloads need the storage permission on this Android version.", Toast.LENGTH_LONG).show()
    }

    val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            contentResolver.openOutputStream(uri)!!.use { it.write(vm.exportJson().toByteArray()) }
            vm.toast("Setup saved")
        }.onFailure { vm.toast("Couldn't save: ${it.message}") }
    }

    val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            if (text != null && vm.importJson(text)) {
                tabs.closeAll()
                vm.toast("Setup loaded. Enter the NAS passwords again in Servers.")
            } else vm.toast("That file isn't a NAS Hub setup.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        tabs = TabManager(this, this)
        locked = vm.state.value.settings.appLock
        handleIntent(intent)
        setContent { Root(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(Shortcuts.EXTRA_APP)?.let { pendingOpen = it }
    }

    override fun onStart() {
        super.onStart()
        val away = SystemClock.elapsedRealtime() - backgroundedAt
        if (vm.state.value.settings.appLock && backgroundedAt != 0L && !expectingReturn && away > LOCK_AFTER_MS) locked = true
        expectingReturn = false
        if (locked) unlock()
    }

    override fun onResume() {
        super.onResume()
        tabs.resumeAll()
        vm.onForeground()
        vm.resumeUpdateIfAllowed()
    }

    override fun onPause() {
        super.onPause()
        tabs.pauseAll()
        vm.onBackground()
        Shortcuts.updateDynamic(this, vm.state.value.apps) { vm.icons.file(it) }
    }

    override fun onStop() {
        super.onStop()
        backgroundedAt = SystemClock.elapsedRealtime()
    }

    override fun onDestroy() {
        if (isFinishing) tabs.destroyAll()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- app lock

    /** Android 9+ (the system's own unlock dialog) with a screen lock set up. */
    fun canUseLock(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            BiometricManager.from(this).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

    private var authInProgress = false

    fun unlock() {
        if (!canUseLock()) {
            locked = false // the screen lock was removed; don't lock the user out
            return
        }
        if (authInProgress) return // the PIN screen is its own activity, so onStart runs again behind it
        authInProgress = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                authInProgress = false
                locked = false
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                authInProgress = false
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock NAS Hub")
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build()
        )
    }

    // ---------------------------------------------------------------- web pages

    fun clearWebData() {
        tabs.closeAll()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        runCatching { WebView(this).apply { clearCache(true); destroy() } }
        vm.toast("Signed out of all web pages")
    }

    fun openInBrowser(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { vm.toast("No browser found") }
    }

    override fun openExternal(uri: Uri): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    override fun onSslError(tab: Tab, handler: SslErrorHandler, error: SslError) {
        val host = Uri.parse(error.url).host.orEmpty()
        val cert = x509(error.certificate)
        if (cert == null || host.isBlank()) {
            handler.cancel()
            return
        }
        val fp = CertStore.fingerprint(cert)
        if (vm.certs.isTrusted(host, fp)) {
            handler.proceed()
            return
        }
        val problem = when (error.primaryError) {
            SslError.SSL_UNTRUSTED -> "isn't issued by a known authority (normal for a NAS's own certificate)"
            SslError.SSL_IDMISMATCH -> "was issued for a different name than $host"
            SslError.SSL_EXPIRED -> "has expired"
            SslError.SSL_NOTYETVALID -> "isn't valid yet"
            else -> "couldn't be checked"
        }
        webDialog = WebDialog.Certificate(host, fp, problem,
            onTrust = {
                vm.certs.trust(host, fp)
                webDialog = null
                handler.proceed()
            },
            onCancel = {
                webDialog = null
                handler.cancel()
            })
    }

    private fun x509(c: SslCertificate?): X509Certificate? {
        if (c == null) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return c.x509Certificate
        val der = SslCertificate.saveState(c)?.getByteArray("x509-certificate") ?: return null
        return runCatching {
            CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
        }.getOrNull()
    }

    override fun onHttpAuth(tab: Tab, handler: HttpAuthHandler, host: String, realm: String) {
        val attempts = tab.authAttempts[host] ?: 0
        val saved = vm.secrets.httpAuth(host, realm)
        if (saved != null && attempts == 0) {
            tab.authAttempts[host] = 1
            handler.proceed(saved.first, saved.second)
            return
        }
        webDialog = WebDialog.Login(host, realm, failed = attempts > 0,
            onLogin = { user, pass, remember ->
                tab.authAttempts[host] = attempts + 1
                if (remember) vm.secrets.setHttpAuth(host, realm, user, pass)
                webDialog = null
                handler.proceed(user, pass)
            },
            onCancel = {
                webDialog = null
                handler.cancel()
            })
    }

    override fun onFileChooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        val intent = runCatching { params.createIntent() }.getOrElse { Intent(Intent.ACTION_GET_CONTENT).setType("*/*") }
            .addCategory(Intent.CATEGORY_OPENABLE)
        if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        return try {
            expectingReturn = true
            fileLauncher.launch(Intent.createChooser(intent, "Choose file"))
            true
        } catch (e: ActivityNotFoundException) {
            fileCallback = null
            false
        }
    }

    override fun onShowFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }
        fullscreenView = view
        fullscreenCallback = callback
        view.setBackgroundColor(Color.BLACK)
        (window.decorView as FrameLayout).addView(
            view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        fullscreenBack.remove()
        onBackPressedDispatcher.addCallback(this, fullscreenBack) // added last, so it goes first
        fullscreen = true
    }

    override fun onHideFullscreen() {
        val view = fullscreenView ?: return
        (window.decorView as FrameLayout).removeView(view)
        fullscreenView = null
        fullscreenCallback = null
        fullscreenBack.remove()
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        fullscreen = false
    }

    override fun onDownload(tab: Tab, url: String, userAgent: String, contentDisposition: String?, mimeType: String?) {
        val run = { Downloads.start(this, url, userAgent, contentDisposition, mimeType) }
        if (Downloads.needsPermission() &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = run
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else run()
    }

    override fun onRenderGone(tab: Tab) {
        tabs.close(tab.id)
        vm.toast("That page crashed and was closed. Open it again.")
    }

    companion object {
        const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        private const val LOCK_AFTER_MS = 60_000L
    }
}
