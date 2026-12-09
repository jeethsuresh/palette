// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

class StickerCanvas(context: Context, val document: StickerDocument) : View(context) {
    var restore = false
    var brushSize = 25f
    var onEdited: () -> Unit = {}
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var preview = document.cutout()
    private var transform = RectF()
    private var previous: PointF? = null
    private var beforeStroke: ByteArray? = null
    init { contentDescription = "Sticker cutout canvas. Drag to erase or restore the photo." }

    fun refresh() { preview.recycle(); preview = document.cutout(); invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val tile = 16 * resources.displayMetrics.density
        for (row in 0..ceil(height / tile).toInt()) for (col in 0..ceil(width / tile).toInt()) {
            paint.color = if ((row + col) % 2 == 0) Color.rgb(235, 235, 229) else Color.rgb(250, 249, 245)
            canvas.drawRect(col * tile, row * tile, (col + 1) * tile, (row + 1) * tile, paint)
        }
        val scale = min(width.toFloat() / preview.width, height.toFloat() / preview.height)
        val w = preview.width * scale; val h = preview.height * scale
        transform.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        canvas.drawBitmap(preview, null, transform, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || transform.isEmpty) return false
        val x = (event.x - transform.left) / transform.width() * preview.width
        val y = (event.y - transform.top) / transform.height() * preview.height
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!transform.contains(event.x, event.y)) return false
                parent.requestDisallowInterceptTouchEvent(true)
                beforeStroke = document.mask.copyOf(); previous = PointF(x, y)
            }
            MotionEvent.ACTION_MOVE -> if (previous == null) return false
            MotionEvent.ACTION_UP -> {
                beforeStroke?.let { document.commitMaskEdit(it) }
                beforeStroke = null; previous = null
                parent.requestDisallowInterceptTouchEvent(false); onEdited(); performClick(); return true
            }
            MotionEvent.ACTION_CANCEL -> {
                beforeStroke?.let { document.restoreMask(it) }
                beforeStroke = null; previous = null
                parent.requestDisallowInterceptTouchEvent(false); refresh(); onEdited(); return true
            }
            else -> return false
        }
        val before = previous ?: PointF(x, y)
        val radius = brushSize * preview.width / transform.width()
        val steps = max(1, (hypot(x - before.x, y - before.y) / max(1f, radius / 3)).toInt())
        for (step in 0..steps) {
            val t = step.toFloat() / steps
            document.brush(before.x + (x - before.x) * t, before.y + (y - before.y) * t, radius, restore)
        }
        previous = PointF(x, y)
        refresh()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
