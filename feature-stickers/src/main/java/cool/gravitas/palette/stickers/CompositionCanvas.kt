// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import cool.gravitas.palette.ui.StudioStyle as S
import kotlin.math.hypot

internal class CompositionCanvas(
    context: Context,
    private val composition: StickerComposition,
    private val onSelectionChanged: () -> Unit,
) : View(context) {
    private val board = RectF()
    private val selection = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rotation = Matrix()
    private val handle = FloatArray(2)
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val scale get() = board.width() / StickerComposition.SIDE
    private var drag: Drag? = null

    private class Drag(
        val pointerId: Int,
        val index: Int,
        val previousSelection: Int,
        val placement: StickerComposition.Placement,
        val x: Float,
        val y: Float,
        val resize: Boolean,
        var moved: Boolean = false,
    )

    init {
        isFocusable = true
        isClickable = true
        contentDescription = "Sticker workspace"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val maximumHeight = if (resources.configuration.screenHeightDp < 680) 244 else 384
        setMeasuredDimension(width, resolveSize(minOf(width, S.dp(context, maximumHeight)), heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val radius = (minOf(w, h) / 2f - 10 * density).coerceAtLeast(0f)
        board.set(w / 2f - radius, h / 2f - radius, w / 2f + radius, h / 2f + radius)
    }

    override fun onDraw(canvas: Canvas) {
        if (scale <= 0f) return
        canvas.save()
        canvas.clipRect(board)
        canvas.drawColor(Color.WHITE)
        paint.color = S.line
        val cell = board.width() / 16f
        for (row in 0 until 16) {
            for (column in (row % 2) until 16 step 2) {
                val x = board.left + column * cell
                val y = board.top + row * cell
                canvas.drawRect(x, y, x + cell, y + cell, paint)
            }
        }
        canvas.translate(board.left, board.top)
        canvas.scale(scale, scale)
        composition.draw(canvas)
        canvas.restore()

        if (isEnabled && composition.selectedIndex >= 0) {
            selectedBounds()
            canvas.save()
            canvas.rotate(composition.placement(composition.selectedIndex).rotation.toFloat(), selection.centerX(), selection.centerY())
            paint.color = S.purple
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            canvas.drawRect(selection, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(selection.right, selection.bottom, 8 * density, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(selection.right, selection.bottom, 4 * density, paint)
            canvas.restore()
        }
    }

    private fun selectedBounds() {
        composition.bounds(composition.selectedIndex, selection)
        selection.set(
            board.left + selection.left * scale, board.top + selection.top * scale,
            board.left + selection.right * scale, board.top + selection.bottom * scale,
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || scale <= 0f) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val previous = composition.selectedIndex
                if (previous >= 0) {
                    selectedBounds()
                    handle[0] = selection.right
                    handle[1] = selection.bottom
                    rotation.setRotate(composition.placement(previous).rotation.toFloat(), selection.centerX(), selection.centerY())
                    rotation.mapPoints(handle)
                }
                val resize = previous >= 0 && hypot(event.x - handle[0], event.y - handle[1]) <= 18 * density
                val hit = if (resize) previous else composition.hit((event.x - board.left) / scale, (event.y - board.top) / scale)
                if (hit < 0) return super.onTouchEvent(event)
                parent.requestDisallowInterceptTouchEvent(true)
                drag = Drag(event.getPointerId(0), hit, previous, composition.placement(hit), event.x, event.y, resize)
                select(hit)
            }
            MotionEvent.ACTION_MOVE -> {
                val gesture = drag ?: return super.onTouchEvent(event)
                val pointer = event.findPointerIndex(gesture.pointerId)
                if (pointer >= 0) applyDrag(gesture, event.getX(pointer), event.getY(pointer))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val gesture = drag ?: return super.onTouchEvent(event)
                val pointer = event.actionIndex
                if (event.getPointerId(pointer) == gesture.pointerId) {
                    applyDrag(gesture, event.getX(pointer), event.getY(pointer))
                    drag = null
                    parent.requestDisallowInterceptTouchEvent(false)
                    if (!gesture.moved) performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                val gesture = drag ?: return super.onTouchEvent(event)
                drag = null
                val start = gesture.placement
                composition.place(gesture.index, start.left, start.top, start.size)
                select(gesture.previousSelection)
            }
        }
        return true
    }

    private fun applyDrag(gesture: Drag, x: Float, y: Float) {
        if (!gesture.moved && hypot(x - gesture.x, y - gesture.y) < slop) return
        gesture.moved = true
        val dx = (x - gesture.x) / scale
        val dy = (y - gesture.y) / scale
        val start = gesture.placement
        if (gesture.resize) composition.resizeFromCorner(gesture.index, start, dx, dy)
        else composition.place(gesture.index, start.left + dx, start.top + dy, start.size)
        invalidate()
    }

    private fun select(index: Int) {
        val changed = index != composition.selectedIndex
        composition.select(index)
        if (changed) onSelectionChanged()
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val index = composition.selectedIndex
        if (index < 0 || !isEnabled) return
        info.contentDescription = "Sticker workspace, ${composition.name(index)} selected"
        for (action in Adjustment.entries) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(action.id, action.label))
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val adjustment = Adjustment.entries.firstOrNull { it.id == action }
        val index = composition.selectedIndex
        if (adjustment == null || index < 0 || !isEnabled) return super.performAccessibilityAction(action, arguments)
        val start = composition.placement(index)
        composition.place(index, start.left + adjustment.dx, start.top + adjustment.dy, start.size + adjustment.ds)
        invalidate()
        return true
    }

    private enum class Adjustment(val label: String, val dx: Float = 0f, val dy: Float = 0f, val ds: Float = 0f) {
        LEFT("Move left", dx = -24f),
        RIGHT("Move right", dx = 24f),
        UP("Move up", dy = -24f),
        DOWN("Move down", dy = 24f),
        SMALLER("Make smaller", ds = -24f),
        LARGER("Make larger", ds = 24f);

        val id get() = 0x01010000 + ordinal
    }
}
