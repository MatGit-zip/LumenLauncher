package com.lumen.launcher

import android.content.Context
import org.json.JSONObject

/** Ready-made looks. Applying one only changes layout/style settings; wallpaper, favorites and app tweaks are kept. */
object Presets {
    val all: List<Pair<String, String>> = listOf(
        "cinematic" to "Cinematic: wallpaper with one row of apps at the bottom",
        "grid" to "Classic: greeting, clock and a full app grid",
    )

    private val values = mapOf(
        "cinematic" to JSONObject()
            .put("bgDim", 0).put("bgBlur", 0).put("bottomShade", 75)
            .put("tileStyle", "banner").put("columns", 5).put("tileRadius", 14).put("tileSpacing", 30).put("iconRadius", 24)
            .put("favSize", 90).put("favRadius", 20).put("revealAllApps", true)
            .put("iconPadding", 22).put("tileBgColor", "#3A3F47").put("tileBgOpacity", 100)
            .put("showLabels", false).put("focusScale", 110).put("focusBorder", 0).put("focusGlow", false)
            .put("textColor", "#C8C8C8").put("font", "sans-serif").put("textScale", 100).put("textShadow", true)
            .put("topSpace", 68).put("showGreeting", false).put("showClock", true).put("showDate", false)
            .put("clockSize", 22).put("showFavorites", true).put("favoritesTitle", "")
            .put("showAllApps", true).put("allAppsTitle", "").put("hideFavsInAll", true)
            .put("showSystemButton", true).put("showNetwork", true),
        "grid" to JSONObject()
            .put("bgDim", 25).put("bottomShade", 0)
            .put("tileStyle", "banner").put("columns", 5).put("tileRadius", 10).put("tileSpacing", 18)
            .put("iconPadding", 18).put("tileBgColor", "#FFFFFF").put("tileBgOpacity", 12)
            .put("showLabels", true).put("focusScale", 110).put("focusBorder", 3).put("focusGlow", false)
            .put("textColor", "#FFFFFF").put("topSpace", 0).put("showGreeting", true).put("showClock", true)
            .put("showDate", true).put("clockSize", 40).put("favoritesTitle", "Favorites")
            .put("allAppsTitle", "All apps").put("hideFavsInAll", false)
            .put("favSize", 84).put("favRadius", 10).put("revealAllApps", false),
    )

    fun apply(ctx: Context, id: String): Boolean {
        val v = values[id] ?: return false
        Prefs(ctx).applyJson(v)
        return true
    }
}
