package app.flexdroid.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.flexdroid.model.Patch

/** The colours a patch card can have, and a small control to choose one. */
object Gradients {

    private fun pair(start: String, end: String) = intArrayOf(Color.parseColor(start), Color.parseColor(end))

    private val ALL = listOf(
        pair("#C471ED", "#8B3FE8"),
        pair("#21D4C6", "#5B7FE8"),
        pair("#F6C56B", "#F2817F"),
        pair("#4FD18B", "#1FA2C4"),
        pair("#FF8FB1", "#F2596B"),
        pair("#7FA8FF", "#5A5CE6")
    )

    val count: Int get() = ALL.size

    /** The colour the user chose, or a stable one derived from the id. */
    fun indexFor(patch: Patch): Int =
        if (patch.color in ALL.indices) patch.color else (patch.id.hashCode() and Int.MAX_VALUE) % ALL.size

    /** The main colour of a choice, used for outlines and text. */
    fun color(index: Int): Int = ALL[index.coerceIn(0, ALL.lastIndex)][0]

    fun drawable(index: Int, radius: Float): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, ALL[index.coerceIn(0, ALL.lastIndex)]).apply {
            cornerRadius = radius
        }

    /** A row of colour dots; the chosen one is drawn larger. */
    class Picker(context: Context, selected: Int) {

        var selected: Int = selected.coerceIn(0, ALL.lastIndex)
            private set

        private val dots = ArrayList<View>()

        val view: LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val density = resources.displayMetrics.density
            val size = (34 * density).toInt()
            val gap = (5 * density).toInt()
            setPadding(0, (16 * density).toInt(), 0, (8 * density).toInt())
            for (index in ALL.indices) {
                val dot = View(context)
                dot.background = drawable(index, size.toFloat())
                dot.setOnClickListener {
                    this@Picker.selected = index
                    mark()
                }
                val params = LinearLayout.LayoutParams(size, size)
                params.setMargins(gap, 0, gap, 0)
                addView(dot, params)
                dots += dot
            }
        }

        init {
            mark()
        }

        private fun mark() {
            dots.forEachIndexed { index, dot ->
                val chosen = index == selected
                dot.scaleX = if (chosen) 1.25f else 0.85f
                dot.scaleY = if (chosen) 1.25f else 0.85f
                dot.alpha = if (chosen) 1f else 0.6f
            }
        }
    }
}
