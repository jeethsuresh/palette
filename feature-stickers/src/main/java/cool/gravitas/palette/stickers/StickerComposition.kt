// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.io.File
import kotlin.math.roundToInt

/** Layers share the same pixel coordinates in the workspace and the exported PNG. */
class StickerComposition {
    data class Placement(
        val stickerId: String,
        val left: Float,
        val top: Float,
        val size: Float,
        val rotation: Int = 0,
        val outline: Int = ORIGINAL_OUTLINE,
    )

    private class Artwork(val name: String, val bitmap: Bitmap, val crop: Rect, val base: Bitmap?) {
        val relativeWidth = crop.width().toFloat() / maxOf(crop.width(), crop.height())
        val relativeHeight = crop.height().toFloat() / maxOf(crop.width(), crop.height())
        val outlineFree by lazy { base ?: removeWhiteEdge(bitmap) }
    }

    private data class Sprite(val bitmap: Bitmap, val crop: Rect, val padding: Int = 0)

    private class Layer(val artwork: Artwork, var placement: Placement) {
        private var customOutline: Sprite? = null

        fun bounds(out: RectF) = with(placement) {
            out.set(left, top, left + size * artwork.relativeWidth, top + size * artwork.relativeHeight)
        }

        fun appearance(rotation: Int, outline: Int) {
            if (placement.outline != outline) customOutline = null
            placement = placement.copy(rotation = rotation, outline = outline)
        }

        fun sprite(includeOutline: Boolean = true): Sprite = when {
            !includeOutline || placement.outline == 0 -> Sprite(artwork.outlineFree, artwork.crop)
            placement.outline == ORIGINAL_OUTLINE -> Sprite(artwork.bitmap, artwork.crop)
            else -> customOutline ?: run {
                val radius = (placement.outline * maxOf(artwork.crop.width(), artwork.crop.height()) / 380f).roundToInt().coerceAtLeast(1)
                val bitmap = addWhiteOutline(artwork.outlineFree, artwork.crop, radius)
                Sprite(bitmap, Rect(0, 0, bitmap.width, bitmap.height), radius).also { customOutline = it }
            }
        }

