// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette

import android.os.Bundle
import cool.gravitas.palette.media.MediaRepository
import cool.gravitas.palette.media.PaletteFeatures
import cool.gravitas.palette.stickers.StickerComposition

internal class CompositionDraft(
    val id: String,
    val sourceId: String,
    var name: String,
    var tags: String = "",
    var collection: String = "My stickers",
) {
    val document = StickerComposition()

    fun saveState() = Bundle().apply {
        putString("source", sourceId)
        putString("name", name)
        putString("tags", tags)
        putString("collection", collection)
        putInt("selected", document.selectedIndex)
        val placements = document.placements
        putStringArrayList("stickers", ArrayList(placements.map { it.stickerId }))
        putFloatArray("transforms", placements.flatMap { listOf(it.left, it.top, it.size) }.toFloatArray())
        putIntArray("rotations", placements.map { it.rotation }.toIntArray())
        putIntArray("outlines", placements.map { it.outline }.toIntArray())
    }

    companion object {
        fun restore(id: String, state: Bundle, repository: MediaRepository): Pair<CompositionDraft, Boolean> {
            val draft = CompositionDraft(
                id, state.getString("source").orEmpty(), state.getString("name").orEmpty(),
                state.getString("tags").orEmpty(), state.getString("collection") ?: "My stickers",
            )
            val ids = requireNotNull(state.getStringArrayList("stickers"))
            val transforms = requireNotNull(state.getFloatArray("transforms"))
            require(transforms.size == ids.size * 3)
            val rotations = state.getIntArray("rotations")
            val outlines = state.getIntArray("outlines")
            val savedSelection = state.getInt("selected", -1)
            val items = repository.list().associateBy { it.id }
            var selection = -1
            ids.forEachIndexed { index, stickerId ->
                val item = items[stickerId]?.takeIf { it.featureId == PaletteFeatures.stickers.id } ?: return@forEachIndexed
                val (left, top, size) = transforms.sliceArray(index * 3..index * 3 + 2)
                val placement = StickerComposition.Placement(
                    stickerId, left, top, size, rotations?.getOrNull(index) ?: 0,
                    outlines?.getOrNull(index) ?: StickerComposition.ORIGINAL_OUTLINE,
                )
                try {
                    draft.document.add(stickerId, item.name, repository.file(item), placement, repository.stickerBaseFile(item))
                    if (index == savedSelection) selection = draft.document.selectedIndex
                } catch (_: IllegalArgumentException) {
                    // A missing or invalid sticker does not prevent restoring the other layers.
                }
            }
            draft.document.select(if (savedSelection < 0 || selection >= 0) selection else draft.document.layerCount - 1)
            return draft to (draft.document.layerCount < ids.size)
        }
    }
}
