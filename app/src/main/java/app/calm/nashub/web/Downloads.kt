package app.calm.nashub.web

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import app.calm.nashub.data.Http
import app.calm.nashub.data.untrustedCertificate

/** Saves files that NAS pages offer for download into Downloads/NAS Hub, with the page's cookies. */
object Downloads {
    const val FOLDER = "NAS Hub"

    /** Android 8 and 9 need the storage permission first; the caller asks for it. */
    fun needsPermission() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    fun start(context: Context, url: String, userAgent: String, contentDisposition: String?, mimeType: String?) {
        val app = context.applicationContext
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            toast(app, "This page builds its download in the browser itself, which NAS Hub can't save. Use Open in browser.")
            return
        }
        val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val cookies = CookieManager.getInstance().getCookie(url)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            legacy(app, url, userAgent, cookies, name, mimeType)
            return
        }
        toast(app, "Downloading $name…")
        Thread {
            val headers = buildMap {
                put("User-Agent", userAgent)
                if (!cookies.isNullOrBlank()) put("Cookie", cookies)
            }
            val result = runCatching { saveToDownloads(app, url, headers, name, mimeType) }
            result.onSuccess { toast(app, "Saved to Downloads/$FOLDER: $name") }
            result.onFailure { e ->
                val msg = if (e.untrustedCertificate() != null) "the site's certificate isn't trusted" else (e.message ?: "error")
                toast(app, "Download failed: $msg")
            }
        }.start()
    }

    private fun saveToDownloads(context: Context, url: String, headers: Map<String, String>, name: String, mimeType: String?) {
        val conn = Http.openDownload(url, headers)
        try {
            val type = mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: conn.contentType?.substringBefore(';')?.trim()
                ?: "application/octet-stream"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, type)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val item: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Android refused to create the file")
            try {
                resolver.openOutputStream(item)!!.use { out -> conn.inputStream.use { it.copyTo(out, 64 * 1024) } }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(item, values, null, null)
            } catch (e: Exception) {
                resolver.delete(item, null, null)
                throw e
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun legacy(context: Context, url: String, userAgent: String, cookies: String?, name: String, mimeType: String?) {
        runCatching {
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                addRequestHeader("User-Agent", userAgent)
                if (!cookies.isNullOrBlank()) addRequestHeader("Cookie", cookies)
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$FOLDER/$name")
            }
            context.getSystemService(DownloadManager::class.java).enqueue(req)
            toast(context, "Downloading $name…")
        }.onFailure { toast(context, "Download failed: ${it.message}") }
    }

    private fun toast(context: Context, msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
    }
}
