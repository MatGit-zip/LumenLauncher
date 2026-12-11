package com.lumen.launcher

import android.content.Context
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import android.util.Xml
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Free, key-less daily-photo feeds used as rotating wallpapers:
 *  - Bing: the Bing homepage photo of the last ~2 weeks (1920x1080).
 *  - Wikimedia: Wikimedia Commons "Picture of the Day" for the last 30 days (landscape ones only).
 *  - NASA: Astronomy Picture of the Day for the last 30 days; when that service is down, space
 *    pictures from the NASA Image Library (nebulas, galaxies, Hubble, Webb), then NASA's
 *    "Image of the Day" feed as a last resort.
 * Pictures that are too small or portrait-shaped are skipped after download.
 */
object OnlineWallpapers {
    const val UA = "LumenLauncher/1.0 (Fire TV wallpaper rotator; Android)"
    private const val LIST_TTL_MS = 6 * 60 * 60 * 1000L
    private const val KEEP_FILES = 16

    val SOURCES = mapOf("bing" to "Bing", "wikimedia" to "Wikimedia", "nasa" to "NASA")

    class FeedException(message: String) : Exception(message)

    /** Returns the next wallpaper file for [source], downloading it if needed. Blocking. */
    @Synchronized
    fun next(ctx: Context, source: String): File {
        val prefs = Prefs(ctx)
        val urls = imageUrls(prefs, source)
        if (urls.isEmpty()) throw FeedException("No pictures available right now")
        var lastError: Exception? = null
        repeat(minOf(8, urls.size)) {
            val index = prefs.sp.getInt("onlineIndex", 0) % urls.size
            prefs.sp.edit().putInt("onlineIndex", index + 1).apply()
            try {
                val url = resolve(urls[index]) ?: return@repeat
                val f = fetch(ctx, url, "online")
                if (fitsTv(f)) return f
                f.delete()
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw FeedException(if (lastError != null) "Couldn't download pictures" else "No suitable pictures right now")
    }

    /** Landscape-ish and big enough for a TV (squares are allowed: they get center-cropped). */
    private fun fitsTv(f: File): Boolean {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        return o.outWidth >= 1200 && o.outWidth >= o.outHeight
    }

    /** Entries starting with "nasalib:" point to an asset manifest; pick its best JPEG. */
    private fun resolve(entry: String): String? {
        if (!entry.startsWith("nasalib:")) return entry
        val arr = JSONArray(get(entry.removePrefix("nasalib:")))
        val files = (0 until arr.length()).map { arr.getString(it).replaceFirst("http://", "https://") }
        return listOf("~large.jpg", "~medium.jpg", "~orig.jpg")
            .firstNotNullOfOrNull { suffix -> files.firstOrNull { it.endsWith(suffix) } }
    }

    private fun imageUrls(prefs: Prefs, source: String): List<String> {
        val key = "$source:v2"
        val cached = prefs.sp.getString("onlineList", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (cached != null && cached.optString("key") == key &&
            System.currentTimeMillis() - cached.optLong("time") < LIST_TTL_MS
        ) {
            val arr = cached.optJSONArray("urls") ?: JSONArray()
            if (arr.length() > 0) return (0 until arr.length()).map { arr.getString(it) }
        }
        val urls = try {
            when (source) {
                "bing" -> bing()
                "wikimedia" -> wikimedia()
                "nasa" -> runCatching { nasaApod() }.getOrNull()?.takeIf { it.isNotEmpty() }
                    ?: runCatching { nasaLibrary() }.getOrNull()?.takeIf { it.isNotEmpty() }
                    ?: nasaImageOfTheDay()
                else -> emptyList()
            }
        } catch (e: IOException) {
            // Offline or the service is down: keep using the last list we had.
            val arr = cached?.takeIf { it.optString("key") == key }?.optJSONArray("urls")
            if (arr != null && arr.length() > 0) return (0 until arr.length()).map { arr.getString(it) }
            throw FeedException("Couldn't reach ${SOURCES[source] ?: source}")
        }.distinct()
        prefs.sp.edit()
            .putString("onlineList", JSONObject().put("key", key).put("time", System.currentTimeMillis())
                .put("urls", JSONArray(urls)).toString())
            .putInt("onlineIndex", 0)
            .apply()
        return urls
    }

    // ------------------------------------------------------------------ sources

    private fun bing(): List<String> {
        val urls = mutableListOf<String>()
        for (idx in listOf(0, 8)) { // the archive serves at most 8 per request, ~16 days in total
            val o = JSONObject(get("https://www.bing.com/HPImageArchive.aspx?format=js&idx=$idx&n=8&mkt=en-US"))
            val images = o.optJSONArray("images") ?: continue
            for (i in 0 until images.length()) {
                val base = images.getJSONObject(i).optString("urlbase")
                if (base.startsWith("/")) urls += "https://www.bing.com${base}_1920x1080.jpg"
            }
        }
        return urls
    }

    private fun wikimedia(): List<String> {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val titles = (0 until 30).joinToString("|") {
            "Template:Potd/" + day.format(cal.time).also { cal.add(Calendar.DAY_OF_MONTH, -1) }
        }
        val o = JSONObject(get("https://commons.wikimedia.org/w/api.php?action=query&format=json" +
            "&generator=images&gimlimit=50&titles=" + URLEncoder.encode(titles, "UTF-8") +
            "&prop=imageinfo&iiprop=url%7Csize%7Cmime&iiurlwidth=1920"))
        val pages = o.optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        val urls = mutableListOf<String>()
        for (key in pages.keys()) {
            val info = pages.getJSONObject(key).optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val w = info.optInt("width")
            val h = info.optInt("height")
            if (info.optString("mime") !in setOf("image/jpeg", "image/png")) continue
            if (w < 1280 || w < h * 1.2) continue // landscape, TV-sized only
            val url = info.optString("thumburl").ifEmpty { info.optString("url") }
            if (url.startsWith("https://")) urls += url
        }
        return urls.shuffled()
    }

    private fun nasaApod(): List<String> {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
        val cal = Calendar.getInstance(TimeZone.getTimeZone("America/New_York")).apply { add(Calendar.DAY_OF_MONTH, -30) }
        val arr = JSONArray(get("https://api.nasa.gov/planetary/apod?api_key=DEMO_KEY&thumbs=false&start_date=" +
            day.format(cal.time)))
        val urls = mutableListOf<String>()
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.getJSONObject(i)
            if (o.optString("media_type") != "image") continue
            val url = o.optString("hdurl").ifEmpty { o.optString("url") }
            if (url.startsWith("http")) urls += url.replaceFirst("http://", "https://")
        }
        return urls
    }

    private fun nasaLibrary(): List<String> {
        val out = mutableListOf<String>()
        for (q in listOf("nebula", "galaxy", "hubble", "webb telescope")) {
            val o = JSONObject(get("https://images-api.nasa.gov/search?media_type=image&page_size=60&q=" +
                URLEncoder.encode(q, "UTF-8")))
            val items = o.optJSONObject("collection")?.optJSONArray("items") ?: continue
            for (i in 0 until items.length()) {
                val href = items.getJSONObject(i).optString("href")
                if (href.startsWith("http")) out += "nasalib:" + href.replaceFirst("http://", "https://")
            }
        }
        return out.distinct().shuffled()
    }

    private fun nasaImageOfTheDay(): List<String> {
        val parser = Xml.newPullParser()
        parser.setInput(get("https://www.nasa.gov/feeds/iotd-feed/").reader())
        val urls = mutableListOf<String>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "enclosure" &&
                parser.getAttributeValue(null, "type")?.startsWith("image/") == true
            ) {
                parser.getAttributeValue(null, "url")?.takeIf { it.startsWith("https://") }?.let { urls += it }
            }
        }
        return urls
    }

