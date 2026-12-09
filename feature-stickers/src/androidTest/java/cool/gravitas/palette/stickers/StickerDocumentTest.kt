package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StickerDocumentTest {
    private fun opaqueDocument() = StickerDocument(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) })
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

    @Test fun paintedMaskExcludesEverythingOutsideEvenWhenModelKeepsEverything() {
        val document = opaqueDocument()
        val before = document.snapshot()
        document.highlight(20f, 20f, 8f); document.commitEdit(before)
        assertEquals(0, Color.alpha(document.cutout().getPixel(50, 20)))
        val input = document.prepareCutout()
        assertTrue(input.bitmap.width < document.source.width)
        // The excluded photo's RGB is removed, too. Models need not honor alpha.
        assertEquals(Color.rgb(236, 236, 236), input.bitmap.getPixel(0, 0))
        document.applySegmentation(input, FloatArray(input.bitmap.width * input.bitmap.height) { 1f })
        input.close()
        val image = document.cutout()
        assertEquals(255, Color.alpha(image.getPixel(20, 20)))
        assertEquals(0, Color.alpha(image.getPixel(50, 20)))
        document.undo(); assertTrue(document.hasInclusion)
        document.undo(); assertFalse(document.hasInclusion)
        assertEquals(255, Color.alpha(document.cutout().getPixel(50, 20)))
        document.redo(); document.redo()
        assertEquals(0, Color.alpha(document.cutout().getPixel(50, 20)))
    }

    @Test fun eraseBeforeCutoutRemovesInputPixelsAndCannotBeResurrectedByRerun() {
        val document = opaqueDocument()
        document.checkpoint(); document.brush(32f, 32f, 8f, false)
        repeat(2) {
            document.prepareCutout().use { input ->
                assertEquals(Color.rgb(236, 236, 236), input.bitmap.getPixel(32, 32))
                assertEquals(Color.BLUE, input.bitmap.getPixel(10, 10))
                document.applySegmentation(input, FloatArray(input.bitmap.width * input.bitmap.height) { 1f })
            }
            assertEquals(0, Color.alpha(document.cutout().getPixel(32, 32)))
            assertEquals(255, Color.alpha(document.cutout().getPixel(10, 10)))
        }
        document.checkpoint(); document.brush(32f, 32f, 8f, true)
        assertEquals(255, Color.alpha(document.cutout().getPixel(32, 32)))
    }

    @Test fun algorithmStillSegmentsInsideMaskAndMapsCropCoordinatesBackToPhoto() {
        val document = opaqueDocument()
        document.highlight(45f, 40f, 10f)
        document.prepareCutout().use { input ->
            val confidence = FloatArray(input.bitmap.width * input.bitmap.height)
            val localX = 45 - input.bounds.left; val localY = 40 - input.bounds.top
            confidence[localY * input.bitmap.width + localX] = 1f
            document.applySegmentation(input, confidence)
        }
        val image = document.cutout()
        assertEquals(255, Color.alpha(image.getPixel(45, 40)))
        assertEquals(0, Color.alpha(image.getPixel(44, 40)))
        assertEquals(0, Color.alpha(image.getPixel(5, 5)))
    }

    @Test fun rerunningCutoutPreservesSoftEdgesWithoutMultiplyingTheirAlpha() {
        val document = opaqueDocument()
        document.restoreInclusion(ByteArray(4096) { 128.toByte() })
        repeat(3) { document.applySegmentation(FloatArray(4096) { 1f }) }
        assertEquals(128, Color.alpha(document.cutout().getPixel(32, 32)))
    }

    @Test fun subtractClearUndoResetAndRestoreRespectTheInclusionGuide() {
        val document = opaqueDocument()
        document.checkpoint(); document.highlight(32f, 32f, 18f)
        document.checkpoint(); document.highlight(32f, 32f, 5f, true)
        assertEquals(0, Color.alpha(document.cutout().getPixel(32, 32)))
        document.brush(32f, 32f, 5f, true)
        assertEquals(0, Color.alpha(document.cutout().getPixel(32, 32)))
        document.undo(); assertEquals(255, Color.alpha(document.cutout().getPixel(32, 32)))
        document.clearInclusion(); assertEquals(255, Color.alpha(document.cutout().getPixel(1, 1)))
        document.undo(); assertEquals(0, Color.alpha(document.cutout().getPixel(1, 1)))
        document.reset(); assertFalse(document.hasInclusion)
        document.undo(); assertTrue(document.hasInclusion)
        document.checkpoint(); document.highlight(5f, 5f, 2f)
        assertFalse(document.canRedo)
    }

    @Test fun invalidOrStaleModelResultsLeaveEditsUntouched() {
        val document = opaqueDocument()
        document.highlight(20f, 20f, 8f)
        val before = document.snapshot()
        try { document.applySegmentation(FloatArray(4096) { Float.NaN }); fail("NaN result accepted") } catch (_: IllegalArgumentException) { }
        assertArrayEquals(before.pixels, document.mask)
        assertArrayEquals(before.inclusion, document.inclusionMask)
        assertFalse(document.canUndo)
        document.prepareCutout().use { input ->
            document.checkpoint(); document.brush(20f, 20f, 3f, false)
            try { document.applySegmentation(input, FloatArray(input.bitmap.width * input.bitmap.height) { 1f }); fail("Stale result accepted") } catch (_: IllegalArgumentException) { }
            assertEquals(0, Color.alpha(document.cutout().getPixel(20, 20)))
        }
    }

    @Test fun realPipelinePassesOnlyRemainingPhotoToEngineAndClosesItsResources() {
        val document = opaqueDocument()
        document.highlight(20f, 20f, 8f)
        var received: Bitmap? = null; var closed = false; var succeeded = false
        val engine = object : SegmentationEngine {
            override val unavailableMessage = "Fixture"
            override fun process(bitmap: Bitmap, success: (FloatArray) -> Unit, failure: (Exception) -> Unit) {
                received = bitmap
                assertTrue(bitmap.width < 64)
                assertEquals(Color.rgb(236, 236, 236), bitmap.getPixel(0, 0))
                success(FloatArray(bitmap.width * bitmap.height) { 1f })
            }
            override fun close() { closed = true }
        }
        StickerSegmentation.run(document, engine, { succeeded = true }, { throw AssertionError(it) })
        assertTrue(succeeded); assertTrue(closed); assertTrue(requireNotNull(received).isRecycled)
        assertEquals(0, Color.alpha(document.cutout().getPixel(50, 50)))
    }

    @Test fun failedEnginePreservesMaskErasureAndUndoHistory() {
        val document = opaqueDocument()
        document.checkpoint(); document.highlight(20f, 20f, 12f)
        document.checkpoint(); document.brush(20f, 20f, 3f, false)
        val before = document.snapshot()
        var closed = false; var failed = false
        val engine = object : SegmentationEngine {
            override val unavailableMessage = "Unavailable"
            override fun process(bitmap: Bitmap, success: (FloatArray) -> Unit, failure: (Exception) -> Unit) { failure(IllegalStateException("No model")) }
            override fun close() { closed = true }
        }
        StickerSegmentation.run(document, engine, { fail("Failure must not succeed") }, { failed = true })
        assertTrue(closed); assertTrue(failed)
        assertArrayEquals(before.pixels, document.mask); assertArrayEquals(before.inclusion, document.inclusionMask)
        document.undo(); assertEquals(255, Color.alpha(document.cutout().getPixel(20, 20)))
    }

    @Test fun emptyMaskRefusesProcessingAndDoesNotLoseTheDraft() {
        val document = opaqueDocument()
        document.restoreInclusion(ByteArray(4096))
        var closed = false; var failed = false
        val engine = object : SegmentationEngine {
            override val unavailableMessage = "Fixture"
            override fun process(bitmap: Bitmap, success: (FloatArray) -> Unit, failure: (Exception) -> Unit) { fail("An empty photo must not reach the model") }
            override fun close() { closed = true }
        }
        StickerSegmentation.run(document, engine, { fail("Empty mask succeeded") }, { failed = it is IllegalArgumentException })
        assertTrue(closed); assertTrue(failed); assertTrue(document.hasInclusion); assertFalse(document.canUndo)
        try { document.render(); fail("Empty sticker exported") } catch (_: IllegalArgumentException) { }
    }

    @Test fun cancelledFirstMaskStrokeRestoresUnmaskedPhotoWithoutHistory() {
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val document = opaqueDocument()
            val view = StickerCanvas(instrumentation.targetContext, document).apply { tool = StrokeTool.MASK_ADD }
            view.layout(0, 0, 240, 240)
            view.draw(android.graphics.Canvas(Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)))
            val down = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 120f, 120f, 0)
            val cancel = android.view.MotionEvent.obtain(0, 1, android.view.MotionEvent.ACTION_CANCEL, 120f, 120f, 0)
            try {
                view.onTouchEvent(down); assertTrue(document.hasInclusion)
                view.onTouchEvent(cancel); assertFalse(document.hasInclusion)
                assertFalse(document.canUndo); assertEquals(255, Color.alpha(document.cutout().getPixel(1, 1)))
            } finally { down.recycle(); cancel.recycle() }
        }
    }

    @Test fun draftReloadKeepsInclusionAndErasureAndDoesNotReviveClearedMask() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val folder = java.io.File(context.cacheDir, "mask-test-${java.util.UUID.randomUUID()}")
        try {
            val document = opaqueDocument()
            document.highlight(32f, 32f, 18f); document.brush(32f, 32f, 4f, false)
            StickerDraftFiles.save(folder, document)
            val restored = StickerDraftFiles.load(folder)
            assertArrayEquals(document.mask, restored.mask)
            assertArrayEquals(document.inclusionMask, restored.inclusionMask)
            restored.prepareCutout().use { input -> restored.applySegmentation(input, FloatArray(input.bitmap.width * input.bitmap.height) { 1f }) }
            assertEquals(0, Color.alpha(restored.cutout().getPixel(32, 32)))
            assertEquals(0, Color.alpha(restored.cutout().getPixel(1, 1)))
            document.clearInclusion(); StickerDraftFiles.save(folder, document)
            assertFalse(StickerDraftFiles.load(folder).hasInclusion)
        } finally { folder.deleteRecursively() }
    }

}
