package app.calm.nashub.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString().substring(0, 8)

/** A QNAP NAS. Apps on it are stored by port and path, so they follow the NAS between its local and remote address. */
data class NasServer(
    val id: String = newId(),
    val name: String,
    /** Address on the home/office network, e.g. 10.20.30.40 */
    val lanHost: String,
    /** Optional second address used when the local one doesn't answer (ZeroTier, VPN, DDNS). Same ports. */
    val remoteHost: String = "",
    /** QTS system port (Control Panel → General Settings). */
    val port: Int = 8080,
    val https: Boolean = false,
    val username: String = "",
) {
    val scheme get() = if (https) "https" else "http"

    fun toJson() = JSONObject()
        .put("id", id).put("name", name).put("lanHost", lanHost).put("remoteHost", remoteHost)
        .put("port", port).put("https", https).put("username", username)

    companion object {
        fun fromJson(o: JSONObject) = NasServer(
            id = o.optString("id").ifBlank { newId() },
            name = o.optString("name"),
            lanHost = o.optString("lanHost"),
            remoteHost = o.optString("remoteHost"),
            port = o.optInt("port", 8080),
            https = o.optBoolean("https", false),
            username = o.optString("username"),
        )
    }
}

object Sources {
    const val MANUAL = "manual"
    const val QTS = "qts"          // built into QTS (desktop, File Station)
    const val QPKG = "qpkg"        // App Center app
    const val CONTAINER = "container"
    const val SCAN = "scan"
}

/**
 * One app tile. Either relative to a NAS ([url] blank: scheme + port + path, the host comes from the NAS,
 * so it follows the NAS between its local and remote address) or a fixed address ([url] set, e.g. a container
 * with its own IP, or something outside the NAS). [nasId] also groups the tile and enables container controls.
 */
data class AppEntry(
    val id: String = newId(),
    val name: String,
    val nasId: String? = null,
    val scheme: String = "http",
    /** null = the NAS's own QTS port. */
    val port: Int? = null,
    val path: String = "/",
    val url: String = "",
    val source: String = Sources.MANUAL,
    val containerId: String = "",
    val containerType: String = "docker",
    val qpkg: String = "",
    val favorite: Boolean = false,
    val desktopMode: Boolean = false,
    val textZoom: Int = 100,
    val openCount: Int = 0,
    val lastOpened: Long = 0,
    /** File name under files/icons, with a version suffix so a refreshed icon reloads. */
    val iconFile: String = "",
    val order: Int = 0,
) {
    val isContainer get() = containerId.isNotBlank()

    fun toJson() = JSONObject()
        .put("id", id).put("name", name).put("nasId", nasId ?: JSONObject.NULL)
        .put("scheme", scheme).put("port", port ?: JSONObject.NULL).put("path", path).put("url", url)
        .put("source", source).put("containerId", containerId).put("containerType", containerType)
        .put("qpkg", qpkg).put("favorite", favorite).put("desktopMode", desktopMode).put("textZoom", textZoom)
        .put("openCount", openCount).put("lastOpened", lastOpened).put("iconFile", iconFile).put("order", order)

    companion object {
        fun fromJson(o: JSONObject) = AppEntry(
            id = o.optString("id").ifBlank { newId() },
            name = o.optString("name"),
            nasId = if (o.isNull("nasId")) null else o.optString("nasId").ifBlank { null },
            scheme = o.optString("scheme", "http").ifBlank { "http" },
            port = if (o.isNull("port") || !o.has("port")) null else o.optInt("port"),
            path = o.optString("path", "/").ifBlank { "/" },
            url = o.optString("url"),
            source = o.optString("source", Sources.MANUAL),
            containerId = o.optString("containerId"),
            containerType = o.optString("containerType", "docker"),
            qpkg = o.optString("qpkg"),
            favorite = o.optBoolean("favorite"),
            desktopMode = o.optBoolean("desktopMode"),
            textZoom = o.optInt("textZoom", 100),
            openCount = o.optInt("openCount"),
            lastOpened = o.optLong("lastOpened"),
            iconFile = o.optString("iconFile"),
            order = o.optInt("order"),
        )
    }
}

data class Settings(
    /** system | light | dark */
    val theme: String = "system",
    val dynamicColor: Boolean = false,
    val appLock: Boolean = false,
    /** Apps kept open in the background; the least recently used one closes beyond this. */
    val maxTabs: Int = 6,
    val statusChecks: Boolean = true,
    /** manual | name | used */
    val sort: String = "manual",
    /** normal | large */
    val tileSize: String = "normal",
) {
    fun toJson() = JSONObject()
        .put("theme", theme).put("dynamicColor", dynamicColor).put("appLock", appLock).put("maxTabs", maxTabs)
        .put("statusChecks", statusChecks).put("sort", sort).put("tileSize", tileSize)

    companion object {
        fun fromJson(o: JSONObject?) = if (o == null) Settings() else Settings(
            theme = o.optString("theme", "system"),
            dynamicColor = o.optBoolean("dynamicColor", false),
            appLock = o.optBoolean("appLock", false),
            maxTabs = o.optInt("maxTabs", 6).coerceIn(1, 12),
            statusChecks = o.optBoolean("statusChecks", true),
            sort = o.optString("sort", "manual"),
            tileSize = o.optString("tileSize", "normal"),
        )
    }
}

data class AppState(
    val servers: List<NasServer> = emptyList(),
    val apps: List<AppEntry> = emptyList(),
    val settings: Settings = Settings(),
) {
    fun server(id: String?) = servers.firstOrNull { it.id == id }

    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("servers", JSONArray().apply { servers.forEach { put(it.toJson()) } })
        .put("apps", JSONArray().apply { apps.forEach { put(it.toJson()) } })
        .put("settings", settings.toJson())

    companion object {
        fun fromJson(o: JSONObject): AppState {
            val servers = o.optJSONArray("servers")?.let { a -> (0 until a.length()).map { NasServer.fromJson(a.getJSONObject(it)) } }
            val apps = o.optJSONArray("apps")?.let { a -> (0 until a.length()).map { AppEntry.fromJson(a.getJSONObject(it)) } }
            return AppState(servers.orEmpty(), apps.orEmpty(), Settings.fromJson(o.optJSONObject("settings")))
        }
    }
}

/** Where a NAS currently answers. */
enum class Reach { CHECKING, LOCAL, REMOTE, OFFLINE }

data class NasStatus(
    val reach: Reach = Reach.CHECKING,
    val host: String = "",
    val cpuPercent: Int? = null,
    val ramPercent: Int? = null,
)

enum class Health { UNKNOWN, UP, DOWN }

/** Builds the address of an app. [host] is where its NAS answers right now. */
fun AppEntry.urlFor(nas: NasServer?, host: String?): String {
    if (url.isNotBlank() || nasId == null || nas == null) return url
    val h = host?.takeIf { it.isNotBlank() } ?: nas.lanHost
    val sch = if (port == null) nas.scheme else scheme
    val p = port ?: nas.port
    val defaultPort = (sch == "http" && p == 80) || (sch == "https" && p == 443)
    val hostPart = if (h.contains(':') && !h.startsWith("[")) "[$h]" else h
    val pth = if (path.startsWith("/")) path else "/$path"
    return "$sch://$hostPart${if (defaultPort) "" else ":$p"}$pth"
}
