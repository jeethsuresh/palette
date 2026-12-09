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
class StickerTestField(context: Context, private val received: (Bitmap) -> Unit) : EditText(context) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        EditorInfoCompat.setContentMimeTypes(outAttrs, arrayOf("image/png"))
        return object : InputConnectionWrapper(connection, false) {
            override fun commitContent(content: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                if (!content.description.hasMimeType("image/png")) return false
                var granted = false
                return try {
                    if (flags and InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0) { content.requestPermission(); granted = true }
                    received(StickerImport.decode(context, content.contentUri))
                    true
                } catch (_: Exception) { false }
                finally { if (granted) content.releasePermission() }
            }
        }
    }
}
