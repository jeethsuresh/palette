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
    private val index = AtomicFile(File(root, "library.json"))

    fun list(): List<MediaItem> = synchronized(lock) { read() }
    fun find(id: String): MediaItem? = list().find { it.id == id }

    fun save(feature: PaletteFeature, mimeType: String, bytes: ByteArray, name: String, tags: List<String>, collection: String): MediaItem = synchronized(lock) {
        require(bytes.size in 1..8_000_000)
        val extension = requireNotNull(feature.formats[mimeType]) { "Unsupported media format" }
        require(validExtension.matches(extension))
        val items = read()
        val item = MediaItem(UUID.randomUUID().toString(), feature.id,
            name.trim().take(80).ifEmpty { "Untitled sticker" }, tags.map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct().take(20),
            collection.trim().take(60).ifEmpty { "My stickers" }, mimeType, System.currentTimeMillis(), extension = extension)
        check(media.isDirectory || media.mkdirs()) { "Could not create sticker storage" }
        val target = file(item)
        val atomic = AtomicFile(target)
        val stream = atomic.startWrite()
        try { stream.write(bytes); atomic.finishWrite(stream) }
        catch (error: Exception) { atomic.failWrite(stream); throw error }
        try { write(items + item) }
        catch (error: Exception) { target.delete(); throw error }
        item
    }

    fun toggleFavorite(id: String) = update(id) { it.copy(favorite = !it.favorite) }
    fun markUsed(id: String) = update(id) { it.copy(lastUsedAt = System.currentTimeMillis()) }
    fun delete(id: String) = synchronized(lock) {
        val items = read()
        val item = items.find { it.id == id } ?: return@synchronized
        write(items.filterNot { it.id == id })
        file(item).delete()
        Unit
    }

    fun file(item: MediaItem): File {
        require(validId.matches(item.id)) { "Invalid media ID" }
        require(validExtension.matches(item.extension)) { "Invalid media extension" }
        return File(media, "${item.id}.${item.extension}")
    }

    fun uri(item: MediaItem): Uri = FileProvider.getUriForFile(context, "${context.packageName}.media", file(item))

    private fun update(id: String, transform: (MediaItem) -> MediaItem) = synchronized(lock) {
        val items = read()
        require(items.any { it.id == id }) { "This sticker was removed" }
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
                value.optBoolean("favorite"), value.optLong("used"), value.optString("extension", "png").also { check(validExtension.matches(it)) })
        }
    }

    private fun write(items: List<MediaItem>) {
        check(root.isDirectory || root.mkdirs())
        val array = JSONArray()
        items.forEach { item -> array.put(JSONObject().put("id", item.id).put("feature", item.featureId)
            .put("name", item.name).put("tags", JSONArray(item.tags)).put("collection", item.collection)
            .put("mime", item.mimeType).put("created", item.createdAt).put("favorite", item.favorite).put("used", item.lastUsedAt).put("extension", item.extension)) }
        val stream = index.startWrite()
        try {
            stream.write(JSONObject().put("version", 1).put("items", array).toString().toByteArray())
            index.finishWrite(stream)
        } catch (error: Exception) { index.failWrite(stream); throw error }
        observers.toList().forEach { observer -> runCatching { observer.onChanged() } }
    }

    fun interface Observer { fun onChanged() }

    companion object {
        private val lock = Any()
        private val observers = LinkedHashSet<Observer>()
        fun addObserver(observer: Observer) = synchronized(lock) { observers.add(observer); Unit }
        fun removeObserver(observer: Observer) = synchronized(lock) { observers.remove(observer); Unit }
        private val validExtension = Regex("[a-z0-9]{1,8}")
        private val validId = Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
    }
}
