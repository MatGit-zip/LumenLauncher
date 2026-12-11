package com.lumen.launcher

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.Toast

object Dialogs {
    private const val THEME = android.R.style.Theme_DeviceDefault_Dialog_Alert

    fun builder(ctx: Context): AlertDialog.Builder = AlertDialog.Builder(ctx, THEME)

    fun list(ctx: Context, title: String, options: List<Pair<String, () -> Unit>>) {
        builder(ctx).setTitle(title)
            .setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }
            .show()
    }

    fun choice(ctx: Context, title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        builder(ctx).setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), selected) { d, i -> onPick(i); d.dismiss() }
            .show()
    }

    fun text(ctx: Context, title: String, initial: String, hint: String, onOk: (String) -> Unit) {
        val input = EditText(ctx).apply {
            setText(initial)
            setSelection(initial.length)
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        val pad = dp(ctx, 20)
        val box = FrameLayout(ctx).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        builder(ctx).setTitle(title).setView(box)
            .setPositiveButton("OK") { _, _ -> onOk(input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
        input.requestFocus()
    }

    fun confirm(ctx: Context, title: String, message: String, onYes: () -> Unit) {
        builder(ctx).setTitle(title).setMessage(message)
            .setPositiveButton("Yes") { _, _ -> onYes() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun message(ctx: Context, title: String, message: String) {
        builder(ctx).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }

    private val PALETTE = longArrayOf(
        0xFFFFFFFF, 0xFFBDBDBD, 0xFF757575, 0xFF212121, 0xFF000000, 0xFF0F2027,
        0xFFF44336, 0xFFE91E63, 0xFF9C27B0, 0xFF673AB7, 0xFF3F51B5, 0xFF2196F3,
        0xFF4FC3F7, 0xFF00BCD4, 0xFF009688, 0xFF4CAF50, 0xFF8BC34A, 0xFFCDDC39,
        0xFFFFEB3B, 0xFFFFC107, 0xFFFF9800, 0xFFFF5722, 0xFF795548, 0xFF607D8B,
        0xFF1A1A2E, 0xFF16213E, 0xFF2C5364, 0xFF3A1C71, 0xFF0B3D2E, 0xFF2D132C,
    )

    fun color(ctx: Context, title: String, current: Int, onPick: (Int) -> Unit) {
        val grid = GridLayout(ctx).apply {
            columnCount = 6
            val p = dp(ctx, 16)
            setPadding(p, p, p, 0)
        }
        val size = dp(ctx, 44)
        val margin = dp(ctx, 5)
        var dialog: AlertDialog? = null
        var toFocus: View? = null
        for (c in PALETTE) {
            val color = c.toInt()
            val swatch = View(ctx).apply {
                isFocusable = true
                isClickable = true
                contentDescription = Prefs.hex(color)
                background = swatchBackground(ctx, color)
                setOnClickListener { onPick(color); dialog?.dismiss() }
            }
            if (color or 0xFF000000.toInt() == current or 0xFF000000.toInt()) toFocus = swatch
            grid.addView(swatch, GridLayout.LayoutParams().apply {
                width = size; height = size
                setMargins(margin, margin, margin, margin)
            })
        }
        dialog = builder(ctx).setTitle(title).setView(grid)
            .setNeutralButton("Custom hex…") { _, _ ->
                text(ctx, "Hex color (e.g. #FF8800)", Prefs.hex(current), "#RRGGBB") { s ->
                    val parsed = Prefs.parseColor(s)
                    if (parsed != null) onPick(parsed)
                    else Toast.makeText(ctx, "Not a valid color", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
        (toFocus ?: grid.getChildAt(0))?.requestFocus()
    }

    private fun swatchBackground(ctx: Context, color: Int): StateListDrawable {
        fun circle(stroke: Int) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(stroke, if (stroke > dp(ctx, 2)) Color.WHITE else 0x55FFFFFF)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), circle(dp(ctx, 4)))
            addState(intArrayOf(), circle(dp(ctx, 1)))
        }
    }

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
}
