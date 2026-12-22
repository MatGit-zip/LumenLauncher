package com.lumen.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.TransitionDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.KeyEvent
import android.view.Surface
import android.view.SurfaceHolder
import kotlin.math.roundToInt
import android.view.Gravity
import android.widget.FrameLayout
import android.view.SurfaceView
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max

class MainActivity : BaseActivity() {
    private lateinit var prefs: Prefs
    private lateinit var store: AppStore
    private lateinit var bgImage: WallpaperSurface
    private lateinit var bgVideo: SurfaceView
    private lateinit var dim: View
    private lateinit var shade: View
    private lateinit var network: ImageButton
    private lateinit var topBar: View
    private var headerBaseline = Int.MIN_VALUE
    private lateinit var greeting: TextView
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var btnSystem: ImageButton
    private lateinit var btnInput: ImageButton
    private lateinit var btnSettings: ImageButton
    private lateinit var moveHint: TextView
    private lateinit var grid: RecyclerView
    private lateinit var layoutManager: GridLayoutManager
    private lateinit var adapter: HomeAdapter

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    /** App list + icon rendering, kept off the UI thread (and off [io], which may wait on the network). */
    private val worker = backgroundExecutor()
    private var gridGen = 0
    private var gridSig: String? = null
    private var movingPkg: String? = null
    private var movingSection = "fav"
    private var lastOnlineError = ""
    private var currentBg = ""
    private var player: MediaPlayer? = null
    private var wantVideo: String? = null
    private var firstLoad = true

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "bgNext" -> handler.post { nextWallpaper() }
            // Bookkeeping written by the wallpaper rotators: no need to redraw.
            "redditIndex", "redditList", "redditToken", "redditDevice", "onlineIndex", "onlineList", "webKey",
            "slideIndex", "bgChangedAt" -> {}
            "slideshowMinutes" -> scheduleRotation()
            else -> if (movingPkg == null) scheduleRefresh()
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            IconLoader.clear()
            gridSig = null
            scheduleRefresh()
        }
    }

    private val refreshRunnable = Runnable { refresh() }

    private val clockTick = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 5_000)
        }
    }

    /** Rotates the wallpaper for the slideshow and Reddit modes. */
    private val slideRunnable = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            when (prefs.str("bgType")) {
                "slideshow" -> if (!showSlide(advance = true)) return
                "reddit", "bing", "wikimedia", "nasa" -> {
                    val sig = currentBg
                    val type = prefs.str("bgType")
                    val name = if (type == "reddit") "Reddit" else OnlineWallpapers.SOURCES[type]
                    io.execute {
                        val result = runCatching {
                            if (type == "reddit") Reddit.next(this@MainActivity)
                            else OnlineWallpapers.next(this@MainActivity, type)
                        }
                        runOnUiThread {
                            if (isFinishing || currentBg != sig) return@runOnUiThread
                            result.onSuccess {
                                lastOnlineError = ""
                                loadBgImage(it.path, sig)
                            }.onFailure {
                                val msg = it.message ?: "Couldn't reach $name"
                                if (msg != lastOnlineError) toast("$name wallpapers: $msg")
                                lastOnlineError = msg
                                if (!bgImage.hasContent) setBg(gradientDrawable())
                            }
                        }
                    }
                }
                else -> return
            }
            prefs.sp.edit().putLong("bgChangedAt", System.currentTimeMillis()).apply()
            handler.postDelayed(this, rotationMillis())
        }
    }

    private fun rotationMillis() = prefs.int("slideshowMinutes") * 60_000L

    /**
     * Shows the slideshow picture saved as current (or the next one when [advance]), so the
     * slideshow carries on where it was after a restart. False if there's nothing to cycle.
     */
    private fun showSlide(advance: Boolean): Boolean {
        val files = Media.gallery(this)
        if (files.isEmpty()) {
            setBg(gradientDrawable())
            return false
        }
        var i = prefs.sp.getInt("slideIndex", 0)
        if (advance) i++
        i = ((i % files.size) + files.size) % files.size
        prefs.sp.edit().putInt("slideIndex", i).apply()
        loadBgImage(files[i].absolutePath, currentBg)
        return files.size >= 2
    }

    /**
     * Times the next wallpaper change from when the wallpaper last changed, not from when you
     * came back Home: otherwise every trip into an app restarted the countdown, and the picture
     * only changed if you stayed on the home screen for the whole interval. If it's already
     * overdue, it changes now (cross-fading in as you arrive).
     */
    private fun scheduleRotation() {
        handler.removeCallbacks(slideRunnable)
        if (prefs.str("bgType") !in ROTATING) return
        var last = prefs.sp.getLong("bgChangedAt", 0L)
        val now = System.currentTimeMillis()
        if (last <= 0L || last > now) {
            last = now
            prefs.sp.edit().putLong("bgChangedAt", now).apply()
        }
        handler.postDelayed(slideRunnable, (rotationMillis() - (now - last)).coerceAtLeast(300L))
    }

    /** "Next wallpaper": advance the slideshow/Reddit, or step to the next gallery picture. */
    private fun nextWallpaper() {
        when (prefs.str("bgType")) {
            in ROTATING -> slideRunnable.run()
            else -> {
                val files = Media.gallery(this)
                if (files.isEmpty()) {
                    toast("Your wallpaper gallery is empty. Add one from settings or your phone.")
                    return
                }
                val i = files.indexOfFirst { it.path == prefs.str("bgImage") }
                Media.useWallpaper(this, files[(i + 1) % files.size])
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastShown = android.os.SystemClock.uptimeMillis()
        setContentView(R.layout.activity_main)
        // The wallpaper surface covers the whole screen (and paints black itself when empty), so the
        // window's own black background would only be one more full-screen fill on every frame.
        window.decorView.post { window.setBackgroundDrawable(null) }
        prefs = Prefs(this)
        store = AppStore(this)

        bgImage = findViewById(R.id.bgImage)
        bgVideo = findViewById(R.id.bgVideo)
        dim = findViewById(R.id.dim)
        shade = findViewById(R.id.shade)
        network = findViewById(R.id.network)
        topBar = findViewById(R.id.topBar)
        greeting = findViewById(R.id.greeting)
        clock = findViewById(R.id.clock)
        date = findViewById(R.id.date)
        btnSystem = findViewById(R.id.btnSystem)
        btnSettings = findViewById(R.id.btnSettings)
        btnInput = findViewById(R.id.btnInput)
        moveHint = findViewById(R.id.moveHint)
        grid = findViewById(R.id.grid)

        adapter = HomeAdapter(this, { AppRepository.launch(this, it) }, { e, section -> showAppMenu(e, section) })
        layoutManager = GridLayoutManager(this, prefs.int("columns"))
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if (adapter.items.getOrNull(position) is HomeItem.Header) layoutManager.spanCount else 1
        }
        grid.layoutManager = layoutManager
        grid.itemAnimator = null
        grid.setItemViewCacheSize(30)

        btnSettings.setOnClickListener { openSettings() }
        grid.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            if (::adapter.isInitialized && adapter.items.isNotEmpty() && movingPkg == null) {
                adapter.setAllHidden(grid, shouldHideAll(newFocus))
            }
        }
        btnSystem.setOnClickListener { openSystemSettings() }
        network.setOnClickListener { openNetworkSettings() }
        btnInput.setOnClickListener { SamsungRemote.sendKey(this, prefs.str("samsungIp").trim()) }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = syncHeader()
        })
        grid.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncHeader() }
        topBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applyTopSpace()
            updateHeaderContrast()
        }
        // Moving onto the header buttons brings the list (and the header) back to the top.
        for (b in listOf(network, btnSystem, btnSettings, btnInput)) {
            b.setOnFocusChangeListener { _, has -> if (has && grid.canScrollVertically(-1)) grid.smoothScrollToPosition(0) }
        }

        // Above the 4K photo-wallpaper surface, still behind the launcher UI.
        bgVideo.setZOrderMediaOverlay(true)
        bgVideo.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (wantVideo != null) playOn(holder)
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) = releasePlayer()
        })

        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
        store.sp.registerOnSharedPreferenceChangeListener(prefListener)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED)

        refresh()
        handleSetupExtras(intent)
    }

    /**
     * Lets a computer set things up over ADB, e.g.
     * adb shell am start -n com.lumen.launcher/.MainActivity --es lumen.preset cinematic
     *   --es lumen.wallpaper /sdcard/Download/wall.jpg --es lumen.favorites pkg1,pkg2
     */
    private fun handleSetupExtras(intent: Intent?) {
        intent ?: return
        intent.getStringExtra("lumen.preset")?.let { Presets.apply(this, it) }
        intent.getStringExtra("lumen.settings")?.let { json ->
            runCatching { prefs.applyJson(org.json.JSONObject(json)) }
        }
        intent.getStringExtra("lumen.favorites")?.let { list ->
            store.setFavorites(list.split(',').map { it.trim() }.filter { it.isNotEmpty() })
        }
        intent.getStringExtra("lumen.wallpaper")?.let { path ->
            val f = File(path)
            if (!f.canonicalPath.startsWith("/sdcard") && !f.canonicalPath.startsWith("/storage")) return@let
            io.execute {
                val ok = try { f.inputStream().use { Media.applyTarget(this, "bg", it, f.extension) } } catch (_: Exception) { false }
                runOnUiThread { if (!ok) toast("Couldn't load wallpaper from $path") }
            }
        }
    }

    override fun onDestroy() {
        prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        store.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        try { unregisterReceiver(packageReceiver) } catch (_: Exception) {}
        handler.removeCallbacksAndMessages(null)
        releasePlayer()
        io.shutdownNow()
        worker.shutdownNow()
        adapter.shutdown()
        super.onDestroy()
    }

    private var stopped = false
    /** The picture on screen now, and the one to bring back after [onTrimMemory] dropped it. */
    private var shownBgPath: String? = null
    private var restoreBgPath: String? = null

    /**
     * When the TV runs low on memory while another app is in front, give back the big things
     * (the 4K wallpaper is ~33 MB, the icon cache a few MB) so Android is less likely to kill
     * the launcher outright, which would make the next Home press a slow cold start.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        if (stopped && level >= TRIM_MEMORY_MODERATE) {
            bgImage.release()
            currentBg = "" // reload the wallpaper on the way back
            restoreBgPath = shownBgPath
            IconLoader.clear()
            gridSig = null
            if (BuildConfig.PERF_LOG) android.util.Log.i("LumenPerf", "trimmed memory (level $level)")
        }
    }

    override fun onStart() {
        super.onStart()
        stopped = false
        handler.post(clockTick)
        scheduleRotation()
        if (wantVideo != null && bgVideo.holder.surface?.isValid == true) playOn(bgVideo.holder)
    }

    override fun onStop() {
        stopped = true
        handler.removeCallbacks(clockTick)
        handler.removeCallbacks(slideRunnable)
        releasePlayer()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        lastShown = android.os.SystemClock.uptimeMillis()
        scheduleRefresh() // picks up apps installed or removed while we were away
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        lastShown = android.os.SystemClock.uptimeMillis()
        val setup = intent.extras?.keySet()?.any { it.startsWith("lumen.") } == true
        handleSetupExtras(intent)
        // Home pressed while already home: jump back to the first app.
        if (movingPkg == null) {
            if (setup) handler.postDelayed({ goHome() }, 400) else goHome()
        }
    }

    // ---------------------------------------------------------------- refresh

    private fun scheduleRefresh() {
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, 120)
    }

    private fun refresh() {
        val t0 = System.nanoTime()
        applyLook()
        applyBackground()
        rebuildGrid()
        updateClock()
        if (BuildConfig.PERF_LOG) android.util.Log.i("LumenPerf", "refresh ui=${(System.nanoTime() - t0) / 1000}us")
    }

    private fun typeface(): Typeface = Typeface.create(prefs.str("font"), Typeface.NORMAL)

    private fun applyLook() {
        val accent = prefs.int("accentColor")
        val scale = prefs.int("textScale") / 100f
        val tf = typeface()
        // No shadow on the clock, date and greeting: it showed as a dark box behind the text.

        greeting.visibility = if (prefs.bool("showGreeting")) View.VISIBLE else View.INVISIBLE
        greeting.typeface = Typeface.create(tf, Typeface.BOLD)
        greeting.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f * scale)

        clock.visibility = if (prefs.bool("showClock")) View.VISIBLE else View.GONE
        clock.typeface = tf
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.int("clockSize").toFloat())

        date.visibility = if (prefs.bool("showDate")) View.VISIBLE else View.GONE
        date.typeface = tf
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * scale)

        btnSystem.visibility = if (prefs.bool("showSystemButton")) View.VISIBLE else View.GONE
        network.visibility = if (prefs.bool("showNetwork")) View.VISIBLE else View.GONE
        btnInput.visibility = if (prefs.bool("showInputButton")) View.VISIBLE else View.GONE

        val shadeAmount = prefs.int("bottomShade")
        shade.visibility = if (shadeAmount > 0) View.VISIBLE else View.GONE
        shade.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(shadeAmount * 255 / 100, 0, 0, 0)),
        )
        for (b in listOf(network, btnSystem, btnSettings, btnInput)) {
            b.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor((accent and 0x00FFFFFF) or 0x88000000.toInt())
                })
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
        }
        moveHint.setTextColor(Color.WHITE)
    }

    private fun computeLook(favorites: Boolean = false): TileLook {
        val dm = resources.displayMetrics
        val cols = prefs.int("columns")
        val avail = dm.widthPixels - dp(64) - dp(16)
        val cell = avail / cols
        val cardW = if (favorites) cell * prefs.int("favSize") / 100
        else max(cell - dp(prefs.int("tileSpacing")), dp(40))
        val spacing = cell - cardW
        val style = prefs.str("tileStyle")
        val cardH = when (style) {
            "icon" -> cardW
            "poster" -> cardW * 3 / 2
            else -> cardW * 9 / 16
        }
        val bgAlpha = prefs.int("tileBgOpacity") * 255 / 100
        return TileLook(
            cardW = cardW,
            cardH = cardH,
            radius = minOf(cardW, cardH) * prefs.int(if (favorites) "favRadius" else "tileRadius") / 100f,
            spacing = spacing,
            tileBg = (prefs.int("tileBgColor") and 0x00FFFFFF) or (bgAlpha shl 24),
            accent = prefs.int("accentColor"),
            text = prefs.int("textColor"),
            typeface = typeface(),
            textScale = prefs.int("textScale") / 100f,
            showLabels = prefs.bool("showLabels"),
            focusScale = prefs.int("focusScale") / 100f,
            border = dp(prefs.int("focusBorder")),
            glow = if (prefs.bool("focusGlow")) dp(14).toFloat() else 0f,
            style = style,
            iconPadding = prefs.int("iconPadding") / 100f,
            shadow = prefs.bool("textShadow"),
            iconRadius = prefs.int("iconRadius"),
        )
    }

    /**
     * Builds the tile list on [worker] (querying installed apps takes ~20 ms, and rendering
     * banners 5-150 ms each), then hands it to the UI thread. Favorites' artwork is rendered
     * before the list is shown so the first frame is complete; the rest is pre-rendered after.
     * If nothing changed (the usual case when coming back Home), the grid isn't touched at all.
     */
    private fun rebuildGrid() {
        val gen = ++gridGen
        val look = computeLook()
        val favLook = computeLook(favorites = true)
        val cols = prefs.int("columns")
        val t0 = System.nanoTime()
        worker.execute {
            val items = buildItems()
            val apps = items.filterIsInstance<HomeItem.App>()
            fun warm(list: List<HomeItem.App>) = list.forEach {
                if (gen != gridGen) return
                val l = if (it.section == "fav") favLook else look
                IconLoader.load(this, it.entry, l.style, l.cardW, l.cardH, l.iconRadius)
            }
            warm(apps.filter { it.section == "fav" })
            runOnUiThread {
                if (gen == gridGen && !isDestroyed) applyItems(items, look, favLook, cols)
                if (BuildConfig.PERF_LOG) android.util.Log.i("LumenPerf", "grid ready ${(System.nanoTime() - t0) / 1000}us")
            }
            warm(apps.filter { it.section != "fav" })
        }
    }

    private fun buildItems(): MutableList<HomeItem> {
        val apps = AppRepository.load(this)
        val favs = store.favorites()
        val byPkg = apps.associateBy { it.pkg }
        val items = mutableListOf<HomeItem>()

        if (prefs.bool("showFavorites")) {
            val favEntries = favs.mapNotNull { byPkg[it] }.filter { !it.hidden }
            if (favEntries.isNotEmpty()) {
                val title = prefs.str("favoritesTitle")
                if (title.isNotBlank()) items += HomeItem.Header(title, "fav")
                favEntries.forEach { items += HomeItem.App(it, "fav") }
            }
        }
        if (prefs.bool("showAllApps")) {
            val hideFavs = prefs.bool("hideFavsInAll")
            val list = apps.filter { !it.hidden && !(hideFavs && it.pkg in favs) }
            if (list.isNotEmpty()) {
                val title = prefs.str("allAppsTitle")
                // With no title, still leave a gap so favorites read as their own row.
                if (title.isNotBlank() || items.isNotEmpty()) items += HomeItem.Header(title, "all")
                list.forEach { items += HomeItem.App(it, "all") }
            }
        }
        if (items.none { it is HomeItem.App }) {
            items.clear()
            items += HomeItem.Header("Nothing to show. Press the palette button above to choose what appears here.", "empty")
        }
        return items
    }

    private fun applyItems(items: MutableList<HomeItem>, look: TileLook, favLook: TileLook, cols: Int) {
        applyTopSpace()
        // Same apps, names, icons and look as what's on screen: skip the rebind entirely.
        val sig = items.joinToString("\n") { it.signature() } + "\n" + look.signature() + favLook.signature() + cols
        if (sig == gridSig && grid.adapter != null) return
        gridSig = sig
        layoutManager.spanCount = cols
        adapter.look = look
        adapter.favLook = favLook
        adapter.movingPkg = movingPkg
        adapter.items = items
        adapter.allHidden = shouldHideAll(currentFocus)
        if (grid.adapter == null) grid.adapter = adapter else adapter.notifyDataSetChanged()

        if (firstLoad) {
            firstLoad = false
            grid.post { focusFirstApp() }
        }
    }

    /** Called when Home is pressed while we're already in front. */
    private fun goHome() {
        grid.stopScroll()
        grid.scrollToPosition(0)
        grid.post { focusFirstApp() }
    }

    /** With "Show all apps only when you scroll down", hide them unless focus is inside the all-apps grid. */
    private fun shouldHideAll(focused: View?): Boolean {
        if (!prefs.bool("revealAllApps")) return false
        if (adapter.items.none { it is HomeItem.App && it.section == "fav" }) return false
        val holder = focused?.let { if (it.parent != null) grid.findContainingViewHolder(it) else null } ?: return true
        val item = adapter.items.getOrNull(holder.bindingAdapterPosition)
        return !(item is HomeItem.App && item.section == "all")
    }

    /**
     * The header isn't sticky: it is moved up by exactly as much as the list has scrolled,
     * measured from where the first item sits when the list is at the top.
     */
    private fun syncHeader() {
        val first = layoutManager.findViewByPosition(0)
        if (first != null && !grid.canScrollVertically(-1)) headerBaseline = first.top
        val shift = when {
            first != null && headerBaseline != Int.MIN_VALUE -> first.top - headerBaseline
            first == null && layoutManager.childCount > 0 -> -topBar.bottom
            else -> 0
        }
        topBar.translationY = shift.coerceIn(-topBar.bottom, 0).toFloat()
    }

    /** "Push apps down": start the first row at the chosen % of the screen height so the wallpaper shows. */
    private fun applyTopSpace() {
        val apply = {
            val target = resources.displayMetrics.heightPixels * prefs.int("topSpace") / 100
            // Always start below the header, which floats over the top of the list.
            val top = max(topBar.bottom + dp(12), target - grid.top)
            if (grid.paddingTop != top) grid.setPadding(grid.paddingLeft, top, grid.paddingRight, grid.paddingBottom)
        }
        if (grid.height > 0) apply() else grid.post { apply() }
    }

    private fun updateNetwork() {
        if (network.visibility != View.VISIBLE) return
        @Suppress("DEPRECATION")
        val info = try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).activeNetworkInfo
        } catch (_: Exception) { null }
        @Suppress("DEPRECATION")
        val connected = info?.isConnected == true
        @Suppress("DEPRECATION")
        val ethernet = info?.type == android.net.ConnectivityManager.TYPE_ETHERNET
        network.setImageResource(if (ethernet) R.drawable.ic_ethernet else R.drawable.ic_wifi)
        network.alpha = if (connected) 1f else 0.3f
    }

    private fun focusFirstApp() {
        val pos = adapter.items.indexOfFirst { it is HomeItem.App }
        if (pos < 0) {
            btnSettings.requestFocus()
            return
        }
        val v = layoutManager.findViewByPosition(pos)
        if (v != null) v.requestFocus() else {
            grid.scrollToPosition(pos)
            grid.post { layoutManager.findViewByPosition(pos)?.requestFocus() }
        }
    }

    private fun updateClock() {
        updateNetwork()
        val now = Date()
        clock.text = SimpleDateFormat(if (prefs.bool("clock24h")) "HH:mm" else "h:mm", Locale.getDefault()).format(now)
        date.text = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now)
        val custom = prefs.str("greeting")
        greeting.text = custom.ifBlank {
            when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
                in 5..11 -> "Good morning"
                in 12..17 -> "Good afternoon"
                in 18..22 -> "Good evening"
                else -> "Good night"
            }
        }
    }

    // ------------------------------------------------------------- background

    private val ROTATING = setOf("slideshow", "reddit", "bing", "wikimedia", "nasa")

    /** Above this brightness (0-1) behind the clock, it switches from white to black text. */
    private val LIGHT_BACKGROUND = 0.8

    private fun bgSignature(): String =
        listOf("bgType", "bgColor1", "bgColor2", "bgGradient", "bgBlur", "bgImage", "bgVideo", "slideshowVersion",
            "redditSub", "redditSort", "redditClientId")
            .let { keys -> val all = prefs.sp.all; keys.joinToString("|") { all[it].toString() } }

    private fun applyBackground() {
        dim.setBackgroundColor(Color.argb(prefs.int("bgDim") * 255 / 100, 0, 0, 0))
        updateHeaderContrast() // darkening changes how bright the wallpaper behind the clock is
        val sig = bgSignature()
        if (sig == currentBg) return
        currentBg = sig
        handler.removeCallbacks(slideRunnable)
        stopVideo()
        // Coming back after a low-memory trim: show the same picture again rather than advancing.
        val restore = restoreBgPath?.takeIf { File(it).exists() && prefs.str("bgType") in ROTATING }
        restoreBgPath = null
        if (restore != null) {
            loadBgImage(restore, sig)
            scheduleRotation()
            return
        }
        when (prefs.str("bgType")) {
            "color" -> setBg(ColorDrawable(prefs.int("bgColor1")))
            "gradient" -> setBg(gradientDrawable())
            "image" -> {
                val p = prefs.str("bgImage")
                if (p.isNotEmpty() && File(p).exists()) loadBgImage(p, sig) else setBg(gradientDrawable())
            }
            "slideshow" -> if (showSlide(advance = false)) scheduleRotation()
            "reddit", "bing", "wikimedia", "nasa" -> {
                lastOnlineError = ""
                slideRunnable.run()
            }
            "video" -> {
                val p = prefs.str("bgVideo")
                if (p.isNotEmpty() && File(p).exists()) startVideo(p) else setBg(gradientDrawable())
            }
        }
        updateHeaderContrast()
    }

    private fun gradientDrawable(): Drawable {
        val c1 = prefs.int("bgColor1")
        val c2 = prefs.int("bgColor2")
        val dir = prefs.str("bgGradient")
        if (dir == "RADIAL") {
            return GradientDrawable().apply {
                colors = intArrayOf(c2, c1)
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = resources.displayMetrics.widthPixels * 0.75f
                setGradientCenter(0.5f, 0.35f)
            }
        }
        val orientation = try { GradientDrawable.Orientation.valueOf(dir) } catch (_: Exception) { GradientDrawable.Orientation.TL_BR }
        return GradientDrawable(orientation, intArrayOf(c1, c2))
    }

    private fun setBg(d: Drawable) {
        bgImage.show(d)
        shownBg = d
        updateHeaderContrast()
    }

    /** The wallpaper on screen, to judge how bright it is behind the clock. */
    private var shownBg: Drawable? = null

    /**
     * The clock, date and header buttons are plain white, or plain black when the wallpaper
     * behind them is (nearly) white. They share one decision (from the average brightness
     * behind all of them) so they always match; the greeting, on the other side, has its own.
     */
    private fun updateHeaderContrast() {
        val right = listOf(clock, date, network, btnSystem, btnSettings, btnInput).filter { it.visibility == View.VISIBLE }
        val c = contrastColor(right)
        clock.setTextColor(c)
        date.setTextColor(c)
        for (b in listOf(network, btnSystem, btnSettings, btnInput)) b.setColorFilter(c)
        greeting.setTextColor(contrastColor(listOf(greeting)))
    }

    private fun contrastColor(views: List<View>): Int {
        val values = views.mapNotNull { brightnessBehind(it) }
        if (values.isEmpty()) return Color.WHITE
        return if (values.average() > LIGHT_BACKGROUND) Color.BLACK else Color.WHITE
    }

    /** How bright (0-1) the wallpaper is behind [v], after darkening; null if unknown (e.g. video). */
    private fun brightnessBehind(v: View): Double? {
        if (wantVideo != null || v.width == 0) return null
        val root = bgImage
        val sw = root.width.toFloat()
        val sh = root.height.toFloat()
        if (sw <= 0 || sh <= 0) return null
        // Where the text is on screen (the header can be shifted up by scrolling).
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        val rootLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)
        val left = (loc[0] - rootLoc[0]).toFloat()
        val top = (loc[1] - rootLoc[1]).toFloat()
        val lum = when (val d = shownBg) {
            is BitmapDrawable -> d.bitmap?.takeIf { !it.isRecycled }?.let { bmp ->
                // Same center-crop as WallpaperSurface: screen point -> bitmap point.
                val scale = max(sw / bmp.width, sh / bmp.height)
                val ox = (bmp.width - sw / scale) / 2f
                val oy = (bmp.height - sh / scale) / 2f
                var sum = 0.0
                var n = 0
                for (gy in 0 until 6) for (gx in 0 until 16) {
                    val x = (ox + (left + v.width * (gx + 0.5f) / 16f) / scale).toInt().coerceIn(0, bmp.width - 1)
                    val y = (oy + (top + v.height * (gy + 0.5f) / 6f) / scale).toInt().coerceIn(0, bmp.height - 1)
                    sum += luminance(bmp.getPixel(x, y))
                    n++
                }
                sum / n
            } ?: return null
            is ColorDrawable -> luminance(d.color)
            is GradientDrawable -> (luminance(prefs.int("bgColor1")) + luminance(prefs.int("bgColor2"))) / 2
            else -> return null
        }
        // The "Darken background" layer sits between the wallpaper and the text.
        return lum * (1 - prefs.int("bgDim") / 100.0)
    }

    /** Perceived brightness, 0 (black) to 1 (white). */
    private fun luminance(c: Int): Double =
        (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255.0

    private fun loadBgImage(path: String, sig: String) {
        val dm = resources.displayMetrics
        val blur = prefs.int("bgBlur")
        io.execute {
            // Decode for the TV's real resolution (4K on a 4K TV): the wallpaper surface shows it 1:1.
            val bmp = Media.decodeCover(path, bgImage.bufferWidth, bgImage.bufferHeight) ?: return@execute
            val out = if (blur > 0) Media.blur(bmp, blur) else bmp
            runOnUiThread {
                if (!isFinishing && currentBg == sig) {
                    shownBgPath = path
                    setBg(BitmapDrawable(resources, out))
                }
            }
        }
    }

    private fun startVideo(path: String) {
        wantVideo = path
        bgVideo.visibility = View.VISIBLE
        if (bgVideo.holder.surface?.isValid == true) playOn(bgVideo.holder)
    }

    private fun stopVideo() {
        wantVideo = null
        releasePlayer()
        bgVideo.visibility = View.GONE
    }

    private fun playOn(holder: SurfaceHolder) {
        val path = wantVideo ?: return
        releasePlayer()
        try {
            val mp = MediaPlayer()
            mp.setDataSource(path)
            mp.setDisplay(holder) // decoder output goes straight to the video plane, at the video's own resolution
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnPreparedListener {
                applyVideoCrop(it.videoWidth, it.videoHeight)
                it.start()
            }
            mp.setOnVideoSizeChangedListener { _, w, h -> applyVideoCrop(w, h) }
            mp.setOnErrorListener { _, _, _ -> true }
            mp.prepareAsync()
            player = mp
        } catch (_: Exception) {
            toast("This video can't be played")
        }
    }

    private fun releasePlayer() {
        player?.let { try { it.release() } catch (_: Exception) {} }
        player = null
    }

    /**
     * Center-crop: a SurfaceView stretches the video to its own bounds, so make the view as
     * large as the cropped video (overflowing the screen evenly on two sides).
     */
    private fun applyVideoCrop(vw: Int, vh: Int) {
        val root = bgVideo.parent as? View ?: return
        val w = root.width.toFloat()
        val h = root.height.toFloat()
        if (vw <= 0 || vh <= 0 || w <= 0 || h <= 0) return
        val scale = max(w / vw, h / vh)
        val lp = bgVideo.layoutParams as FrameLayout.LayoutParams
        val nw = (vw * scale).roundToInt()
        val nh = (vh * scale).roundToInt()
        if (lp.width == nw && lp.height == nh) return
        lp.width = nw
        lp.height = nh
        lp.gravity = Gravity.CENTER
        bgVideo.layoutParams = lp
    }

    // ------------------------------------------------------------------ keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val pkg = movingPkg
        if (pkg != null) {
            val cols = layoutManager.spanCount
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (event.action == KeyEvent.ACTION_DOWN) moveBy(pkg, -1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (event.action == KeyEvent.ACTION_DOWN) moveBy(pkg, 1)
                KeyEvent.KEYCODE_DPAD_UP -> if (event.action == KeyEvent.ACTION_DOWN) moveBy(pkg, -cols)
                KeyEvent.KEYCODE_DPAD_DOWN -> if (event.action == KeyEvent.ACTION_DOWN) moveBy(pkg, cols)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_MENU -> if (event.action == KeyEvent.ACTION_DOWN) endMove()
                else -> return super.dispatchKeyEvent(event)
            }
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_MENU) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val holder = currentFocus?.let { grid.findContainingViewHolder(it) }
                val item = holder?.bindingAdapterPosition?.let { adapter.items.getOrNull(it) }
                if (item is HomeItem.App) showAppMenu(item.entry, item.section) else openSettings()
            }
            return true
        }
        // This is the home screen: Back has nowhere to go.
        if (event.keyCode == KeyEvent.KEYCODE_BACK) return true
        return super.dispatchKeyEvent(event)
    }

    // -------------------------------------------------------------- app menu

    private fun showAppMenu(e: AppEntry, section: String) {
        val favs = store.favorites()
        val isFav = e.pkg in favs
        val opts = mutableListOf<Pair<String, () -> Unit>>()
        opts += "Open" to { AppRepository.launch(this, e) }
        opts += "Move" to { startMove(e.pkg, section) }
        opts += "Change icon" to { pickMedia("icon:${e.pkg}", "New icon for ${e.label}") }
        if (e.customIcon != null) opts += "Restore original icon" to { store.setCustomIcon(e.pkg, null) }
        opts += (if (isFav) "Remove from favorites" else "Add to favorites") to { store.toggleFavorite(e.pkg) }
        opts += "Rename" to {
            Dialogs.text(this, "Rename ${e.originalLabel}", e.label, e.originalLabel) { store.setCustomName(e.pkg, it) }
        }
        if (e.customName != null) opts += "Restore original name" to { store.setCustomName(e.pkg, null) }
        opts += "Hide from launcher" to {
            store.setHidden(e.pkg, true)
            toast("${e.label} hidden. Bring it back from Settings → Home screen → Hidden apps")
        }
        opts += "App info" to {
            tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${e.pkg}")))
        }
        opts += "Uninstall" to {
            tryStart(Intent(Intent.ACTION_DELETE, Uri.parse("package:${e.pkg}")))
        }
        Dialogs.list(this, e.label, opts)
    }

    private fun startMove(pkg: String, section: String) {
        movingPkg = pkg
        movingSection = section
        adapter.movingPkg = pkg
        adapter.movingSection = section
        gridSig = null
        adapter.notifyDataSetChanged()
        moveHint.visibility = View.VISIBLE
        val pos = adapter.items.indexOfFirst { it is HomeItem.App && it.section == section && it.entry.pkg == pkg }
        grid.post { layoutManager.findViewByPosition(pos)?.requestFocus() }
    }

    /** Moves the app within its row/grid (favorites or all apps) and saves the new order. */
    private fun moveBy(pkg: String, delta: Int) {
        val section = movingSection
        val visible = adapter.items.mapNotNull { (it as? HomeItem.App)?.takeIf { a -> a.section == section }?.entry?.pkg }
        val i = visible.indexOf(pkg)
        if (i < 0) return
        val j = (i + delta).coerceIn(0, visible.size - 1)
        if (i == j) return
        val reordered = visible.toMutableList().apply { removeAt(i); add(j, pkg) }
        if (section == "fav") {
            store.setFavorites(reordered + store.favorites().filter { it !in visible })
        } else {
            store.setOrder(reordered + store.order().filter { it !in visible })
        }

        val from = adapter.items.indexOfFirst { it is HomeItem.App && it.section == section && it.entry.pkg == pkg }
        val to = from + (j - i)
        val item = adapter.items.removeAt(from)
        adapter.items.add(to, item)
        adapter.notifyItemMoved(from, to)
        grid.scrollToPosition(to)
    }

    private fun endMove() {
        movingPkg = null
        adapter.movingPkg = null
        moveHint.visibility = View.GONE
        gridSig = null // the dashed "moving" border must be redrawn away
        refresh()
    }

    // ------------------------------------------------------------- navigation

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun openSystemSettings() {
        // Prefer Fire OS's own settings app; fall back to the standard Android settings screen.
        val fireSettings = packageManager.getLeanbackLaunchIntentForPackage("com.amazon.tv.settings.v2")
            ?: packageManager.getLaunchIntentForPackage("com.amazon.tv.settings.v2")
        if (fireSettings != null && tryStart(fireSettings, quiet = true)) return
        tryStart(Intent(Settings.ACTION_SETTINGS))
    }

    private fun openNetworkSettings() {
        // On Fire TV this opens Settings → Network (Wi-Fi list); ethernet shows there too.
        if (tryStart(Intent(Settings.ACTION_WIFI_SETTINGS), quiet = true)) return
        tryStart(Intent(Settings.ACTION_WIRELESS_SETTINGS), quiet = true) || run { openSystemSettings(); true }
    }

    private fun tryStart(intent: Intent, quiet: Boolean = false): Boolean = try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        if (!quiet) toast("Not available on this device")
        false
    }

    companion object {
        /** When (uptime) Lumen last came, or started coming, to the front; [HomeButtonService] checks it. */
        @Volatile var lastShown = 0L
            private set
    }
}
