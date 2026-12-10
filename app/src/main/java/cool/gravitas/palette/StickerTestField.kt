// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.view.inputmethod.*
import android.widget.EditText
import androidx.core.view.inputmethod.EditorInfoCompat
import cool.gravitas.palette.stickers.StickerImport

/** An actual image-capable field for trying the selector, with no send action. */
class StickerTestField(context: Context, private val received: (Bitmap) -> Unit, private val receivedSound: (Long) -> Unit = {}) : EditText(context) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        EditorInfoCompat.setContentMimeTypes(outAttrs, arrayOf("image/png", "audio/wav"))
        return object : InputConnectionWrapper(connection, false) {
            override fun commitContent(content: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                val audio = content.description.hasMimeType("audio/wav")
                if (!audio && !content.description.hasMimeType("image/png")) return false
                var granted = false
                return try {
                    if (flags and InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0) { content.requestPermission(); granted = true }
                    if (audio) {
                        val bytes = java.io.ByteArrayOutputStream()
                        context.contentResolver.openInputStream(content.contentUri).use { input ->
                            requireNotNull(input); val buffer = ByteArray(8192)
                            while (true) { val count = input.read(buffer); if (count < 0) break; require(bytes.size() + count <= 8_000_000); bytes.write(buffer, 0, count) }
                        }
                        val sound = cool.gravitas.palette.sounds.PcmSound.fromWav(bytes.toByteArray())
                        require(sound.durationMs <= 30_000); receivedSound(sound.durationMs)
                    } else received(StickerImport.decode(context, content.contentUri))
                    true
                } catch (_: Exception) { false }
                finally { if (granted) content.releasePermission() }
            }
        }
    }
}
