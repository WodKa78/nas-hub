package app.calm.nashub

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.calm.nashub.data.AppEntry
import app.calm.nashub.data.AppState
import app.calm.nashub.data.Candidate
import app.calm.nashub.data.CertStore
import app.calm.nashub.data.Discovery
import app.calm.nashub.data.Health
import app.calm.nashub.data.Http
import app.calm.nashub.data.Icons
import app.calm.nashub.data.InstallEvents
import app.calm.nashub.data.LoginResult
import app.calm.nashub.data.NasServer
import app.calm.nashub.data.NasStatus
import app.calm.nashub.data.Qnap
import app.calm.nashub.data.QnapException
import app.calm.nashub.data.Reach
import app.calm.nashub.data.Secrets
import app.calm.nashub.data.Settings
import app.calm.nashub.data.Store
import app.calm.nashub.data.Trust
import app.calm.nashub.data.UpdateInfo
import app.calm.nashub.data.UpdateState
import app.calm.nashub.data.Updater
import app.calm.nashub.data.urlFor
import app.calm.nashub.data.untrustedCertificate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

sealed interface DiscoveryState {
    data object Idle : DiscoveryState
    data class Running(val nasId: String, val step: String, val progress: Int? = null) : DiscoveryState
    data class Results(val nasId: String, val items: List<Candidate>, val notes: List<String>, val scanned: Boolean) : DiscoveryState
    data class Failed(val nasId: String, val message: String) : DiscoveryState
}

/** Questions the app has to ask before it can continue talking to a NAS. */
sealed interface Prompt {
    data class TrustCertificate(val host: String, val fingerprint: String, val onTrust: () -> Unit) : Prompt
    data class VerificationCode(val nasName: String, val onCode: (String) -> Unit) : Prompt
    data class Password(val nas: NasServer, val onPassword: (String) -> Unit) : Prompt
}