    // ------------------------------------------------------------------ http

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("User-Agent", UA)
        }
        if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    /** Downloads [url] into a small rolling cache under cacheDir/[folder]. */
    fun fetch(ctx: Context, url: String, folder: String, userAgent: String = UA): File {
        val dir = File(ctx.cacheDir, folder).apply { mkdirs() }
        val f = File(dir, Integer.toHexString(url.hashCode()) + ".img")
        if (f.length() > 0) return f.also { it.setLastModified(System.currentTimeMillis()) }
        var conn = URL(url).openConnection() as HttpURLConnection
        var hops = 0
        while (true) {
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", userAgent)
            val code = conn.responseCode
            // HttpURLConnection won't follow http -> https redirects by itself.
            if (code in 300..399 && hops++ < 5) {
                val loc = conn.getHeaderField("Location") ?: break
                conn = URL(URL(conn.url, loc).toString()).openConnection() as HttpURLConnection
                continue
            }
            if (code !in 200..299) throw IOException("Image download failed ($code)")
            if (conn.contentLength > 30 * 1024 * 1024) throw IOException("Picture too large")
            break
        }
        val tmp = File(dir, f.name + ".part")
        conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        tmp.renameTo(f)
        dir.listFiles()?.filter { it.name.endsWith(".img") }?.sortedByDescending { it.lastModified() }
            ?.drop(KEEP_FILES)?.forEach { it.delete() }
        return f
    }
}
