package io.github.greeeny101.musicplayer.upload

import io.github.greeeny101.musicplayer.upload.UploadStore.Companion.placeFor
import io.github.greeeny101.musicplayer.upload.UploadStore.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UploadStoreTest {
    private fun card(room: Long) = Place("1234-abcd", room, isCard = true)
    private fun tablet(room: Long) = Place("external_primary", room, isCard = false)

    @Test
    fun `songs go on the card while it has room`() {
        assertEquals(card(100), placeFor(100, listOf(card(100), tablet(5_000))))
    }

    @Test
    fun `and on the tablet once the card is full`() {
        assertEquals(tablet(5_000), placeFor(101, listOf(card(100), tablet(5_000))))
    }

    @Test
    fun `without a card they go on the tablet, as before`() {
        assertEquals(tablet(5_000), placeFor(5_000, listOf(tablet(5_000))))
    }

    @Test
    fun `a song that fits neither by itself doesn't fit`() {
        assertNull(placeFor(150, listOf(card(100), tablet(100))))
    }
}
