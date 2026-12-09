// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** App-private draft pixels live with the editor, separate from finished shared media. */
object StickerDraftFiles {
    fun save(folder: File, document: StickerDocument) {
        check(folder.isDirectory || folder.mkdirs())
        File(folder, "source.png").outputStream().use { check(document.source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        File(folder, "mask").writeBytes(document.mask)
        val inclusion = File(folder, "inclusion")
        document.inclusionMask?.let { inclusion.writeBytes(it) } ?: run { check(!inclusion.exists() || inclusion.delete()) }
    }

    fun load(folder: File): StickerDocument {
        val bitmap = requireNotNull(BitmapFactory.decodeFile(File(folder, "source.png").path))
        return StickerDocument(bitmap).apply {
            restoreMask(File(folder, "mask").readBytes())
            File(folder, "inclusion").takeIf { it.isFile }?.let { restoreInclusion(it.readBytes()) }
        }
    }
}
