package app.calm.nashub.data

import android.content.Context
import android.graphics.BitmapFactory
import java.io.File
import java.net.URL

/** Finds and stores each app's own icon (from its web page), so tiles look like the real apps. */
class Icons(context: Context) {
    val dir = File(context.filesDir, "icons").apply { mkdirs() }

    fun file(app: AppEntry): File? = app.iconFile.takeIf { it.isNotBlank() }?.let { File(dir, it) }?.takeIf { it.exists() }

    fun delete(app: AppEntry) {
        File(dir, "${app.id}.img").delete()
    }

    /** Returns the stored file name, or null if nothing usable was found. Blocking: call on Dispatchers.IO. */
    fun fetch(app: AppEntry, pageUrl: String, qtsBase: String?): String? {
        val tries = mutableListOf<String>()
        // App Center apps: QTS serves their icons itself.
        if (qtsBase != null && app.qpkg.isNotBlank() && !app.qpkg.startsWith("qts-")) {
            tries += "$qtsBase/RSS/images/${app.qpkg}_80.gif"
            tries += "$qtsBase/RSS/images/${app.qpkg}.gif"
        }
        val page = runCatching {
            Http.request(pageUrl, trust = Trust.ANY, connectTimeoutMs = 4_000, readTimeoutMs = 6_000, maxBytes = 600_000)
        }.getOrNull()
        val base = runCatching { URL(page?.finalUrl ?: pageUrl) }.getOrNull() ?: return null
        if (page != null) {
            Parse.iconLinks(page.body).forEach { link -> runCatching { tries += URL(base, link.href).toString() } }
        }
        val origin = "${base.protocol}://${base.authority}"
        tries += "$origin/apple-touch-icon.png"
        tries += "$origin/favicon.ico"
        tries += "$origin/favicon.png"

        var fallback: ByteArray? = null
        for (u in tries.distinct()) {
            val bytes = runCatching { Http.bytes(u) }.getOrNull() ?: continue
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth <= 0) continue
            if (opts.outWidth >= 48) return save(app, bytes)
            if (fallback == null) fallback = bytes
        }
        return fallback?.let { save(app, it) }
    }

    private fun save(app: AppEntry, bytes: ByteArray): String {
        val name = "${app.id}.img"
        File(dir, name).writeBytes(bytes)
        return name
    }
}
