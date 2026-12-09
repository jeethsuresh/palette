// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions

/** Only the main app invokes ML; the IME only sees finished local PNGs. */
class SubjectCutout : SegmentationEngine {
    private val client = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
    override val unavailableMessage = "Automatic cutout needs Google Play services and its downloaded model. Try again after it downloads, or use Erase and Restore."
    override fun process(bitmap: Bitmap, success: (FloatArray) -> Unit, failure: (Exception) -> Unit) {
        client.process(InputImage.fromBitmap(bitmap, 0)).addOnSuccessListener { result ->
            val mask = result.foregroundConfidenceMask
            if (mask == null || mask.remaining() != bitmap.width * bitmap.height) {
                failure(IllegalStateException("Subject mask did not match the photo"))
            } else success(FloatArray(mask.remaining()).also { mask.get(it) })
        }.addOnFailureListener(failure)
    }
    override fun close() = client.close()
}
