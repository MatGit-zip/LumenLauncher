package com.lumen.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Importing, storing and decoding the images and videos the user picks. */
object Media {
    val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    val VIDEO_EXT = setOf("mp4", "mkv", "webm", "3gp", "mov", "m4v")
    private const val MAX_BYTES = 600L * 1024 * 1024

    fun dir(ctx: Context, name: String) = File(ctx.filesDir, name).apply { mkdirs() }

    /** Every wallpaper you've added. The slideshow cycles through these. */
    fun gallery(ctx: Context): List<File> =
        dir(ctx, "background").listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()

    fun galleryFile(ctx: Context, name: String): File? =
        gallery(ctx).firstOrNull { it.name == name }

    /**
     * Shows [f] now. While the slideshow is on it stays on: the picture is shown and the
     * slideshow carries on from it (its timer restarts). Otherwise [f] becomes the single
     * wallpaper. (Before 1.6 picking a picture always switched the slideshow off, so the
     * wallpaper then never changed again.)
     */
    fun useWallpaper(ctx: Context, f: File) {
        val prefs = Prefs(ctx)
        if (prefs.str("bgType") == "slideshow" && showInSlideshow(ctx, f)) return
        prefs.sp.edit().putString("bgImage", f.path).putString("bgType", "image").apply()
    }

    /** Jumps the running slideshow to [f]. False if [f] isn't in the gallery. */
    private fun showInSlideshow(ctx: Context, f: File): Boolean {
        val i = gallery(ctx).indexOfFirst { it.path == f.path }
        if (i < 0) return false
        val now = System.currentTimeMillis()
        Prefs(ctx).sp.edit()
            .putInt("slideIndex", i)
            .putLong("bgChangedAt", now)
            .putString("bgImage", f.path)
            .putString("slideshowVersion", now.toString())   // redraws the background
            .apply()
        return true
    }

    fun deleteWallpaper(ctx: Context, f: File) {
        val prefs = Prefs(ctx)
        f.delete()
        if (prefs.str("bgImage") == f.path) prefs.sp.edit().putString("bgImage", gallery(ctx).lastOrNull()?.path ?: "").apply()
        bumpGallery(ctx)
    }

    fun clearGallery(ctx: Context) {
        gallery(ctx).forEach { it.delete() }
        Prefs(ctx).sp.edit().putString("bgImage", "").apply()
        bumpGallery(ctx)
    }

    private fun bumpGallery(ctx: Context) =
        Prefs(ctx).put("slideshowVersion", System.currentTimeMillis().toString())

