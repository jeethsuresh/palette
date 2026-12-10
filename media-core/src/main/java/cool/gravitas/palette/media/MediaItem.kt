// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.media

/** Stable feature IDs let each module own its editor, repository format and delivery types. */
data class PaletteFeature(val id: String, val title: String, val formats: Map<String, String>) {
    val mimeTypes get() = formats.keys
}

object PaletteFeatures {
    val stickers = PaletteFeature("stickers", "Stickers", mapOf("image/png" to "png"))
    val sounds = PaletteFeature("sounds", "Sounds", mapOf("audio/wav" to "wav"))
    val installed = listOf(stickers, sounds)
}

data class MediaItem(
    val id: String,
    val featureId: String,
    val name: String,
    val tags: List<String>,
    val collection: String,
    val mimeType: String,
    val createdAt: Long,
    val favorite: Boolean = false,
    val lastUsedAt: Long = 0,
    val extension: String = "png",
    val durationMs: Long = 0,
)

enum class LibraryFilter { ALL, FAVORITES, RECENT }

fun List<MediaItem>.search(
    featureId: String,
    query: String = "",
    filter: LibraryFilter = LibraryFilter.ALL,
    collection: String? = null,
): List<MediaItem> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotEmpty)
    return filter { item ->
        item.featureId == featureId &&
            (collection == null || item.collection == collection) &&
            (filter != LibraryFilter.FAVORITES || item.favorite) &&
            (filter != LibraryFilter.RECENT || item.lastUsedAt > 0) &&
            words.all { it in "${item.name} ${item.collection} ${item.tags.joinToString(" ")}".lowercase() }
    }.sortedByDescending { if (filter == LibraryFilter.RECENT) it.lastUsedAt else it.createdAt }
}

object MediaDeliveryPolicy {
    fun accepts(mimeType: String, advertised: List<String>): Boolean = advertised.any {
        it == mimeType || it == "*/*" || (it.endsWith("/*") && it.substringBefore('/') == mimeType.substringBefore('/'))
    }
}
