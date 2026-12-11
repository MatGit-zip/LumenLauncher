package com.lumen.launcher

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Shows the QR code + link for customizing the launcher from a phone. */
object RemoteSetup {

    /** [anchor] (e.g. "app=com.netflix.ninja") makes the phone page jump straight to that item. */
    fun show(activity: Activity, onClose: (() -> Unit)? = null, anchor: String? = null) {
        val server = try {
            WebConfigServer.ensure(activity)
        } catch (e: Exception) {
            Dialogs.message(activity, "Couldn't start", "Phone access couldn't start: ${e.message}")
            return
        }
        val url = server.url()?.let { if (anchor != null) "$it&$anchor" else it }
        if (url == null) {
            Dialogs.message(activity, "No network", "Connect your Fire TV to Wi-Fi or Ethernet, then try again.")
            return
        }
        val dp = { v: Int -> Dialogs.dp(activity, v) }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }
        box.addView(ImageView(activity).apply { setImageBitmap(qr(url, dp(200))) },
            LinearLayout.LayoutParams(dp(200), dp(200)))
        box.addView(TextView(activity).apply {
            text = "1. Connect your phone to the same Wi-Fi as this TV.\n" +
                "2. Scan the code with your camera, or open:\n\n$url\n\n" +
                "Pick a photo from your phone or paste an image link. " +
                "Changes appear on the TV right away. The same page lets you change every setting."
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(24), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        Dialogs.builder(activity).setTitle("Customize from your phone")
            .setView(box)
            .setPositiveButton("Done") { _, _ -> onClose?.invoke() }
            .setNegativeButton("Turn off phone access") { _, _ ->
                WebConfigServer.stop()
                onClose?.invoke()
            }
            .setOnCancelListener { onClose?.invoke() }
            .show()
    }

    private fun qr(text: String, size: Int): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size) { i -> if (matrix.get(i % size, i / size)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }
}
