// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class StickerDocumentTest {
    private fun document() = StickerDocument(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) })
    private fun alpha(d: StickerDocument, x: Int, y: Int): Int = d.cutout().let { image -> Color.alpha(image.getPixel(x,y)).also { image.recycle() } }
    private fun assertState(expected: StickerDocument.EditState, d: StickerDocument) {
        assertArrayEquals(expected.keep, d.keepMask); assertArrayEquals(expected.erase, d.eraseMask); assertArrayEquals(expected.automatic, d.automaticMask)
    }
    @Test fun keepsPaintedPixelsEvenWhenAlgorithmRejectsThem() {
        val d=document();d.checkpoint();d.highlight(20f,20f,5f)
        d.prepareCutout().use { input ->
            assertEquals(64,input.bitmap.width);assertEquals(Color.BLUE,input.bitmap.getPixel(50,50))
            assertEquals(255,input.keep[20*64+20].toInt() and 255)
            d.applySegmentation(input,FloatArray(4096))
        }
        assertEquals(255,alpha(d,20,20));assertEquals(0,alpha(d,50,50))
    }
    @Test fun unmarkedPixelsRemainAutomaticRatherThanBeingExcludedByKeepMarks() {
        val d=document();d.highlight(20f,20f,3f)
        d.applySegmentation(FloatArray(4096) {1f})
        assertEquals(255,alpha(d,20,20));assertEquals(255,alpha(d,50,50))
    }
    @Test fun explicitErasingWinsAgainstAnAlgorithmThatKeepsEverythingAcrossRounds() {
        val d=document();d.checkpoint();d.brush(32f,32f,5f,false)
        repeat(3) {
            d.prepareCutout().use { input ->
                // Original RGB remains available as a labelled background example.
                assertEquals(Color.BLUE,input.bitmap.getPixel(32,32))
                assertEquals(255,input.erase[32*64+32].toInt() and 255)
                d.applySegmentation(input,FloatArray(4096) {1f})
            }
            assertEquals(0,alpha(d,32,32));assertEquals(255,alpha(d,10,10))
        }
    }
    @Test fun canRecoverSubjectsRemovedByAnEarlierRoundWithoutResetting() {
        val d=document()
        d.applySegmentation(FloatArray(4096))
        assertTrue(d.canCutout)
        d.checkpoint();d.highlight(45f,45f,4f)
        assertEquals(255,alpha(d,45,45))
        d.prepareCutout().use { input ->
            assertEquals(Color.BLUE,input.bitmap.getPixel(50,50))
            d.applySegmentation(input,FloatArray(4096) {1f})
        }
        assertEquals(255,alpha(d,50,50))
    }
    @Test fun maskEraseCutoutRepeatPreservesLabelsAndReplacesOnlyAutomaticLayer() {
        val d=document();d.checkpoint();d.highlight(20f,20f,4f)
        d.applySegmentation(FloatArray(4096) { if(it%64<32) 1f else 0f })
        d.checkpoint();d.highlight(50f,50f,4f)
        d.checkpoint();d.brush(10f,10f,4f,false)
        val before=d.snapshot()
        d.applySegmentation(FloatArray(4096) { .7f })
        assertArrayEquals(before.keep,d.keepMask);assertArrayEquals(before.erase,d.eraseMask)
        assertEquals(255,alpha(d,20,20));assertEquals(255,alpha(d,50,50));assertEquals(0,alpha(d,10,10))
        assertEquals(179,alpha(d,55,20))
        d.undo();assertState(before,d);d.redo();assertEquals(179,alpha(d,55,20))
    }
    @Test fun latestExplicitStrokeWinsAndUnmarkReturnsPixelsToAutomaticJudgment() {
        val d=document();d.applySegmentation(FloatArray(4096) {.4f})
        d.highlight(30f,30f,6f);assertEquals(255,alpha(d,30,30))
        d.brush(30f,30f,6f,false);assertEquals(0,alpha(d,30,30));assertEquals(0,d.keepMask[30*64+30].toInt())
        d.highlight(30f,30f,6f);assertEquals(255,alpha(d,30,30));assertEquals(0,d.eraseMask[30*64+30].toInt())
        d.brush(30f,30f,6f,true);assertEquals(102,alpha(d,30,30))
        d.applySegmentation(FloatArray(4096) {1f});assertEquals(255,alpha(d,30,30))
    }
    @Test fun subtractAndClearKeepDoNotTurnRemovedKeepMarksIntoBackground() {
        val d=document();d.applySegmentation(FloatArray(4096) {.5f})
        d.checkpoint();d.highlight(20f,20f,8f)
        d.checkpoint();d.highlight(20f,20f,3f,true)
        assertEquals(128,alpha(d,20,20));assertEquals(0,d.eraseMask[20*64+20].toInt())
        d.clearInclusion();assertFalse(d.hasInclusion);assertEquals(128,alpha(d,25,20))
        d.undo();assertTrue(d.hasInclusion)
        d.reset();assertNull(d.automaticMask);assertFalse(d.hasGuides);assertEquals(255,alpha(d,20,20))
        d.undo();assertTrue(d.hasInclusion);assertNotNull(d.automaticMask)
    }
    @Test fun repeatedResultsDoNotMultiplySoftAlphaAndNewEditsClearRedo() {
        val d=document();repeat(3) { d.applySegmentation(FloatArray(4096) {.5f}) }
        assertEquals(128,alpha(d,20,20));d.undo();assertTrue(d.canRedo)
        val before=d.snapshot();d.highlight(20f,20f,3f);d.commitEdit(before);assertFalse(d.canRedo)
    }
    @Test fun malformedAndStaleResultsPreserveEveryLayer() {
        val d=document();d.highlight(20f,20f,5f);val before=d.snapshot()
        for(c in listOf(FloatArray(1),FloatArray(4096){Float.NaN})) {
            try {d.applySegmentation(c);fail("Invalid mask accepted")}catch(_:IllegalArgumentException){}
        }
        assertState(before,d)
        d.prepareCutout().use { input ->
            d.brush(30f,30f,4f,false);val edited=d.snapshot()
            try {d.applySegmentation(input,FloatArray(4096){1f});fail("Stale mask accepted")}catch(_:IllegalArgumentException){}
            assertState(edited,d)
        }
    }
    @Test fun productionPipelinePassesOriginalPhotoAndIndependentLabelsAndClosesResources() {
        val d=document();d.highlight(20f,20f,4f);d.brush(40f,40f,4f,false);d.applySegmentation(FloatArray(4096))
        var image:Bitmap?=null;var closed=false;var done=false
        val engine=object:SegmentationEngine {
            override val unavailableMessage="Fixture"
            override fun process(input:StickerDocument.CutoutInput,success:(FloatArray)->Unit,failure:(Exception)->Unit) {
                image=input.bitmap
                assertEquals(Color.BLUE,input.bitmap.getPixel(40,40));assertEquals(Color.BLUE,input.bitmap.getPixel(55,55))
                assertEquals(255,input.keep[20*64+20].toInt() and 255);assertEquals(255,input.erase[40*64+40].toInt() and 255)
                success(FloatArray(4096){1f})
            }
            override fun close(){closed=true}
        }
        StickerSegmentation.run(d,engine,{done=true},{throw AssertionError(it)})
        assertTrue(done);assertTrue(closed);assertTrue(requireNotNull(image).isRecycled)
        assertEquals(255,alpha(d,20,20));assertEquals(0,alpha(d,40,40));assertEquals(255,alpha(d,55,55))
    }
    @Test fun failurePreservesAllLayersAndEmptyErasureRefusesProcessing() {
        val d=document();d.highlight(20f,20f,4f);d.applySegmentation(FloatArray(4096){.5f});val before=d.snapshot()
        var failed=false;var closed=false
        val engine=object:SegmentationEngine {
            override val unavailableMessage="Fixture"
            override fun process(input:StickerDocument.CutoutInput,success:(FloatArray)->Unit,failure:(Exception)->Unit){failure(IllegalStateException("Fixture"))}
            override fun close(){closed=true}
        }
        StickerSegmentation.run(d,engine,{fail("Unexpected success")},{failed=true})
        assertTrue(failed);assertTrue(closed);assertState(before,d)
        d.brush(32f,32f,100f,false);assertFalse(d.canCutout)
        try{d.prepareCutout();fail("Fully erased image accepted")}catch(_:IllegalArgumentException){}
    }
    @Test fun cancelledStrokeRestoresEveryLayerAndDoesNotAddHistory() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            for(tool in listOf(StrokeTool.MASK_ADD,StrokeTool.ERASE,StrokeTool.RESTORE)) {
                val d=document();d.highlight(32f,32f,5f);d.applySegmentation(FloatArray(4096){.5f});val before=d.snapshot()
                val couldUndo=d.canUndo
                val view=StickerCanvas(instrumentation.targetContext,d).apply{this.tool=tool}
                view.layout(0,0,200,200);view.draw(android.graphics.Canvas(Bitmap.createBitmap(200,200,Bitmap.Config.ARGB_8888)))
                val down=android.view.MotionEvent.obtain(0,0,0,100f,100f,0)
                val cancel=android.view.MotionEvent.obtain(0,1,3,100f,100f,0)
                try{view.onTouchEvent(down);view.onTouchEvent(cancel);assertState(before,d);assertEquals(couldUndo,d.canUndo)}finally{down.recycle();cancel.recycle()}
            }
        }
    }
    @Test fun draftReloadKeepsAllThreeLayersAndCanRunAnotherRound() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val folder=File(context.cacheDir,"guided-test-${UUID.randomUUID()}")
        try{
            val d=document();d.highlight(20f,20f,5f);d.brush(40f,40f,5f,false);d.applySegmentation(FloatArray(4096))
            StickerDraftFiles.save(folder,d);val restored=StickerDraftFiles.load(folder);assertState(d.snapshot(),restored)
            assertTrue(restored.canCutout)
            restored.prepareCutout().use{restored.applySegmentation(it,FloatArray(4096){1f})}
            assertEquals(255,alpha(restored,55,55));assertEquals(255,alpha(restored,20,20));assertEquals(0,alpha(restored,40,40))
            restored.reset();StickerDraftFiles.save(folder,restored);assertFalse(StickerDraftFiles.load(folder).hasGuides)
        }finally{folder.deleteRecursively()}
    }
    @Test fun legacyAutomaticOutputIsNotMigratedAsPermanentErasure() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val folder=File(context.cacheDir,"legacy-test-${UUID.randomUUID()}").apply{mkdirs()}
        try{
            val d=document();File(folder,"source.png").outputStream().use{d.source.compress(Bitmap.CompressFormat.PNG,100,it)}
            File(folder,"mask").writeBytes(ByteArray(4096));File(folder,"inclusion").writeBytes(ByteArray(4096){if(it==20*64+20)255.toByte() else 0})
            val restored=StickerDraftFiles.load(folder);assertTrue(restored.canCutout);assertEquals(255,alpha(restored,20,20))
            restored.applySegmentation(FloatArray(4096){1f});assertEquals(255,alpha(restored,50,50))
        }finally{folder.deleteRecursively()}
    }
    @Test fun transparentPngAndWhiteOutlineStillRenderAt512AndRejectEmpty() {
        val source=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
        for(y in 20..43)for(x in 20..43)source.setPixel(x,y,Color.RED)
        val d=StickerDocument(source);val image=d.render()
        assertEquals(512,image.width);assertEquals(512,image.height);assertEquals(0,Color.alpha(image.getPixel(0,0)))
        assertEquals(Color.RED,image.getPixel(256,256));assertTrue((0 until 512).count{image.getPixel(it,256)==Color.WHITE}>5)
        assertArrayEquals(byteArrayOf(-119,80,78,71),d.png().copyOfRange(0,4));image.recycle()
        d.applySegmentation(FloatArray(4096));try{d.render();fail("Empty sticker accepted")}catch(_:IllegalArgumentException){}
        d.highlight(32f,32f,3f);assertTrue(d.png().isNotEmpty())
    }
}
