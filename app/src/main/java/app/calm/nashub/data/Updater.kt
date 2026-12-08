package app.calm.nashub.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.pm.PackageInfoCompat
import app.calm.nashub.InstallResultReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val versionCode: Long, val versionName: String, val apkUrl: String, val sizeBytes: Long)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class NeedsPermission(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateState
    data object Installing : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Results from the system installer, reported back by [InstallResultReceiver]. */
object InstallEvents {
    val failure = MutableStateFlow<String?>(null)
}

/**
 * Self-updater: reads the latest GitHub Release of this app's repository, downloads its APK and
 * hands it to Android's package installer. Android only accepts it if it is signed with the same
 * key as the installed app, so a tampered APK can't be installed this way.
 */
class Updater(private val context: Context) {
    private val pm = context.packageManager

    fun currentVersionCode(): Long =
        PackageInfoCompat.getLongVersionCode(pm.getPackageInfo(context.packageName, 0))

    fun currentVersionName(): String =
        pm.getPackageInfo(context.packageName, 0).versionName ?: "?"

    /**
     * Latest published release, or null if there is none.
     * Uses github.com's own "latest release" redirect rather than the GitHub API: the API allows only
     * 60 anonymous requests per hour per internet address (shared with VPNs/proxies) and answers 403 after that.
     */
    suspend fun latest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val tag = (runCatching { latestTagFromRedirect() }.getOrNull() ?: latestTagFromApi())
            ?: return@withContext null
        val code = tag.substringAfterLast('.').toLongOrNull() ?: return@withContext null
        UpdateInfo(
            versionCode = code,
            versionName = tag.removePrefix("v"),
            apkUrl = "https://github.com/$REPO/releases/download/$tag/$APK_NAME",
            sizeBytes = 0L,
        )
    }

    /** github.com/<repo>/releases/latest redirects to …/releases/tag/<tag>. */
    private fun latestTagFromRedirect(): String? {
        val conn = URL("https://github.com/$REPO/releases/latest").openConnection() as HttpURLConnection
        return try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = "HEAD"
            conn.setRequestProperty("User-Agent", "NasHub")
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            val code = conn.responseCode
            val target = when (code) {
                in 300..399 -> conn.getHeaderField("Location")
                200 -> conn.url.toString() // a proxy already followed the redirect
                else -> error("GitHub answered $code")
            }
            target?.substringAfter("/releases/tag/", "")?.substringBefore('?')?.takeIf { it.isNotBlank() }
        } finally {
            conn.disconnect()
        }
    }

    /** Fallback: the GitHub API (rate-limited). Error messages include GitHub's explanation. */
    private fun latestTagFromApi(): String? {
        val conn = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        return try {
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "NasHub")
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            val code = conn.responseCode
            if (code != 200) {
                val why = runCatching {
                    JSONObject(conn.errorStream.bufferedReader().use { it.readText() }).optString("message")
                }.getOrNull()
                error("GitHub answered $code" + (why?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
            }
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optString("tag_name").takeIf { it.isNotBlank() }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "NasHub-${info.versionName}.apk")
        val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "NasHub")
            conn.connectTimeout = 20_000
            conn.readTimeout = 30_000
            if (conn.responseCode != 200) error("Download failed (${conn.responseCode})")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != last) { last = pct; onProgress(pct) }
                        }
                    }
                }
            }
            out
        } finally {
            conn.disconnect()
        }
    }

    /** Android requires the user to allow this app to install apps once ("Install unknown apps"). */
    fun canInstall(): Boolean = pm.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        val specific = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val general = Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(specific) }.recoverCatching { context.startActivity(general) }
    }

    /** Hands the APK to the system installer; Android shows its own confirmation screen. */
    suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        InstallEvents.failure.value = null
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val callback = PendingIntent.getBroadcast(
                context,
                sessionId,
                Intent(context, InstallResultReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(callback.intentSender)
        }
    }

    companion object {
        const val REPO = "WodKa78/nas-hub"
        const val APK_NAME = "NasHub.apk"
    }
}
