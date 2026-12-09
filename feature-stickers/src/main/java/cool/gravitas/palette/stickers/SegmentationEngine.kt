// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap

/** Engines return source-sized alpha confidence; the editor and IME never depend on a model API. */
interface SegmentationEngine : AutoCloseable {
    val unavailableMessage: String
    fun process(bitmap: Bitmap, success: (FloatArray) -> Unit, failure: (Exception) -> Unit)
    override fun close()
}

object StickerSegmentation {
    /** Swap the implementation here to benchmark a bundled ONNX/TFLite model later. */
    fun create(): SegmentationEngine = SubjectCutout()
}
