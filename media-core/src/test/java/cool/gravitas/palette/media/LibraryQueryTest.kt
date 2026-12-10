package cool.gravitas.palette.media

import org.junit.Assert.*
import org.junit.Test

class LibraryQueryTest {
    private val tea = MediaItem("tea", "stickers", "Tea time", listOf("cozy", "cup"), "Moods", "image/png", 10, true, 40)
    private val wave = MediaItem("wave", "stickers", "Hello", listOf("wave"), "People", "image/png", 20, false, 30)
    private val sound = tea.copy(id = "sound", featureId = "sounds")
    @Test fun multiwordSearchIncludesNamesTagsAndCollections() {
        assertEquals(listOf(tea), listOf(tea, wave, sound).search("stickers", "  COZY   moods "))
        assertTrue(listOf(tea, wave).search("stickers", "tea hello").isEmpty())
    }
    @Test fun favoritesCollectionsAndRecentsStayWithinFeature() {
        assertEquals(listOf(tea), listOf(tea, wave, sound).search("stickers", filter = LibraryFilter.FAVORITES))
        assertEquals(listOf(wave), listOf(tea, wave).search("stickers", collection = "People"))
        assertEquals(listOf(tea, wave), listOf(wave, tea, wave.copy(id = "unused", lastUsedAt = 0)).search("stickers", filter = LibraryFilter.RECENT))
    }
    @Test fun deliveryRequiresExplicitCompatibleMimeType() {
        assertTrue(MediaDeliveryPolicy.accepts("image/png", listOf("image/*")))
        assertTrue(MediaDeliveryPolicy.accepts("image/png", listOf("*/*")))
        assertFalse(MediaDeliveryPolicy.accepts("image/png", emptyList()))
        assertFalse(MediaDeliveryPolicy.accepts("image/png", listOf("image/jpeg", "audio/*")))
    }
    @Test fun audioDeliveryNeverFallsBackToAClientThatOnlyAcceptsImages() {
        assertTrue(MediaDeliveryPolicy.accepts("audio/wav", listOf("audio/*")))
        assertTrue(MediaDeliveryPolicy.accepts("audio/wav", listOf("audio/wav")))
        assertFalse(MediaDeliveryPolicy.accepts("audio/wav", listOf("image/*")))
        assertFalse(MediaDeliveryPolicy.accepts("audio/wav", emptyList()))
        assertEquals("wav", PaletteFeatures.sounds.formats["audio/wav"])
    }
}
