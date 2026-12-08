package app.calm.nashub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseTest {
    @Test
    fun loginXml() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <QDocRoot version="1.0"><doQuick><![CDATA[]]></doQuick><is_booting><![CDATA[0]]></is_booting>
            <authPassed><![CDATA[1]]></authPassed><authSid><![CDATA[abc123xy]]></authSid>
            <qtoken><![CDATA[tok-1]]></qtoken><need_2sv><![CDATA[0]]></need_2sv></QDocRoot>"""
        assertEquals("1", Parse.xmlValue(xml, "authPassed"))
        assertEquals("abc123xy", Parse.xmlValue(xml, "authSid"))
        assertEquals("tok-1", Parse.xmlValue(xml, "qtoken"))
        assertEquals("0", Parse.xmlValue(xml, "need_2sv"))
        assertNull(Parse.xmlValue(xml, "errorValue"))
        assertEquals("7", Parse.xmlValue("<a><errorValue>7</errorValue></a>", "errorValue"))
    }

    @Test
    fun qpkgList() {
        val xml = """<QDocRoot><func><ownContent>
            <qItem><name><![CDATA[container-station]]></name><version><![CDATA[3.0.9]]></version>
              <enable><![CDATA[TRUE]]></enable><installPath><![CDATA[/share/CACHEDEV1_DATA/.qpkg/container-station]]></installPath></qItem>
            <qItem><name><![CDATA[Syncthing]]></name><enable><![CDATA[FALSE]]></enable>
              <webUI><![CDATA[/]]></webUI><webPort><![CDATA[8384]]></webPort><displayName><![CDATA[Syncthing Server]]></displayName></qItem>
            <qItem><name>ResourceMonitor</name><enable>TRUE</enable><webUI>QTS_desktop</webUI><webPort>-1</webPort></qItem>
            </ownContent></func></QDocRoot>"""
        val list = Parse.qpkgs(xml)
        assertEquals(3, list.size)
        assertEquals("container-station", list[0].name)
        assertTrue(list[0].enabled)
        assertEquals(8384, list[1].webPort)
        assertEquals("/", list[1].webUi)
        assertEquals("Syncthing Server", list[1].displayName)
        assertEquals(false, list[1].enabled)
        assertNull(list[2].webPort)

        val nas = NasServer(id = "n1", name = "HOME", lanHost = "10.20.30.40", port = 7676)
        val cands = Discovery.fromQpkgs(nas, list)
        // ResourceMonitor only lives inside the QTS desktop and is skipped.
        assertEquals(listOf("Container Station", "Syncthing Server"), cands.map { it.name })
        assertEquals("http://10.20.30.40:7676/container-station/", cands[0].address(nas, "10.20.30.40"))
        assertEquals("http://10.20.30.40:8384/", cands[1].address(nas, "10.20.30.40"))
        assertEquals(false, cands[1].preselect)
    }

    @Test
    fun containerList() {
        val json = """[
          {"id":"a1b2","name":"jellyfin","image":"jellyfin/jellyfin:latest","type":"docker","state":"running","networkMode":"bridge","externalIP":"","tcpPort":[8096]},
          {"id":"c3d4","name":"sonarr","image":"lscr.io/linuxserver/sonarr:latest","type":"docker","state":"stopped","tcpPort":["8989:8989/tcp"]},
          {"id":"e5f6","name":"qbit","image":"linuxserver/qbittorrent","type":"docker","state":"running","tcpPort":[{"hostPort":8081,"containerPort":8080},{"host":"6881"}]},
          {"Id":"g7","Name":"/flaresolverr","Image":"flaresolverr/flaresolverr","State":"running","ports":[]}
        ]"""
        val list = Parse.containers(json)
        assertEquals(4, list.size)
        assertEquals(listOf(8096), list[0].hostPorts)
        assertEquals(listOf(8989), list[1].hostPorts)
        assertEquals(false, list[1].running)
        assertEquals(listOf(8081, 6881), list[2].hostPorts)
        assertEquals("flaresolverr", list[3].name)
        assertTrue(KnownApps.isBackgroundService(list[3].image, list[3].name))
        assertEquals("Sonarr", KnownApps.forImage(list[1].image)?.name)
        assertEquals("qBittorrent", KnownApps.forImage(list[2].image)?.name)
        assertEquals("Jellyseerr", KnownApps.forImage("fallenbagel/jellyseerr:latest")?.name)
    }

    @Test
    fun inspectPorts() {
        val json = """{"NetworkSettings":{"Ports":{"8096/tcp":[{"HostIp":"0.0.0.0","HostPort":"18096"}],"7359/udp":null}},
            "HostConfig":{"PortBindings":{"8096/tcp":[{"HostIp":"","HostPort":"18096"}]}}}"""
        assertEquals(listOf(18096), Parse.inspectHostPorts(json))
    }

    @Test
    fun resource() {
        assertEquals(12 to 50, Parse.resource("""{"cpu":12.4,"memory":{"total":8000,"used":5000,"buffers":500,"cached":500}}"""))
        assertEquals(null to null, Parse.resource("not json"))
    }

    @Test
    fun pageTitleAndIcons() {
        val html = """<html><head><title>
            Sonarr &amp; Friends</title>
            <link rel="icon" type="image/png" sizes="32x32" href="/Content/Images/Icons/favicon-32x32.png">
            <link rel="apple-touch-icon" sizes="180x180" href='/Content/Images/Icons/apple-touch-icon.png'>
            <link rel="mask-icon" href="/safari.svg">
            <link rel="stylesheet" href="/x.css"></head></html>"""
        assertEquals("Sonarr & Friends", Parse.title(html))
        val icons = Parse.iconLinks(html)
        assertEquals(2, icons.size)
        assertEquals("/Content/Images/Icons/apple-touch-icon.png", icons[0].href)
    }

    @Test
    fun urls() {
        val nas = NasServer(id = "n1", name = "HOME", lanHost = "10.20.30.40", remoteHost = "172.25.1.9", port = 7676)
        val app = AppEntry(name = "Sonarr", nasId = "n1", port = 8989)
        assertEquals("http://10.20.30.40:8989/", app.urlFor(nas, null))
        assertEquals("http://172.25.1.9:8989/", app.urlFor(nas, "172.25.1.9"))
        val qts = AppEntry(name = "File Station", nasId = "n1", path = "/filestation/")
        assertEquals("http://10.20.30.40:7676/filestation/", qts.urlFor(nas, "10.20.30.40"))
        val fixed = AppEntry(name = "X", nasId = "n1", url = "http://10.20.30.77:8123/")
        assertEquals("http://10.20.30.77:8123/", fixed.urlFor(nas, "172.25.1.9"))
        val https = AppEntry(name = "P", nasId = "n1", scheme = "https", port = 443)
        assertEquals("https://10.20.30.40/", https.urlFor(nas, null))
    }

    @Test
    fun stateRoundTrip() {
        val s = AppState(
            servers = listOf(NasServer(id = "n1", name = "HOME", lanHost = "10.20.30.40", port = 7676, username = "admin")),
            apps = listOf(AppEntry(id = "a1", name = "Jellyfin", nasId = "n1", port = 8096, favorite = true, textZoom = 120)),
            settings = Settings(theme = "dark", maxTabs = 4),
        )
        val back = AppState.fromJson(org.json.JSONObject(s.toJson().toString()))
        assertEquals(s, back)
        assertEquals("Radarr 4k", Parse.prettyName("radarr-4k"))
    }

    @Test
    fun controlPanelAndMcpAssistant() {
        val nas = NasServer(id = "n1", name = "HOME", lanHost = "10.20.30.40", port = 7676)
        val built = Discovery.builtIns(nas)
        assertEquals(listOf("QTS", "Control Panel", "File Station"), built.map { it.name })
        // An existing QTS tile must not hide the new Control Panel tile (same address, different app).
        val qtsTile = built[0].toEntry(1)
        val marked = Discovery.markExisting(built, listOf(qtsTile))
        assertEquals(listOf(true, false, false), marked.map { it.alreadyAdded })
        assertTrue(built[1].toEntry(2).desktopMode)

        val mcp = Discovery.fromQpkgs(nas, listOf(QpkgInfo("qmcp", "qmcp", true, null, null, null)))
        assertEquals("MCP Assistant", mcp.single().name)
        assertTrue(mcp.single().unconfirmed)
        // When QTS reports the page, it's used as is.
        val reported = Discovery.fromQpkgs(nas, listOf(QpkgInfo("qmcp", "MCP Assistant", true, "/", 8442, null)))
        assertEquals("http://10.20.30.40:8442/", reported.single().address(nas, null))
        assertEquals(false, reported.single().unconfirmed)
        assertTrue(8442 in KnownApps.scanPorts)
    }
}
