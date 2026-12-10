// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GuidedGrabCutTest {
    private fun scene(): StickerDocument {
        val bitmap=Bitmap.createBitmap(256,160,Bitmap.Config.ARGB_8888).apply{eraseColor(Color.rgb(228,235,220))}
        Canvas(bitmap).apply{
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(210,48,64)}
            drawCircle(72f,80f,42f,paint)
            paint.color=Color.rgb(35,80,205);drawCircle(184f,80f,32f,paint)
        }
        return StickerDocument(bitmap)
    }
    private fun run(d:StickerDocument):FloatArray = d.prepareCutout().use { input ->
        GuidedGrabCut.segment(input).also { d.applySegmentation(input,it) }
    }
    private fun foregroundFraction(result:FloatArray,cx:Int,cy:Int,radius:Int):Float {
        var correct=0;var total=0
        for(y in cy-radius..cy+radius)for(x in cx-radius..cx+radius)if((x-cx)*(x-cx)+(y-cy)*(y-cy)<radius*radius){
            total++;if(result[y*256+x]>.8f)correct++
        }
        return correct.toFloat()/total
    }
    @Test fun actualAlgorithmGrowsAWholeSubjectBeyondItsKeepScribble() {
        val d=scene();d.highlight(72f,80f,6f)
        val result=run(d)
        assertTrue("Subject must grow beyond the painted seed",foregroundFraction(result,72,80,38)>.95f)
        assertTrue(result[80*256+72]>.99f);assertTrue(result[10*256+10]<.01f)
        assertEquals(0,d.keepMask[110*256+72].toInt())
        assertTrue(result[110*256+72]>.9f)
    }
    @Test fun threeActualRoundsRecoverAMissedSubjectAndKeepErasureWithoutReset() {
        val d=scene();d.highlight(72f,80f,6f);run(d)
        d.applySegmentation(FloatArray(256*160)) // a previous model misses everything
        d.checkpoint();d.highlight(184f,80f,6f)
        val second=run(d)
        assertTrue("A previous zero result must not lock out the new subject",foregroundFraction(second,184,80,28)>.95f)
        assertTrue(foregroundFraction(second,72,80,38)>.95f)
        d.checkpoint();d.brush(72f,80f,9f,false)
        val third=run(d)
        assertTrue(third[80*256+72]<.01f)
        assertTrue(foregroundFraction(third,184,80,28)>.95f)
        val image=d.cutout();assertEquals(0,Color.alpha(image.getPixel(72,80)));assertEquals(255,Color.alpha(image.getPixel(184,80)));image.recycle()
    }
    @Test fun thinImagesAndFullyLabelledImagesNeverNeedInvalidGmmSamples() {
        val d=StickerDocument(Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888).apply{eraseColor(Color.RED)})
        assertEquals(1f,run(d)[0],0f)
        val full=scene();full.highlight(128f,80f,300f)
        assertTrue(run(full).all{it==1f})
        full.brush(184f,80f,8f,false)
        val result=run(full);assertEquals(0f,result[80*256+184],0f);assertEquals(1f,result[80*256+72],0f)
    }
    @Test fun realPhotographSupportsKeepEraseAndAnotherRefinementRound() {
        val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val photo=instrumentation.context.assets.open("astronaut.png").use { android.graphics.BitmapFactory.decodeStream(it) }!!
        val d=StickerDocument(photo)
        d.highlight(225f,135f,12f);d.highlight(220f,330f,18f);d.highlight(75f,330f,12f)
        d.brush(470f,110f,22f,false);d.brush(70f,70f,15f,false)
        var result=d.prepareCutout().use { input -> GuidedGrabCut.segment(input,BundledSubjectModel.predict(instrumentation.targetContext,input.bitmap)).also { d.applySegmentation(input,it) } }
        assertTrue("Unmarked suit should be found from its keep samples",result[360*512+130]>.8f)
        assertTrue(result[110*512+470]<.01f)
        val folder=instrumentation.targetContext.getExternalFilesDir(null)!!
        java.io.File(folder,"guided-photo-round1.png").outputStream().use { d.render().let { image -> image.compress(Bitmap.CompressFormat.PNG,100,it);image.recycle() } }
        d.highlight(400f,430f,12f);d.highlight(220f,65f,10f);d.highlight(350f,370f,10f);d.brush(490f,290f,10f,false)
        result=d.prepareCutout().use { input -> GuidedGrabCut.segment(input,BundledSubjectModel.predict(instrumentation.targetContext,input.bitmap)).also { d.applySegmentation(input,it) } }
        assertTrue(result[430*512+400]>.99f);assertTrue(result[290*512+490]<.01f)
        assertTrue(result[360*512+130]>.8f)
        java.io.File(folder,"guided-photo-round2.png").outputStream().use { d.render().let { image -> image.compress(Bitmap.CompressFormat.PNG,100,it);image.recycle() } }
    }

}