private class NeedCodeException : Exception("2-step verification code needed")
private class NeedPasswordException : Exception("Password needed")

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val context: Context get() = getApplication()
    val certs = CertStore(app).also { Http.certs = it }
    val store = Store(app)
    val secrets = Secrets(app)
    val icons = Icons(app)
    private val updater = Updater(app)

    val state: StateFlow<AppState> = store.state

    private val _status = MutableStateFlow<Map<String, NasStatus>>(emptyMap())
    val status = _status.asStateFlow()

    private val _health = MutableStateFlow<Map<String, Health>>(emptyMap())
    val health = _health.asStateFlow()

    private val _discovery = MutableStateFlow<DiscoveryState>(DiscoveryState.Idle)
    val discovery = _discovery.asStateFlow()

    private val _prompt = MutableStateFlow<Prompt?>(null)
    val prompt = _prompt.asStateFlow()

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busyContainers = _busy.asStateFlow()

    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update = _update.asStateFlow()

    val versionName: String = runCatching { updater.currentVersionName() }.getOrDefault("?")

    private class Session(val base: String, val sid: String, @Volatile var csCookie: String? = null)

    private val sessions = ConcurrentHashMap<String, Session>()
    private var watchJob: Job? = null
    private var updateJob: Job? = null
    private var refreshJob: Job? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = scheduleRefresh()
        override fun onLost(network: Network) = scheduleRefresh()
    }

    init {
        runCatching {
            context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkCallback)
        }
        viewModelScope.launch {
            InstallEvents.failure.collect { msg -> if (msg != null) _update.value = UpdateState.Failed(msg) }
        }
        viewModelScope.launch {
            delay(4_000)
            checkForUpdate(manual = false)
        }
        // Icons for tiles that don't have one yet (e.g. after an import).
        viewModelScope.launch(Dispatchers.IO) {
            delay(1_500)
            state.value.apps.filter { icons.file(it) == null }.forEach { fetchIcon(it) }
        }
    }

    // ---------------------------------------------------------------- foreground / reachability

    /** Called while the app is on screen: checks the NASes and the apps every two minutes. */
    fun onForeground() {
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            while (true) {
                refreshNow()
                delay(120_000)
            }
        }
    }

    fun onBackground() {
        watchJob?.cancel()
    }

    private fun scheduleRefresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            delay(1_500) // networks flap while switching between Wi-Fi and mobile data
            refreshNow()
        }
    }

    fun refresh() {
        viewModelScope.launch { refreshNow() }
    }

    private suspend fun refreshNow() {
        checkServers()
        if (state.value.settings.statusChecks) checkHealth()
    }

    fun hostFor(nas: NasServer): String = _status.value[nas.id]?.host?.takeIf { it.isNotBlank() } ?: nas.lanHost

    fun urlFor(app: AppEntry): String {
        val nas = state.value.server(app.nasId)
        return app.urlFor(nas, nas?.let { hostFor(it) })
    }

    private suspend fun checkServers() = withContext(Dispatchers.IO) {
        val servers = state.value.servers
        _status.update { old -> servers.associate { it.id to (old[it.id] ?: NasStatus()) } }
        servers.map { nas ->
            async {
                val reach = when {
                    Http.portOpen(nas.lanHost, nas.port, 1_500) -> Reach.LOCAL to nas.lanHost
                    nas.remoteHost.isNotBlank() && Http.portOpen(nas.remoteHost, nas.port, 3_000) -> Reach.REMOTE to nas.remoteHost
                    else -> Reach.OFFLINE to ""
                }
                val previous = _status.value[nas.id]
                if (previous?.host != reach.second) sessions.remove(nas.id) // the address changed: sign in again there
                _status.update { it + (nas.id to NasStatus(reach.first, reach.second, previous?.cpuPercent, previous?.ramPercent)) }
                if (reach.first != Reach.OFFLINE && state.value.settings.statusChecks) loadResources(nas)
            }
        }.awaitAll()
    }

    /** CPU and memory from Container Station, only if the NAS can be signed in to without asking anything. */
    private suspend fun loadResources(nas: NasServer) {
        if (nas.username.isBlank() || (secrets.nasToken(nas.id) == null && secrets.nasPassword(nas.id) == null)) return
        runCatching {
            val s = session(nas, null)
            val (cpu, ram) = withCookie(nas, s) { cookie -> Qnap.resource(s.base, cookie) }
            _status.update { m -> m[nas.id]?.let { m + (nas.id to it.copy(cpuPercent = cpu, ramPercent = ram)) } ?: m }
        }
    }

    private suspend fun checkHealth() = withContext(Dispatchers.IO) {
        val apps = state.value.apps
        val gate = Semaphore(8)
        apps.map { app ->
            async {
                gate.withPermit {
                    val nas = state.value.server(app.nasId)
                    val h = if (nas != null && app.url.isBlank() && _status.value[nas.id]?.reach == Reach.OFFLINE) {
                        Health.DOWN
                    } else {
                        val ok = runCatching {
                            Http.request(urlFor(app), trust = Trust.ANY, connectTimeoutMs = 2_500, readTimeoutMs = 4_000, maxBytes = 1, followRedirects = false)
                        }.isSuccess
                        if (ok) Health.UP else Health.DOWN
                    }
                    _health.update { it + (app.id to h) }
                }
            }
        }.awaitAll()
    }

    // ---------------------------------------------------------------- QTS sessions

    private suspend fun session(nas: NasServer, code: String?): Session = withContext(Dispatchers.IO) {
        val base = Qnap.base(nas, hostFor(nas))
        sessions[nas.id]?.takeIf { it.base == base && code == null }?.let { return@withContext it }
        if (nas.username.isBlank()) throw QnapException("Add the NAS user name in Servers first.")
        val token = secrets.nasToken(nas.id)
        var result: LoginResult? = null
        if (token != null && code == null) {
            result = Qnap.login(base, nas.username, null, qtoken = token).takeIf { it is LoginResult.Ok }
        }
        if (result == null) {
            val pwd = secrets.nasPassword(nas.id) ?: throw NeedPasswordException()
            result = Qnap.login(base, nas.username, pwd, qtoken = token, code = code)
        }
        when (result) {
            is LoginResult.Ok -> {
                result.qtoken?.let { secrets.setNasToken(nas.id, it) }
                Session(base, result.sid).also { sessions[nas.id] = it }
            }
            LoginResult.NeedCode -> throw NeedCodeException()
            is LoginResult.Failed -> {
                if (token != null && code == null) secrets.setNasToken(nas.id, null)
                throw QnapException(result.message)
            }
        }
    }

    /** Runs [block] with a Container Station cookie, signing in again once if the session expired. */
    private fun <T> withCookie(nas: NasServer, s: Session, block: (String) -> T): T {
        val cookie = s.csCookie ?: Qnap.containerLogin(s.base, s.sid, nas.username, secrets.nasPassword(nas.id)).also { s.csCookie = it }
        return try {
            block(cookie)
        } catch (e: QnapException) {
            if (e.message?.contains("expired") != true) throw e
            sessions.remove(nas.id)
            val fresh = Qnap.containerLogin(s.base, s.sid, nas.username, secrets.nasPassword(nas.id)).also { s.csCookie = it }
            block(fresh)
        }
    }

    /**
     * Runs a task that talks to the NAS. Certificate questions, 2-step codes and missing passwords are asked
     * through [prompt], after which the task runs again.
     */
    private fun nasTask(nas: NasServer, code: String? = null, onError: (String) -> Unit, task: suspend (Session) -> Unit) {
        viewModelScope.launch {
            try {
                val s = session(nas, code)
                task(s)
            } catch (e: NeedCodeException) {
                _prompt.value = Prompt.VerificationCode(nas.name) { c ->
                    _prompt.value = null
                    nasTask(nas, c, onError, task)
                }
            } catch (e: NeedPasswordException) {
                _prompt.value = Prompt.Password(nas) { pwd ->
                    _prompt.value = null
                    secrets.setNasPassword(nas.id, pwd)
                    nasTask(nas, code, onError, task)
                }
            } catch (e: Exception) {
                val cert = e.untrustedCertificate()
                if (cert != null) {
                    _prompt.value = Prompt.TrustCertificate(cert.host, cert.fingerprint) {
                        certs.trust(cert.host, cert.fingerprint)
                        _prompt.value = null
                        nasTask(nas, code, onError, task)
                    }
                } else {
                    onError(e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    fun dismissPrompt() {
        _prompt.value = null
        val d = _discovery.value
        if (d is DiscoveryState.Running) _discovery.value = DiscoveryState.Failed(d.nasId, "Cancelled.")
    }

    // ---------------------------------------------------------------- discovery

    fun discover(nasId: String) {
        val nas = state.value.server(nasId) ?: return
        _discovery.value = DiscoveryState.Running(nasId, "Signing in to ${nas.name}…")
        nasTask(nas, onError = { msg -> _discovery.value = DiscoveryState.Failed(nasId, msg) }) { s ->
            val notes = mutableListOf<String>()
            val found = mutableListOf<Candidate>()
            found += Discovery.builtIns(nas)
            _discovery.value = DiscoveryState.Running(nasId, "Reading the App Center…")
            withContext(Dispatchers.IO) {
                runCatching { Qnap.qpkgs(s.base, s.sid) }
                    .onSuccess { found += Discovery.confirmAddresses(nas, hostFor(nas), Discovery.fromQpkgs(nas, it)) }
                    .onFailure { notes += "App Center: ${it.message}" }
            }
            _discovery.value = DiscoveryState.Running(nasId, "Reading Container Station…")
            withContext(Dispatchers.IO) {
                runCatching {
                    withCookie(nas, s) { cookie ->
                        val containers = Qnap.containers(s.base, cookie)
                        containers to cookie
                    }
                }.onSuccess { (containers, cookie) ->
                    _discovery.value = DiscoveryState.Running(nasId, "Checking ${containers.size} containers…")
                    found += Discovery.fromContainers(nas, hostFor(nas), containers) { c ->
                        Qnap.inspectPorts(s.base, cookie, c.type, c.id)
                    }
                }.onFailure { notes += "Containers: ${it.message}" }
            }
            _discovery.value = DiscoveryState.Results(nasId, Discovery.markExisting(found, state.value.apps), notes, scanned = false)
        }
    }

    /** Port scan; adds to the current results if there are any. No sign-in needed. */
    fun scan(nasId: String) {
        val nas = state.value.server(nasId) ?: return
        val previous = _discovery.value as? DiscoveryState.Results
        _discovery.value = DiscoveryState.Running(nasId, "Looking for web apps on ${nas.name}…", 0)
        viewModelScope.launch {
            val host = hostFor(nas)
            val found = Discovery.scan(nas, host) { pct ->
                val cur = _discovery.value
                if (cur is DiscoveryState.Running) _discovery.value = cur.copy(progress = pct)
            }
            val earlier = previous?.items.orEmpty()
            val knownPorts = earlier.filter { it.url.isBlank() }.mapNotNull { it.port }.toSet()
            val merged = earlier + found.filter { it.port !in knownPorts }
            _discovery.value = DiscoveryState.Results(
                nasId, Discovery.markExisting(merged, state.value.apps), previous?.notes.orEmpty(), scanned = true,
            )
        }
    }

    fun closeDiscovery() {
        _discovery.value = DiscoveryState.Idle
    }

    fun addCandidates(items: List<Candidate>) {
        if (items.isEmpty()) return
        var order = (state.value.apps.maxOfOrNull { it.order } ?: 0) + 1
        val entries = items.map { it.toEntry(order++) }
        store.update { it.copy(apps = it.apps + entries) }
        toast(if (entries.size == 1) "Added ${entries[0].name}" else "Added ${entries.size} apps")
        viewModelScope.launch(Dispatchers.IO) {
            entries.forEach { fetchIcon(it) }
            if (state.value.settings.statusChecks) checkHealth()
        }
    }

    // ---------------------------------------------------------------- apps

    fun addApp(entry: AppEntry) {
        val order = (state.value.apps.maxOfOrNull { it.order } ?: 0) + 1
        val e = entry.copy(order = order)
        store.update { it.copy(apps = it.apps + e) }
        viewModelScope.launch(Dispatchers.IO) { fetchIcon(e) }
    }

    fun saveApp(entry: AppEntry) {
        val before = state.value.apps.firstOrNull { it.id == entry.id }
        store.updateApp(entry.id) { entry }
        if (before != null && urlFor(before) != urlFor(entry)) refreshIcon(entry)
    }

    fun deleteApp(app: AppEntry) {
        icons.delete(app)
        store.update { s -> s.copy(apps = s.apps.filterNot { it.id == app.id }) }
    }

    fun toggleFavorite(app: AppEntry) = store.updateApp(app.id) { it.copy(favorite = !it.favorite) }

    fun recordOpen(appId: String) = store.updateApp(appId) { it.copy(openCount = it.openCount + 1, lastOpened = System.currentTimeMillis()) }

    /** Moves a tile one place earlier (-1) or later (+1) within the given ordered list. */
    fun move(app: AppEntry, ordered: List<AppEntry>, delta: Int) {
        val i = ordered.indexOfFirst { it.id == app.id }
        val j = i + delta
        if (i < 0 || j !in ordered.indices) return
        val other = ordered[j]
        val a = app.order
        val b = other.order.let { if (it == a) a + delta else it }
        store.update { s ->
            s.copy(apps = s.apps.map {
                when (it.id) {
                    app.id -> it.copy(order = b)
                    other.id -> it.copy(order = a)
                    else -> it
                }
            }, settings = s.settings.copy(sort = "manual"))
        }
    }

    fun refreshIcon(app: AppEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            if (fetchIcon(app) == null) withContext(Dispatchers.Main) { toast("No icon found for ${app.name}") }
        }
    }

    private fun fetchIcon(app: AppEntry): String? {
        val nas = state.value.server(app.nasId)
        val name = icons.fetch(app, urlFor(app), nas?.let { Qnap.base(it, hostFor(it)) }) ?: return null
        store.updateApp(app.id) { it.copy(iconFile = name) }
        return name
    }

    /** Hook for the app tile's long-press menu. */
    fun containerAction(app: AppEntry, action: String) {
        val nas = state.value.server(app.nasId) ?: return
        _busy.update { it + app.id }
        nasTask(nas, onError = { msg ->
            _busy.update { it - app.id }
            toast("${app.name}: $msg")
        }) { s ->
            withContext(Dispatchers.IO) {
                withCookie(nas, s) { cookie -> Qnap.containerAction(s.base, cookie, app.containerType, app.containerId, action) }
            }
            _busy.update { it - app.id }
            toast(
                when (action) {
                    "start" -> "${app.name} started"
                    "stop" -> "${app.name} stopped"
                    else -> "${app.name} restarted"
                }
            )
            delay(if (action == "stop") 500 else 4_000) // give the app time to come up
            checkHealth()
        }
    }

    // ---------------------------------------------------------------- servers

    fun saveServer(nas: NasServer, password: String?) {
        val exists = state.value.servers.any { it.id == nas.id }
        store.update { s -> s.copy(servers = if (exists) s.servers.map { if (it.id == nas.id) nas else it } else s.servers + nas) }
        if (password != null) {
            secrets.setNasPassword(nas.id, password.ifEmpty { null })
            secrets.setNasToken(nas.id, null)
        }
        sessions.remove(nas.id)
        refresh()
    }

    fun deleteServer(nas: NasServer, withApps: Boolean) {
        state.value.apps.filter { it.nasId == nas.id && withApps }.forEach { icons.delete(it) }
        store.update { s ->
            s.copy(
                servers = s.servers.filterNot { it.id == nas.id },
                apps = if (withApps) s.apps.filterNot { it.nasId == nas.id } else s.apps.map {
                    if (it.nasId == nas.id) it.copy(nasId = null, url = urlFor(it)) else it
                },
            )
        }
        secrets.setNasPassword(nas.id, null)
        secrets.setNasToken(nas.id, null)
        sessions.remove(nas.id)
    }

    fun hasPassword(nasId: String) = secrets.nasPassword(nasId) != null

    // ---------------------------------------------------------------- settings, import/export

    fun updateSettings(change: (Settings) -> Settings) = store.update { it.copy(settings = change(it.settings)) }

    /** The whole setup without passwords, to move it to another phone or tablet. */
    fun exportJson(): String = state.value.toJson().put("app", "NAS Hub").toString(2)

    fun importJson(text: String): Boolean {
        val imported = runCatching { AppState.fromJson(JSONObject(text)) }.getOrNull() ?: return false
        if (imported.servers.isEmpty() && imported.apps.isEmpty()) return false
        store.replaceAll(imported.copy(apps = imported.apps.map { it.copy(iconFile = "") }))
        sessions.clear()
        viewModelScope.launch(Dispatchers.IO) {
            state.value.apps.forEach { fetchIcon(it) }
        }
        refresh()
        return true
    }

    fun forgetCertificates() = certs.clear()

    // ---------------------------------------------------------------- updates

    fun checkForUpdate(manual: Boolean = true) {
        val busy = _update.value
        if (busy is UpdateState.Downloading || busy == UpdateState.Installing || updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            if (manual) _update.value = UpdateState.Checking
            val result = runCatching { updater.latest() }
            val next = result.fold(
                onSuccess = { info ->
                    if (info != null && info.versionCode > updater.currentVersionCode()) UpdateState.Available(info) else UpdateState.UpToDate
                },
                onFailure = { e -> if (manual) UpdateState.Failed("Couldn't check: ${e.message}") else _update.value },
            )
            if (manual || next is UpdateState.Available) _update.value = next
        }
    }

    fun installUpdate() {
        val info = when (val s = _update.value) {
            is UpdateState.Available -> s.info
            is UpdateState.NeedsPermission -> s.info
            else -> return
        }
        if (!updater.canInstall()) {
            _update.value = UpdateState.NeedsPermission(info)
            updater.openInstallPermissionSettings()
            return
        }
        updateJob?.cancel()
        updateJob = viewModelScope.launch { downloadAndInstall(info) }
    }

    /** After returning from the "Install unknown apps" setting. */
    fun resumeUpdateIfAllowed() {
        val u = _update.value
        if (u is UpdateState.NeedsPermission && updater.canInstall()) installUpdate()
    }

    private suspend fun downloadAndInstall(info: UpdateInfo) {
        _update.value = UpdateState.Downloading(info, 0)
        try {
            val apk = updater.download(info) { pct -> _update.value = UpdateState.Downloading(info, pct) }
            _update.value = UpdateState.Installing
            updater.install(apk)
        } catch (e: Exception) {
            _update.value = UpdateState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    // ----------------------------------------------------------------

    fun toast(msg: String) {
        viewModelScope.launch(Dispatchers.Main) { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
    }

    override fun onCleared() {
        runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback) }
        sessions.values.forEach { s -> Thread { Qnap.logout(s.base, s.sid) }.start() }
    }
}
