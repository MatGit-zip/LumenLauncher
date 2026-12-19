package com.lumen.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.min

/** Everything about how tiles look, computed from settings once per refresh. */
data class TileLook(
    val cardW: Int,
    val cardH: Int,
    val radius: Float,
    val spacing: Int,
    val tileBg: Int,
    val accent: Int,
    val text: Int,
    val typeface: Typeface,
    val textScale: Float,
    val showLabels: Boolean,
    val focusScale: Float,
    val border: Int,
    val glow: Float,
    val style: String,
    val iconPadding: Float,
    val shadow: Boolean,
    val iconRadius: Int,
) {
    /** For "did anything change?" checks: Typeface has no useful equals, so compare its style. */
    fun signature(): String = copy(typeface = Typeface.DEFAULT).toString() + typeface.style + typeface.hashCode()
}

sealed class HomeItem(val id: Long) {
    abstract fun signature(): String
    class Header(val title: String, key: String) : HomeItem(("h:$key").hashCode().toLong()) {
        override fun signature() = "h|$id|$title"
    }
    class App(val entry: AppEntry, val section: String) : HomeItem(("$section:${entry.pkg}").hashCode().toLong()) {
        override fun signature() = "a|$section|$entry"
    }
}

class TileHolder(
    val root: LinearLayout,
    val card: FrameLayout,
    val image: ImageView,
    val inner: TextView,
    val border: View,
    val label: TextView,
) : RecyclerView.ViewHolder(root) {
    var look: TileLook? = null
    var section = ""
    /** Which artwork this holder is waiting for, so a late background render can't land on a recycled tile. */
    var iconKey: String? = null
    /** The look/moving state the card's drawables were built for (rebuilt only when that changes). */
    var styledFor: TileLook? = null
    var styledMoving = false
}

class HeaderHolder(val text: TextView) : RecyclerView.ViewHolder(text) {
    var section = ""
}

