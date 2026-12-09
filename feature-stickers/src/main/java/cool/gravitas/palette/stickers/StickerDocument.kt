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
    private val past = ArrayDeque<ByteArray>()
    private val future = ArrayDeque<ByteArray>()
    var revision = 0
        private set
    var outline = 10
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    init { require(width in 1..1024 && height in 1..1024) }

    fun checkpoint() = commitMaskEdit(mask)

    fun commitMaskEdit(before: ByteArray) {
        require(before.size == mask.size)
        past.addLast(before.copyOf())
        if (past.size > 12) past.removeFirst()
        future.clear()
        revision++
    }

    fun brush(x: Float, y: Float, radius: Float, restore: Boolean) {
        for (py in max(0, floor(y - radius - 1).toInt())..min(height - 1, ceil(y + radius + 1).toInt())) {
            for (px in max(0, floor(x - radius - 1).toInt())..min(width - 1, ceil(x + radius + 1).toInt())) {
                val coverage = (radius + .5f - hypot(px + .5f - x, py + .5f - y)).coerceIn(0f, 1f)
                if (coverage == 0f) continue
                val index = py * width + px
                val old = mask[index].toInt() and 255
                mask[index] = (old + ((if (restore) 255 else 0) - old) * coverage).roundToInt().toByte()
            }
        }
    }

    fun applySegmentation(confidence: FloatArray) {
        require(confidence.size == mask.size)
        checkpoint()
        mask = ByteArray(mask.size) { (confidence[it].coerceIn(0f, 1f) * 255).roundToInt().toByte() }
    }

    fun reset() { checkpoint(); mask.fill(255.toByte()) }
    fun undo() { if (past.isNotEmpty()) { future.addLast(mask); mask = past.removeLast(); revision++ } }
    fun redo() { if (future.isNotEmpty()) { past.addLast(mask); mask = future.removeLast(); revision++ } }
    fun restoreMask(bytes: ByteArray) { require(bytes.size == mask.size); mask = bytes.copyOf() }

    fun cutout(): Bitmap = Bitmap.createBitmap(IntArray(pixels.size) { i ->
        val alpha = Color.alpha(pixels[i]) * (mask[i].toInt() and 255) / 255
        (pixels[i] and 0x00ffffff) or (alpha shl 24)
    }, width, height, Bitmap.Config.ARGB_8888)

    fun render(): Bitmap {
        var left = width; var top = height; var right = -1; var bottom = -1
        for (i in pixels.indices) if (Color.alpha(pixels[i]) * (mask[i].toInt() and 255) / 255 > 8) {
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
