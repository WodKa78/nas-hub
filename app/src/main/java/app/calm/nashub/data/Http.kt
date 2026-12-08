package app.calm.nashub.data

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** The NAS answered with a certificate nobody vouches for. The user can choose to trust it (fingerprint shown). */
class UntrustedCertificateException(val host: String, val fingerprint: String) :
    CertificateException("The certificate of $host isn't trusted yet")

enum class Trust {
    /** Normal checks, plus certificates the user trusted for this host. Used whenever a password is sent. */
    PINNED,

    /** Accept any certificate. Only for anonymous reads: port scans, page titles, icons, online checks. */
    ANY,
}

class HttpResponse(
    val code: Int,
    val body: String,
    val headers: Map<String, List<String>>,
    val finalUrl: String,
) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()
    fun headerAll(name: String): List<String> = headers.entries.filter { it.key.equals(name, true) }.flatMap { it.value }
}

object Http {
    lateinit var certs: CertStore

    private val systemTrust: X509TrustManager by lazy {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private val trustAllFactory: SSLSocketFactory by lazy {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }.socketFactory
    }

    private class Seen { var fingerprint: String? = null }

    private fun pinnedFactory(host: String, seen: Seen): SSLSocketFactory {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
                systemTrust.checkClientTrusted(chain, authType)

            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
                val fp = CertStore.fingerprint(chain[0])
                seen.fingerprint = fp
                try {
                    systemTrust.checkServerTrusted(chain, authType)
                } catch (e: CertificateException) {
                    if (!certs.isTrusted(host, fp)) throw UntrustedCertificateException(host, fp)
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = systemTrust.acceptedIssuers
        }
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }.socketFactory
    }

    private fun pinnedVerifier(host: String, seen: Seen) = HostnameVerifier { h, session ->
        if (HttpsURLConnection.getDefaultHostnameVerifier().verify(h, session)) return@HostnameVerifier true
        // Self-signed QNAP certificates are issued for "QNAP NAS", not for the address used. Accept only if trusted.
        val cert = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
        val fp = cert?.let { CertStore.fingerprint(it) }
        seen.fingerprint = fp
        fp != null && certs.isTrusted(host, fp)
    }

    fun request(
        url: String,
        method: String = "GET",
        body: String? = null,
        contentType: String? = null,
        headers: Map<String, String> = emptyMap(),
        trust: Trust = Trust.PINNED,
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 15_000,
        maxBytes: Int = 4_000_000,
        followRedirects: Boolean = true,
    ): HttpResponse {
        var current = url
        var currentMethod = method
        var currentBody = body
        repeat(6) {
            val u = URL(current)
            val conn = u.openConnection() as HttpURLConnection
            val seen = Seen()
            if (conn is HttpsURLConnection) {
                if (trust == Trust.ANY) {
                    conn.sslSocketFactory = trustAllFactory
                    conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
                } else {
                    conn.sslSocketFactory = pinnedFactory(u.host, seen)
                    conn.hostnameVerifier = pinnedVerifier(u.host, seen)
                }
            }
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.requestMethod = currentMethod
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.setRequestProperty("Accept-Encoding", "identity")
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                if (currentBody != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", contentType ?: "application/x-www-form-urlencoded")
                    conn.outputStream.use { it.write(currentBody!!.toByteArray(Charsets.UTF_8)) }
                }
                val code = try {
                    conn.responseCode
                } catch (e: IOException) {
                    throw translate(e, u.host, seen)
                }
                val location = conn.getHeaderField("Location")
                if (followRedirects && code in 300..399 && location != null) {
                    current = URL(u, location).toString()
                    if (code == 303 || ((code == 301 || code == 302) && currentMethod == "POST")) {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    return@repeat
                }
                val stream: InputStream? = if (code >= 400) conn.errorStream else runCatching { conn.inputStream }.getOrNull()
                val text = stream?.use { readLimited(it, maxBytes, charsetOf(conn.contentType)) } ?: ""
                // The status line comes back under a null key; drop it.
                val headers = conn.headerFields.entries.mapNotNull { e -> (e.key as String?)?.let { k -> k to e.value } }.toMap()
                return HttpResponse(code, text, headers, current)
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    /** Raw bytes (icons). Anonymous, any certificate. */
    fun bytes(url: String, maxBytes: Int = 1_500_000, timeoutMs: Int = 8_000): ByteArray? {
        var current = url
        repeat(5) {
            val u = URL(current)
            val conn = u.openConnection() as HttpURLConnection
            if (conn is HttpsURLConnection) {
                conn.sslSocketFactory = trustAllFactory
                conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
            }
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.setRequestProperty("User-Agent", USER_AGENT)
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                if (code in 300..399 && location != null) {
                    current = URL(u, location).toString()
                    return@repeat
                }
                if (code != 200) return null
                return conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > maxBytes) return null
                    }
                    out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    /**
     * Opens a download: follows redirects, sends [headers] (cookies of the web page), checks certificates like the
     * pages do (system trust or a certificate the user trusted). Returns a connection with a 200 answer; the caller
     * reads and disconnects it.
     */
    fun openDownload(url: String, headers: Map<String, String>): HttpURLConnection {
        var current = url
        repeat(6) {
            val u = URL(current)
            val conn = u.openConnection() as HttpURLConnection
            val seen = Seen()
            if (conn is HttpsURLConnection) {
                conn.sslSocketFactory = pinnedFactory(u.host, seen)
                conn.hostnameVerifier = pinnedVerifier(u.host, seen)
            }
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                conn.disconnect()
                throw translate(e, u.host, seen)
            }
            val location = conn.getHeaderField("Location")
            if (code in 300..399 && location != null) {
                conn.disconnect()
                current = URL(u, location).toString()
                return@repeat
            }
            if (code != 200) {
                conn.disconnect()
                throw IOException("The server answered $code")
            }
            return conn
        }
        throw IOException("Too many redirects")
    }

    /** True if something accepts connections on host:port. */
    fun portOpen(host: String, port: Int, timeoutMs: Int = 1_200): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs); true }
    }.getOrDefault(false)

    private fun translate(e: IOException, host: String, seen: Seen): IOException {
        var c: Throwable? = e
        while (c != null) {
            if (c is UntrustedCertificateException) return IOException(c.message, c)
            c = c.cause
        }
        // Hostname check failed (common for QNAP's own certificate): treat as untrusted, so the user can decide.
        val fp = seen.fingerprint
        if (fp != null && (e is javax.net.ssl.SSLPeerUnverifiedException || e.message?.contains("not verified", true) == true)) {
            return IOException("The certificate of $host isn't trusted yet", UntrustedCertificateException(host, fp))
        }
        return e
    }

    private fun charsetOf(contentType: String?) = runCatching {
        contentType?.substringAfter("charset=", "")?.substringBefore(';')?.trim()?.trim('"')
            ?.takeIf { it.isNotEmpty() }?.let { charset(it) }
    }.getOrNull() ?: Charsets.UTF_8

    private fun readLimited(input: InputStream, max: Int, cs: java.nio.charset.Charset): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return String(out.toByteArray(), cs)
    }

    const val USER_AGENT = "NasHub/1.0 (Android)"
}

/** The untrusted-certificate case hidden anywhere in an exception's causes, if any. */
fun Throwable.untrustedCertificate(): UntrustedCertificateException? {
    var c: Throwable? = this
    while (c != null) {
        if (c is UntrustedCertificateException) return c
        c = c.cause
    }
    return null
}
