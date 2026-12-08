package app.calm.nashub.data

/** A well-known web app: friendly name, its usual port inside the container, and the page to open. */
data class KnownApp(val key: String, val name: String, val port: Int, val path: String = "/", val https: Boolean = false)

object KnownApps {
    /** Matched against the container image (e.g. "lscr.io/linuxserver/sonarr:latest"). Order matters: first match wins. */
    val images = listOf(
        KnownApp("jellyseerr", "Jellyseerr", 5055),
        KnownApp("overseerr", "Overseerr", 5055),
        KnownApp("seerr", "Seerr", 5055),
        KnownApp("jellyfin", "Jellyfin", 8096),
        KnownApp("emby", "Emby", 8096),
        KnownApp("plex", "Plex", 32400, "/web/"),
        KnownApp("sonarr", "Sonarr", 8989),
        KnownApp("radarr", "Radarr", 7878),
        KnownApp("lidarr", "Lidarr", 8686),
        KnownApp("readarr", "Readarr", 8787),
        KnownApp("prowlarr", "Prowlarr", 9696),
        KnownApp("bazarr", "Bazarr", 6767),
        KnownApp("sabnzbd", "SABnzbd", 8080),
        KnownApp("nzbget", "NZBGet", 6789),
        KnownApp("qbittorrent", "qBittorrent", 8080),
        KnownApp("transmission", "Transmission", 9091),
        KnownApp("tautulli", "Tautulli", 8181),
        KnownApp("handbrake", "HandBrake", 5800),
        KnownApp("portainer", "Portainer", 9443, https = true),
        KnownApp("homeassistant", "Home Assistant", 8123),
        KnownApp("home-assistant", "Home Assistant", 8123),
        KnownApp("immich", "Immich", 2283),
        KnownApp("photoprism", "PhotoPrism", 2342),
        KnownApp("nextcloud", "Nextcloud", 80),
        KnownApp("syncthing", "Syncthing", 8384),
        KnownApp("uptime-kuma", "Uptime Kuma", 3001),
        KnownApp("vaultwarden", "Vaultwarden", 80),
        KnownApp("pihole", "Pi-hole", 80, "/admin/"),
        KnownApp("adguardhome", "AdGuard Home", 3000),
        KnownApp("filebrowser", "File Browser", 80),
        KnownApp("code-server", "code-server", 8443),
        KnownApp("homarr", "Homarr", 7575),
        KnownApp("heimdall", "Heimdall", 80),
        KnownApp("dozzle", "Dozzle", 8080),
        KnownApp("navidrome", "Navidrome", 4533),
        KnownApp("audiobookshelf", "Audiobookshelf", 13378),
        KnownApp("paperless", "Paperless", 8000),
        KnownApp("grafana", "Grafana", 3000),
        KnownApp("node-red", "Node-RED", 1880),
        KnownApp("jackett", "Jackett", 9117),
        KnownApp("kavita", "Kavita", 5000),
        KnownApp("komga", "Komga", 25600),
        KnownApp("mealie", "Mealie", 9000),
    )

    /** Background services without a web page; never offered as apps. */
    private val noWebUi = listOf("flaresolverr", "watchtower", "postgres", "mariadb", "mysql", "redis", "valkey", "mongo", "unpackerr", "recyclarr")

    fun forImage(image: String): KnownApp? {
        val i = image.lowercase().substringAfterLast('/').substringBefore(':').ifBlank { image.lowercase() }
        return images.firstOrNull { i.contains(it.key) } ?: images.firstOrNull { image.lowercase().contains(it.key) }
    }

    fun isBackgroundService(image: String, name: String): Boolean {
        val s = (image + " " + name).lowercase()
        return noWebUi.any { s.contains(it) }
    }

    /** By port, for naming things found by the port scan when the page has no title. */
    fun forPort(port: Int): KnownApp? = images.firstOrNull { it.port == port && it.port != 80 && it.port != 8080 && it.port != 3000 }

    /**
     * App Center apps with a known web page, used when QTS doesn't report one.
     * port = null means the NAS's own QTS port.
     */
    data class Qpkg(
        val name: String,
        val path: String,
        val port: Int? = null,
        val https: Boolean = false,
        /** Other places the page may be; the first one that answers on the NAS is used. */
        val tryAlso: List<Qpkg> = emptyList(),
    )

    val qpkgs = mapOf(
        "container-station" to Qpkg("Container Station", "/container-station/"),
        "QuMagie" to Qpkg("QuMagie", "/qumagie/"),
        "photostation" to Qpkg("Photo Station", "/photo/"),
        "MusicStation" to Qpkg("Music Station", "/musicstation/"),
        "VideoStationPro" to Qpkg("Video Station", "/video/"),
        "DownloadStation" to Qpkg("Download Station", "/downloadstation/"),
        "NotesStation3" to Qpkg("Notes Station 3", "/ns/"),
        "Qsirch" to Qpkg("Qsirch", "/qsirch/"),
        "netmgr" to Qpkg("Network & Virtual Switch", "/apps/netmgr/"),
        "helpdesk" to Qpkg("Helpdesk", "/apps/qdesk/"),
        "PlexMediaServer" to Qpkg("Plex", "/web/", 32400),
        // MCP Assistant: QNAP documents only its default ports (8442 http / 8443 https), so a few places are tried.
        "qmcp" to Qpkg(
            "MCP Assistant", "/qmcp/",
            tryAlso = listOf(Qpkg("", "/apps/qmcp/"), Qpkg("", "/", 8442), Qpkg("", "/", 8443, https = true)),
        ),
    )

    /** Ports tried by "Scan for web apps". */
    val scanPorts: List<Int> = (
        listOf(80, 443, 81, 1880, 8442, 2283, 2342, 3000, 3001, 4533, 5000, 5001, 5055, 5076, 5080, 5800, 6767, 6789,
            7474, 7575, 7878, 8000, 8001, 8008, 8080, 8081, 8082, 8083, 8084, 8085, 8086, 8087, 8088, 8089, 8090,
            8091, 8092, 8093, 8094, 8095, 8096, 8097, 8112, 8123, 8181, 8200, 8384, 8443, 8686, 8787, 8888, 8920,
            8989, 9000, 9001, 9090, 9091, 9117, 9191, 9443, 9696, 10080, 10443, 13378, 25600, 32400) +
            images.map { it.port }
        ).distinct().sorted()
}
