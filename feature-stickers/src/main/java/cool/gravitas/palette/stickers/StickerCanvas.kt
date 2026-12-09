// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import cool.gravitas.palette.ui.StudioStyle as S
import kotlin.math.*

enum class StrokeTool { MASK_ADD, MASK_REMOVE, ERASE, RESTORE }

class StickerCanvas(context: Context, val document: StickerDocument) : View(context) {
    var tool = StrokeTool.ERASE
    var brushSize = 25f
    var onEdited: () -> Unit = {}
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var preview = document.cutout()
    private val highlightFilter = PorterDuffColorFilter(S.pink, PorterDuff.Mode.SRC_IN)
    private val clip = Path()
    private val transform = RectF()
    private var previous: PointF? = null
    private var cursor: PointF? = null
    private var beforeStroke: StickerDocument.EditState? = null
    init { contentDescription = "Sticker canvas. Paint a mask to keep parts, or erase and restore the photo."; isFocusable = true; refresh() }

    fun refresh() {
        preview.recycle(); preview = document.cutout()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        clip.rewind()
        val radius = S.dp(context, 26).toFloat()
        clip.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save(); canvas.clipPath(clip)
        val tile = 12 * resources.displayMetrics.density
        for (row in 0..ceil(height / tile).toInt()) for (col in 0..ceil(width / tile).toInt()) {
            paint.color = if ((row + col) % 2 == 0) Color.rgb(234, 229, 241) else Color.rgb(243, 239, 248)
            canvas.drawRect(col * tile, row * tile, (col + 1) * tile, (row + 1) * tile, paint)
        }
        val padding = S.dp(context, 14)
        val scale = min((width - padding * 2f) / preview.width, (height - padding * 2f) / preview.height)
        val w = preview.width * scale; val h = preview.height * scale
        transform.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        if (tool == StrokeTool.MASK_ADD || tool == StrokeTool.MASK_REMOVE || tool == StrokeTool.RESTORE) {
            paint.alpha = 42; canvas.drawBitmap(document.source, null, transform, paint); paint.alpha = 255
        }
        canvas.drawBitmap(preview, null, transform, paint)
        if ((tool == StrokeTool.MASK_ADD || tool == StrokeTool.MASK_REMOVE) && document.hasInclusion) {
            paint.colorFilter = highlightFilter; paint.alpha = 90
            canvas.drawBitmap(preview, null, transform, paint)
            paint.colorFilter = null; paint.alpha = 255
        }
        cursor?.let { point ->
            paint.style = Paint.Style.STROKE; paint.strokeWidth = S.dp(context, 2).toFloat(); paint.color = Color.WHITE
            canvas.drawCircle(point.x, point.y, brushSize * resources.displayMetrics.density, paint)
            paint.strokeWidth = resources.displayMetrics.density; paint.color = S.ink
            canvas.drawCircle(point.x, point.y, brushSize * resources.displayMetrics.density + S.dp(context, 2), paint)
            paint.style = Paint.Style.FILL
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || transform.isEmpty) return false
        if (event.actionMasked == MotionEvent.ACTION_CANCEL || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            beforeStroke?.let { document.restoreEdit(it) }
            beforeStroke = null; previous = null; cursor = null
            parent?.requestDisallowInterceptTouchEvent(false); refresh(); onEdited(); return true
        }
        val x = (event.x - transform.left) / transform.width() * preview.width
        val y = (event.y - transform.top) / transform.height() * preview.height
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!transform.contains(event.x, event.y)) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                beforeStroke = document.snapshot(); previous = PointF(x, y)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (beforeStroke == null) return false
            else -> return false
        }
        val before = previous ?: PointF(x, y)
        val radius = brushSize * resources.displayMetrics.density * preview.width / transform.width()
        val steps = max(1, (hypot(x - before.x, y - before.y) / max(1f, radius / 3)).toInt())
        for (step in 0..steps) {
            val t = step.toFloat() / steps
            val bx = before.x + (x - before.x) * t; val by = before.y + (y - before.y) * t
            when (tool) {
                StrokeTool.MASK_ADD -> document.highlight(bx, by, radius)
                StrokeTool.MASK_REMOVE -> document.highlight(bx, by, radius, true)
                StrokeTool.ERASE -> document.brush(bx, by, radius, false)
                StrokeTool.RESTORE -> document.brush(bx, by, radius, true)
            }
        }
        previous = PointF(x, y); cursor = PointF(event.x, event.y)
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            beforeStroke?.let { document.commitEdit(it) }
            beforeStroke = null; previous = null; cursor = null
            parent?.requestDisallowInterceptTouchEvent(false); onEdited(); performClick()
        }
        refresh(); return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
