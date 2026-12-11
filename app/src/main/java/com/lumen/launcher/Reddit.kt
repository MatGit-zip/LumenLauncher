package com.lumen.launcher

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Cycles wallpapers from a subreddit using Reddit's official API (app-only OAuth for
 * "installed apps"). Reddit blocks anonymous requests, so the user supplies a free app ID
 * from reddit.com/prefs/apps. Only landscape, non-NSFW image posts are used.
 */
object Reddit {
    private const val UA = "android:com.lumen.launcher:v1.0 (wallpaper rotator)"
    private const val LIST_TTL_MS = 3 * 60 * 60 * 1000L
    private const val KEEP_FILES = 12

    class RedditException(message: String) : Exception(message)

    /** Returns the next wallpaper file, downloading it if needed. Blocking. */
    @Synchronized
    fun next(ctx: Context): File {
        val prefs = Prefs(ctx)
        val urls = imageUrls(ctx, prefs)
        if (urls.isEmpty()) throw RedditException("No landscape images found in r/${sub(prefs)}")
        val index = prefs.sp.getInt("redditIndex", 0) % urls.size
        prefs.sp.edit().putInt("redditIndex", index + 1).apply()
        return fetchImage(ctx, urls[index])
    }

    private fun sub(prefs: Prefs) =
        prefs.str("redditSub").trim().removePrefix("/").removePrefix("r/").filter { it.isLetterOrDigit() || it == '_' }

    private fun imageUrls(ctx: Context, prefs: Prefs): List<String> {
        val sub = sub(prefs)
        if (sub.isEmpty()) throw RedditException("Set a subreddit name in settings")
        val sort = prefs.str("redditSort")
        val cacheKey = "$sub|$sort"
        val cached = prefs.sp.getString("redditList", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (cached != null && cached.optString("key") == cacheKey &&
            System.currentTimeMillis() - cached.optLong("time") < LIST_TTL_MS
        ) {
            val arr = cached.optJSONArray("urls") ?: JSONArray()
            return (0 until arr.length()).map { arr.getString(it) }
        }

        val token = token(prefs)
        val (path, t) = when {
            sort == "hot" -> "hot" to null
            sort.startsWith("top_") -> "top" to sort.removePrefix("top_")
            else -> "top" to "week"
        }
        val url = "https://oauth.reddit.com/r/$sub/$path?limit=100&raw_json=1" + (t?.let { "&t=$it" } ?: "")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Authorization", "bearer $token")
        }
        when (val code = conn.responseCode) {
            in 200..299 -> {}
            401 -> { prefs.sp.edit().remove("redditToken").apply(); throw RedditException("Reddit rejected the app ID") }
            403 -> throw RedditException("r/$sub is private or banned")
            404 -> throw RedditException("r/$sub doesn't exist")
            else -> throw RedditException("Reddit error $code")
        }
        val body = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val children = body.optJSONObject("data")?.optJSONArray("children") ?: JSONArray()
        val urls = mutableListOf<String>()
        for (i in 0 until children.length()) {
            val d = children.getJSONObject(i).optJSONObject("data") ?: continue
            if (d.optBoolean("over_18") || d.optBoolean("stickied") || d.optBoolean("is_video")) continue
            val source = d.optJSONObject("preview")?.optJSONArray("images")?.optJSONObject(0)?.optJSONObject("source")
            val w = source?.optInt("width") ?: 0
            val h = source?.optInt("height") ?: 0
            if (w < 1280 || w < h * 1.2) continue // landscape, TV-sized images only
            val direct = d.optString("url")
            val ext = direct.substringBefore('?').substringAfterLast('.', "").lowercase()
            val img = if (ext in setOf("jpg", "jpeg", "png", "webp")) direct else source?.optString("url") ?: continue
            if (img.startsWith("https://")) urls += img
        }
        prefs.sp.edit()
            .putString("redditList", JSONObject().put("key", cacheKey).put("time", System.currentTimeMillis())
                .put("urls", JSONArray(urls)).toString())
            .putInt("redditIndex", 0)
            .apply()
        return urls
    }

    private fun token(prefs: Prefs): String {
        val clientId = prefs.str("redditClientId").trim()
        if (clientId.isEmpty()) throw RedditException("Add your free Reddit app ID in settings (see Reddit setup help)")
        val saved = prefs.sp.getString("redditToken", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (saved != null && saved.optString("id") == clientId && saved.optLong("expires") > System.currentTimeMillis() + 60_000) {
            return saved.getString("token")
        }
        var deviceId = prefs.sp.getString("redditDevice", null)
        if (deviceId == null) {
            deviceId = java.util.UUID.randomUUID().toString().replace("-", "").take(30)
            prefs.sp.edit().putString("redditDevice", deviceId).apply()
        }
        val conn = (URL("https://www.reddit.com/api/v1/access_token").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Authorization", "Basic " + Base64.encodeToString("$clientId:".toByteArray(), Base64.NO_WRAP))
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        val form = "grant_type=" + URLEncoder.encode("https://oauth.reddit.com/grants/installed_client", "UTF-8") +
            "&device_id=" + deviceId
        conn.outputStream.use { it.write(form.toByteArray()) }
        if (conn.responseCode !in 200..299) throw RedditException("Reddit rejected the app ID (check it's an \"installed app\")")
        val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val token = o.optString("access_token")
        if (token.isEmpty()) throw RedditException("Reddit rejected the app ID")
        prefs.sp.edit().putString("redditToken", JSONObject().put("id", clientId).put("token", token)
            .put("expires", System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000).toString()).apply()
        return token
    }

    private fun fetchImage(ctx: Context, url: String): File {
        val dir = File(ctx.cacheDir, "reddit").apply { mkdirs() }
        val f = File(dir, Integer.toHexString(url.hashCode()) + ".img")
        if (f.length() > 0) return f.also { it.setLastModified(System.currentTimeMillis()) }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 60000
            setRequestProperty("User-Agent", UA)
        }
        if (conn.responseCode !in 200..299) throw IOException("Image download failed")
        val tmp = File(dir, f.name + ".part")
        conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        tmp.renameTo(f)
        // Keep the cache small.
        dir.listFiles()?.filter { it.name.endsWith(".img") }?.sortedByDescending { it.lastModified() }
            ?.drop(KEEP_FILES)?.forEach { it.delete() }
        return f
    }
}
