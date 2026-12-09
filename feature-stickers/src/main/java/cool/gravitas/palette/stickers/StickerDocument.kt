// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import kotlin.math.*

/** Bounded mask history keeps editing independent of the UI and the saved media library. */
class StickerDocument(val source: Bitmap) {
    private val width = source.width.also { require(it in 1..1024) }
    private val height = source.height.also { require(it in 1..1024) }
    private val pixels = IntArray(width * height).also { source.getPixels(it, 0, width, 0, 0, width, height) }
    var mask = ByteArray(pixels.size) { 255.toByte() }
        private set
    var inclusionMask: ByteArray? = null
        private set
    data class EditState(val pixels: ByteArray, val inclusion: ByteArray?)
    private val past = ArrayDeque<EditState>()
    private val future = ArrayDeque<EditState>()
    var revision = 0
        private set
    var outline = 10
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    init { require(width in 1..1024 && height in 1..1024) }

    val hasInclusion get() = inclusionMask != null
    val hasContent get() = pixels.indices.any { Color.alpha(pixels[it]) * min(mask[it].toInt() and 255, inclusionMask?.get(it)?.toInt()?.and(255) ?: 255) > 0 }
    fun snapshot() = EditState(mask.copyOf(), inclusionMask?.copyOf())
    fun checkpoint() { remember(snapshot()) }

    private fun remember(before: EditState) {
        past.addLast(before)
        if (past.size > 12) past.removeFirst()
        future.clear()
        revision++
    }

    fun commitEdit(before: EditState) {
        if (!before.pixels.contentEquals(mask) || !sameInclusion(before.inclusion, inclusionMask)) remember(before)
    }

    private fun sameInclusion(a: ByteArray?, b: ByteArray?) = if (a == null) b == null else b != null && a.contentEquals(b)

    fun restoreEdit(state: EditState) {
        require(state.pixels.size == mask.size && (state.inclusion == null || state.inclusion.size == mask.size))
        mask = state.pixels.copyOf(); inclusionMask = state.inclusion?.copyOf()
    }

    fun commitMaskEdit(before: ByteArray) {
        require(before.size == mask.size)
        remember(EditState(before.copyOf(), inclusionMask?.copyOf()))
    }

    fun brush(x: Float, y: Float, radius: Float, restore: Boolean) {
        brushInto(mask, x, y, radius, restore)
    }

    fun highlight(x: Float, y: Float, radius: Float, subtract: Boolean = false) {
        if (inclusionMask == null) {
            if (subtract) return
            inclusionMask = ByteArray(mask.size)
        }
        brushInto(requireNotNull(inclusionMask), x, y, radius, !subtract)
    }

    private fun brushInto(target: ByteArray, x: Float, y: Float, radius: Float, restore: Boolean) {
        require(x.isFinite() && y.isFinite() && radius.isFinite() && radius > 0)
        for (py in max(0, floor(y - radius - 1).toInt())..min(height - 1, ceil(y + radius + 1).toInt())) {
            for (px in max(0, floor(x - radius - 1).toInt())..min(width - 1, ceil(x + radius + 1).toInt())) {
                val coverage = (radius + .5f - hypot(px + .5f - x, py + .5f - y)).coerceIn(0f, 1f)
                if (coverage == 0f) continue
                val index = py * width + px
                val old = target[index].toInt() and 255
                target[index] = (old + ((if (restore) 255 else 0) - old) * coverage).roundToInt().toByte()
            }
        }
    }

    fun applySegmentation(confidence: FloatArray) {
        require(confidence.size == mask.size && confidence.all { it.isFinite() })
        val remaining = effectiveMask()
        val result = ByteArray(mask.size) { min(remaining[it].toInt() and 255, (confidence[it].coerceIn(0f, 1f) * 255).roundToInt()).toByte() }
        checkpoint()
        mask = result
    }

    fun clearInclusion() { if (inclusionMask != null) { checkpoint(); inclusionMask = null } }
    fun reset() { checkpoint(); mask.fill(255.toByte()); inclusionMask = null }
    fun undo() { if (past.isNotEmpty()) { future.addLast(snapshot()); restoreEdit(past.removeLast()); revision++ } }
    fun redo() { if (future.isNotEmpty()) { past.addLast(snapshot()); restoreEdit(future.removeLast()); revision++ } }
    fun restoreMask(bytes: ByteArray) { require(bytes.size == mask.size); mask = bytes.copyOf() }
    fun restoreInclusion(bytes: ByteArray?) { require(bytes == null || bytes.size == mask.size); inclusionMask = bytes?.copyOf() }

