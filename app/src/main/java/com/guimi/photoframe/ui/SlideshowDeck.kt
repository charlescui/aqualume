package com.guimi.photoframe.ui

import com.guimi.photoframe.data.DisplayMode
import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.MediaOrientation
import com.guimi.photoframe.data.MediaType
import com.guimi.photoframe.data.PlayOrder

sealed class SlideEntry {
    data class SinglePhoto(val item: MediaItem) : SlideEntry()
    data class DualPortrait(val left: MediaItem, val right: MediaItem) : SlideEntry()
    data class DualLandscape(val top: MediaItem, val bottom: MediaItem) : SlideEntry()
    data class Video(val item: MediaItem) : SlideEntry()

    val ids: List<String>
        get() = when (this) {
            is SinglePhoto -> listOf(item.id)
            is DualPortrait -> listOf(left.id, right.id)
            is DualLandscape -> listOf(top.id, bottom.id)
            is Video -> listOf(item.id)
        }

    val primaryItem: MediaItem
        get() = when (this) {
            is SinglePhoto -> item
            is DualPortrait -> left
            is DualLandscape -> top
            is Video -> item
        }
}

/**
 * Adaptive family slideshow scheduler:
 * - Landscape + SMART_ADAPTIVE: automatically pairs two PORTRAIT photos side-by-side
 * - Portrait + SMART_ADAPTIVE: automatically pairs two LANDSCAPE photos stacked top-and-bottom
 * - Supports FAVORITES_ONLY filter (with graceful fallback if user hasn't favorited any yet)
 */
class SlideshowDeck {

    private var entries: List<SlideEntry> = emptyList()
    private var currentIndex: Int = 0
    private var lastOrderSeed: List<String> = emptyList()

    fun rebuild(
        items: List<MediaItem>,
        playOrder: PlayOrder,
        displayMode: DisplayMode,
        isLandscape: Boolean,
        preserveId: String? = null
    ): SlideEntry? {
        if (items.isEmpty()) {
            entries = emptyList()
            currentIndex = 0
            return null
        }

        val sourcePool = if (playOrder == PlayOrder.FAVORITES_ONLY) {
            items.filter { it.isFavorite }.ifEmpty { items }
        } else {
            items
        }

        val ordered = when (playOrder) {
            PlayOrder.NEWEST_FIRST, PlayOrder.FAVORITES_ONLY -> sourcePool.sortedByDescending { it.addedAt }
            PlayOrder.OLDEST_FIRST -> sourcePool.sortedBy { it.takenAt }
            PlayOrder.SHUFFLE -> {
                val byId = sourcePool.associateBy { it.id }
                val existing = lastOrderSeed.mapNotNull { byId[it] }
                val existingIds = existing.map { it.id }.toSet()
                val fresh = sourcePool.filterNot { it.id in existingIds }.shuffled()
                val combined = if (existing.isEmpty()) sourcePool.shuffled() else fresh + existing
                lastOrderSeed = combined.map { it.id }
                combined
            }
        }

        val built = mutableListOf<SlideEntry>()
        val allowDual = displayMode == DisplayMode.SMART_ADAPTIVE
        val used = HashSet<String>()

        for (i in ordered.indices) {
            val item = ordered[i]
            if (item.id in used) continue
            used.add(item.id)

            if (item.mediaType == MediaType.VIDEO) {
                built.add(SlideEntry.Video(item))
            } else if (allowDual && isLandscape && item.orientation == MediaOrientation.PORTRAIT) {
                val partner = findUnusedPartner(ordered, i + 1, used, MediaOrientation.PORTRAIT)
                if (partner != null) {
                    used.add(partner.id)
                    built.add(SlideEntry.DualPortrait(item, partner))
                } else {
                    built.add(SlideEntry.SinglePhoto(item))
                }
            } else if (allowDual && !isLandscape && item.orientation == MediaOrientation.LANDSCAPE) {
                val partner = findUnusedPartner(ordered, i + 1, used, MediaOrientation.LANDSCAPE)
                if (partner != null) {
                    used.add(partner.id)
                    built.add(SlideEntry.DualLandscape(item, partner))
                } else {
                    built.add(SlideEntry.SinglePhoto(item))
                }
            } else {
                built.add(SlideEntry.SinglePhoto(item))
            }
        }

        entries = built
        if (preserveId != null) {
            val foundIdx = entries.indexOfFirst { preserveId in it.ids }
            currentIndex = if (foundIdx >= 0) foundIdx else 0
        } else {
            currentIndex = currentIndex.coerceIn(0, (entries.size - 1).coerceAtLeast(0))
        }
        return entries.getOrNull(currentIndex)
    }

    private fun findUnusedPartner(
        ordered: List<MediaItem>,
        startIdx: Int,
        used: Set<String>,
        targetOrientation: MediaOrientation
    ): MediaItem? {
        for (j in startIdx until ordered.size) {
            val cand = ordered[j]
            if (cand.id !in used && cand.mediaType == MediaType.PHOTO && cand.orientation == targetOrientation) {
                return cand
            }
        }
        return null
    }

    fun current(): SlideEntry? = entries.getOrNull(currentIndex)

    fun next(): SlideEntry? {
        if (entries.isEmpty()) return null
        currentIndex = (currentIndex + 1) % entries.size
        return entries[currentIndex]
    }

    fun previous(): SlideEntry? {
        if (entries.isEmpty()) return null
        currentIndex = if (currentIndex - 1 < 0) entries.size - 1 else currentIndex - 1
        return entries[currentIndex]
    }

    fun jumpToItem(id: String): SlideEntry? {
        val idx = entries.indexOfFirst { id in it.ids }
        if (idx >= 0) {
            currentIndex = idx
            return entries[currentIndex]
        }
        return current()
    }

    fun size(): Int = entries.size
}
