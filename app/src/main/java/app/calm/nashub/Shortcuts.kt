package app.calm.nashub

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.calm.nashub.data.AppEntry
import java.io.File
import kotlin.math.abs

/** Home-screen shortcuts that open one NAS app directly. */
object Shortcuts {
    const val EXTRA_APP = "app.calm.nashub.OPEN_APP"

    private fun intent(context: Context, app: AppEntry) =
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(EXTRA_APP, app.id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun info(context: Context, app: AppEntry, iconFile: File?): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, "app_${app.id}")
            .setShortLabel(app.name.take(24))
            .setLongLabel(app.name)
            .setIcon(IconCompat.createWithAdaptiveBitmap(iconBitmap(app, iconFile)))
            .setIntent(intent(context, app))
            .build()

    fun pin(context: Context, app: AppEntry, iconFile: File?): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        return ShortcutManagerCompat.requestPinShortcut(context, info(context, app, iconFile), null)
    }

    /** The four most used apps appear when you long-press the NAS Hub icon. */
    fun updateDynamic(context: Context, apps: List<AppEntry>, iconFor: (AppEntry) -> File?) {
        runCatching {
            val top = apps.filter { it.openCount > 0 }.sortedByDescending { it.openCount }.take(4)
            ShortcutManagerCompat.setDynamicShortcuts(context, top.map { info(context, it, iconFor(it)) })
        }
    }

    fun remove(context: Context, app: AppEntry) {
        runCatching { ShortcutManagerCompat.removeDynamicShortcuts(context, listOf("app_${app.id}")) }
        runCatching { ShortcutManagerCompat.disableShortcuts(context, listOf("app_${app.id}"), "This app was removed from NAS Hub") }
    }

    /** 108×108-unit adaptive bitmap: the app's icon centred on a light tile, or its first letter. */
    private fun iconBitmap(app: AppEntry, iconFile: File?): Bitmap {
        val size = 216
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val src = iconFile?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
        if (src != null) {
            c.drawColor(Color.WHITE)
            val inner = size * 0.5f
            val left = (size - inner) / 2
            c.drawBitmap(src, Rect(0, 0, src.width, src.height), RectF(left, left, left + inner, left + inner), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            c.drawColor(letterColor(app.name))
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = size * 0.32f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val y = size / 2f - (p.descent() + p.ascent()) / 2
            c.drawText(app.name.take(1).uppercase(), size / 2f, y, p)
        }
        return bmp
    }

    /** Same calm palette as the tiles in the app. */
    val palette = intArrayOf(0xFF2F6F73.toInt(), 0xFF6A5ACD.toInt(), 0xFFB5651D.toInt(), 0xFF3B7A57.toInt(), 0xFF8E3B5E.toInt(), 0xFF35618F.toInt(), 0xFF7A6A2F.toInt())

    fun letterColor(name: String): Int = palette[abs(name.lowercase().hashCode()) % palette.size]
}
