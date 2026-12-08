package app.calm.nashub.data

import android.util.Base64
import java.io.IOException
import java.net.URLEncoder

sealed interface LoginResult {
    data class Ok(val sid: String, val qtoken: String?) : LoginResult
    data object NeedCode : LoginResult
    data class Failed(val message: String) : LoginResult
}

class QnapException(message: String) : IOException(message)

/** QTS and Container Station web APIs, the same ones the QTS web interface uses. Blocking calls: run on Dispatchers.IO. */
object Qnap {
    fun base(nas: NasServer, host: String): String {
        val h = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return "${nas.scheme}://$h:${nas.port}"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /**
     * Signs in to QTS. With [qtoken] (from an earlier "remember me" login) no password or 2-step code is needed.
     * [code] is the 6-digit code from the authenticator app when 2-step verification is on.
     */
    fun login(base: String, user: String, password: String?, qtoken: String? = null, code: String? = null): LoginResult {
        val params = buildString {
            append("user=").append(enc(user))
            if (qtoken != null) append("&qtoken=").append(enc(qtoken))
            if (password != null) {
                // QTS expects the password base64-encoded ("ezEncode").
                val b64 = Base64.encodeToString(password.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                append("&pwd=").append(enc(b64))
            }
            if (!code.isNullOrBlank()) append("&security_code=").append(enc(code.trim()))
            append("&remme=1&service=1&serviceKey=1")
        }
        val url = "$base/cgi-bin/authLogin.cgi"
        var res = Http.request(url, method = "POST", body = params)
        if (!res.body.contains("authPassed")) {
            // Some firmware only answers GET.
            res = Http.request("$url?$params")
        }
        if (res.code != 200) return LoginResult.Failed("QTS answered ${res.code}")
        val xml = res.body
        val passed = Parse.xmlValue(xml, "authPassed")
        val sid = Parse.xmlValue(xml, "authSid").orEmpty()
        if (passed == "1" && sid.isNotBlank()) {
            return LoginResult.Ok(sid, Parse.xmlValue(xml, "qtoken")?.takeIf { it.isNotBlank() })
        }
        if (Parse.xmlValue(xml, "need_2sv") == "1") {
            return if (code.isNullOrBlank()) LoginResult.NeedCode else LoginResult.Failed("The verification code wasn't accepted.")
        }
        if (!xml.contains("authPassed")) return LoginResult.Failed("This doesn't look like a QNAP (no QTS login found at $base).")
        val err = Parse.xmlValue(xml, "errorValue")
        return LoginResult.Failed(
            when (err) {
                "-1" -> "Wrong user name or password."
                "-2" -> "This account is disabled."
                "-3" -> "Too many attempts; QTS blocked this device for a while."
                null, "" -> if (qtoken != null && password == null) "The saved login expired." else "Sign-in failed."
                else -> "Sign-in failed (QTS error $err)."
            }
        )
    }

    fun logout(base: String, sid: String) {
        runCatching { Http.request("$base/cgi-bin/authLogin.cgi?logout=1&sid=${enc(sid)}", connectTimeoutMs = 3000, readTimeoutMs = 3000) }
    }

    /** Apps installed from the App Center. */
    fun qpkgs(base: String, sid: String): List<QpkgInfo> {
        val res = Http.request("$base/cgi-bin/application/appRequest.cgi?action=reload&subfunc=qpkg&sid=${enc(sid)}")
        if (res.code != 200) throw QnapException("App list: QTS answered ${res.code}")
        return Parse.qpkgs(res.body)
    }

    // ---- Container Station ----

    private fun cs(base: String) = "$base/container-station/api/v1"

    /**
     * Signs in to Container Station with the QTS session (works with 2-step verification). If that's refused and a
     * password is known, tries the user name and password instead. Returns the cookie header.
     */
    fun containerLogin(base: String, sid: String, user: String = "", password: String? = null): String {
        var res = Http.request("${cs(base)}/login", method = "POST", body = """{"sid":"$sid"}""", contentType = "application/json")
        if (res.code in 400..403 && password != null && user.isNotBlank()) {
            val body = org.json.JSONObject().put("username", user).put("password", password).toString()
            res = Http.request("${cs(base)}/login", method = "POST", body = body, contentType = "application/json")
        }
        when (res.code) {
            in 200..299 -> Unit
            401, 403 -> throw QnapException("Container Station needs an administrator account.")
            404 -> throw QnapException("Container Station isn't installed.")
            else -> throw QnapException("Container Station answered ${res.code}")
        }
        return res.headerAll("Set-Cookie").map { it.substringBefore(';').trim() }.filter { it.contains('=') }.joinToString("; ")
    }

    private fun csGet(base: String, cookie: String, path: String): String {
        val res = Http.request("${cs(base)}$path", headers = mapOf("Cookie" to cookie))
        if (res.code == 401 || res.code == 403) throw QnapException("Container Station session expired")
        if (res.code !in 200..299) throw QnapException("Container Station answered ${res.code}")
        return res.body
    }

    fun containers(base: String, cookie: String): List<ContainerInfo> = Parse.containers(csGet(base, cookie, "/container"))

    fun inspectPorts(base: String, cookie: String, type: String, id: String): List<Int> =
        runCatching { Parse.inspectHostPorts(csGet(base, cookie, "/container/$type/$id")) }.getOrDefault(emptyList())

    /** start | stop | restart */
    fun containerAction(base: String, cookie: String, type: String, id: String, action: String) {
        val res = Http.request(
            "${cs(base)}/container/$type/$id/$action",
            method = "PUT", body = "", contentType = "application/json",
            headers = mapOf("Cookie" to cookie), readTimeoutMs = 60_000,
        )
        if (res.code !in 200..299) {
            throw QnapException(if (res.code == 401 || res.code == 403) "Not allowed (administrator account needed)." else "Container Station answered ${res.code}")
        }
    }

    /** CPU and memory use in percent. */
    fun resource(base: String, cookie: String): Pair<Int?, Int?> = Parse.resource(csGet(base, cookie, "/system/resource"))
}