    fun videoFile(ctx: Context): File? = Prefs(ctx).str("bgVideo").takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.exists() }

    fun useVideo(ctx: Context): Boolean {
        if (videoFile(ctx) == null) return false
        Prefs(ctx).put("bgType", "video")
        return true
    }

    fun deleteVideo(ctx: Context) {
        val prefs = Prefs(ctx)
        videoFile(ctx)?.delete()
        val e = prefs.sp.edit().putString("bgVideo", "")
        if (prefs.str("bgType") == "video") e.putString("bgType", if (gallery(ctx).isNotEmpty()) "image" else "gradient")
        e.apply()
    }

    /** Downloads [url] (http/https) and applies it like [applyTarget]. Blocking: call off the main thread. */
    fun download(ctx: Context, target: String, url: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        return try {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "android:com.lumen.launcher:v1.0")
            if (conn.responseCode !in 200..299) return false
            val ext = guessExt(url, conn.contentType, target == "video")
            conn.inputStream.use { applyTarget(ctx, target, it, ext) }
        } catch (_: Exception) {
            false
        }
    }

    fun guessExt(url: String, contentType: String?, video: Boolean): String {
        val fromUrl = url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
        if (fromUrl in IMAGE_EXT || fromUrl in VIDEO_EXT) return fromUrl
        val ct = contentType?.lowercase() ?: ""
        return when {
            "png" in ct -> "png"
            "webp" in ct -> "webp"
            "gif" in ct -> "gif"
            "webm" in ct -> "webm"
            video -> "mp4"
            else -> "jpg"
        }
    }

    /**
     * Copies [input] into app storage and applies it to [target]:
     * "bg" (add to the wallpaper gallery and use it now), "slide" (add to the gallery and turn on the slideshow),
     * "video" (background video) or "icon:<package>" (custom app artwork).
     */
    fun applyTarget(ctx: Context, target: String, input: InputStream, extRaw: String): Boolean {
        val cleanExt = extRaw.lowercase().filter { it.isLetterOrDigit() }.take(5)
        // A video sent as a wallpaper ("bg") becomes the video wallpaper.
        val isVideo = target == "video" || (target == "bg" && cleanExt in VIDEO_EXT)
        val ext = cleanExt.ifEmpty { if (isVideo) "mp4" else "jpg" }
        val folder = when {
            isVideo -> "video"
            target == "bg" || target == "slide" -> "background"
            target.startsWith("icon:") -> "icons"
            else -> return false
        }
        val out = File(dir(ctx, folder), "${System.currentTimeMillis()}.$ext")
        try {
            out.outputStream().use { copy(input, it) }
        } catch (e: IOException) {
            out.delete()
            return false
        }
        if (!isVideo) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(out.path, o)
            if (o.outWidth <= 0) {
                out.delete()
                return false
            }
        }
        val prefs = Prefs(ctx)
        when {
            isVideo -> {
                deleteOwned(ctx, prefs.str("bgVideo"))
                prefs.sp.edit().putString("bgVideo", out.path).putString("bgType", "video").apply()
            }
            // A new wallpaper is shown now; a running slideshow keeps going and includes it.
            target == "bg" -> if (prefs.str("bgType") != "slideshow" || !showInSlideshow(ctx, out)) {
                prefs.sp.edit().putString("bgImage", out.path).putString("bgType", "image")
                    .putString("slideshowVersion", System.currentTimeMillis().toString()).apply()
            }
            target == "slide" -> prefs.sp.edit()
                .putString("slideshowVersion", System.currentTimeMillis().toString())
                .putString("bgType", "slideshow").apply()
            else -> AppStore(ctx).setCustomIcon(target.removePrefix("icon:"), out.path)
        }
        return true
    }

    private fun deleteOwned(ctx: Context, path: String) {
        if (path.isNotEmpty() && path.startsWith(ctx.filesDir.path)) File(path).delete()
    }

    private fun copy(input: InputStream, output: OutputStream) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) throw IOException("File too large")
            output.write(buf, 0, n)
        }
    }

    fun decodeSampled(path: String, reqW: Int, reqH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) sample *= 2
        return try {
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /**
     * Decodes [path] so it just covers [w]x[h] (center-crop size), at full quality.
     * Big camera photos are scaled down to that size so a 4K wallpaper stays ~33 MB in memory.
     */
    fun decodeCover(path: String, w: Int, h: Int): Bitmap? {
        val raw = decodeSampled(path, w, h) ?: return null
        val scale = maxOf(w.toFloat() / raw.width, h.toFloat() / raw.height)
        if (scale >= 0.9f) return raw // already about the right size (or smaller: shown upscaled)
        return try {
            val out = Bitmap.createScaledBitmap(raw, (raw.width * scale).roundToInt(), (raw.height * scale).roundToInt(), true)
            if (out != raw) raw.recycle()
            out
        } catch (_: OutOfMemoryError) {
            raw
        }
    }

    /** Cheap, good-looking blur: shrink 4x, run a 3-pass box blur. The ImageView scales it back up smoothly. */
    fun blur(src: Bitmap, amount: Int): Bitmap {
        val w = max(src.width / 4, 1)
        val h = max(src.height / 4, 1)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        repeat(3) {
            blurPass(px, tmp, w, h, amount, true)
            blurPass(tmp, px, w, h, amount, false)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * r + 1
        for (line in 0 until lines) {
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val p = src[idx(i)]
                sr += p shr 16 and 0xFF; sg += p shr 8 and 0xFF; sb += p and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val pOut = src[idx(i - r)]
                val pIn = src[idx(i + r + 1)]
                sr += (pIn shr 16 and 0xFF) - (pOut shr 16 and 0xFF)
                sg += (pIn shr 8 and 0xFF) - (pOut shr 8 and 0xFF)
                sb += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }
}
