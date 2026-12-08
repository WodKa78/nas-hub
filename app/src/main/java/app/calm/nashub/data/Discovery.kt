package app.calm.nashub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/** Something found on the NAS that can become an app tile. */
data class Candidate(
    val name: String,
    val source: String,
    val nasId: String,
    val scheme: String = "http",
    val port: Int? = null,
    val path: String = "/",
    val url: String = "",
    val containerId: String = "",
    val containerType: String = "docker",
    val qpkg: String = "",
    val note: String = "",
    val alreadyAdded: Boolean = false,
    val preselect: Boolean = true,
    val desktopMode: Boolean = false,
    /** The page address is a guess (QTS didn't report it); [Discovery.confirmAddresses] checks it. */
    val unconfirmed: Boolean = false,
) {
    val key get() = containerId.ifBlank { qpkg.ifBlank { "$scheme:$port$path$url" } }

    fun address(nas: NasServer?, host: String?) = toEntry(0).urlFor(nas, host)

    fun toEntry(order: Int) = AppEntry(
        name = name, nasId = nasId, scheme = scheme, port = port, path = path, url = url, source = source,
        containerId = containerId, containerType = containerType, qpkg = qpkg, order = order, desktopMode = desktopMode,
    )

    fun matches(app: AppEntry): Boolean = when {
        app.nasId != nasId -> url.isNotBlank() && url == app.url
        containerId.isNotBlank() && containerId == app.containerId -> true
        // QTS and Control Panel share an address; they're told apart by their name in the App Center list.
        qpkg.isNotBlank() && app.qpkg.isNotBlank() -> qpkg == app.qpkg
        url.isNotBlank() -> url == app.url
        else -> app.url.isBlank() && app.port == port && app.path.trimEnd('/') == path.trimEnd('/')
    }
}

data class Probe(val scheme: String, val title: String?)

object Discovery {
    /** QTS's own pages, always present. */
    fun builtIns(nas: NasServer) = listOf(
        Candidate("QTS", Sources.QTS, nas.id, path = "/", qpkg = QTS_DESKTOP, note = "NAS desktop", desktopMode = true),
        Candidate(
            "Control Panel", Sources.QTS, nas.id, path = "/", qpkg = QTS_CONTROL_PANEL,
            note = "Opens QTS straight into Control Panel (administrators)", desktopMode = true,
        ),
        Candidate("File Station", Sources.QTS, nas.id, path = "/filestation/", qpkg = "qts-filestation"),
    )

    const val QTS_DESKTOP = "qts-desktop"
    const val QTS_CONTROL_PANEL = "qts-controlpanel"

    fun fromQpkgs(nas: NasServer, list: List<QpkgInfo>): List<Candidate> = list.mapNotNull { q ->
        val known = KnownApps.qpkgs[q.name]
        val webUi = q.webUi?.takeIf { it.startsWith("/") }
        if (webUi == null && known == null) return@mapNotNull null // no web page (or only inside the QTS desktop)
        val useSsl = q.sslPort != null && q.webPort == null
        val port = when {
            useSsl -> q.sslPort
            q.webPort != null -> q.webPort
            else -> known?.port
        }
        Candidate(
            name = q.displayName.takeIf { it != q.name } ?: known?.name ?: Parse.prettyName(q.name),
            source = Sources.QPKG, nasId = nas.id,
            scheme = if (useSsl) "https" else "http",
            port = port,
            path = webUi ?: known!!.path,
            qpkg = q.name,
            note = if (q.enabled) "App Center" else "App Center · turned off",
            preselect = q.enabled,
            unconfirmed = webUi == null && known != null && known.tryAlso.isNotEmpty(),
        )
    }

    /**
     * For App Center apps whose page QTS didn't report and that can live in several places (MCP Assistant),
     * tries each place on the NAS and keeps the first that answers. Blocking: call on Dispatchers.IO.
     */
    fun confirmAddresses(nas: NasServer, host: String, list: List<Candidate>): List<Candidate> = list.map { c ->
        if (!c.unconfirmed) return@map c
        val known = KnownApps.qpkgs[c.qpkg] ?: return@map c
        val options = listOf(known) + known.tryAlso
        for (o in options) {
            val option = c.copy(scheme = if (o.https) "https" else "http", port = o.port, path = o.path, unconfirmed = false)
            if (answers(option.address(nas, host))) return@map option
        }
        c.copy(unconfirmed = false, note = c.note + " · page not found, check the address after adding")
    }

    /** Any real answer counts, including a login request; "not found" and errors don't. */
    private fun answers(url: String): Boolean = runCatching {
        Http.request(url, trust = Trust.ANY, connectTimeoutMs = 1_500, readTimeoutMs = 3_000, maxBytes = 50_000).code
    }.getOrNull()?.let { it in 200..399 || it == 401 || it == 403 } ?: false