class HomeAdapter(
    private val ctx: Context,
    private val onOpen: (AppEntry) -> Unit,
    private val onMenu: (AppEntry, String) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var items: MutableList<HomeItem> = mutableListOf()
    lateinit var look: TileLook
    /** Favorites can be bigger/rounder than the rest. */
    lateinit var favLook: TileLook
    /** When true, the all-apps rows are invisible (until you scroll down to them). */
    var allHidden = false
    var movingPkg: String? = null
    var movingSection = "fav"

    /** Renders artwork that isn't cached yet, so scrolling never waits on it. */
    private val iconPool = backgroundExecutor(2)
    private val main = Handler(Looper.getMainLooper())

    init {
        setHasStableIds(true)
    }

    fun shutdown() = iconPool.shutdownNow()

    override fun getItemId(position: Int) = items[position].id
    override fun getItemCount() = items.size
    override fun getItemViewType(position: Int) = if (items[position] is HomeItem.Header) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 0) {
            val tv = TextView(ctx).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                isFocusable = false
            }
            return HeaderHolder(tv)
        }
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true
            isClickable = true
            clipChildren = false
            clipToPadding = false
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val card = FrameLayout(ctx)
        val image = ImageView(ctx)
        card.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val inner = TextView(ctx).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(inner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        val border = View(ctx)
        card.addView(border, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(card, LinearLayout.LayoutParams(10, 10))
        val label = TextView(ctx).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        root.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return TileHolder(root, card, image, inner, border, label)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = items[position]
        val l = if (item is HomeItem.App && item.section == "fav") favLook else look
        if (holder is HeaderHolder && item is HomeItem.Header) {
            holder.section = if (item.id == ("h:fav").hashCode().toLong()) "fav" else "all"
            holder.text.alpha = if (allHidden && holder.section == "all") 0f else 1f
            holder.text.apply {
                text = item.title
                setTextColor(l.text)
                typeface = Typeface.create(l.typeface, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f * l.textScale)
                if (item.title.isEmpty()) setPadding(0, dp(12), 0, 0)
                else setPadding(l.spacing / 2, if (position == 0) 0 else dp(18), 0, dp(4))
                setShadowLayer(if (l.shadow) 6f else 0f, 0f, 2f, 0xAA000000.toInt())
            }
            return
        }
        if (holder !is TileHolder || item !is HomeItem.App) return
        val e = item.entry
        holder.look = l
        holder.section = item.section
        holder.root.alpha = if (allHidden && item.section == "all") 0f else 1f

        holder.root.setPadding(l.spacing / 2, l.spacing / 2, l.spacing / 2, l.spacing / 2)
        val lp = holder.card.layoutParams
        if (lp.width != l.cardW || lp.height != l.cardH) {
            lp.width = l.cardW
            lp.height = l.cardH
            holder.card.layoutParams = lp
        }
        val moving = movingPkg == e.pkg && item.section == movingSection
        if (holder.styledFor != l || holder.styledMoving != moving) {
            holder.styledFor = l
            holder.styledMoving = moving
            holder.card.background = GradientDrawable().apply {
                cornerRadius = l.radius
                setColor(l.tileBg)
            }
            holder.card.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, l.radius)
                }
            }
            holder.card.clipToOutline = true
            holder.border.background = GradientDrawable().apply {
                cornerRadius = l.radius
                setColor(Color.TRANSPARENT)
                if (moving) setStroke(dp(4), l.accent, dp(10).toFloat(), dp(6).toFloat())
                else setStroke(l.border, l.accent)
            }
        }

        val key = IconLoader.key(e, l.style, l.cardW, l.cardH, l.iconRadius)
        holder.iconKey = key
        val cached = IconLoader.peek(key)
        if (cached != null) {
            showArt(holder, e, l, cached.first, cached.second)
        } else {
            // Not rendered yet: show the empty card now, the artwork as soon as it's ready.
            holder.image.setImageDrawable(null)
            holder.inner.visibility = View.GONE
            iconPool.execute {
                val (bmp, fill) = try {
                    IconLoader.load(ctx, e, l.style, l.cardW, l.cardH, l.iconRadius)
                } catch (_: Exception) {
                    return@execute
                }
                main.post {
                    if (holder.iconKey == key) {
                        showArt(holder, e, l, bmp, fill)
                        updateElevation(holder, holder.root.hasFocus())
                    }
                }
            }
        }

        holder.label.apply {
            visibility = if (l.showLabels) View.VISIBLE else View.GONE
            text = e.label
            setTextColor(l.text)
            typeface = l.typeface
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * l.textScale)
            setPadding(0, dp(6), 0, 0)
            setShadowLayer(if (l.shadow) 5f else 0f, 0f, 1.5f, 0xAA000000.toInt())
        }

        holder.root.contentDescription = e.label
        holder.root.setOnClickListener { onOpen(e) }
        holder.root.setOnLongClickListener { onMenu(e, item.section); true }
        holder.root.setOnFocusChangeListener { _, f -> applyFocus(holder, f, moving, true) }
        applyFocus(holder, holder.root.hasFocus(), moving, false)
    }

    private fun showArt(holder: TileHolder, e: AppEntry, l: TileLook, bmp: Bitmap, fill: Boolean) {
        holder.image.setImageDrawable(BitmapDrawable(ctx.resources, bmp))
        if (fill) {
            holder.image.scaleType = ImageView.ScaleType.CENTER_CROP
            holder.image.setPadding(0, 0, 0, 0)
            holder.inner.visibility = View.GONE
        } else {
            holder.image.scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = (min(l.cardW, l.cardH) * l.iconPadding).toInt()
            if (l.style == "icon" || l.showLabels) {
                // Centered icon; the name (if shown) sits below the tile, so don't repeat it inside.
                val extra = if (l.style == "icon") 0 else (l.cardH * 0.12f).toInt()
                holder.image.setPadding(pad, pad + extra, pad, pad + extra)
                holder.inner.visibility = View.GONE
            } else {
                // Names below tiles are off: put the name inside wide/tall tiles that have no artwork.
                holder.image.setPadding(pad, pad, pad, (l.cardH * 0.3f).toInt())
                holder.inner.visibility = View.VISIBLE
                holder.inner.text = e.label
                holder.inner.setTextColor(l.text)
                holder.inner.typeface = l.typeface
                holder.inner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * l.textScale)
                holder.inner.setPadding(dp(6), 0, dp(6), (l.cardH * 0.08f).toInt())
            }
        }

    }

    /** Fades the all-apps rows in or out without rebinding. */
    fun setAllHidden(grid: RecyclerView, hidden: Boolean) {
        if (allHidden == hidden) return
        allHidden = hidden
        val target = if (hidden) 0f else 1f
        for (i in 0 until grid.childCount) {
            when (val h = grid.getChildViewHolder(grid.getChildAt(i))) {
                is TileHolder -> if (h.section == "all") h.root.animate().alpha(target).setDuration(220).start()
                is HeaderHolder -> if (h.section == "all") h.text.animate().alpha(target).setDuration(220).start()
            }
        }
    }

    private fun applyFocus(h: TileHolder, focused: Boolean, moving: Boolean, animate: Boolean) {
        val l = h.look ?: look
        val s = if (focused) l.focusScale else 1f
        h.border.visibility = if (focused || moving) View.VISIBLE else View.INVISIBLE
        h.root.translationZ = if (focused) 1f else 0f
        updateElevation(h, focused)
        h.label.alpha = if (focused || !l.showLabels) 1f else 0.8f
        if (animate) {
            h.root.animate().scaleX(s).scaleY(s).setDuration(140).start()
        } else {
            h.root.scaleX = s
            h.root.scaleY = s
        }
    }

    private fun updateElevation(h: TileHolder, focused: Boolean) {
        val l = h.look ?: look
        // A shadow behind a see-through tile shows up as a dark box, so only lift opaque tiles.
        val opaque = h.image.drawable != null && h.inner.visibility == View.GONE &&
            h.image.scaleType == ImageView.ScaleType.CENTER_CROP || Color.alpha(l.tileBg) == 255
        h.card.elevation = if (focused && opaque) l.glow else 0f
    }

    private fun dp(v: Int) = Dialogs.dp(ctx, v)
}
