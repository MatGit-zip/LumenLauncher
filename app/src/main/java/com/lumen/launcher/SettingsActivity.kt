package com.lumen.launcher

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Switch
import android.widget.SeekBar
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

    private lateinit var panel: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var title: TextView
    private lateinit var back: ImageView
    private lateinit var footer: TextView
    private var section: String? = null
    private var returnIndex = 0

    private data class Category(val id: String, val label: String, val hint: String, val icon: Int)
    private val categories = listOf(
        Category(Schema.BACKGROUND, "Wallpaper", "Background, gallery & effects", R.drawable.ic_customize_wallpaper),
        Category(Schema.HOME, "Home screen", "Layout, clock & shortcuts", R.drawable.ic_customize_home),
        Category(Schema.TILES, "App tiles", "Shape, spacing & focus", R.drawable.ic_customize_tiles),
        Category(Schema.LOOK, "Appearance", "Colors & typography", R.drawable.ic_customize_appearance),
        Category("Apps", "Apps", "Favorites, sorting & hidden apps", R.drawable.ic_customize_apps),
        Category(Schema.SYSTEM, "System", "Home button, phone setup & reset", R.drawable.ic_customize_system)
    )
    private val appKeys = setOf("showFavorites", "favoritesTitle", "showAllApps", "allAppsTitle", "hideFavsInAll", "revealAllApps")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        store = AppStore(this)
        val root = FrameLayout(this)
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF5101419.toInt())
            setPadding(dp(25), dp(21), dp(25), dp(14))
        }
        val width = (resources.displayMetrics.widthPixels * 0.42f).toInt().coerceAtLeast(dp(380))
        root.addView(panel, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        fun tool(icon: Int, label: String, click: () -> Unit) = ImageView(this).apply {
            setImageResource(icon)
            contentDescription = label
            isFocusable = true
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = surface()
            setOnClickListener { click() }
            bar.addView(this, LinearLayout.LayoutParams(dp(36), dp(36)))
        }
        back = tool(R.drawable.ic_customize_back, "Back to categories") { build(null) }
        title = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 25f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        bar.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        tool(R.drawable.ic_customize_preview, "Preview home screen") { panel.visibility = View.INVISIBLE }
        panel.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        footer = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(0xFFBAC6D1.toInt())
            setPadding(0, dp(12), 0, 0)
        }
        panel.addView(footer)
        root.setOnClickListener { if (panel.visibility == View.INVISIBLE) reveal() else finish() }
        root.isFocusable = false
        panel.isClickable = true
        setContentView(root)
        returnIndex = savedInstanceState?.getInt("categoryIndex") ?: 0
        build(savedInstanceState?.getString("section"))
    }

    private fun reveal() {
        panel.visibility = View.VISIBLE
        list.getChildAt(if (section == null) returnIndex else 0)?.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (panel.visibility == View.INVISIBLE) {
            if (event.action == KeyEvent.ACTION_DOWN &&
                event.keyCode in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER))
                reveal()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Fire TV remote Back")
    override fun onBackPressed() {
        if (section != null) build(null) else finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("section", section)
        outState.putInt("categoryIndex", returnIndex)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
    }

    private fun refreshAll() {
        refreshers.forEach { it() }
        applyFont(panel)
    }

    /** Puts the "Settings page font" on every text in the panel, keeping bold text bold. */
    private fun applyFont(view: View) {
        if (view is TextView) {
            view.typeface = Typeface.create(prefs.str("settingsFont"), view.typeface?.style ?: Typeface.NORMAL)
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) applyFont(view.getChildAt(i))
        }
    }

    private fun build(id: String?) {
        section = id
        list.removeAllViews()
        refreshers.clear()
        back.visibility = if (id == null) View.GONE else View.VISIBLE
        title.setPadding(if (id == null) 0 else dp(9), 0, 0, 0)
        title.text = categories.find { it.id == id }?.label ?: "Customize"
        val help = if (id == null) "↑ ↓   Navigate              OK   Select              ↩   Back"
            else "↑ ↓   Navigate      ← →   Adjust      OK   Select      ↩   Back"
        // Monospace is wide, spaces included: tighten the gaps so the line still fits.
        val showHelp = {
            footer.text = if (prefs.str("settingsFont") != "monospace") help
                else help.replace(Regex(" {2,}")) { if (it.value.length >= 6) "   " else " " }
        }
        refreshers += showHelp
        showHelp()
        if (id == null) {
            categories.forEachIndexed { index, category ->
                row(category.label, { "" }, icon = category.icon, hint = category.hint) {
                    returnIndex = index
                    build(category.id)
                }
            }
            row("Customize from your phone", { "" }, icon = R.drawable.ic_customize_phone) {
                RemoteSetup.show(this, onClose = { refreshAll() })
            }
        } else {
            if (id == Schema.HOME) {
                header("Layout")
                action("Apply a preset look", { "" }) {
                    Dialogs.list(this, "Presets", Presets.all.map { (key, label) ->
                        label to { Presets.apply(this, key); refreshAll() }
                    })
                }
            }
            val headings = mapOf(
                "bgType" to "Background", "bgDim" to "Effects", "slideshowMinutes" to "Rotation & Reddit",
                "tileStyle" to "Layout", "favSize" to "Favorites", "tileRadius" to "Tile shape",
                "iconPadding" to "Icons", "focusScale" to "Focus", "accentColor" to "Colors",
                "font" to "Typography", "showClock" to "Time & date", "showSystemButton" to "Shortcuts",
                "showFavorites" to "Favorites", "showAllApps" to "All apps", "interceptHome" to "Controls"
            )
            Schema.all.filter { (if (it.key in appKeys) "Apps" else it.section) == id }.forEach {
                headings[it.key]?.let { label -> header(label) }
                settingRow(it)
            }
            when (id) {
                Schema.BACKGROUND -> { backgroundActions(); header("Library"); wallpaperActions() }
                "Apps" -> { header("Manage apps"); appActions() }
                Schema.SYSTEM -> systemActions()
            }
        }
        applyFont(panel)
        scroll.scrollTo(0, 0)
        if (id == null) list.getChildAt(returnIndex)?.requestFocus()
        else (0 until list.childCount).map { list.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus()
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
            setPadding(dp(3), if (list.childCount == 0) dp(4) else dp(13), 0, dp(7))
        })
    }

    private fun settingRow(s: Setting) {
        when (s.type) {
            SType.BOOL -> {
                val toggle = { prefs.put(s.key, !prefs.bool(s.key)) }
                row(s.label, { if (prefs.bool(s.key)) "On" else "Off" }, checked = { prefs.bool(s.key) }, onLeft = toggle, onRight = toggle, onClick = toggle)
            }
            SType.INT -> {
                val values = (s.min..s.max step s.step).toList()
                fun set(v: Int) = prefs.put(s.key, v.coerceIn(s.min, s.max))
                row(s.label, { "${prefs.int(s.key)}${s.suffix}" },
                    range = s, onLeft = { set(prefs.int(s.key) - s.step) },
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

    private fun surface(plain: Boolean = false): StateListDrawable {
        val accent = prefs.int("accentColor")
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                setColor((accent and 0x00FFFFFF) or 0x38000000)
                setStroke(dp(2), accent)
            })
            addState(intArrayOf(), GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                setColor(if (plain) Color.TRANSPARENT else 0x0EFFFFFF)
            })
        }
    }

    private fun row(
        title: String,
        value: () -> String,
        swatch: (() -> Int)? = null,
        icon: Int? = null,
        hint: String? = null,
        checked: (() -> Boolean)? = null,
        range: Setting? = null,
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
            minimumHeight = dp(if (hint == null) 43 else 56)
            setPadding(dp(13), dp(6), dp(13), dp(6))
            background = surface(hint != null)
        }
        if (icon != null) r.addView(ImageView(this).apply {
            setImageResource(icon)
            setColorFilter(accent)
        }, LinearLayout.LayoutParams(dp(21), dp(21)).apply { marginEnd = dp(13) })
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = if (hint == null) 14f else 16f
            if (hint != null) setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        if (hint != null) labels.addView(TextView(this).apply {
            text = hint
            textSize = 12f
            setTextColor(0xFFBAC6D1.toInt())
        })
        r.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        val tint = android.content.res.ColorStateList.valueOf(accent)
        if (checked != null) {
            val toggle = Switch(this).apply {
                isClickable = false
                isFocusable = false
                thumbTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(accent, Color.LTGRAY))
                trackTintList = android.content.res.ColorStateList.valueOf(0xFF485564.toInt())
            }
            r.addView(toggle)
            refreshers += { toggle.isChecked = checked() }
        }
        if (range != null) {
            val slider = SeekBar(this).apply {
                max = range.max - range.min
                isFocusable = false
                isClickable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                progressTintList = tint
                thumbTintList = tint
            }
            // The entire row handles input, including clicks on the indicator.
            slider.isEnabled = false
            slider.alpha = 1f
            r.addView(slider, LinearLayout.LayoutParams(dp(92), dp(28)))
            refreshers += { slider.progress = prefs.int(range.key) - range.min }
        }
        val v = TextView(this).apply {
            setTextColor(0xFFC1CFDE.toInt())
            textSize = if (icon == null) 14f else 22f
            maxLines = 1
            maxWidth = dp(151)
            ellipsize = android.text.TextUtils.TruncateAt.END
            if (checked != null) visibility = View.GONE
        }
        r.addView(v)
        val sw = swatch?.let {
            View(this).also { view ->
                r.addView(view, LinearLayout.LayoutParams(dp(24), dp(24)).apply { leftMargin = dp(10) })
            }
        }
        val adjustable = onLeft != null
        val refresh = {
            val text = value()
            v.text = when {
                text.isEmpty() -> "›"
                adjustable && r.isFocused && range == null -> "‹  $text  ›"
                else -> text
            }
            if (sw != null) {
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
        list.addView(r, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(if (hint == null) 4 else 1)
        })
    }
}
