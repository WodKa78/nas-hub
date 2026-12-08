package app.calm.nashub.data

import org.json.JSONArray
import org.json.JSONObject

data class QpkgInfo(
    val name: String,
    val displayName: String,
    val enabled: Boolean,
    val webUi: String?,
    val webPort: Int?,
    val sslPort: Int?,
)

data class ContainerInfo(
    val id: String,
    val name: String,
    val image: String,
    val type: String,
    val state: String,
    val networkMode: String,
    val externalIp: String,
    val hostPorts: List<Int>,
) {
    val running get() = state.equals("running", true)
}

data class LinkIcon(val href: String, val score: Int)

/** Parsers for QTS (XML), Container Station (JSON) and web pages. No Android code, so they're unit-tested. */
object Parse {
    private val CDATA_VALUE = "\\s*(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*"

    fun xmlValue(xml: String, tag: String): String? =
        Regex("<$tag>$CDATA_VALUE</$tag>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.trim()

    /** Child elements of an XML block as a map with lower-case names. */
    fun xmlFields(block: String): Map<String, String> =
        Regex("<([A-Za-z_][\\w.-]*)>$CDATA_VALUE</\\1>", RegexOption.DOT_MATCHES_ALL)
            .findAll(block)
            .associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }

    /** QTS App Center list (appRequest.cgi?subfunc=qpkg). Extra fields such as the web page are used when present. */
    fun qpkgs(xml: String): List<QpkgInfo> =
        Regex("<qItem>(.*?)</qItem>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { m ->
            val f = xmlFields(m.groupValues[1])
            val name = f["name"] ?: f["qpkg_name"] ?: f["qname"] ?: return@mapNotNull null
            fun first(vararg keys: String) = keys.firstNotNullOfOrNull { k -> f[k]?.takeIf { it.isNotBlank() } }
            QpkgInfo(
                name = name,
                displayName = first("displayname", "display_name", "dispname") ?: name,
                enabled = first("enable", "enabled", "status")?.let { it.equals("TRUE", true) || it == "1" || it.equals("complete", true) } ?: true,
                webUi = first("webui", "web_ui", "webuipath"),
                webPort = first("webport", "web_port")?.toIntOrNull()?.takeIf { it > 0 },
                sslPort = first("websslport", "web_ssl_port", "sslport")?.toIntOrNull()?.takeIf { it > 0 },
            )
        }.toList()