    fun effectiveMask() = ByteArray(mask.size) { min(mask[it].toInt() and 255, inclusionMask?.get(it)?.toInt()?.and(255) ?: 255).toByte() }

    class CutoutInput internal constructor(
        val bitmap: Bitmap, internal val bounds: android.graphics.Rect,
        internal val remaining: ByteArray, internal val owner: StickerDocument, internal val revision: Int,
    ) : AutoCloseable { override fun close() { bitmap.recycle() } }

    /** Crop the remaining photo and replace excluded RGB, rather than hiding it only in alpha. */
    fun prepareCutout(): CutoutInput {
        val remaining = effectiveMask()
        var left = width; var top = height; var right = -1; var bottom = -1
        for (i in pixels.indices) if (Color.alpha(pixels[i]) * (remaining[i].toInt() and 255) > 0) {
            left = min(left, i % width); right = max(right, i % width)
            top = min(top, i / width); bottom = max(bottom, i / width)
        }
        require(right >= left && bottom >= top) { "Nothing selected yet. Paint a mask or restore part of the photo." }
        val bounds = android.graphics.Rect(max(0, left - 12), max(0, top - 12), min(width, right + 13), min(height, bottom + 13))
        val input = IntArray(bounds.width() * bounds.height()) { i ->
            val index = (bounds.top + i / bounds.width()) * width + bounds.left + i % bounds.width()
            val pixel = pixels[index]
            val alpha = Color.alpha(pixel) * (remaining[index].toInt() and 255) / 255
            fun matte(channel: Int) = (channel * alpha + 236 * (255 - alpha)) / 255
            Color.rgb(matte(Color.red(pixel)), matte(Color.green(pixel)), matte(Color.blue(pixel)))
        }
        return CutoutInput(Bitmap.createBitmap(input, bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888), bounds, remaining, this, revision)
    }

    fun applySegmentation(input: CutoutInput, confidence: FloatArray) {
        require(input.owner === this && input.revision == revision) { "The photo changed. Run cutout again." }
        val bounds = input.bounds
        require(confidence.size == bounds.width() * bounds.height() && confidence.all { it.isFinite() }) { "Subject mask did not match the remaining photo" }
        val result = ByteArray(mask.size)
        for (i in confidence.indices) {
            val index = (bounds.top + i / bounds.width()) * width + bounds.left + i % bounds.width()
            result[index] = min(input.remaining[index].toInt() and 255, (confidence[i].coerceIn(0f, 1f) * 255).roundToInt()).toByte()
        }
        checkpoint(); mask = result
    }

    fun cutout(): Bitmap {
        val remaining = effectiveMask()
        return Bitmap.createBitmap(IntArray(pixels.size) { i ->
        val alpha = Color.alpha(pixels[i]) * (remaining[i].toInt() and 255) / 255
        (pixels[i] and 0x00ffffff) or (alpha shl 24)
    }, width, height, Bitmap.Config.ARGB_8888)
    }

    fun render(): Bitmap {
        var left = width; var top = height; var right = -1; var bottom = -1
        val remaining = effectiveMask()
        for (i in pixels.indices) if (Color.alpha(pixels[i]) * (remaining[i].toInt() and 255) / 255 > 8) {
            val x = i % width; val y = i / width
            left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
        }
        require(right >= left && bottom >= top) { "The sticker is empty. Restore part of the photo first." }
        val output = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val cutout = cutout()
        val crop = android.graphics.Rect(left, top, right + 1, bottom + 1)
        val border = outline.coerceIn(0, 20)
        val scale = (512f - 2 * (border + 12)) / max(crop.width(), crop.height())
        val w = crop.width() * scale; val h = crop.height() * scale
        val destination = RectF((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (border > 0) {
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

    fun png(): ByteArray {
        val bitmap = render()
        return try { ByteArrayOutputStream().use { output -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)); output.toByteArray() } }
        finally { bitmap.recycle() }
    }
}
