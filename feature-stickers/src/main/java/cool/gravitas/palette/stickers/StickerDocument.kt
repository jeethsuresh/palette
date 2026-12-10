// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import kotlin.math.*

/** Original pixels, explicit user labels and replaceable automatic results are independent. */
class StickerDocument(val source: Bitmap) {
    private val width = source.width.also { require(it in 1..1024) }
    private val height = source.height.also { require(it in 1..1024) }
    private val pixels = IntArray(width * height).also { source.getPixels(it, 0, width, 0, 0, width, height) }
    var keepMask = ByteArray(pixels.size)
        private set
    var eraseMask = ByteArray(pixels.size)
        private set
    var automaticMask: ByteArray? = null
        private set
    data class EditState(val keep: ByteArray, val erase: ByteArray, val automatic: ByteArray?) {
        val bytes get() = keep.size + erase.size + (automatic?.size ?: 0)
    }
    private val past = ArrayDeque<EditState>()
    private val future = ArrayDeque<EditState>()
    var revision = 0
        private set
    var outline = 10
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    val hasInclusion get() = keepMask.any { it.toInt() != 0 }
    val hasGuides get() = hasInclusion || eraseMask.any { it.toInt() != 0 }
    // A previous empty/partial result must never prevent another attempt.
    val canCutout get() = pixels.indices.any { Color.alpha(pixels[it]) > 0 && eraseMask[it].toInt() == 0 }

    fun snapshot() = EditState(keepMask.copyOf(), eraseMask.copyOf(), automaticMask?.copyOf())
    fun checkpoint() { remember(snapshot()) }
    private fun remember(before: EditState) { past.addLast(before); future.clear(); trimHistory() }
    private fun trimHistory() {
        while (past.size + future.size > 12 || past.sumOf { it.bytes } + future.sumOf { it.bytes } > 16 * 1024 * 1024) {
            if (past.isNotEmpty()) past.removeFirst() else future.removeFirst()
        }
    }
    fun commitEdit(before: EditState) {
        if (!before.keep.contentEquals(keepMask) || !before.erase.contentEquals(eraseMask) || !same(before.automatic, automaticMask)) remember(before)
    }
    private fun same(a: ByteArray?, b: ByteArray?) = if (a == null) b == null else b != null && a.contentEquals(b)
    fun restoreEdit(state: EditState) {
        require(state.keep.size == pixels.size && state.erase.size == pixels.size && (state.automatic == null || state.automatic.size == pixels.size))
        require(state.keep.indices.none { state.keep[it].toInt() != 0 && state.erase[it].toInt() != 0 })
        keepMask = state.keep.copyOf(); eraseMask = state.erase.copyOf(); automaticMask = state.automatic?.copyOf(); revision++
    }

