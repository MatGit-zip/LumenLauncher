package com.lumen.launcher

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * A tiny HTTP server so you can customize the launcher from a phone or computer on the
 * same network: upload backgrounds and app artwork, change every setting, back up and restore.
 * Every request must carry the access key shown on the TV.
 */
class WebConfigServer private constructor(private val ctx: Context) {

    @Volatile var running = false
        private set
    private var socket: ServerSocket? = null
    val key: String = Prefs(ctx).sp.getString("webKey", null) ?: (100000..999999).random().toString().also {
        Prefs(ctx).put("webKey", it)
    }

    fun url(): String? = localIp()?.let { "http://$it:$PORT/?k=$key" }

    private fun start() {
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(PORT))
        socket = ss
        running = true
        thread(name = "lumen-web", isDaemon = true) {
            while (running) {
                val client = try { ss.accept() } catch (_: IOException) { break }
                thread(isDaemon = true) { handle(client) }
            }
            running = false
        }
    }

    private fun shutdown() {
        running = false
        try { socket?.close() } catch (_: IOException) {}
    }

    // ------------------------------------------------------------------ HTTP

    private class Resp(val code: Int, val type: String, val body: ByteArray, val extra: Map<String, String> = emptyMap())

    private fun json(o: Any, code: Int = 200) = Resp(code, "application/json; charset=utf-8", o.toString().toByteArray())
    private fun ok() = json(JSONObject().put("ok", true))
    private fun error(code: Int, msg: String) = json(JSONObject().put("error", msg), code)

    private fun handle(sock: Socket) {
        try {
            sock.soTimeout = 60_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = BufferedOutputStream(sock.getOutputStream())
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
            }
            val target = parts[1]
            val path = target.substringBefore('?')
            val query = parseQuery(target.substringAfter('?', ""))
            val length = headers["content-length"]?.toLongOrNull() ?: 0L
            val body = LimitedInputStream(input, length)
            val resp = try {
                route(parts[0], path, query, body)
            } catch (e: Exception) {
                error(500, e.message ?: "Server error")
            }
            write(output, resp)
        } catch (_: Exception) {
        } finally {
            try { sock.close() } catch (_: IOException) {}
        }
    }

    private fun write(out: OutputStream, r: Resp) {
        val reason = when (r.code) { 200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; else -> "Error" }
        val sb = StringBuilder()
            .append("HTTP/1.1 ${r.code} $reason\r\n")
            .append("Content-Type: ${r.type}\r\n")
            .append("Content-Length: ${r.body.size}\r\n")
            .append("Cache-Control: no-store\r\n")
            .append("Connection: close\r\n")
        r.extra.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray())
        out.write(r.body)
        out.flush()
    }

    private fun route(method: String, path: String, q: Map<String, String>, body: InputStream): Resp {
        if (method == "GET" && (path == "/" || path == "/index.html")) {
            if (q["k"] != key) {
                return Resp(403, "text/html; charset=utf-8",
                    "<h2 style='font-family:sans-serif'>Open the exact link shown on your TV (it includes an access key).</h2>".toByteArray())
            }
            return Resp(200, "text/html; charset=utf-8", ctx.assets.open("web/index.html").use { it.readBytes() })
        }
        if (!path.startsWith("/api/")) return error(404, "Not found")
        if (q["k"] != key) return error(403, "Wrong access key")

        val prefs = Prefs(ctx)
        val store = AppStore(ctx)
        return when ("$method $path") {
            "GET /api/state" -> json(state(prefs, store))
            "POST /api/settings" -> {
                prefs.applyJson(JSONObject(readText(body)))
                ok()
            }
            "POST /api/upload" -> {
                val kind = q["kind"] ?: return error(400, "kind missing")
                val target = when (kind) {
                    "bg", "video", "slide" -> kind  // "slide" = add to gallery + slideshow
                    "icon" -> "icon:" + (validPkg(q["pkg"]) ?: return error(400, "Unknown app"))
                    else -> return error(400, "Unknown kind")
                }
                if (Media.applyTarget(ctx, target, body, q["ext"] ?: "")) ok()
                else error(400, "That file isn't a supported image or video")
            }
            "POST /api/app" -> {
                val pkg = validPkg(q["pkg"]) ?: return error(400, "Unknown app")
                val o = JSONObject(readText(body))
                if (o.has("name")) store.setCustomName(pkg, if (o.isNull("name")) null else o.optString("name"))
                if (o.has("hidden")) store.setHidden(pkg, o.optBoolean("hidden"))
                if (o.has("fav")) {
                    val f = store.favorites()
                    if (o.optBoolean("fav")) { if (pkg !in f) f.add(pkg) } else f.remove(pkg)
                    store.setFavorites(f)
                }
                if (o.optBoolean("resetIcon")) store.setCustomIcon(pkg, null)
                ok()
            }
            "POST /api/favorites" -> {
                val arr = JSONArray(readText(body))
                store.setFavorites((0 until arr.length()).map { arr.optString(it) }.filter { validPkg(it) != null })
                ok()
            }
            "POST /api/fromurl" -> {
                val kind = q["kind"] ?: return error(400, "kind missing")
                val target = when (kind) {
                    "bg", "video" -> kind
                    "icon" -> "icon:" + (validPkg(q["pkg"]) ?: return error(400, "Unknown app"))
                    else -> return error(400, "Unknown kind")
                }
                val link = q["url"]?.trim() ?: return error(400, "url missing")
                if (Media.download(ctx, target, link)) ok()
                else error(400, "Couldn't download an image from that link. Use the direct image address (long-press the image → Copy image address).")
            }
            "GET /api/wallpaper" -> {
                val f = q["name"]?.let { Media.galleryFile(ctx, it) } ?: return error(404, "Not found")
                val bmp = Media.decodeSampled(f.path, 480, 270) ?: return error(404, "Unreadable")
                val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
                Resp(200, "image/jpeg", bytes)
            }
            "POST /api/wallpaper/use" -> {
                val f = q["name"]?.let { Media.galleryFile(ctx, it) } ?: return error(404, "Not found")
                Media.useWallpaper(ctx, f)
                ok()
            }
            "POST /api/wallpaper/delete" -> {
                val f = q["name"]?.let { Media.galleryFile(ctx, it) } ?: return error(404, "Not found")
                Media.deleteWallpaper(ctx, f)
                ok()
            }
            "POST /api/video/use" -> if (Media.useVideo(ctx)) ok() else error(404, "No video uploaded yet")
            "POST /api/video/delete" -> {
                Media.deleteVideo(ctx)
                ok()
            }
            "POST /api/wallpaper/next" -> {
                prefs.put("bgNext", System.currentTimeMillis().toString())
                ok()
            }
            "GET /api/icon" -> {
                val e = q["pkg"]?.let { AppRepository.find(ctx, it) } ?: return error(404, "Unknown app")
                val (bmp, _) = IconLoader.load(ctx, e, "icon", 128, 128, prefs.int("iconRadius"))
                val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                Resp(200, "image/png", bytes)
            }
            "GET /api/export" -> {
                val o = JSONObject()
                    .put("lumenBackup", 1)
                    .put("settings", prefs.toJson())
                    .put("apps", store.toJson())
                Resp(200, "application/json", o.toString(2).toByteArray(),
                    mapOf("Content-Disposition" to "attachment; filename=\"lumen-launcher-backup.json\""))
            }
            "POST /api/import" -> {
                val o = JSONObject(readText(body))
                o.optJSONObject("settings")?.let { prefs.applyJson(it) }
                o.optJSONObject("apps")?.let { store.applyJson(it) }
                ok()
            }
            "POST /api/reset" -> {
                prefs.resetSchemaValues()
                ok()
            }
            else -> error(404, "Not found")
        }
    }

    private fun validPkg(pkg: String?): String? =
        pkg?.takeIf { p -> p.matches(Regex("[A-Za-z0-9_.]+")) && AppRepository.find(ctx, p) != null }

    private fun state(prefs: Prefs, store: AppStore): JSONObject {
        val apps = AppRepository.load(ctx)
        val favs = store.favorites()
        val schema = JSONArray()
        for (s in Schema.all) {
            schema.put(JSONObject()
                .put("key", s.key).put("label", s.label).put("section", s.section).put("type", s.type.name)
                .put("min", s.min).put("max", s.max).put("step", s.step).put("suffix", s.suffix).put("hint", s.hint)
                .put("options", JSONArray(s.options.map { JSONArray().put(it.first).put(it.second) })))
        }
        val appArr = JSONArray()
        for (a in apps) {
            appArr.put(JSONObject()
                .put("pkg", a.pkg).put("label", a.label).put("original", a.originalLabel)
                .put("customName", a.customName ?: JSONObject.NULL)
                .put("customIcon", a.customIcon != null).put("hidden", a.hidden).put("fav", a.pkg in favs))
        }
        return JSONObject()
            .put("sections", JSONArray(Schema.sections))
            .put("schema", schema)
            .put("values", prefs.toJson())
            .put("apps", appArr)
            .put("favorites", JSONArray(favs.filter { f -> apps.any { it.pkg == f } }))
            .put("wallpapers", JSONArray(Media.gallery(ctx).map { it.name }))
            .put("currentWallpaper", java.io.File(prefs.str("bgImage")).name)
            .put("hasImage", prefs.str("bgImage").isNotEmpty())
            .put("hasVideo", Media.videoFile(ctx) != null)
            .put("videoMB", (Media.videoFile(ctx)?.length() ?: 0L) / (1024 * 1024))
    }

    // --------------------------------------------------------------- helpers

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > 16 * 1024) throw IOException("Header too long")
        }
        return buf.toString("UTF-8")
    }

    private fun readText(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > 4 * 1024 * 1024) throw IOException("Body too large")
        }
        return out.toString("UTF-8")
    }

    private fun parseQuery(q: String): Map<String, String> =
        q.split('&').filter { it.isNotEmpty() }.associate {
            val k = it.substringBefore('=')
            val v = it.substringAfter('=', "")
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }

    private class LimitedInputStream(private val src: InputStream, private var remaining: Long) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = src.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = src.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }
    }

    companion object {
        val PORT = BuildConfig.WEB_PORT

        @Volatile private var instance: WebConfigServer? = null

        fun current(): WebConfigServer? = instance?.takeIf { it.running }

        /** Starts the server if needed. Throws if the port can't be opened. */
        @Synchronized
        fun ensure(ctx: Context): WebConfigServer {
            current()?.let { return it }
            val s = WebConfigServer(ctx.applicationContext)
            s.start()
            instance = s
            return s
        }

        @Synchronized
        fun stop() {
            instance?.shutdown()
            instance = null
        }

        fun localIp(): String? = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }
}
