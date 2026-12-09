package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StickerDocumentTest {
    private fun document(): StickerDocument {
        val source = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        for (y in 20..43) for (x in 20..43) source.setPixel(x, y, Color.RED)
        return StickerDocument(source)
    }
    @Test fun rendersTransparent512PngWithWhiteBorder() {
        val document = document()
        val image = document.render()
        assertEquals(512, image.width); assertEquals(512, image.height)
        assertEquals(0, Color.alpha(image.getPixel(0, 0)))
        assertEquals(Color.RED, image.getPixel(256, 256))
        var white = 0
        for (x in 0 until 512) if (image.getPixel(x, 256) == Color.WHITE) white++
        assertTrue(white > 5)
        val png = document.png()
        assertArrayEquals(byteArrayOf(-119, 80, 78, 71), png.copyOfRange(0, 4))
    }
    @Test fun eraseRestoreUndoRedoAndNewBranch() {
        val document = document()
        document.checkpoint(); document.brush(30f, 30f, 5f, false)
        assertEquals(0, Color.alpha(document.cutout().getPixel(30, 30)))
        document.undo(); assertEquals(255, Color.alpha(document.cutout().getPixel(30, 30)))
        document.redo(); assertEquals(0, Color.alpha(document.cutout().getPixel(30, 30)))
        document.checkpoint(); document.brush(30f, 30f, 5f, true)
        assertEquals(255, Color.alpha(document.cutout().getPixel(30, 30))); assertFalse(document.canRedo)
    }
    @Test fun refusesEmptyStickerAndMaskDimensionMismatch() {
        val document = document()
        document.applySegmentation(FloatArray(4096))
        try { document.render(); fail("Empty stickers must be rejected") } catch (_: IllegalArgumentException) { }
        document.undo(); assertEquals(Color.RED, document.render().getPixel(256, 256))
        try { document.applySegmentation(FloatArray(1)); fail("Mismatched masks must be rejected") } catch (_: IllegalArgumentException) { }
    }
    @Test fun cancelledBrushStrokeRestoresPixelsWithoutAddingHistory() {
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val document = document()
            val frame = android.widget.FrameLayout(instrumentation.targetContext)
            val view = StickerCanvas(instrumentation.targetContext, document)
            frame.addView(view)
            frame.layout(0, 0, 200, 200); view.layout(0, 0, 200, 200)
            view.draw(android.graphics.Canvas(Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)))
            val down = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 100f, 100f, 0)
            val cancel = android.view.MotionEvent.obtain(0, 1, android.view.MotionEvent.ACTION_CANCEL, 100f, 100f, 0)
            try {
                view.onTouchEvent(down)
                assertEquals(0, Color.alpha(document.cutout().getPixel(32, 32)))
                view.onTouchEvent(cancel)
                assertEquals(255, Color.alpha(document.cutout().getPixel(32, 32)))
                assertFalse(document.canUndo); assertFalse(document.canRedo)
            } finally { down.recycle(); cancel.recycle() }
        }
    }

}
