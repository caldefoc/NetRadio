package com.netradio.app.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RadioBrowserClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `requests identify the app and decode station fields`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"stationuuid":"abc","name":"Test Radio","url_resolved":"https://stream","votes":12,"unknown":true}]"""
            )
        )
        val service = RadioBrowserClient.serviceFor(server.url("/").toString())
        val station = service.topStations(limit = 5).single()
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/json/stations/topvote?limit=5", request.path)
        assertEquals("NetRadio/1.0 (Android)", request.getHeader("User-Agent"))
        assertEquals("abc", station.id)
        assertEquals("https://stream", station.urlResolved)
    }

    @Test
    fun `same base url reuses one service instance`() {
        val base = server.url("/").toString()
        assertTrue(RadioBrowserClient.serviceFor(base) === RadioBrowserClient.serviceFor(base))
    }
}