    /** The latest explicit stroke wins wherever keep and erase would overlap. */
    fun brush(x: Float, y: Float, radius: Float, restore: Boolean) = paint(x, y, radius, if (restore) 0 else -1)
    fun highlight(x: Float, y: Float, radius: Float, subtract: Boolean = false) = paint(x, y, radius, if (subtract) 2 else 1)
    private fun paint(x: Float, y: Float, radius: Float, kind: Int) {
        require(x.isFinite() && y.isFinite() && radius.isFinite() && radius > 0)
        var changed = false
        for (py in max(0, floor(y - radius).toInt())..min(height - 1, ceil(y + radius).toInt())) {
            for (px in max(0, floor(x - radius).toInt())..min(width - 1, ceil(x + radius).toInt())) {
                if (hypot(px + .5f - x, py + .5f - y) > radius) continue
                val i = py * width + px
                val keep = if (kind == 1) 255.toByte() else 0.toByte()
                val erase = if (kind == -1) 255.toByte() else if (kind == 2) eraseMask[i] else 0.toByte()
                if (keepMask[i] != keep || eraseMask[i] != erase) changed = true
                keepMask[i] = keep; eraseMask[i] = erase
            }
        }
        if (changed) revision++
    }
    fun clearInclusion() { if (hasInclusion) { checkpoint(); keepMask.fill(0); revision++ } }
    fun reset() {
        if (hasGuides || automaticMask != null) {
            checkpoint(); keepMask.fill(0); eraseMask.fill(0); automaticMask = null; revision++
        }
    }
    fun undo() { if (past.isNotEmpty()) { future.addLast(snapshot()); restoreEdit(past.removeLast()); trimHistory() } }
    fun redo() { if (future.isNotEmpty()) { past.addLast(snapshot()); restoreEdit(future.removeLast()); trimHistory() } }
    fun effectiveMask() = ByteArray(pixels.size) { i ->
        when { eraseMask[i].toInt() != 0 -> 0; keepMask[i].toInt() != 0 -> 255.toByte(); else -> automaticMask?.get(i) ?: 255.toByte() }
    }
    class CutoutInput internal constructor(
        val bitmap: Bitmap, val keep: ByteArray, val erase: ByteArray, val previous: ByteArray?,
        internal val owner: StickerDocument, internal val revision: Int,
    ) : AutoCloseable {
        val hasGuides get() = keep.any { it.toInt() != 0 } || erase.any { it.toInt() != 0 }
        override fun close() { bitmap.recycle() }
    }
    /** Each round starts from the original photo, with user labels supplied separately. */
    fun prepareCutout(): CutoutInput {
        require(canCutout) { "Everything is erased. Unmark an area before running cutout again." }
        return CutoutInput(Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888), keepMask.copyOf(), eraseMask.copyOf(), automaticMask?.copyOf(), this, revision)
    }
    fun applySegmentation(input: CutoutInput, confidence: FloatArray) {
        require(input.owner === this && input.revision == revision) { "The photo changed. Run cutout again." }
        applySegmentation(confidence)
    }
    fun applySegmentation(confidence: FloatArray) {
        require(confidence.size == pixels.size && confidence.all { it.isFinite() }) { "Subject mask did not match the photo" }
        val result = ByteArray(pixels.size) { (confidence[it].coerceIn(0f, 1f) * 255).roundToInt().toByte() }
        if (!same(result, automaticMask)) { checkpoint(); automaticMask = result; revision++ }
    }
    fun cutout(): Bitmap {
        val remaining = effectiveMask()
        return Bitmap.createBitmap(IntArray(pixels.size) { i ->
            val alpha = Color.alpha(pixels[i]) * (remaining[i].toInt() and 255) / 255
            (pixels[i] and 0x00ffffff) or (alpha shl 24)
        }, width, height, Bitmap.Config.ARGB_8888)
    }
    fun guideOverlay(): Bitmap = Bitmap.createBitmap(IntArray(pixels.size) { i ->
        when { eraseMask[i].toInt() != 0 -> 0x77EC5869; keepMask[i].toInt() != 0 -> 0x88FF77A8.toInt(); else -> 0 }
    }, width, height, Bitmap.Config.ARGB_8888)

    fun render(includeOutline: Boolean = true): Bitmap {
        var left = width; var top = height; var right = -1; var bottom = -1
        val remaining = effectiveMask()
        for (i in pixels.indices) if (Color.alpha(pixels[i]) * (remaining[i].toInt() and 255) / 255 > 8) {
            val x = i % width; val y = i / width
            left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
        }
        require(right >= left && bottom >= top) { "The sticker is empty. Add a keep mark or unmark an erased area." }
        val output = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val cutout = cutout()
        val crop = android.graphics.Rect(left, top, right + 1, bottom + 1)
        val border = outline.coerceIn(0, 20)
        val scale = (512f - 2 * (border + 12)) / max(crop.width(), crop.height())
        val w = crop.width() * scale; val h = crop.height() * scale
        val destination = RectF((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (includeOutline && border > 0) {
            paint.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            // Fill the outline's disk, including thin isolated details and enclosed holes.
            for (radius in 1..border) for (step in 0 until 40) {
                val angle = step * 2 * PI / 40
                val rect = RectF(destination).apply { offset((cos(angle) * radius).toFloat(), (sin(angle) * radius).toFloat()) }
                canvas.drawBitmap(cutout, crop, rect, paint)
            }
            canvas.drawBitmap(cutout, crop, destination, paint)
        }
        paint.colorFilter = null
        canvas.drawBitmap(cutout, crop, destination, paint)
        cutout.recycle()
        return output
    }

    fun png(): ByteArray = encode(render())

    fun outlineFreePng(): ByteArray = if (outline > 0) encode(render(includeOutline = false)) else ByteArray(0)

    private fun encode(bitmap: Bitmap): ByteArray {
        return try { bitmap.encodePng() }
        finally { bitmap.recycle() }
    }
}