        fun spriteBounds(sprite: Sprite, out: RectF) {
            bounds(out)
            val extra = placement.size * sprite.padding / maxOf(artwork.crop.width(), artwork.crop.height())
            out.inset(-extra, -extra)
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
    internal fun hasEditableBase(index: Int): Boolean = layers[index].artwork.base != null

    fun add(stickerId: String, name: String, file: File, restored: Placement? = null, outlineBase: File? = null) {
        require(canAdd) { "This workspace already has $MAX_LAYERS layers." }
        val artwork = layers.firstOrNull { it.placement.stickerId == stickerId }?.artwork ?: load(name, file, outlineBase)
        val size = if (layers.isEmpty()) 380f else 250f
        val offset = if (layers.isEmpty()) 0f else (layers.size % 5 - 2) * 24f
        val left = (SIDE - size * artwork.relativeWidth) / 2f + offset
        val top = (SIDE - size * artwork.relativeHeight) / 2f + offset
        layers.add(Layer(artwork, Placement(stickerId, left, top, size)))
        selectedIndex = layers.lastIndex
        if (restored != null) {
            place(selectedIndex, restored.left, restored.top, restored.size)
            setAppearance(selectedIndex, restored.rotation, restored.outline)
        }
    }

    fun select(index: Int) {
        selectedIndex = if (index in layers.indices) index else -1
    }

    internal fun hit(x: Float, y: Float): Int {
        val bounds = RectF()
        val matrix = Matrix()
        val point = FloatArray(2)
        return layers.indices.reversed().firstOrNull { index ->
            val layer = layers[index]
            val sprite = layer.sprite()
            layer.spriteBounds(sprite, bounds)
            point[0] = x
            point[1] = y
            if (layer.placement.rotation != 0) {
                matrix.setRotate(-layer.placement.rotation.toFloat(), bounds.centerX(), bounds.centerY())
                matrix.mapPoints(point)
            }
            if (!bounds.contains(point[0], point[1])) return@firstOrNull false
            val crop = sprite.crop
            val imageX = (crop.left + (point[0] - bounds.left) / bounds.width() * crop.width()).toInt().coerceIn(crop.left, crop.right - 1)
            val imageY = (crop.top + (point[1] - bounds.top) / bounds.height() * crop.height()).toInt().coerceIn(crop.top, crop.bottom - 1)
            Color.alpha(sprite.bitmap.getPixel(imageX, imageY)) > 0
        } ?: -1
    }

    internal fun setAppearance(index: Int, rotation: Int, outline: Int) {
        layers[index].appearance(rotation.coerceIn(-180, 180), outline.coerceIn(ORIGINAL_OUTLINE, MAX_STICKER_OUTLINE))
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
        val movement = floatArrayOf(dx, dy)
        val rotation = Matrix()
        rotation.setRotate(-start.rotation.toFloat())
        rotation.mapVectors(movement)
        val delta = (movement[0] * width + movement[1] * height) / (width * width + height * height)
        if (start.rotation != 0) {
            val size = (start.size + delta).coerceIn(MIN_SIZE, SIDE.toFloat())
            val half = (size - start.size) / 2
            val centerShift = floatArrayOf(half * width, half * height)
            rotation.setRotate(start.rotation.toFloat())
            rotation.mapVectors(centerShift)
            place(index, start.left + centerShift[0] - half * width, start.top + centerShift[1] - half * height, size)
            return
        }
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

    private fun drawLayer(canvas: Canvas, layer: Layer, includeOutline: Boolean, bounds: RectF, paint: Paint) {
        val sprite = layer.sprite(includeOutline)
        layer.spriteBounds(sprite, bounds)
        canvas.save()
        canvas.rotate(layer.placement.rotation.toFloat(), bounds.centerX(), bounds.centerY())
        canvas.drawBitmap(sprite.bitmap, sprite.crop, bounds, paint)
        canvas.restore()
    }

    internal fun drawLayer(canvas: Canvas, index: Int) = drawLayer(canvas, layers[index], true, RectF(),
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

    internal fun draw(canvas: Canvas, includeOutlines: Boolean = true) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val bounds = RectF()
        for (layer in layers) {
            drawLayer(canvas, layer, includeOutlines, bounds, paint)
        }
    }

    fun png(): ByteArray = png(includeOutlines = true)

    fun outlineFreePng(): ByteArray {
        val hasOutlines = layers.any {
            it.placement.outline > 0 || (it.placement.outline == ORIGINAL_OUTLINE && it.artwork.outlineFree !== it.artwork.bitmap)
        }
        return if (hasOutlines) png(includeOutlines = false) else ByteArray(0)
    }

    private fun png(includeOutlines: Boolean): ByteArray {
        require(layers.isNotEmpty()) { "Add a sticker before saving." }
        val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap), includeOutlines)
            return bitmap.encodePng()
        } finally {
            bitmap.recycle()
        }
    }

    private fun load(name: String, file: File, outlineBase: File?): Artwork {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        require(options.outWidth > 0 && options.outHeight > 0) { "This sticker could not be opened." }
        var sampleSize = 1
        while (maxOf(options.outWidth, options.outHeight).toLong() > SIDE.toLong() * sampleSize) sampleSize *= 2
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, decodeOptions)) { "This sticker could not be opened." }
        val crop = visibleBounds(bitmap)
        if (crop == null) {
            bitmap.recycle()
            throw IllegalArgumentException("This sticker has no visible pixels.")
        }
        val base = when (outlineBase) {
            null -> null
            file -> bitmap
            else -> BitmapFactory.decodeFile(outlineBase.path, decodeOptions)?.let {
                if (it.width == bitmap.width && it.height == bitmap.height) it else { it.recycle(); null }
            }
        }
        return Artwork(name, bitmap, crop, base)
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
        const val ORIGINAL_OUTLINE = -1
        private const val MIN_SIZE = 32f
        private const val MAX_LAYERS = 12
    }
}
