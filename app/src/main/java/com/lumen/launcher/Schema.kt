package com.lumen.launcher

enum class SType { COLOR, INT, BOOL, CHOICE, TEXT }

/**
 * One customizable setting. The same list drives the on-TV settings panel and the
 * phone web page, so adding an entry here makes it editable in both places.
 */
class Setting(
    val key: String,
    val label: String,
    val section: String,
    val type: SType,
    val default: Any,
    val min: Int = 0,
    val max: Int = 100,
    val step: Int = 1,
    val suffix: String = "",
    val options: List<Pair<String, String>> = emptyList(),
    val hint: String = "",
)

object Schema {
    const val BACKGROUND = "Background"
    const val TILES = "App tiles"
    const val LOOK = "Text & colors"
    const val HOME = "Home screen"
    const val SYSTEM = "System"

    val sections = listOf(BACKGROUND, TILES, LOOK, HOME, SYSTEM)

    private fun color(key: String, label: String, section: String, argb: Long) =
        Setting(key, label, section, SType.COLOR, argb.toInt())

    private fun int(key: String, label: String, section: String, def: Int, min: Int, max: Int, step: Int, suffix: String) =
        Setting(key, label, section, SType.INT, def, min, max, step, suffix)

    private fun bool(key: String, label: String, section: String, def: Boolean) =
        Setting(key, label, section, SType.BOOL, def)

    private fun text(key: String, label: String, section: String, def: String, hint: String = "") =
        Setting(key, label, section, SType.TEXT, def, hint = hint)

    private fun choice(key: String, label: String, section: String, def: String, vararg options: Pair<String, String>) =
        Setting(key, label, section, SType.CHOICE, def, options = options.toList())

    private val fonts = arrayOf(
        "sans-serif" to "Sans", "sans-serif-light" to "Sans light", "sans-serif-medium" to "Sans medium",
        "sans-serif-condensed" to "Condensed", "serif" to "Serif", "monospace" to "Monospace",
        "casual" to "Casual", "cursive" to "Cursive",
    )

    val all: List<Setting> = listOf(
        // Background
        choice("bgType", "Background type", BACKGROUND, "gradient",
            "color" to "Solid color", "gradient" to "Gradient", "image" to "Wallpaper (from your gallery)",
            "slideshow" to "Slideshow (cycle your gallery)", "bing" to "Bing daily photos",
            "wikimedia" to "Wikimedia picture of the day", "nasa" to "NASA space pictures",
            "reddit" to "Reddit (cycle a subreddit)", "video" to "Video"),
        color("bgColor1", "Background color", BACKGROUND, 0xFF0F2027),
        color("bgColor2", "Gradient end color", BACKGROUND, 0xFF2C5364),
        choice("bgGradient", "Gradient direction", BACKGROUND, "TL_BR",
            "TL_BR" to "Diagonal ↘", "BL_TR" to "Diagonal ↗", "TOP_BOTTOM" to "Top to bottom",
            "LEFT_RIGHT" to "Left to right", "RADIAL" to "Radial glow"),
        int("bgDim", "Darken background", BACKGROUND, 25, 0, 90, 5, "%"),
        int("bgBlur", "Blur image", BACKGROUND, 0, 0, 25, 1, ""),
        int("slideshowMinutes", "Change wallpaper every", BACKGROUND, 10, 1, 240, 1, " min"),
        text("redditSub", "Subreddit", BACKGROUND, "EarthPorn", "Name after r/, e.g. EarthPorn, wallpaper, SpacePorn"),
        choice("redditSort", "Reddit posts", BACKGROUND, "top_week",
            "hot" to "Hot right now", "top_day" to "Top today", "top_week" to "Top this week",
            "top_month" to "Top this month", "top_year" to "Top this year", "top_all" to "Top of all time"),
        text("redditClientId", "Reddit app ID", BACKGROUND, "", "Free ID from reddit.com/prefs/apps (type: installed app)"),
        int("bottomShade", "Dark shade behind apps", BACKGROUND, 0, 0, 100, 5, "%"),

        // Tiles
        choice("tileStyle", "Tile style", TILES, "banner",
            "banner" to "TV banners (wide)", "icon" to "Square icons", "poster" to "Posters (tall)"),
        int("columns", "Columns", TILES, 5, 3, 10, 1, ""),
        int("favSize", "Favorites tile size", TILES, 84, 60, 98, 2, "%"),
        int("favRadius", "Favorites corner roundness", TILES, 10, 0, 50, 2, "%"),
        int("tileRadius", "Corner roundness", TILES, 10, 0, 50, 2, "%"),
        int("tileSpacing", "Space between tiles", TILES, 18, 0, 48, 2, "dp"),
        int("iconPadding", "Icon padding", TILES, 18, 0, 35, 1, "%"),
        int("iconRadius", "Icon corner roundness", TILES, 22, 0, 50, 2, "%"),
        color("tileBgColor", "Tile background color", TILES, 0xFFFFFFFF),
        int("tileBgOpacity", "Tile background opacity", TILES, 12, 0, 100, 4, "%"),
        bool("showLabels", "Show app names", TILES, true),
        int("focusScale", "Zoom on focus", TILES, 110, 100, 130, 2, "%"),
        int("focusBorder", "Focus border width", TILES, 3, 0, 10, 1, "dp"),
        bool("focusGlow", "Shadow on focus", TILES, false),

        // Look
        color("accentColor", "Accent / focus color", LOOK, 0xFF4FC3F7),
        color("textColor", "Text color", LOOK, 0xFFFFFFFF),
        choice("font", "Font", LOOK, "sans-serif", *fonts),
        choice("settingsFont", "Settings page font", LOOK, "sans-serif", *fonts),
        int("textScale", "Text size", LOOK, 100, 60, 180, 10, "%"),
        bool("textShadow", "Text shadow", LOOK, true),

        // Home screen
        int("topSpace", "Push apps down (show wallpaper)", HOME, 0, 0, 80, 2, "%"),
        bool("showGreeting", "Show greeting", HOME, true),
        text("greeting", "Greeting text", HOME, "", "Leave empty for an automatic \"Good morning\" style greeting"),
        bool("showClock", "Show clock", HOME, true),
        bool("clock24h", "24-hour clock", HOME, false),
        bool("showDate", "Show date", HOME, true),
        int("clockSize", "Clock size", HOME, 40, 20, 120, 4, "sp"),
        bool("showFavorites", "Show favorites", HOME, true),
        text("favoritesTitle", "Favorites title", HOME, "Favorites", "Leave empty to hide the title"),
        bool("showAllApps", "Show all apps", HOME, true),
        text("allAppsTitle", "All apps title", HOME, "All apps", "Leave empty to hide the title"),
        bool("hideFavsInAll", "Hide favorites from all apps", HOME, false),
        bool("revealAllApps", "Show all apps only when you scroll down", HOME, false),
        bool("showSystemButton", "Show system settings button", HOME, true),
        bool("showNetwork", "Show network status", HOME, true),
        bool("showInputButton", "Show input switch button (Samsung TV)", HOME, false),
        text("samsungIp", "Samsung TV address", HOME, "", "IP address of your Samsung TV, e.g. 192.168.1.50. The input button sends it Home."),

        // System
        bool("interceptHome", "Take over the Home button", SYSTEM, true),
    )

    val byKey: Map<String, Setting> = all.associateBy { it.key }
}
