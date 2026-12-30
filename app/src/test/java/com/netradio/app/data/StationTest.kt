package com.netradio.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StationTest {
    @Test
    fun `favourite key prefers the directory uuid`() {
        val station = Station(id = "uuid", name = "Name", url = "https://stream")
        assertEquals("uuid", station.favouriteKey())
    }

    @Test
    fun `favourite key falls back to name then urls`() {
        assertEquals("Name", Station(name = "Name", url = "https://stream").favouriteKey())
        assertEquals("https://resolved", Station(url = "https://stream", urlResolved = "https://resolved").favouriteKey())
        assertEquals("https://stream", Station(url = "https://stream").favouriteKey())
        assertEquals(null, Station().favouriteKey())
    }
}
