package app.flexdroid.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import app.flexdroid.R

/** The red band with "Delete" that Flex shows behind a row pulled to the left. */
class DeleteBand {
    private val red = Paint().apply { color = 0xFFE53935.toInt() }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.RIGHT
        isFakeBoldText = true
    }

    /** Draws the band in the space the row left free; [dX] is how far it was pulled (negative). */
    fun draw(canvas: Canvas, row: View, dX: Float) {
        if (dX >= 0) return
        val metrics = row.resources.displayMetrics
        val left = row.right + dX
        canvas.drawRect(left, row.top.toFloat(), row.right.toFloat(), row.bottom.toFloat(), red)
        word.textSize = 15f * metrics.scaledDensity
        canvas.save()
        canvas.clipRect(left, row.top.toFloat(), row.right.toFloat(), row.bottom.toFloat())
        canvas.drawText(
            row.context.getString(R.string.delete),
            row.right - 20f * metrics.density,
            (row.top + row.bottom) / 2f - (word.ascent() + word.descent()) / 2f,
            word
        )
        canvas.restore()
    }
}
