package com.lumen.launcher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.io.File

/**
 * A remote-friendly file browser. Fire TV usually has no system file picker,
 * so we browse internal storage and USB drives ourselves.
 */
class FilePickerActivity : Activity() {
    private lateinit var listView: ListView
    private lateinit var pathView: TextView
    private var video = false
    private var entries: List<File?> = emptyList()
    private val home: File get() = Environment.getExternalStorageDirectory()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        video = intent.getBooleanExtra("video", false)
        val pad = Dialogs.dp(this, 40)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad / 2)
            setBackgroundColor(0xFF101419.toInt())
        }
        root.addView(TextView(this).apply {
            text = if (video) "Choose a video" else "Choose an image"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        })
        pathView = TextView(this).apply {
            setTextColor(0xFF9AA4B2.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, Dialogs.dp(this@FilePickerActivity, 4), 0, Dialogs.dp(this@FilePickerActivity, 12))
        }
        root.addView(pathView)
        listView = ListView(this).apply {
            setOnItemClickListener { _, _, pos, _ -> onPick(entries[pos]) }
        }
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        val needed = requiredPermission()
        if (needed != null && Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(needed) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(needed), 1)
        } else {
            show(home)
        }
    }

    private fun requiredPermission(): String? = when {
        Build.VERSION.SDK_INT >= 33 -> if (video) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_MEDIA_IMAGES
        Build.VERSION.SDK_INT >= 23 -> Manifest.permission.READ_EXTERNAL_STORAGE
        else -> null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        show(home)
    }

    private fun parentOf(d: File): File? = when (d.path) {
        home.path -> File("/storage")  // shows USB drives and SD cards
        "/storage", "/" -> null
        else -> d.parentFile
    }

    private fun show(d: File) {
        val exts = if (video) Media.VIDEO_EXT else Media.IMAGE_EXT
        val files = d.listFiles()
            ?.filter { !it.name.startsWith(".") && (it.isDirectory || it.extension.lowercase() in exts) }
            ?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            ?: emptyList()
        entries = (if (parentOf(d) != null) listOf<File?>(null) else emptyList()) + files
        val labels = entries.map {
            when {
                it == null -> "⬆   Up one level"
                it.isDirectory -> "📁   ${if (it.path == home.path) "Internal storage" else it.name}"
                else -> "${if (video) "🎞" else "🖼"}   ${it.name}"
            }
        }
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        val readable = d.listFiles() != null
        pathView.text = when {
            !readable -> "${d.path}\nCan't read this folder (permission denied)."
            files.isEmpty() -> "${d.path}\nNo ${if (video) "videos" else "images"} here."
            else -> d.path
        }
        currentDir = d
        listView.requestFocus()
    }

    private var currentDir: File? = null

    private fun onPick(f: File?) {
        when {
            f == null -> currentDir?.let { parentOf(it) }?.let { show(it) }
            f.isDirectory -> show(f)
            else -> {
                setResult(RESULT_OK, Intent().putExtra("path", f.absolutePath))
                finish()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val parent = currentDir?.let { parentOf(it) }
        if (parent != null && currentDir?.path != home.path) show(parent) else super.onBackPressed()
    }
}
