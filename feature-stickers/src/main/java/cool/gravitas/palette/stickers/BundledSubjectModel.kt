// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import org.opencv.android.OpenCVLoader
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.Size
import org.opencv.dnn.Dnn
import org.opencv.dnn.Net
import org.opencv.imgproc.Imgproc
import java.security.MessageDigest
import kotlin.math.max

/** Pinned lightweight U²-Net proposal; local inference requires no Play services or downloads. */
object BundledSubjectModel {
    private var network: Net? = null
    private const val SHA256 = "309c8469258dda742793dce0ebea8e6dd393174f89934733ecc8b14c76f4ddd8"
    @Synchronized fun predict(context: Context, photo: Bitmap): FloatArray {
        check(OpenCVLoader.initLocal())
        val net = network ?: run {
            val bytes = context.assets.open("models/u2netp.onnx").use { it.readBytes() }
            check(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == SHA256) { "The bundled subject model failed verification" }
            val encoded = MatOfByte(*bytes)
            try {
                Dnn.readNetFromONNX(encoded).apply {
                    check(!empty());setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);setPreferableTarget(Dnn.DNN_TARGET_CPU)
                }.also { network = it }
            } finally { encoded.release() }
        }
        val resized = Bitmap.createScaledBitmap(photo,320,320,true)
        val blob = Mat(intArrayOf(1,3,320,320),CvType.CV_32F)
        val low = Mat(320,320,CvType.CV_32FC1);val full = Mat()
        val outputs=ArrayList<Mat>()
        try {
            val pixels=IntArray(320*320).also { resized.getPixels(it,0,320,0,0,320,320) }
            var maximum=1
            for(p in pixels) maximum=max(maximum,max(Color.red(p),max(Color.green(p),Color.blue(p))))
            val mean=floatArrayOf(.485f,.456f,.406f);val std=floatArrayOf(.229f,.224f,.225f)
            val tensor=FloatArray(3*pixels.size)
            for(i in pixels.indices) {
                val p=pixels[i]
                tensor[i]=(Color.red(p).toFloat()/maximum-mean[0])/std[0]
                tensor[pixels.size+i]=(Color.green(p).toFloat()/maximum-mean[1])/std[1]
                tensor[2*pixels.size+i]=(Color.blue(p).toFloat()/maximum-mean[2])/std[2]
            }
            blob.put(intArrayOf(0,0,0,0),tensor);net.setInput(blob)
            outputs.add(net.forward(net.unconnectedOutLayersNames.first()))
            val result=outputs.first();check(result.total()==320L*320L)
            val values=FloatArray(320*320);result.get(intArrayOf(0,0,0,0),values)
            val min=values.minOrNull()!!;val max=values.maxOrNull()!!
            check(min.isFinite() && max.isFinite())
            for(i in values.indices) values[i]=if(max-min>1e-6f)((values[i]-min)/(max-min)).coerceIn(0f,1f) else values[i].coerceIn(0f,1f)
            low.put(0,0,values)
            Imgproc.resize(low,full,Size(photo.width.toDouble(),photo.height.toDouble()),0.0,0.0,Imgproc.INTER_LINEAR)
            return FloatArray(photo.width*photo.height).also { full.get(0,0,it) }
        } finally {
            blob.release();low.release();full.release();outputs.forEach{it.release()}
            if(resized!==photo)resized.recycle()
        }
    }
}
