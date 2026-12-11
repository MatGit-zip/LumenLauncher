package com.lumen.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in STOCK_HOMES) return
        if (!Prefs(this).bool("interceptHome")) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunch < 700) return
        lastLaunch = now
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            )
        )
    }

    override fun onInterrupt() {}

    companion object {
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
