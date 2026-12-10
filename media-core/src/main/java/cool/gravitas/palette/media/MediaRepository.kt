// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.media

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** App and IME share this local boundary in the same process. No source-photo URIs are retained. */
class MediaRepository(context: Context) {
    private val context = context.applicationContext
    private val root = File(context.filesDir, "palette")
    private val media = File(root, "media")
    private val stickerBases = File(root, "sticker-bases")
    private val index = AtomicFile(File(root, "library.json"))

    fun list(): List<MediaItem> = synchronized(lock) { read() }
    fun find(id: String): MediaItem? = list().find { it.id == id }

    /** An empty sticker base marks the delivered PNG as already outline-free. */
    fun save(feature: PaletteFeature, mimeType: String, bytes: ByteArray, name: String, tags: List<String>, collection: String, durationMs: Long = 0, stickerBase: ByteArray? = null): MediaItem = synchronized(lock) {
        require(bytes.size in 1..8_000_000)
        require(durationMs in 0..30_000)
        require(stickerBase == null || (feature.id == PaletteFeatures.stickers.id && stickerBase.size <= 8_000_000))
        if (feature.id == PaletteFeatures.sounds.id) require(durationMs >= 50) { "Sounds need a duration between 0.05 and 30 seconds" }
        val extension = requireNotNull(feature.formats[mimeType]) { "Unsupported media format" }
        require(validExtension.matches(extension))
        val items = read()
        val item = MediaItem(UUID.randomUUID().toString(), feature.id,
            cleanName(name, feature.id), cleanTags(tags),
            cleanCollection(collection, feature.id), mimeType, System.currentTimeMillis(), extension = extension, durationMs = durationMs)
        check(media.isDirectory || media.mkdirs()) { "Could not create media storage" }
        val target = file(item)
        val base = stickerBase?.let { stickerBasePath(item) }
        try {
            writeAsset(target, bytes)
            stickerBase?.let { writeAsset(requireNotNull(base), it) }
            write(items + item)
        } catch (error: Exception) {
            AtomicFile(target).delete()
            base?.let { AtomicFile(it).delete() }
            throw error
        }
        item
    }

    fun updateDetails(id: String, name: String, tags: List<String>, collection: String) = update(id) {
        it.copy(name = cleanName(name, it.featureId), tags = cleanTags(tags), collection = cleanCollection(collection, it.featureId))
    }

    fun toggleFavorite(id: String) = update(id) { it.copy(favorite = !it.favorite) }
    fun markUsed(id: String) = update(id) { it.copy(lastUsedAt = System.currentTimeMillis()) }
    fun delete(id: String) = synchronized(lock) {
        val items = read()
        val item = items.find { it.id == id } ?: return@synchronized
        write(items.filterNot { it.id == id })
        file(item).delete()
        if (item.featureId == PaletteFeatures.stickers.id) AtomicFile(stickerBasePath(item)).delete()
        Unit
    }

    fun file(item: MediaItem): File {
        require(validId.matches(item.id)) { "Invalid media ID" }
        require(validExtension.matches(item.extension)) { "Invalid media extension" }
        return File(media, "${item.id}.${item.extension}")
    }

    fun uri(item: MediaItem): Uri = FileProvider.getUriForFile(context, "${context.packageName}.media", file(item))

    fun stickerBaseFile(item: MediaItem): File? {
        if (item.featureId != PaletteFeatures.stickers.id) return null
        val base = stickerBasePath(item)
        if (!base.isFile) return null
        return if (base.length() == 0L) file(item) else base
    }

    private fun stickerBasePath(item: MediaItem): File {
        require(validId.matches(item.id)) { "Invalid media ID" }
        return File(stickerBases, "${item.id}.png")
    }

    private fun writeAsset(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try { stream.write(bytes); atomic.finishWrite(stream) }
        catch (error: Exception) { atomic.failWrite(stream); throw error }
    }

    private fun update(id: String, transform: (MediaItem) -> MediaItem) = synchronized(lock) {
        val items = read()
        require(items.any { it.id == id }) { "This item was removed" }
        write(items.map { if (it.id == id) transform(it) else it })
    }

    private fun read(): List<MediaItem> {
        if (!index.baseFile.exists() && !File(index.baseFile.path + ".bak").exists()) return emptyList()
        val document = JSONObject(index.openRead().bufferedReader().use { it.readText() })
        check(document.getInt("version") == 1) { "Unsupported library version" }
        val array = document.getJSONArray("items")
        return (0 until array.length()).map { n ->
            val value = array.getJSONObject(n)
            val tags = value.getJSONArray("tags")
            MediaItem(value.getString("id").also { check(validId.matches(it)) }, value.getString("feature"),
                value.getString("name"), (0 until tags.length()).map { tags.getString(it) },
                value.getString("collection"), value.getString("mime"), value.getLong("created"),
                value.optBoolean("favorite"), value.optLong("used"), value.optString("extension", "png").also { check(validExtension.matches(it)) }, value.optLong("duration").also { check(it in 0..30_000) })
        }
    }

    private fun write(items: List<MediaItem>) {
        check(root.isDirectory || root.mkdirs())
        val array = JSONArray()
        items.forEach { item -> array.put(JSONObject().put("id", item.id).put("feature", item.featureId)
            .put("name", item.name).put("tags", JSONArray(item.tags)).put("collection", item.collection)
            .put("mime", item.mimeType).put("created", item.createdAt).put("favorite", item.favorite).put("used", item.lastUsedAt).put("extension", item.extension).put("duration", item.durationMs)) }
        val stream = index.startWrite()
        try {
            stream.write(JSONObject().put("version", 1).put("items", array).toString().toByteArray())
            index.finishWrite(stream)
        } catch (error: Exception) { index.failWrite(stream); throw error }
        observers.toList().forEach { observer -> runCatching { observer.onChanged() } }
    }

    fun interface Observer { fun onChanged() }

    companion object {
        private fun cleanName(name: String, feature: String) = name.trim().take(80).ifEmpty { if (feature == "sounds") "Untitled sound" else "Untitled sticker" }
        private fun cleanTags(tags: List<String>) = tags.map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct().take(20)
        private fun cleanCollection(value: String, feature: String) = value.trim().take(60).ifEmpty { if (feature == "sounds") "My sounds" else "My stickers" }
        private val lock = Any()
        private val observers = LinkedHashSet<Observer>()
        fun addObserver(observer: Observer) = synchronized(lock) { observers.add(observer); Unit }
        fun removeObserver(observer: Observer) = synchronized(lock) { observers.remove(observer); Unit }
        private val validExtension = Regex("[a-z0-9]{1,8}")
        private val validId = Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
    }
}
