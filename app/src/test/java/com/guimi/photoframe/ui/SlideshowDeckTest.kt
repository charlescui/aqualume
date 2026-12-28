package com.guimi.photoframe.ui

import com.guimi.photoframe.data.DisplayMode
import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.MediaOrientation
import com.guimi.photoframe.data.MediaType
import com.guimi.photoframe.data.PlayOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideshowDeckTest {

    private fun photo(id: String, orient: MediaOrientation, fav: Boolean = false, ts: Long = 1000L) = MediaItem(
        id = id,
        fileName = "$id.jpg",
        originalName = "$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.PHOTO,
        width = if (orient == MediaOrientation.LANDSCAPE) 1600 else 1000,
        height = if (orient == MediaOrientation.LANDSCAPE) 1000 else 1600,
        orientation = orient,
        durationMs = 0L,
        sizeBytes = 1024L,
        addedAt = ts,
        takenAt = ts,
        isFavorite = fav
    )

    @Test
    fun landscapePairsConsecutivePortraits() {
        val deck = SlideshowDeck()
        val items = listOf(
            photo("p1", MediaOrientation.PORTRAIT, ts = 300),
            photo("p2", MediaOrientation.PORTRAIT, ts = 200),
            photo("l1", MediaOrientation.LANDSCAPE, ts = 100)
        )
        val first = deck.rebuild(items, PlayOrder.NEWEST_FIRST, DisplayMode.SMART_ADAPTIVE, isLandscape = true)
        assertTrue(first is SlideEntry.DualPortrait)
        assertEquals(2, deck.size())
    }

    @Test
    fun portraitPairsConsecutiveLandscapes() {
        val deck = SlideshowDeck()
        val items = listOf(
            photo("l1", MediaOrientation.LANDSCAPE, ts = 300),
            photo("l2", MediaOrientation.LANDSCAPE, ts = 200)
        )
        val first = deck.rebuild(items, PlayOrder.NEWEST_FIRST, DisplayMode.SMART_ADAPTIVE, isLandscape = false)
        assertTrue(first is SlideEntry.DualLandscape)
        assertEquals(1, deck.size())
    }

    @Test
    fun favoritesOnlyFiltersAndFallsBackGracefully() {
        val deck = SlideshowDeck()
        val withFav = listOf(
            photo("a", MediaOrientation.LANDSCAPE, fav = false, ts = 200),
            photo("b", MediaOrientation.LANDSCAPE, fav = true, ts = 100)
        )
        val favSlide = deck.rebuild(withFav, PlayOrder.FAVORITES_ONLY, DisplayMode.BLUR_FIT, isLandscape = true)
        assertEquals(listOf("b"), favSlide?.ids)
        assertEquals(1, deck.size())

        val noFav = listOf(photo("a", MediaOrientation.LANDSCAPE, fav = false, ts = 200))
        val fallback = deck.rebuild(noFav, PlayOrder.FAVORITES_ONLY, DisplayMode.BLUR_FIT, isLandscape = true)
        assertEquals(listOf("a"), fallback?.ids)
    }
}
