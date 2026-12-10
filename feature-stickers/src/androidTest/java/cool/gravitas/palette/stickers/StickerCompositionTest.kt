// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StickerCompositionTest {
    @Test
    fun transparentPixelsPassTouchThroughAndReorderingChangesTheExport() {
        val red = artwork { it.drawColor(Color.RED) }
        val blue = artwork {
            val paint = Paint().apply { color = Color.BLUE }
            it.drawRect(16f, 16f, 48f, 24f, paint)
            it.drawRect(16f, 40f, 48f, 48f, paint)
        }
        try {
            val composition = StickerComposition()
            composition.add("red", "Red", red)
            composition.place(0, 64f, 64f, 256f)
            composition.add("blue", "Blue", blue)
            composition.place(1, 128f, 128f, 256f)

            assertEquals(1, composition.hit(192f, 160f))
            assertEquals(0, composition.hit(192f, 224f))
            assertEquals(-1, composition.hit(35f, 35f))
            assertEquals(Color.BLUE, pixel(composition, 192, 160))
            assertEquals(Color.RED, pixel(composition, 192, 224))

            composition.moveLayer(-1)
            assertEquals(0, composition.selectedIndex)
            assertEquals(listOf("blue", "red"), composition.placements.map { it.stickerId })
            assertEquals(Color.RED, pixel(composition, 192, 160))
            composition.removeSelected()
            assertEquals(1, composition.layerCount)
            assertEquals(Color.TRANSPARENT, pixel(composition, 350, 160))
        } finally {
            red.delete()
            blue.delete()
        }
    }

    @Test
    fun duplicatedStickersHaveIndependentGeometryAndRestoreWithoutDistortion() {
        val file = artwork { it.drawRect(16f, 24f, 48f, 40f, Paint().apply { color = Color.GREEN }) }
        try {
            val composition = StickerComposition()
            composition.add("green", "Green", file)
            val original = composition.placement(0)
            composition.add("green", "Green", file)
            composition.place(1, 999f, -12f, 160f)
            assertEquals(StickerComposition.Placement("green", 352f, 0f, 160f), composition.placement(1))

            val bounds = RectF()
            composition.bounds(1, bounds)
            assertEquals(RectF(352f, 0f, 512f, 80f), bounds)
            composition.resizeFromCorner(1, composition.placement(1), -40f, -20f)
            composition.bounds(1, bounds)
            assertEquals(RectF(352f, 0f, 472f, 60f), bounds)
            assertEquals(original, composition.placement(0))

            val restored = StickerComposition()
            composition.placements.forEach { restored.add("green", "Green", file, it) }
            assertEquals(composition.placements, restored.placements)
            assertArrayEquals(composition.png(), restored.png())
        } finally {
            file.delete()
        }
    }

    @Test
    fun rotationChangesRenderingAndHitTestingAndRestoresWithThePlacement() {
        val file = artwork { it.drawRect(16f, 24f, 48f, 40f, Paint().apply { color = Color.GREEN }) }
        try {
            val composition = StickerComposition()
            composition.add("green", "Green", file)
            composition.place(0, 128f, 192f, 256f)
            assertEquals(Color.GREEN, pixel(composition, 145, 256))
            composition.setAppearance(0, 90, StickerComposition.ORIGINAL_OUTLINE)
            assertEquals(-1, composition.hit(145f, 256f))
            assertEquals(0, composition.hit(256f, 145f))
            assertEquals(Color.TRANSPARENT, pixel(composition, 145, 256))
            assertEquals(Color.GREEN, pixel(composition, 256, 145))

            val restored = StickerComposition()
            restored.add("green", "Green", file, composition.placement(0))
            assertArrayEquals(composition.png(), restored.png())
            // Drag the rotated lower-right corner along its diagonal to enlarge it.
            restored.resizeFromCorner(0, restored.placement(0), -20f, 40f)
            assertEquals(296f, restored.placement(0).size, .01f)
            assertEquals(90, restored.placement(0).rotation)
        } finally {
            file.delete()
        }
    }

    @Test
    fun replacesOneOutlineWithoutChangingAnIndependentCopyOrRemovingWhiteArtwork() {
        val base = artwork {
            val paint = Paint().apply { color = Color.RED }
            it.drawRect(12f, 12f, 52f, 52f, paint)
            paint.color = Color.WHITE
            it.drawRect(20f, 20f, 24f, 24f, paint)
        }
        val outlined = artwork {
            val paint = Paint().apply { color = Color.WHITE }
            it.drawRect(8f, 8f, 56f, 56f, paint)
            paint.color = Color.RED
            it.drawRect(12f, 12f, 52f, 52f, paint)
            paint.color = Color.WHITE
            it.drawRect(20f, 20f, 24f, 24f, paint)
        }
        try {
            val composition = StickerComposition()
            composition.add("red", "Red", outlined, outlineBase = base)
            composition.place(0, 64f, 64f, 240f)
            composition.add("red", "Red", outlined, outlineBase = base)
            composition.place(1, 340f, 64f, 120f)
            assertEquals(Color.WHITE, pixel(composition, 70, 160))
            composition.setAppearance(0, 0, 0)
            assertEquals(Color.TRANSPARENT, pixel(composition, 70, 160))
            assertEquals(Color.WHITE, pixel(composition, 132, 132))
            assertEquals(Color.WHITE, pixel(composition, 345, 120))
            composition.setAppearance(0, 0, 20)
            assertEquals(Color.TRANSPARENT, pixel(composition, 65, 160))
            assertEquals(Color.WHITE, pixel(composition, 79, 160))
            assertEquals(Color.RED, pixel(composition, 90, 160))
            val clean = composition.outlineFreePng()
            val decoded = BitmapFactory.decodeByteArray(clean, 0, clean.size)
            try { assertEquals(Color.TRANSPARENT, decoded.getPixel(79, 160)) } finally { decoded.recycle() }

            val legacy = StickerComposition()
            legacy.add("red", "Red", outlined)
            legacy.place(0, 64f, 64f, 240f)
            legacy.setAppearance(0, 0, 0)
            assertEquals(Color.TRANSPARENT, pixel(legacy, 70, 160))
            assertEquals(Color.WHITE, pixel(legacy, 132, 132))
        } finally {
            base.delete()
            outlined.delete()
        }
    }

    private fun artwork(draw: (Canvas) -> Unit): File {
        val directory = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("composition_", ".png", directory)
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap))
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        return file
    }

    private fun pixel(composition: StickerComposition, x: Int, y: Int): Int {
        val png = composition.png()
        val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size)
        return try { bitmap.getPixel(x, y) } finally { bitmap.recycle() }
    }
}
