package com.lumen.launcher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

/** Shared "pick an image or video from somewhere" flow used by the home screen and the settings panel. */
abstract class BaseActivity : Activity() {
    private var pendingTarget: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingTarget = savedInstanceState?.getString("pendingTarget")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pendingTarget", pendingTarget)
    }

    /** [target] is "bg", "video", "slide" or "icon:<package>". */
    fun pickMedia(target: String, title: String) {
        val video = target == "video"
        val anchor = if (target.startsWith("icon:")) "app=" + target.removePrefix("icon:") else "section=wallpapers"
        Dialogs.list(this, title, listOf(
            "Use your phone (easiest)" to { RemoteSetup.show(this, anchor = anchor) },
            "Browse files on this Fire TV / USB drive" to {
                pendingTarget = target
                startActivityForResult(
                    Intent(this, FilePickerActivity::class.java).putExtra("video", video), REQ_FILE
                )
            },
            "Download from a link (URL)" to {
                Dialogs.text(this, if (video) "Video link" else "Image link", "https://", "https://…") { url ->
                    download(target, url.trim())
                }
            },
        ))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_FILE || resultCode != RESULT_OK) return
        val path = data?.getStringExtra("path") ?: return
        val target = pendingTarget ?: return
        pendingTarget = null
        val file = File(path)
        toast("Importing…")
        thread {
            val ok = try {
                file.inputStream().use { Media.applyTarget(this, target, it, file.extension) }
            } catch (_: Exception) {
                false
            }
            runOnUiThread { toast(if (ok) "Applied" else "That file couldn't be used") }
        }
    }

    private fun download(target: String, url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            toast("Links must start with http:// or https://")
            return
        }
        toast("Downloading…")
        thread {
            val ok = Media.download(this, target, url)
            runOnUiThread { toast(if (ok) "Applied" else "Download failed or the file isn't a supported image/video") }
        }
    }

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    fun dp(v: Int): Int = Dialogs.dp(this, v)

    companion object {
        const val REQ_FILE = 4100
    }
}