    /** Container Station's container list. Older and newer versions differ a little, so this is lenient. */
    fun containers(json: String): List<ContainerInfo> {
        val trimmed = json.trim()
        val arr: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> JSONObject(trimmed).let { o ->
                o.optJSONArray("containers") ?: o.optJSONArray("data") ?: o.optJSONArray("result") ?: JSONArray()
            }
            else -> JSONArray()
        }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifBlank { o.optString("Id") }
            val name = o.optString("name").ifBlank { o.optString("Name") }.trimStart('/')
            if (id.isBlank() && name.isBlank()) return@mapNotNull null
            ContainerInfo(
                id = id.ifBlank { name },
                name = name.ifBlank { id.take(12) },
                image = o.optString("image").ifBlank { o.optString("Image") },
                type = o.optString("type", "docker").ifBlank { "docker" },
                state = o.optString("state").ifBlank { o.optString("State") }.ifBlank { o.optString("status") },
                networkMode = o.optString("networkMode").ifBlank { o.optString("network_mode") },
                externalIp = o.optString("externalIP").ifBlank { o.optString("external_ip") },
                hostPorts = hostPorts(o),
            )
        }
    }

    fun hostPorts(o: JSONObject): List<Int> {
        val out = mutableListOf<Int>()
        for (key in listOf("tcpPort", "tcp_port", "ports", "Ports", "port")) {
            val v = o.opt(key) ?: continue
            when (v) {
                is JSONArray -> for (i in 0 until v.length()) portOf(v.opt(i))?.let(out::add)
                else -> portOf(v)?.let(out::add)
            }
        }
        return out.filter { it in 1..65535 }.distinct()
    }

    private fun portOf(v: Any?): Int? = when (v) {
        is Number -> v.toInt()
        is String -> Regex("\\d{1,5}").find(v)?.value?.toIntOrNull()
        is JSONObject -> listOf("hostPort", "HostPort", "host", "public", "PublicPort", "publicPort", "host_port", "port")
            .firstNotNullOfOrNull { k -> v.opt(k)?.let { portOf(it) } }
        else -> null
    }

    /** All "HostPort" values anywhere in a docker inspect result. */
    fun inspectHostPorts(json: String): List<Int> {
        val out = mutableListOf<Int>()
        fun walk(v: Any?) {
            when (v) {
                is JSONObject -> v.keys().forEach { k ->
                    val child = v.opt(k)
                    if (k.equals("HostPort", true)) portOf(child)?.let(out::add) else walk(child)
                }
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
            }
        }
        runCatching { walk(if (json.trim().startsWith("[")) JSONArray(json) else JSONObject(json)) }
        return out.filter { it in 1..65535 }.distinct()
    }

    /** Container Station system/resource → CPU % and memory %. */
    fun resource(json: String): Pair<Int?, Int?> = runCatching {
        val o = JSONObject(json)
        val cpuAny = o.opt("cpu")
        val cpu = when (cpuAny) {
            is Number -> cpuAny.toDouble()
            is JSONObject -> listOf("usage", "total", "used").firstNotNullOfOrNull { k -> cpuAny.opt(k) as? Number }?.toDouble()
            is String -> cpuAny.trimEnd('%').toDoubleOrNull()
            else -> null
        }
        val mem = o.optJSONObject("memory")
        val ram = mem?.let {
            val total = it.optDouble("total", 0.0)
            val used = it.optDouble("used", 0.0)
            val cache = it.optDouble("buffers", 0.0) + it.optDouble("cached", 0.0)
            if (total <= 0) null else {
                val real = if (used - cache > 0) used - cache else used
                (real * 100 / total)
            }
        }
        cpu?.takeIf { !it.isNaN() }?.toInt()?.coerceIn(0, 100) to ram?.toInt()?.coerceIn(0, 100)
    }.getOrDefault(null to null)

    fun title(html: String): String? =
        Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(html)?.groupValues?.get(1)?.let { decodeEntities(it).replace(Regex("\\s+"), " ").trim() }
            ?.takeIf { it.isNotBlank() }

    fun decodeEntities(s: String) = s
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&nbsp;", " ")

    /** Icon links in a page, best first (apple-touch-icon, then the largest declared size). SVGs are skipped. */
    fun iconLinks(html: String): List<LinkIcon> {
        val attr = Regex("([\\w-]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
        return Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { tag ->
            val attrs = attr.findAll(tag.value).associate { m ->
                m.groupValues[1].lowercase() to (m.groupValues[3].ifEmpty { m.groupValues[4] }.ifEmpty { m.groupValues[5] })
            }
            val rel = attrs["rel"]?.lowercase() ?: return@mapNotNull null
            if (!rel.contains("icon")) return@mapNotNull null
            val href = attrs["href"]?.let(::decodeEntities)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (href.substringBefore('?').endsWith(".svg", true) || attrs["type"]?.contains("svg") == true) return@mapNotNull null
            if (rel.contains("mask-icon")) return@mapNotNull null
            val size = attrs["sizes"]?.let { Regex("(\\d+)x\\d+").findAll(it).mapNotNull { s -> s.groupValues[1].toIntOrNull() }.maxOrNull() } ?: 0
            val score = (if (rel.contains("apple-touch-icon")) 1000 else 0) + size.coerceAtMost(512) + 1
            LinkIcon(href, score)
        }.sortedByDescending { it.score }.toList()
    }

    /** "radarr-4k" → "Radarr 4k" */
    fun prettyName(raw: String): String =
        raw.trim('/').replace(Regex("[-_.]+"), " ").trim().split(' ')
            .joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercaseChar() } }
            .ifBlank { raw }
}
