// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import java.io.File

/** Layers share the same pixel coordinates in the workspace and the exported PNG. */
class StickerComposition {
    data class Placement(val stickerId: String, val left: Float, val top: Float, val size: Float)

    private class Artwork(val name: String, val bitmap: Bitmap, val crop: Rect) {
        val relativeWidth = crop.width().toFloat() / maxOf(crop.width(), crop.height())
        val relativeHeight = crop.height().toFloat() / maxOf(crop.width(), crop.height())
    }

    private class Layer(val artwork: Artwork, var placement: Placement) {
        fun bounds(out: RectF) = with(placement) {
            out.set(left, top, left + size * artwork.relativeWidth, top + size * artwork.relativeHeight)
        }
    }

    private val layers = mutableListOf<Layer>()
    var selectedIndex = -1
        private set
    val layerCount get() = layers.size
    val canAdd get() = layerCount < MAX_LAYERS
    val placements get() = layers.map { it.placement }

    fun name(index: Int): String = layers[index].artwork.name
    fun placement(index: Int): Placement = layers[index].placement
    internal fun bounds(index: Int, out: RectF) = layers[index].bounds(out)

    fun add(stickerId: String, name: String, file: File, restored: Placement? = null) {
        require(canAdd) { "This workspace already has $MAX_LAYERS layers." }
        val artwork = layers.firstOrNull { it.placement.stickerId == stickerId }?.artwork ?: load(name, file)
        val size = if (layers.isEmpty()) 380f else 250f
        val offset = if (layers.isEmpty()) 0f else (layers.size % 5 - 2) * 24f
        val left = (SIDE - size * artwork.relativeWidth) / 2f + offset
        val top = (SIDE - size * artwork.relativeHeight) / 2f + offset
        layers.add(Layer(artwork, Placement(stickerId, left, top, size)))
        selectedIndex = layers.lastIndex
        if (restored != null) place(selectedIndex, restored.left, restored.top, restored.size)
    }

    fun select(index: Int) {
        selectedIndex = if (index in layers.indices) index else -1
    }

    internal fun hit(x: Float, y: Float): Int {
        val bounds = RectF()
        return layers.indices.reversed().firstOrNull { index ->
            val layer = layers[index]
            layer.bounds(bounds)
            if (!bounds.contains(x, y)) return@firstOrNull false
            val crop = layer.artwork.crop
            val imageX = (crop.left + (x - bounds.left) / bounds.width() * crop.width()).toInt().coerceIn(crop.left, crop.right - 1)
            val imageY = (crop.top + (y - bounds.top) / bounds.height() * crop.height()).toInt().coerceIn(crop.top, crop.bottom - 1)
            Color.alpha(layer.artwork.bitmap.getPixel(imageX, imageY)) > 0
        } ?: -1
    }

    internal fun place(index: Int, left: Float, top: Float, size: Float) {
        if (!left.isFinite() || !top.isFinite() || !size.isFinite()) return
        val layer = layers[index]
        val fittedSize = size.coerceIn(MIN_SIZE, SIDE.toFloat())
        layer.placement = layer.placement.copy(
            left = left.coerceIn(0f, SIDE - fittedSize * layer.artwork.relativeWidth),
            top = top.coerceIn(0f, SIDE - fittedSize * layer.artwork.relativeHeight),
            size = fittedSize,
        )
    }

    internal fun resizeFromCorner(index: Int, start: Placement, dx: Float, dy: Float) {
        val artwork = layers[index].artwork
        val width = artwork.relativeWidth
        val height = artwork.relativeHeight
        val delta = (dx * width + dy * height) / (width * width + height * height)
        val maximum = minOf((SIDE - start.left) / width, (SIDE - start.top) / height)
        place(index, start.left, start.top, minOf(start.size + delta, maximum))
    }

    internal fun moveLayer(step: Int) {
        val destination = selectedIndex + step
        if (selectedIndex in layers.indices && destination in layers.indices) {
            layers.add(destination, layers.removeAt(selectedIndex))
            selectedIndex = destination
        }
    }

    internal fun removeSelected() {
        if (selectedIndex !in layers.indices) return
        layers.removeAt(selectedIndex)
        selectedIndex = minOf(selectedIndex, layers.lastIndex)
    }

    internal fun draw(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val bounds = RectF()
        for (layer in layers) {
            layer.bounds(bounds)
            canvas.drawBitmap(layer.artwork.bitmap, layer.artwork.crop, bounds, paint)
        }
    }

    fun png(): ByteArray {
        require(layers.isNotEmpty()) { "Add a sticker before saving." }
        val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap))
            return ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun load(name: String, file: File): Artwork {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        require(options.outWidth > 0 && options.outHeight > 0) { "This sticker could not be opened." }
        var sampleSize = 1
        while (maxOf(options.outWidth, options.outHeight).toLong() > SIDE.toLong() * sampleSize) sampleSize *= 2
        val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })) { "This sticker could not be opened." }
        val crop = visibleBounds(bitmap)
        if (crop == null) {
            bitmap.recycle()
            throw IllegalArgumentException("This sticker has no visible pixels.")
        }
        return Artwork(name, bitmap, crop)
    }

    private fun visibleBounds(bitmap: Bitmap): Rect? {
        val row = IntArray(bitmap.width)
        val bounds = Rect(bitmap.width, bitmap.height, 0, 0)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            for (x in row.indices) {
                if (Color.alpha(row[x]) == 0) continue
                bounds.left = minOf(bounds.left, x)
                bounds.right = maxOf(bounds.right, x + 1)
                bounds.top = minOf(bounds.top, y)
                bounds.bottom = y + 1
            }
        }
        return bounds.takeUnless { it.isEmpty }
    }

    companion object {
        const val SIDE = 512
        private const val MIN_SIZE = 32f
        private const val MAX_LAYERS = 12
    }
}
