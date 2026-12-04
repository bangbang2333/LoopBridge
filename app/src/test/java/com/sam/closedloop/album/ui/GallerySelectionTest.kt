package com.sam.closedloop.album.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GallerySelectionTest {
    @Test fun selectsMoreThanOneHundredItemsWithoutTruncation() {
        val images = (1..250).map { "photo-$it" }
        val selected = toggleAlbumSelection(emptyMap(), images) { it }
        assertEquals(images.toSet(), selected.keys)
    }

    @Test fun deselectingOneAlbumKeepsTheOtherAlbumSelected() {
        val current = (1..150).map { "current-$it" }
        val other = mapOf("other-album-photo" to "other-album-photo")
        val selected = toggleAlbumSelection(other, current) { it }
        assertEquals(151, selected.size)
        assertEquals(other, toggleAlbumSelection(selected, current) { it })
    }
}
