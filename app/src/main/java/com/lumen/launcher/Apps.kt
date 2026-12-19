package com.lumen.launcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min

data class AppEntry(
    val pkg: String,
    val component: ComponentName,
    val originalLabel: String,
    val customName: String?,
    val customIcon: String?,
    val hidden: Boolean,
    val leanback: Boolean,
) {
    val label: String get() = customName ?: originalLabel
}

object AppRepository {

    /** Every launchable app: TV (leanback) entries first, then phone-style ones. */
    fun load(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val store = AppStore(ctx)
        val result = LinkedHashMap<String, AppEntry>()

        fun add(category: String, leanback: Boolean) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            val list = try { pm.queryIntentActivities(intent, 0) } catch (_: Exception) { emptyList() }
            for (ri in list) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName
                if (pkg == ctx.packageName || result.containsKey(pkg)) continue
                result[pkg] = AppEntry(
                    pkg = pkg,
                    component = ComponentName(pkg, ai.name),
                    originalLabel = ri.loadLabel(pm)?.toString() ?: pkg,
                    customName = store.customName(pkg),
                    customIcon = store.customIcon(pkg),
                    hidden = store.isHidden(pkg),
                    leanback = leanback,
                )
            }
        }
        add(Intent.CATEGORY_LEANBACK_LAUNCHER, true)
        add(Intent.CATEGORY_LAUNCHER, false)
        val alphabetical = result.values.sortedBy { it.label.lowercase() }
        val order = store.order()
        if (order.isEmpty()) return alphabetical
        val rank = order.withIndex().associate { it.value to it.index }
        // Stable sort: custom-ordered apps first, newly installed ones after them alphabetically.
        return alphabetical.sortedBy { rank[it.pkg] ?: Int.MAX_VALUE }
    }

    fun find(ctx: Context, pkg: String): AppEntry? = load(ctx).firstOrNull { it.pkg == pkg }

    fun launch(ctx: Context, e: AppEntry) {
        val pm = ctx.packageManager
        val intent = (if (e.leanback) pm.getLeanbackLaunchIntentForPackage(e.pkg) else null)
            ?: pm.getLaunchIntentForPackage(e.pkg)
            ?: Intent(Intent.ACTION_MAIN).setComponent(e.component)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, "Couldn't open ${e.label}", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(ctx, "Couldn't open ${e.label}", Toast.LENGTH_SHORT).show()
        }
    }
}

/** Single-purpose worker threads at background priority, so they never slow down scrolling. */
fun backgroundExecutor(threads: Int = 1): java.util.concurrent.ExecutorService =
    java.util.concurrent.Executors.newFixedThreadPool(threads) { r ->
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }.apply { name = "lumen-bg" }
    }

/** Renders app artwork (custom image, TV banner or icon) into cached bitmaps. */
object IconLoader {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val fills = HashMap<String, Boolean>()

    fun clear() = cache.evictAll()

    /** Returns the bitmap and whether it is full-bleed artwork (true) or a plain icon (false). */
    /** [iconRadius] rounds plain icons' corners, as a % of the icon size (0 = as the app ships it). */
    fun key(e: AppEntry, style: String, w: Int, h: Int, iconRadius: Int = 0) =
        "${e.pkg}|$style|${e.customIcon}|$w|$h|$iconRadius"

    /** The cached artwork for [key], or null if it still has to be rendered (never blocks). */
    fun peek(key: String): Pair<Bitmap, Boolean>? =
        cache.get(key)?.let { it to (synchronized(fills) { fills[key] } ?: false) }

    /** Safe to call from any thread. */
    fun load(ctx: Context, e: AppEntry, style: String, w: Int, h: Int, iconRadius: Int = 0): Pair<Bitmap, Boolean> {
        val key = key(e, style, w, h, iconRadius)
        peek(key)?.let { return it }
        val (raw, fill) = create(ctx, e, style, w, h)
        val bmp = if (!fill && iconRadius > 0) rounded(raw, iconRadius) else raw
        cache.put(key, bmp)
        synchronized(fills) { fills[key] = fill }
        return bmp to fill
    }

    private fun create(ctx: Context, e: AppEntry, style: String, w: Int, h: Int): Pair<Bitmap, Boolean> {
        e.customIcon?.let { path -> Media.decodeSampled(path, w, h)?.let { return it to true } }
        val pm = ctx.packageManager
        if (style == "banner") {
            val banner = try { pm.getActivityInfo(e.component, 0).loadBanner(pm) } catch (_: Exception) { null }
                ?: try { pm.getApplicationBanner(e.pkg) } catch (_: Exception) { null }
            if (banner != null) return render(banner, w, h) to true
        }
        val icon = try { pm.getActivityIcon(e.component) } catch (_: Exception) { pm.defaultActivityIcon }
        val s = max(min(w, h), 64)
        return render(icon, s, s) to false
    }

    private fun rounded(src: Bitmap, pct: Int): Bitmap {
        // Trim transparent margins first so the rounding hugs the visible icon.
        val bounds = opaqueBounds(src)
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val r = min(bounds.width(), bounds.height()) * pct / 100f
        c.drawRoundRect(RectF(bounds), r, r, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(src, 0f, 0f, p)
        return out
    }

    private fun opaqueBounds(b: Bitmap): Rect {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var btm = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) > 16) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                if (y > btm) btm = y
            }
        }
        return if (r < l || btm < t) Rect(0, 0, w, h) else Rect(l, t, r + 1, btm + 1)
    }

    fun render(d: Drawable, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(max(w, 1), max(h, 1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        d.setBounds(0, 0, b.width, b.height)
        d.draw(c)
        return b
    }
}
