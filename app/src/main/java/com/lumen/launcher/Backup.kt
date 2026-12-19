package com.lumen.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * A complete copy of the launcher's setup: every setting, favorites and order, renamed and
 * hidden apps, and the files behind them (wallpaper gallery, video wallpaper, custom app
 * artwork). Used to move a setup to another TV over ADB:
 *
 *   adb shell am broadcast -a com.lumen.launcher.EXPORT -n com.lumen.launcher/.SetupReceiver
 *     -> writes /sdcard/Download/com.lumen.launcher-setup.zip
 *   (adb pull it, adb push it to the other TV's /sdcard/Download/)
 *   adb shell pm grant com.lumen.launcher android.permission.READ_EXTERNAL_STORAGE
 *   adb shell am broadcast -a com.lumen.launcher.IMPORT -n com.lumen.launcher/.SetupReceiver
 *
 * Both take an optional --es path <file>. Reading a file that ADB pushed into Download works on
 * Android 9/10 with the storage permission; Android 11+ only lets an app read its own files there.
 *
 * Settings are stored with their types; file paths inside them are rewritten for the new
 * device. The phone-page access key is never copied.
 */
object Backup {
    private const val PREFS_ENTRY = "prefs.json"
    private val SKIP_KEYS = setOf("webKey", "bgNext")

    /** Download/<package>-setup.zip: reachable by ADB on every Android version, and per app. */
    @Suppress("DEPRECATION")
    fun defaultFile(ctx: Context): File = File(
        android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
        "${ctx.packageName}-setup.zip",
    )

    fun export(ctx: Context, out: File = defaultFile(ctx)): File {
        out.parentFile?.mkdirs()
        out.delete()
        val tmp = File(out.path + ".part")
        ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
            val prefs = JSONObject()
                .put("version", 1)
                .put("filesDir", ctx.filesDir.path)
                .put(Prefs.FILE, dump(Prefs(ctx).sp))
                .put(AppStore.FILE, dump(AppStore(ctx).sp))
            zip.putNextEntry(ZipEntry(PREFS_ENTRY))
            zip.write(prefs.toString(2).toByteArray())
            zip.closeEntry()
            ctx.filesDir.walkTopDown().filter { it.isFile && !it.name.startsWith("profileinstaller") }.forEach { f ->
                zip.putNextEntry(ZipEntry("files/" + f.relativeTo(ctx.filesDir).invariantSeparatorsPath))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
        return out
    }

    /** Replaces this device's setup with the one in [src]. Returns how many files were restored. */
    fun import(ctx: Context, src: File = defaultFile(ctx)): Int {
        var prefs: JSONObject? = null
        var files = 0
        val base = ctx.filesDir.canonicalFile
        ZipInputStream(src.inputStream().buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when {
                    e.name == PREFS_ENTRY -> prefs = JSONObject(zip.readBytes().toString(Charsets.UTF_8))
                    e.name.startsWith("files/") && !e.isDirectory -> {
                        val dest = File(base, e.name.removePrefix("files/")).canonicalFile
                        // Never write outside our own folder, whatever the zip says.
                        if (!dest.path.startsWith(base.path + File.separator)) continue
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { zip.copyTo(it) }
                        files++
                    }
                }
            }
        }
        val p = prefs ?: throw IllegalArgumentException("Not a Lumen setup file")
        val oldDir = p.optString("filesDir")
        // Apps first, so favorites and icons are in place when the settings change triggers a redraw.
        restore(AppStore(ctx).sp, p.optJSONObject(AppStore.FILE), oldDir, ctx.filesDir.path)
        restore(Prefs(ctx).sp, p.optJSONObject(Prefs.FILE), oldDir, ctx.filesDir.path)
        IconLoader.clear()
        return files
    }

    private fun dump(sp: SharedPreferences): JSONObject {
        val o = JSONObject()
        for ((k, v) in sp.all) {
            if (k in SKIP_KEYS || v == null) continue
            val (type, value) = when (v) {
                is Boolean -> "b" to v
                is Int -> "i" to v
                is Long -> "l" to v
                is Float -> "f" to v.toDouble()
                is Set<*> -> "s" to JSONArray(v.map { it.toString() })
                else -> "t" to v.toString()
            }
            o.put(k, JSONObject().put("t", type).put("v", value))
        }
        return o
    }

    private fun restore(sp: SharedPreferences, o: JSONObject?, oldDir: String, newDir: String) {
        o ?: return
        val keep = SKIP_KEYS.associateWith { sp.all[it] }
        val e = sp.edit().clear()
        for (k in o.keys()) {
            if (k in SKIP_KEYS) continue
            val item = o.optJSONObject(k) ?: continue
            when (item.optString("t")) {
                "b" -> e.putBoolean(k, item.optBoolean("v"))
                "i" -> e.putInt(k, item.optInt("v"))
                "l" -> e.putLong(k, item.optLong("v"))
                "f" -> e.putFloat(k, item.optDouble("v").toFloat())
                "s" -> e.putStringSet(k, item.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet())
                else -> {
                    val s = item.optString("v")
                    e.putString(k, if (oldDir.isNotEmpty() && s.startsWith(oldDir)) newDir + s.removePrefix(oldDir) else s)
                }
            }
        }
        keep.forEach { (k, v) -> if (v is String) e.putString(k, v) }
        e.commit()
    }
}

/**
 * ADB-only entry point for [Backup]: it requires the DUMP permission, which the ADB shell has
 * and ordinary apps don't, so nothing else on the TV can trigger an export or import.
 */
class SetupReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                when (intent.action) {
                    ACTION_EXPORT -> {
                        val f = Backup.export(ctx, file(ctx, intent))
                        Log.i(TAG, "exported ${f.length() / 1024} KB to ${f.path}")
                        pending.resultData = "OK ${f.path}"
                    }
                    ACTION_IMPORT -> {
                        val n = Backup.import(ctx, file(ctx, intent))
                        Log.i(TAG, "imported setup with $n files")
                        pending.resultData = "OK $n files"
                    }
                }
                pending.resultCode = 1
            } catch (e: Exception) {
                Log.w(TAG, "setup ${intent.action} failed", e)
                pending.resultData = "FAILED ${e.message}"
                pending.resultCode = 0
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun file(ctx: Context, intent: Intent): File =
        intent.getStringExtra("path")?.let { File(it) } ?: Backup.defaultFile(ctx)

    companion object {
        const val ACTION_EXPORT = "com.lumen.launcher.EXPORT"
        const val ACTION_IMPORT = "com.lumen.launcher.IMPORT"
        private const val TAG = "LumenSetup"
    }
}
