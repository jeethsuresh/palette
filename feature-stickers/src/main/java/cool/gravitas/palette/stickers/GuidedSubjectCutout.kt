// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfInt
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

/** Bundled subject proposals plus a local refinement pass for explicit foreground/background labels. */
class GuidedSubjectCutout(private val context: Context) : SegmentationEngine {
    private val closed = AtomicBoolean()
    override val unavailableMessage = "Couldn’t finish cutout. Your keep and erase marks are safe. Try again or keep editing."
    override fun process(input: StickerDocument.CutoutInput, success: (FloatArray) -> Unit, failure: (Exception) -> Unit) {
        worker.execute {
            try {
                val prior=BundledSubjectModel.predict(context,input.bitmap)
                val result=if(input.hasGuides) GuidedGrabCut.segment(input,prior) else prior
                main.post { if(!closed.get())success(result) }
            } catch(error:Exception) { main.post { if(!closed.get())failure(error) } }
        }
    }
    override fun close() { closed.set(true) }
    companion object {
        private val main=Handler(Looper.getMainLooper())
        private val worker=Executors.newSingleThreadExecutor { Thread(it,"Palette guided cutout").apply { isDaemon=true } }
    }
}

/** GrabCut receives sure foreground/background labels, not a cropped version of its last output. */
object GuidedGrabCut {
    fun segment(input: StickerDocument.CutoutInput, semanticPrior: FloatArray? = null): FloatArray {
        val photo = input.bitmap
        val count = photo.width * photo.height
        require(input.keep.size == count && input.erase.size == count)
        require(semanticPrior == null || semanticPrior.size == count && semanticPrior.all { it.isFinite() })
        if (min(photo.width, photo.height) < 3 || input.keep.indices.all { input.keep[it].toInt() != 0 || input.erase[it].toInt() != 0 }) {
            return FloatArray(count) { if (input.erase[it].toInt() != 0) 0f else 1f }
        }
        check(OpenCVLoader.initLocal()) { "The bundled guided cutout library could not be loaded" }
        val scale = min(1.0, 512.0 / max(photo.width, photo.height))
        val width = max(1, (photo.width * scale).roundToInt())
        val height = max(1, (photo.height * scale).roundToInt())
        val reduced = if (width == photo.width && height == photo.height) photo else Bitmap.createScaledBitmap(photo, width, height, true)
        val rgba = Mat(); val rgb = Mat(); val mask = Mat(height, width, CvType.CV_8UC1)
        val foreground = Mat(); val background = Mat(); val binary = Mat(height, width, CvType.CV_32FC1)
        val soft = Mat(); val full = Mat()
        try {
            Utils.bitmapToMat(reduced, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2BGR)
            val source = IntArray(count).also { photo.getPixels(it, 0, photo.width, 0, 0, photo.width, photo.height) }
            val hasKeep = input.keep.any { it.toInt() != 0 }
            val labels = ByteArray(width * height)
            val explicit = BooleanArray(labels.size)
            for (y in 0 until height) for (x in 0 until width) {
                val left = x * photo.width / width; val right = max(left + 1, (x + 1) * photo.width / width)
                val top = y * photo.height / height; val bottom = max(top + 1, (y + 1) * photo.height / height)
                var keep = false; var erase = false; var opaque = false
                for (sy in top until bottom) for (sx in left until right) {
                    val i = sy * photo.width + sx
                    if (Color.alpha(source[i]) == 0) continue
                    opaque = true
                    keep = keep || input.keep[i].toInt() != 0
                    erase = erase || input.erase[i].toInt() != 0
                }
                val i = y * width + x
                val center = min(photo.height - 1, (top + bottom) / 2) * photo.width + min(photo.width - 1, (left + right) / 2)
                val prior = semanticPrior?.get(center) ?: input.previous?.get(center)?.let { (it.toInt() and 255) / 255f }
                labels[i] = when {
                    !opaque -> Imgproc.GC_BGD
                    keep -> Imgproc.GC_FGD
                    erase -> Imgproc.GC_BGD
                    x == 0 || y == 0 || x == width - 1 || y == height - 1 -> Imgproc.GC_BGD
                    prior != null -> if (prior >= .5f) Imgproc.GC_PR_FGD else Imgproc.GC_PR_BGD
                    hasKeep -> Imgproc.GC_PR_BGD
                    x < width / 12 || x >= width - width / 12 || y < height / 12 || y >= height - height / 12 -> Imgproc.GC_PR_BGD
                    else -> Imgproc.GC_PR_FGD
                }.toByte()
                explicit[i] = !opaque || keep || erase
            }
            if (hasKeep) seedForegroundRegion(labels, explicit, width, height)
            // Initial GMM fitting needs samples of both classes, even for sparse/tiny edits.
            fun hasForeground() = labels.any { it.toInt() == Imgproc.GC_FGD || it.toInt() == Imgproc.GC_PR_FGD }
            fun hasBackground() = labels.any { it.toInt() == Imgproc.GC_BGD || it.toInt() == Imgproc.GC_PR_BGD }
            if (!hasForeground()) {
                val index = labels.indices.filter { !explicit[it] }.minByOrNull { i -> abs(i % width - width / 2) + abs(i / width - height / 2) }
                if (index == null) return FloatArray(count) { if (input.keep[it].toInt() != 0) 1f else 0f }
                labels[index] = Imgproc.GC_PR_FGD.toByte()
            }
            if (!hasBackground()) {
                val index = labels.indices.firstOrNull { !explicit[it] }
                if (index == null) return FloatArray(count) { if (input.erase[it].toInt() != 0) 0f else 1f }
                labels[index] = Imgproc.GC_PR_BGD.toByte()
            }
            org.opencv.core.Core.setRNGSeed(0x50614c)
            mask.put(0, 0, labels)
            Imgproc.grabCut(rgb, mask, Rect(), background, foreground, 5, Imgproc.GC_INIT_WITH_MASK)
            mask.get(0, 0, labels)
            removeUnmarkedSpecks(labels, width, height)
            binary.put(0, 0, FloatArray(labels.size) { if (labels[it].toInt() == Imgproc.GC_FGD || labels[it].toInt() == Imgproc.GC_PR_FGD) 1f else 0f })
            Imgproc.GaussianBlur(binary, soft, Size(3.0, 3.0), .6)
            Imgproc.resize(soft, full, Size(photo.width.toDouble(), photo.height.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            return FloatArray(count).also { full.get(0, 0, it) }
        } finally {
            listOf(rgba, rgb, mask, foreground, background, binary, soft, full).forEach { it.release() }
            if (reduced !== photo) reduced.recycle()
        }
    }
    private fun removeUnmarkedSpecks(labels: ByteArray, width: Int, height: Int) {
        val image=Mat(height,width,CvType.CV_8UC1);val components=Mat();val stats=Mat();val centers=Mat()
        try {
            image.put(0,0,ByteArray(labels.size){if(labels[it].toInt()==Imgproc.GC_FGD || labels[it].toInt()==Imgproc.GC_PR_FGD) 1 else 0})
            val count=Imgproc.connectedComponentsWithStats(image,components,stats,centers,8,CvType.CV_32S)
            val ids=IntArray(labels.size);components.get(0,0,ids)
            val table=IntArray(count*stats.cols());stats.get(0,0,table)
            val protected=BooleanArray(count)
            for(i in labels.indices) if(labels[i].toInt()==Imgproc.GC_FGD) protected[ids[i]]=true
            val minimum=max(4,labels.size/5000)
            for(i in labels.indices) if(ids[i]!=0 && !protected[ids[i]] && table[ids[i]*stats.cols()+Imgproc.CC_STAT_AREA]<minimum) labels[i]=Imgproc.GC_BGD.toByte()
        } finally { listOf(image,components,stats,centers).forEach{it.release()} }
    }

    /** A soft region around keep scribbles teaches all the subject's colors, not just the brush color. */
    private fun seedForegroundRegion(labels: ByteArray, explicit: BooleanArray, width: Int, height: Int) {
        val edge = ArrayList<Point>()
        for (y in 0 until height) for (x in 0 until width) {
            val i=y*width+x
            if(labels[i].toInt()!=Imgproc.GC_FGD) continue
            if(x==0 || y==0 || x==width-1 || y==height-1 ||
                labels[i-1].toInt()!=Imgproc.GC_FGD || labels[i+1].toInt()!=Imgproc.GC_FGD ||
                labels[i-width].toInt()!=Imgproc.GC_FGD || labels[i+width].toInt()!=Imgproc.GC_FGD) edge.add(Point(x.toDouble(),y.toDouble()))
        }
        if(edge.isEmpty()) return
        val points=MatOfPoint();val indices=MatOfInt();val hull=MatOfPoint()
        val region=Mat.zeros(height,width,CvType.CV_8UC1)
        val size=max(3,max(width,height)/8).let { if(it%2==0) it+1 else it }
        val kernel=Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE,Size(size.toDouble(),size.toDouble()))
        try {
            points.fromList(edge)
            Imgproc.convexHull(points,indices)
            hull.fromList(indices.toArray().map{edge[it]})
            Imgproc.fillConvexPoly(region,hull,Scalar(255.0))
            Imgproc.dilate(region,region,kernel)
            val values=ByteArray(labels.size);region.get(0,0,values)
            for(i in labels.indices) if(!explicit[i] && values[i].toInt()!=0) labels[i]=Imgproc.GC_PR_FGD.toByte()
        } finally { listOf(points,indices,hull,region,kernel).forEach{it.release()} }
    }

}
