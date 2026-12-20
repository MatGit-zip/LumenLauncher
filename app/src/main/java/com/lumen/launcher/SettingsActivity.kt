package com.lumen.launcher

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Side panel over the home screen. Every change is saved immediately and the home screen
 * (still visible on the left) updates live.
 */
class SettingsActivity : BaseActivity() {
    private lateinit var prefs: Prefs
    private lateinit var store: AppStore
    private lateinit var list: LinearLayout
    private val refreshers = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        store = AppStore(this)

        val root = FrameLayout(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ColorDrawable(0xF2101419.toInt())
            setPadding(dp(28), dp(28), dp(28), 0)
        }
        val width = (resources.displayMetrics.widthPixels * 0.42f).toInt().coerceAtLeast(dp(380))
        root.addView(panel, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))

        panel.addView(TextView(this).apply {
            text = "Customize"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        panel.addView(TextView(this).apply {
            text = "Changes apply instantly. Use ◀ ▶ to adjust values, OK for more options."
            setTextColor(0xFF9AA4B2.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(4), 0, dp(12))
        })
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(40))
        }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }
        panel.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        build()
        list.getChildAt(1)?.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
    }

    private fun refreshAll() = refreshers.forEach { it() }

    private fun build() {
        list.removeAllViews()
        refreshers.clear()
        header("Wallpaper")
        wallpaperActions()
        header("Quick start")
        action("Apply a preset look", { "" }) {
            Dialogs.list(this, "Presets", Presets.all.map { (id, label) ->
                label to { Presets.apply(this, id); refreshAll() }
            })
        }
        for (section in Schema.sections) {
            header(section)
            Schema.all.filter { it.section == section }.forEach { settingRow(it) }
            when (section) {
                Schema.BACKGROUND -> backgroundActions()
                Schema.HOME -> appActions()
                Schema.SYSTEM -> systemActions()
            }
        }
    }

    // ------------------------------------------------------------- sections

    private fun backgroundActions() {
        action("Reddit setup help", { if (prefs.str("redditClientId").isBlank()) "Needs app ID" else "Ready" }) {
            redditHelp()
        }
    }

    private fun wallpaperActions() {
        action("Wallpaper gallery", { "${Media.gallery(this).size} saved" }) { galleryDialog() }
        action("Add a wallpaper", { "" }) { pickMedia("bg", "Add a wallpaper") }
        action("Online wallpapers", {
            when (val t = prefs.str("bgType")) {
                "reddit" -> "Reddit"
                in OnlineWallpapers.SOURCES -> OnlineWallpapers.SOURCES[t]!!
                else -> "Off"
            }
        }) { onlineDialog() }
        action("Video wallpaper", {
            when {
                Media.videoFile(this) == null -> "None"
                prefs.str("bgType") == "video" -> "Playing"
                else -> "Off"
            }
        }) { videoDialog() }
        action("Next wallpaper", { "" }) { prefs.put("bgNext", System.currentTimeMillis().toString()) }
    }

    /** Thumbnails of every saved wallpaper: OK uses it, hold OK (or Menu) deletes it. */
    private fun galleryDialog() {
        val files = Media.gallery(this)
        if (files.isEmpty()) {
            Dialogs.confirm(this, "No wallpapers yet", "Add one from your phone, a USB drive or a link?") {
                pickMedia("bg", "Add a wallpaper")
            }
            return
        }
        val cols = 3
        val thumbW = dp(200)
        val thumbH = thumbW * 9 / 16
        val grid = android.widget.GridLayout(this).apply { columnCount = cols; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        val scroll = ScrollView(this).apply { addView(grid) }
        var dialog: android.app.AlertDialog? = null
        val current = prefs.str("bgImage")
        val accent = prefs.int("accentColor")
        var toFocus: View? = null
        for (f in files) {
            val img = android.widget.ImageView(this).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                isFocusable = true
                isClickable = true
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                        setColor(accent); cornerRadius = dp(8).toFloat()
                    })
                    addState(intArrayOf(), GradientDrawable().apply {
                        setColor(if (f.path == current) 0x66FFFFFF else Color.TRANSPARENT); cornerRadius = dp(8).toFloat()
                    })
                }
                setOnClickListener {
                    Media.useWallpaper(this@SettingsActivity, f)
                    dialog?.dismiss()
                    refreshAll()
                }
                setOnLongClickListener {
                    Dialogs.confirm(this@SettingsActivity, "Delete this wallpaper?", "It will be removed from your gallery.") {
                        Media.deleteWallpaper(this@SettingsActivity, f)
                        dialog?.dismiss()
                        galleryDialog()
                    }
                    true
                }
            }
            if (f.path == current) toFocus = img
            grid.addView(img, android.widget.GridLayout.LayoutParams().apply {
                width = thumbW; height = thumbH; setMargins(dp(6), dp(6), dp(6), dp(6))
            })
            Thread {
                val bmp = Media.decodeSampled(f.path, thumbW, thumbH)
                runOnUiThread { img.setImageBitmap(bmp) }
            }.start()
        }
        dialog = Dialogs.builder(this).setTitle("Wallpaper gallery")
            .setMessage(if (prefs.str("bgType") == "slideshow")
                "Slideshow is on · OK: show it now (the slideshow carries on from it)  ·  Hold OK: delete it"
                else "OK: use only this one  ·  Hold OK: delete it  ·  \"Slideshow of all\" to cycle them")
            .setView(scroll)
            .setPositiveButton("Add new") { _, _ -> pickMedia("bg", "Add a wallpaper") }
            .setNeutralButton("Slideshow of all") { _, _ -> prefs.put("bgType", "slideshow"); refreshAll() }
            .setNegativeButton("Close", null)
            .show()
        (toFocus ?: grid.getChildAt(0))?.requestFocus()
    }

    private fun onlineDialog() {
        fun use(type: String) { prefs.put("bgType", type); refreshAll() }
        Dialogs.list(this, "Online wallpapers · every ${prefs.int("slideshowMinutes")} min", listOf(
            "Bing: world photos of the day" to { use("bing") },
            "Wikimedia: picture of the day" to { use("wikimedia") },
            "NASA: space pictures" to { use("nasa") },
            "Reddit (needs an app ID)" to { if (prefs.str("redditClientId").isBlank()) redditHelp() else use("reddit") },
        ))
    }

    private fun videoDialog() {
        val has = Media.videoFile(this) != null
        val playing = prefs.str("bgType") == "video"
        val opts = mutableListOf<Pair<String, () -> Unit>>()
        if (has && !playing) opts += "Play my video wallpaper" to { Media.useVideo(this); refreshAll() }
        opts += (if (has) "Replace with a new video" else "Choose a video") to {
            pickMedia("video", "Video wallpaper (plays muted, on a loop)")
        }
        if (has) opts += "Remove the video" to {
            Dialogs.confirm(this, "Remove the video wallpaper?", "Your photo wallpaper comes back.") {
                Media.deleteVideo(this)
                refreshAll()
            }
        }
        Dialogs.list(this, "Video wallpaper", opts)
    }

    private fun redditHelp() {
        val msg = """
            Reddit only lets apps read it with a free app ID. It takes about a minute, and it's easiest on a phone or computer:

            1. Sign in at reddit.com/prefs/apps
            2. Tap "create another app…"
            3. Name: anything (e.g. My TV wallpapers)
               Type: choose "installed app"
               Redirect uri: http://localhost
            4. Tap "create app". The ID is the short code under the app name.
            5. Enter that ID in "Reddit app ID" here. The phone page is easier for typing (System → Customize from your phone).

            Then set Background type to "Reddit", pick a subreddit (e.g. EarthPorn, wallpaper, SpacePorn, CityPorn) and how often to change. Only landscape, non-NSFW images are used.
        """.trimIndent()
        Dialogs.builder(this).setTitle("Reddit wallpapers")
            .setMessage(msg)
            .setPositiveButton("Set it up from my phone") { _, _ -> RemoteSetup.show(this, { refreshAll() }, "section=background") }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun appActions() {
        action("Hidden apps", { "${AppRepository.load(this).count { it.hidden }} hidden" }) { hiddenAppsDialog() }
        action("Sort all apps A–Z", { if (store.order().isEmpty()) "A–Z" else "Custom order" }) {
            Dialogs.confirm(this, "Sort apps A–Z?", "Your custom app order will be reset. Favorites keep their order.") {
                store.resetOrder()
                refreshAll()
            }
        }
        action("Reset app names & artwork", { "" }) {
            Dialogs.confirm(this, "Reset all apps?", "Custom names, artwork and hidden apps will be cleared. Favorites are kept.") {
                store.resetAll()
                IconLoader.clear()
                refreshAll()
            }
        }
    }

    private fun systemActions() {
        action("Customize from your phone", {
            WebConfigServer.current()?.url() ?: "Off"
        }) { RemoteSetup.show(this, onClose = { refreshAll() }) }
        action("Home button setup", { if (HomeButtonService.isEnabled(this)) "Enabled" else "Not enabled" }) {
            homeButtonHelp()
        }
        action("Reset all settings", { "" }) {
            Dialogs.confirm(this, "Reset all settings?", "Colors, background, layout and text go back to the defaults. App customizations are kept.") {
                prefs.resetSchemaValues()
                prefs.sp.edit().putString("bgType", "gradient").apply()
                refreshAll()
            }
        }
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }
        action("Lumen Launcher", { "v$version" }) {}
    }

    private fun hiddenAppsDialog() {
        val apps = AppRepository.load(this)
        val checked = apps.map { it.hidden }.toBooleanArray()
        Dialogs.builder(this).setTitle("Hide apps")
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, i, c ->
                store.setHidden(apps[i].pkg, c)
            }
            .setPositiveButton("Done") { _, _ -> refreshAll() }
            .show()
    }

    private fun homeButtonHelp() {
        val msg = """
            Fire TV doesn't let you pick a different default home screen, so Lumen uses an accessibility service: when the Fire TV home screen opens (e.g. you press Home), Lumen immediately brings itself back to the front.

            To turn it on:
            1. Choose "Open accessibility settings" below.
            2. Select "Lumen Launcher – Home button" and turn it on.

            If it isn't listed, enable it from a computer with ADB:
            adb shell settings put secure enabled_accessibility_services $packageName/${HomeButtonService::class.java.name}
            adb shell settings put secure accessibility_enabled 1

            Note: some Fire OS updates restrict this; if Home still shows the Amazon screen, open Lumen from your apps or map a remote button to it.
        """.trimIndent()
        Dialogs.builder(this).setTitle("Home button")
            .setMessage(msg)
            .setPositiveButton("Open accessibility settings") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: Exception) {
                    toast("Accessibility settings aren't available here – use the ADB commands")
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ----------------------------------------------------------------- rows

    private fun header(title: String) {
        list.addView(TextView(this).apply {
            text = title.uppercase()
            setTextColor(prefs.int("accentColor"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            letterSpacing = 0.1f
            setPadding(dp(16), dp(20), dp(16), dp(6))
        })
    }

    private fun settingRow(s: Setting) {
        when (s.type) {
            SType.BOOL -> {
                val toggle = { prefs.put(s.key, !prefs.bool(s.key)) }
                row(s.label, { if (prefs.bool(s.key)) "On" else "Off" }, onLeft = toggle, onRight = toggle, onClick = toggle)
            }
            SType.INT -> {
                val values = (s.min..s.max step s.step).toList()
                fun set(v: Int) = prefs.put(s.key, v.coerceIn(s.min, s.max))
                row(s.label, { "${prefs.int(s.key)}${s.suffix}" },
                    onLeft = { set(prefs.int(s.key) - s.step) },
                    onRight = { set(prefs.int(s.key) + s.step) },
                    onClick = {
                        val cur = values.indexOfFirst { it >= prefs.int(s.key) }.coerceAtLeast(0)
                        Dialogs.choice(this, s.label, values.map { "$it${s.suffix}" }, cur) { set(values[it]); refreshAll() }
                    })
            }
            SType.CHOICE -> {
                fun idx() = s.options.indexOfFirst { it.first == prefs.str(s.key) }.coerceAtLeast(0)
                fun set(i: Int) = prefs.put(s.key, s.options[(i + s.options.size) % s.options.size].first)
                row(s.label, { s.options[idx()].second },
                    onLeft = { set(idx() - 1) },
                    onRight = { set(idx() + 1) },
                    onClick = {
                        Dialogs.choice(this, s.label, s.options.map { it.second }, idx()) { set(it); refreshAll() }
                    })
            }
            SType.COLOR -> row(s.label, { Prefs.hex(prefs.int(s.key)) }, swatch = { prefs.int(s.key) }) {
                Dialogs.color(this, s.label, prefs.int(s.key)) { prefs.put(s.key, it); refreshAll() }
            }
            SType.TEXT -> row(s.label, { prefs.str(s.key).ifBlank { "(empty)" } }) {
                Dialogs.text(this, s.label, prefs.str(s.key), s.hint) { prefs.put(s.key, it); refreshAll() }
            }
        }
    }

    private fun action(title: String, value: () -> String, onClick: () -> Unit) = row(title, value, onClick = onClick)

    private fun row(
        title: String,
        value: () -> String,
        swatch: (() -> Int)? = null,
        onLeft: (() -> Unit)? = null,
        onRight: (() -> Unit)? = null,
        onClick: () -> Unit,
    ) {
        val accent = prefs.int("accentColor")
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor((accent and 0x00FFFFFF) or 0x55000000)
                    setStroke(dp(2), accent)
                })
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
        }
        r.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val v = TextView(this).apply {
            setTextColor(0xFFB8C2CF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 1
        }
        r.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val sw = swatch?.let {
            View(this).also { view ->
                r.addView(view, LinearLayout.LayoutParams(dp(24), dp(24)).apply { leftMargin = dp(10) })
            }
        }
        val adjustable = onLeft != null
        val refresh = {
            val text = value()
            v.text = if (adjustable && r.isFocused) "◀  $text  ▶" else text
            if (sw != null && swatch != null) {
                sw.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(swatch())
                    setStroke(dp(1), 0x88FFFFFF.toInt())
                }
            }
        }
        refreshers += refresh
        refresh()
        r.setOnFocusChangeListener { _, _ -> refresh() }
        r.setOnClickListener { onClick(); refreshAll() }
        r.setOnKeyListener { _, code, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val fn = when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> onLeft
                KeyEvent.KEYCODE_DPAD_RIGHT -> onRight
                else -> null
            } ?: return@setOnKeyListener false
            fn()
            refreshAll()
            true
        }
        list.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}
