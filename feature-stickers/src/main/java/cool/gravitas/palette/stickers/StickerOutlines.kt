// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import java.io.ByteArrayOutputStream

internal const val MAX_STICKER_OUTLINE = 20

internal fun Bitmap.encodePng(): ByteArray = ByteArrayOutputStream().use {
    check(compress(Bitmap.CompressFormat.PNG, 100, it))
    it.toByteArray()
}

/** Removes only near-white pixels connected to a transparent edge in older flattened PNGs. */
internal fun removeWhiteEdge(source: Bitmap): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    fun white(pixel: Int) = Color.red(pixel) >= 248 && Color.green(pixel) >= 248 && Color.blue(pixel) >= 248
    if (pixels.none { Color.alpha(it) > 8 && !white(it) }) return source

    val distance = ByteArray(pixels.size)
    val queue = IntArray(pixels.size)
    var head = 0
    var tail = 0
    fun enqueue(index: Int, depth: Int) {
        val pixel = pixels[index]
        if (distance[index].toInt() == 0 && Color.alpha(pixel) > 0 && white(pixel)) {
            distance[index] = depth.toByte()
            queue[tail++] = index
        }
    }
    for (index in pixels.indices) {
        val x = index % width
        val y = index / width
        if (x == 0 || y == 0 || x == width - 1 || y == height - 1 ||
            Color.alpha(pixels[index - 1]) == 0 || Color.alpha(pixels[index + 1]) == 0 ||
            Color.alpha(pixels[index - width]) == 0 || Color.alpha(pixels[index + width]) == 0
        ) enqueue(index, 1)
    }
    if (tail == 0) return source
    while (head < tail) {
        val index = queue[head++]
        val depth = distance[index].toInt()
        pixels[index] = Color.TRANSPARENT
        if (depth >= MAX_STICKER_OUTLINE + 1) continue
        val x = index % width
        val y = index / width
        if (x > 0) enqueue(index - 1, depth + 1)
        if (x < width - 1) enqueue(index + 1, depth + 1)
        if (y > 0) enqueue(index - width, depth + 1)
        if (y < height - 1) enqueue(index + width, depth + 1)
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

/** Paint a white silhouette around the alpha mask using a two-pass distance transform. */
internal fun addWhiteOutline(source: Bitmap, crop: Rect, radius: Int): Bitmap {
    val width = crop.width() + radius * 2
    val height = crop.height() + radius * 2
    val pixels = IntArray(width * height)
    source.getPixels(pixels, radius * width + radius, width, crop.left, crop.top, crop.width(), crop.height())
    val far = (radius + 2) * 10
    val distance = IntArray(pixels.size) { if (Color.alpha(pixels[it]) > 8) 0 else far }
    for (y in 0 until height) for (x in 0 until width) {
        val i = y * width + x
        if (x > 0) distance[i] = minOf(distance[i], distance[i - 1] + 10)
        if (y > 0) {
            distance[i] = minOf(distance[i], distance[i - width] + 10)
            if (x > 0) distance[i] = minOf(distance[i], distance[i - width - 1] + 14)
            if (x + 1 < width) distance[i] = minOf(distance[i], distance[i - width + 1] + 14)
        }
    }
    for (y in height - 1 downTo 0) for (x in width - 1 downTo 0) {
        val i = y * width + x
        if (x + 1 < width) distance[i] = minOf(distance[i], distance[i + 1] + 10)
        if (y + 1 < height) {
            distance[i] = minOf(distance[i], distance[i + width] + 10)
            if (x + 1 < width) distance[i] = minOf(distance[i], distance[i + width + 1] + 14)
            if (x > 0) distance[i] = minOf(distance[i], distance[i + width - 1] + 14)
        }
        val alpha = ((radius * 10 + 5 - distance[i]).coerceIn(0, 10) * 255) / 10
        pixels[i] = (alpha shl 24) or 0x00ffffff
    }
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, width, 0, 0, width, height)
        Canvas(this).drawBitmap(source, crop, Rect(radius, radius, width - radius, height - radius), null)
    }
}
