// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap

/** Engines return input-sized alpha confidence; the editor and IME never depend on a model API. */
interface SegmentationEngine : AutoCloseable {
    val unavailableMessage: String
    fun process(input: StickerDocument.CutoutInput, success: (FloatArray) -> Unit, failure: (Exception) -> Unit)
    override fun close()
}

object StickerSegmentation {
    /** Keep model-specific dependencies behind this factory. */
    fun create(context: android.content.Context): SegmentationEngine = GuidedSubjectCutout(context.applicationContext)

    /** The same constrained input/result path is used by every model and tested with deterministic engines. */
    fun run(document: StickerDocument, engine: SegmentationEngine, success: () -> Unit, failure: (Exception) -> Unit) {
        var input: StickerDocument.CutoutInput? = null
        val finished = java.util.concurrent.atomic.AtomicBoolean()
        fun finish(error: Exception?) {
            if (!finished.compareAndSet(false, true)) return
            input?.close()
            try { engine.close() } catch (_: Exception) { /* Preserve the original result. */ }
            if (error == null) success() else failure(error)
        }
        try {
            val prepared = document.prepareCutout().also { input = it }
            engine.process(prepared, { confidence ->
                if (!finished.get()) {
                    try { document.applySegmentation(prepared, confidence); finish(null) }
                    catch (error: Exception) { finish(error) }
                }
            }, { finish(it) })
        } catch (error: Exception) { finish(error) }
    }
}
