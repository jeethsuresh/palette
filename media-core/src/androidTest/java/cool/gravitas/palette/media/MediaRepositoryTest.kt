package cool.gravitas.palette.media

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MediaRepositoryTest {
    @Test fun outlineFreePayloadStaysPrivateAndIsDeletedWithTheSticker() = isolated { context, _ ->
        val repo = MediaRepository(context)
        val sticker = repo.save(PaletteFeatures.stickers, "image/png", byteArrayOf(1), "Outline", emptyList(),
            "Stickers", stickerBase = byteArrayOf(2))
        val base = requireNotNull(MediaRepository(context).stickerBaseFile(sticker))
        assertArrayEquals(byteArrayOf(1), repo.file(sticker).readBytes())
        assertArrayEquals(byteArrayOf(2), base.readBytes())
        assertNotEquals(repo.file(sticker).parentFile, base.parentFile)
        val clean = repo.save(PaletteFeatures.stickers, "image/png", byteArrayOf(3), "Clean", emptyList(),
            "Stickers", stickerBase = ByteArray(0))
        assertEquals(repo.file(clean), repo.stickerBaseFile(clean))
        repo.delete(sticker.id)
        assertFalse(base.exists())
        assertNull(repo.stickerBaseFile(sticker))
    }

    private fun isolated(run: (Context, File) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(base.cacheDir, "test-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = folder
        }
        try { run(context, folder) } finally { folder.deleteRecursively() }
    }
    @Test fun survivesReloadAndUpdatesFavoriteRecencyAndDeletion() = isolated { context, _ ->
        val repo = MediaRepository(context)
        val item = repo.save(PaletteFeatures.stickers, "image/png", byteArrayOf(1, 2, 3), " Tea ", listOf(" cozy ", "cozy", ""), "")
        assertEquals("Tea", item.name); assertEquals(listOf("cozy"), item.tags); assertEquals("My stickers", item.collection)
        repo.toggleFavorite(item.id); repo.markUsed(item.id)
        val restored = MediaRepository(context).list().single()
        assertTrue(restored.favorite); assertTrue(restored.lastUsedAt > 0); assertTrue(repo.file(item).exists())
        repo.delete(item.id); assertTrue(repo.list().isEmpty()); assertFalse(repo.file(item).exists())
    }
    @Test fun malformedIndexIsNeverOverwrittenByASave() = isolated { context, folder ->
        val index = File(folder, "palette/library.json").apply { parentFile!!.mkdirs(); writeText("broken") }
        try { MediaRepository(context).save(PaletteFeatures.stickers, "image/png", byteArrayOf(1), "test", emptyList(), "test"); fail("Refuse corrupted library") } catch (_: Exception) { }
        assertEquals("broken", index.readText())
    }
    @Test fun idsCannotEscapeProviderDirectory() = isolated { context, _ ->
        val item = MediaItem("../../private", "stickers", "bad", emptyList(), "", "image/png", 1)
        try { MediaRepository(context).file(item); fail("Reject traversal") } catch (_: IllegalArgumentException) { }
    }
    @Test fun sharedObserversRefreshOtherSurfacesAndCanBeRemoved() = isolated { context, _ ->
        var updates = 0
        val observer = MediaRepository.Observer { updates++ }
        MediaRepository.addObserver(observer)
        try {
            val repo = MediaRepository(context)
            val item = repo.save(PaletteFeatures.stickers, "image/png", byteArrayOf(1), "test", emptyList(), "test")
            repo.toggleFavorite(item.id); repo.markUsed(item.id)
            assertEquals(3, updates)
            MediaRepository.removeObserver(observer)
            repo.delete(item.id)
            assertEquals(3, updates)
        } finally { MediaRepository.removeObserver(observer) }
    }

    @Test fun soundsKeepTheirOwnMetadataAndRenameWithoutChangingAssetOrStickerData() = isolated { context, folder ->
        val repo=MediaRepository(context)
        val sticker=repo.save(PaletteFeatures.stickers,"image/png",byteArrayOf(3),"cat",emptyList(),"")
        val sound=repo.save(PaletteFeatures.sounds,"audio/wav",byteArrayOf(1,2,3),"",listOf(" pop "),"",1000)
        assertEquals("Untitled sound",sound.name);assertEquals("My sounds",sound.collection)
        repo.updateDetails(sound.id,"  Chime  ",listOf("bell","bell"),"Reactions")
        val restored=MediaRepository(context).find(sound.id)!!
        assertEquals("Chime",restored.name);assertEquals(1000L,restored.durationMs);assertEquals("wav",restored.extension)
        assertEquals(listOf("bell"),restored.tags);assertArrayEquals(byteArrayOf(1,2,3),repo.file(restored).readBytes())
        assertEquals(listOf(sticker),repo.list().search("stickers"));assertEquals(listOf(restored),repo.list().search("sounds","bell"))
        val index=File(folder,"palette/library.json");val json=org.json.JSONObject(index.readText())
        json.getJSONArray("items").getJSONObject(0).remove("duration");index.writeText(json.toString())
        assertEquals(0L,MediaRepository(context).find(sticker.id)!!.durationMs)
    }
}