    /**
     * Containers with a web page. Ports published on the NAS become NAS-relative tiles; containers with their own
     * network address get a fixed address. [probe] checks which published port actually serves a web page.
     */
    suspend fun fromContainers(
        nas: NasServer,
        host: String,
        list: List<ContainerInfo>,
        inspect: (ContainerInfo) -> List<Int>,
    ): List<Candidate> = coroutineScope {
        val gate = Semaphore(6)
        list.filter { it.type.equals("docker", true) || it.type.equals("lxc", true) || it.type.isBlank() }
            .filterNot { KnownApps.isBackgroundService(it.image, it.name) }
            .map { c ->
                async(Dispatchers.IO) {
                    gate.withPermit { containerCandidate(nas, host, c, inspect) }
                }
            }.awaitAll().filterNotNull()
    }

    private fun containerCandidate(nas: NasServer, host: String, c: ContainerInfo, inspect: (ContainerInfo) -> List<Int>): Candidate? {
        val known = KnownApps.forImage(c.image)
        val name = known?.name?.let { kn -> if (c.name.equals(kn, true) || c.name.lowercase().replace("-", "") == kn.lowercase().replace(" ", "").replace("-", "")) kn else Parse.prettyName(c.name) }
            ?: Parse.prettyName(c.name)
        val stateNote = if (c.running) "Container" else "Container · ${c.state.ifBlank { "stopped" }}"
        val path = known?.path ?: "/"

        // Container with its own address on the network.
        if (c.externalIp.isNotBlank() && c.hostPorts.isEmpty()) {
            val port = known?.port ?: return null
            val scheme = if (known.https) "https" else "http"
            val portPart = if ((scheme == "http" && port == 80) || (scheme == "https" && port == 443)) "" else ":$port"
            return Candidate(
                name, Sources.CONTAINER, nas.id, url = "$scheme://${c.externalIp}$portPart$path",
                containerId = c.id, containerType = c.type, note = "$stateNote · own address", preselect = c.running,
            )
        }

        var ports = c.hostPorts
        if (ports.isEmpty() && c.running) ports = inspect(c)
        if (ports.isEmpty() && c.networkMode.equals("host", true) && known != null) ports = listOf(known.port)
        if (ports.isEmpty()) return null

        val ordered = ports.sortedBy { if (known != null && it == known.port) 0 else 1 }
        if (c.running) {
            for (p in ordered.take(4)) {
                val probe = probe(host, p) ?: continue
                return Candidate(
                    name, Sources.CONTAINER, nas.id, scheme = probe.scheme, port = p, path = path,
                    containerId = c.id, containerType = c.type, note = stateNote,
                )
            }
        }
        val p = ordered.first()
        return Candidate(
            name, Sources.CONTAINER, nas.id, scheme = if (known?.https == true && p == known.port) "https" else "http",
            port = p, path = path, containerId = c.id, containerType = c.type,
            note = if (c.running) "$stateNote · not answering" else stateNote,
            preselect = c.running,
        )
    }

    /** Does host:port serve a web page, and over http or https? Anonymous request; any certificate accepted. */
    fun probe(host: String, port: Int): Probe? {
        val h = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        val http = runCatching {
            Http.request("http://$h:$port/", trust = Trust.ANY, connectTimeoutMs = 1_500, readTimeoutMs = 3_000, maxBytes = 300_000)
        }.getOrNull()
        if (http != null) {
            val wantsTls = http.code == 400 && (http.body.contains("HTTPS", true) || http.body.contains("SSL", true))
            if (!wantsTls) return Probe("http", Parse.title(http.body))
        }
        val https = runCatching {
            Http.request("https://$h:$port/", trust = Trust.ANY, connectTimeoutMs = 1_500, readTimeoutMs = 3_000, maxBytes = 300_000)
        }.getOrNull() ?: return null
        return Probe("https", Parse.title(https.body))
    }

    /** Tries the usual web app ports on the NAS. */
    suspend fun scan(nas: NasServer, host: String, onProgress: (Int) -> Unit): List<Candidate> = withContext(Dispatchers.IO) {
        val ports = KnownApps.scanPorts.filter { it != nas.port }
        val done = AtomicInteger()
        val gate = Semaphore(16)
        ports.map { port ->
            async {
                gate.withPermit {
                    val found = if (Http.portOpen(host, port, 800)) probe(host, port) else null
                    onProgress(done.incrementAndGet() * 100 / ports.size)
                    found?.let { p ->
                        val known = KnownApps.forPort(port)
                        Candidate(
                            name = cleanTitle(p.title) ?: known?.name ?: "Port $port",
                            source = Sources.SCAN, nasId = nas.id, scheme = p.scheme, port = port,
                            path = known?.path ?: "/", note = "Found on port $port",
                        )
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    /** "Sonarr | Series" → "Sonarr"; QTS login pages are named after the NAS, so they're skipped. */
    private fun cleanTitle(title: String?): String? {
        val t = title?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val first = t.split(" | ", " - ", " – ", " · ").first().trim()
        return first.takeIf { it.length in 2..40 } ?: t.take(40)
    }

    fun markExisting(list: List<Candidate>, apps: List<AppEntry>): List<Candidate> =
        list.distinctBy { it.key }.map { c ->
            if (apps.any { c.matches(it) }) c.copy(alreadyAdded = true, preselect = false) else c
        }
}
