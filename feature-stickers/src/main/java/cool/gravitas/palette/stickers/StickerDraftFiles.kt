// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** One atomic snapshot retains independent labels/results; old cutouts never become hard erase marks. */
object StickerDraftFiles {
    private const val MAGIC = 0x50414c33
    fun save(folder: File, document: StickerDocument) {
        check(folder.isDirectory || folder.mkdirs())
        val source = File(folder, "source.png")
        if (!source.isFile) source.outputStream().use { check(document.source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val state = document.snapshot()
        val file = AtomicFile(File(folder, "edits-v3.bin"))
        val stream = file.startWrite()
        try {
            val output = DataOutputStream(stream)
            output.writeInt(MAGIC); output.writeInt(document.source.width); output.writeInt(document.source.height)
            output.writeBoolean(state.automatic != null)
            output.write(state.keep); output.write(state.erase); state.automatic?.let { output.write(it) }
            output.flush(); file.finishWrite(stream)
        } catch (error: Exception) { file.failWrite(stream); throw error }
    }
    fun load(folder: File): StickerDocument {
        val bitmap = requireNotNull(BitmapFactory.decodeFile(File(folder, "source.png").path))
        val document = StickerDocument(bitmap)
        val state = AtomicFile(File(folder, "edits-v3.bin"))
        if (state.baseFile.exists() || File(folder, "edits-v3.bin.bak").exists()) {
            DataInputStream(state.openRead()).use { input ->
                require(input.readInt() == MAGIC)
                require(input.readInt() == bitmap.width && input.readInt() == bitmap.height)
                val automatic = input.readBoolean()
                val count = bitmap.width * bitmap.height
                val keep = ByteArray(count).also { input.readFully(it) }
                val erase = ByteArray(count).also { input.readFully(it) }
                val result = if (automatic) ByteArray(count).also { input.readFully(it) } else null
                require(input.read() == -1)
                document.restoreEdit(StickerDocument.EditState(keep, erase, result))
            }
        } else {
            // v0.1/v0.2 combined model output with erasing. Preserve the preview,
            // but do not mislabel all its removed pixels as permanent user edits.
            val legacy = File(folder, "mask").readBytes()
            val keep = File(folder, "inclusion").takeIf { it.isFile }?.readBytes() ?: ByteArray(legacy.size)
            document.restoreEdit(StickerDocument.EditState(keep, ByteArray(legacy.size), legacy))
        }
        return document
    }
}
