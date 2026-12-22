package com.lumen.launcher

import android.accessibilityservice.AccessibilityService
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Fire OS always sends the Home button to Amazon's own home screen. This service notices
 * when that screen comes to the front and immediately opens Lumen instead.
 * It only reads the package name of the window that opened; nothing else.
 */
class HomeButtonService : AccessibilityService() {
    private var lastLaunch = 0L
    private val handler = Handler(Looper.getMainLooper())

    /** The system didn't open Lumen (no network, for example): ask the slower, ordinary way. */
    private val fallback = Runnable {
        cancelSystemLaunch()
        if (MainActivity.lastShown < lastLaunch) startActivity(homeIntent())
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in STOCK_HOMES) return
        if (!Prefs(this).bool("interceptHome")) return
        // A late report about Amazon's window from before Lumen came up: acting on it would open Lumen
        // a second time, possibly over an app the user has just started.
        if (canLaunchThroughSystem && event.eventTime < MainActivity.lastShown) return
        val now = SystemClock.uptimeMillis()
        if (now - lastLaunch < 700) return
        // Lumen is already on its way; if it doesn't make it, the fallback takes over.
        if (canLaunchThroughSystem && MainActivity.lastShown < lastLaunch && now - lastLaunch < FALLBACK_MS) return
        lastLaunch = now
        handler.removeCallbacks(fallback)
        if (launchThroughSystem()) handler.postDelayed(fallback, FALLBACK_MS) else startActivity(homeIntent())
    }

    override fun onInterrupt() {}

    override fun onServiceConnected() {
        // Drop a request left behind if we were killed while waiting for a network.
        if (canLaunchThroughSystem) cancelSystemLaunch()
    }

    override fun onDestroy() {
        handler.removeCallbacks(fallback)
        if (canLaunchThroughSystem) cancelSystemLaunch()
        super.onDestroy()
    }

    private fun homeIntent() = Intent(this, MainActivity::class.java).addFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
    )

    /**
     * For about 5 seconds after a Home press, Android holds back activities that apps start
     * themselves, which left Amazon's screen up all that time on Fire OS 7. Launches sent by the
     * system aren't held back, so we register Lumen's launch as a "network is available"
     * notification: with a network up, the system sends it right away, and only once.
     */
    private fun launchThroughSystem(): Boolean {
        if (!canLaunchThroughSystem) return false
        return try {
            getSystemService(ConnectivityManager::class.java)
                .registerNetworkCallback(NetworkRequest.Builder().build(), systemLaunch())
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun systemLaunch(): PendingIntent = PendingIntent.getActivity(
        this, 0, homeIntent(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Without this, a network coming back later would open Lumen over whatever is playing. */
    private fun cancelSystemLaunch() {
        try {
            getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(systemLaunch())
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val FALLBACK_MS = 1500L

        /** Only where the delay was measured (Android 9 / Fire OS 7) and older versions with the same API. */
        private val canLaunchThroughSystem = Build.VERSION.SDK_INT in 23..28

        private val STOCK_HOMES = setOf(
            "com.amazon.tv.launcher",          // Fire TV home (note: com.amazon.firebat is Prime Video, not a home screen)
            "com.google.android.tvlauncher",   // Google TV / Android TV (handy for testing)
            "com.google.android.leanbacklauncher",
        )

        fun isEnabled(ctx: Context): Boolean {
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return enabled.split(':').any { it.startsWith(ctx.packageName + "/") }
        }
    }
}
