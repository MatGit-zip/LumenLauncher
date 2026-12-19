package com.lumen.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Draws the wallpaper on its own surface at the TV's *physical* resolution.
 *
 * Fire OS renders every app's UI at 1920x1080 and upscales it to the 4K output, which makes
 * photos look soft. A SurfaceView's buffer, like a video player's, is composited separately, so
 * giving it a 3840x2160 buffer shows the wallpaper pixel-for-pixel on a 4K TV. Tiles and text
 * are still drawn by the normal 1080p UI on top of it.
 */
class WallpaperSurface @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) :
    SurfaceView(ctx, attrs), SurfaceHolder.Callback {

    /** Size of the buffer we draw into: the physical display size when it's larger than the UI. */
    val bufferWidth: Int
    val bufferHeight: Int

    private var current: Drawable? = null
    private var previous: Drawable? = null
    private var fade = 1f
    private var animator: ValueAnimator? = null
    private var ready = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val src = Rect()
    private val dst = RectF()

    val hasContent: Boolean get() = current != null

    init {
        val (w, h) = physicalSize(ctx)
        bufferWidth = w
        bufferHeight = h
        holder.addCallback(this)
        if (w > 0 && h > 0) holder.setFixedSize(w, h)
    }

    /** Shows [d] (center-cropped), cross-fading from the previous wallpaper. */
    fun show(d: Drawable, crossFade: Boolean = true) {
        animator?.cancel()
        previous = if (crossFade) current else null
        current = d
        if (previous == null || !ready) {
            fade = 1f
            previous = null
            draw()
            return
        }
        fade = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 600
            addUpdateListener {
                fade = it.animatedValue as Float
                draw()
            }
            start()
        }
    }

    /** Forgets the pictures (to free memory while in the background); call [show] again before returning. */
    fun release() {
        animator?.cancel()
        current = null
        previous = null
        fade = 1f
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        ready = true
        draw()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = draw()

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        ready = false
        animator?.cancel()
        previous = null
        fade = 1f
    }

    private fun draw() {
        if (!ready) return
        val canvas = try {
            if (Build.VERSION.SDK_INT >= 23) holder.lockHardwareCanvas() else holder.lockCanvas()
        } catch (_: Exception) {
            null
        } ?: return
        try {
            canvas.drawColor(Color.BLACK, PorterDuff.Mode.SRC)
            previous?.let { if (fade < 1f) drawCover(canvas, it, 255) }
            current?.let { drawCover(canvas, it, (fade * 255).roundToInt()) }
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
        if (fade >= 1f) previous = null
    }

    /** Like ImageView's centerCrop, at buffer resolution. */
    private fun drawCover(canvas: Canvas, d: Drawable, alpha: Int) {
        val cw = canvas.width
        val ch = canvas.height
        val bmp = (d as? BitmapDrawable)?.bitmap
        if (bmp != null && !bmp.isRecycled) {
            val scale = max(cw.toFloat() / bmp.width, ch.toFloat() / bmp.height)
            val sw = (cw / scale).roundToInt().coerceAtMost(bmp.width)
            val sh = (ch / scale).roundToInt().coerceAtMost(bmp.height)
            val sx = (bmp.width - sw) / 2
            val sy = (bmp.height - sh) / 2
            src.set(sx, sy, sx + sw, sy + sh)
            dst.set(0f, 0f, cw.toFloat(), ch.toFloat())
            paint.alpha = alpha
            canvas.drawBitmap(bmp, src, dst, paint)
            return
        }
        // Colors and gradients are defined in UI pixels: scale them up to the buffer.
        val vw = if (width > 0) width else cw
        val vh = if (height > 0) height else ch
        canvas.save()
        canvas.scale(cw.toFloat() / vw, ch.toFloat() / vh)
        d.setBounds(0, 0, vw, vh)
        d.alpha = alpha
        d.draw(canvas)
        canvas.restore()
    }

    companion object {
        /** The real output resolution (e.g. 3840x2160), even when the UI is scaled to 1080p. */
        fun physicalSize(ctx: Context): Pair<Int, Int> {
            @Suppress("DEPRECATION")
            val display = (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
            if (Build.VERSION.SDK_INT >= 23) {
                val m = display.mode
                val w = max(m.physicalWidth, m.physicalHeight)
                val h = minOf(m.physicalWidth, m.physicalHeight)
                if (w > 0 && h > 0) return w to h
            }
            val dm = ctx.resources.displayMetrics
            return max(dm.widthPixels, dm.heightPixels) to minOf(dm.widthPixels, dm.heightPixels)
        }
    }
}
