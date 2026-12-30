package com.netradio.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class RadioRepositoryTest {

    private class FakeService(private val behaviour: suspend () -> List<Station>) : RadioBrowserService {
        var calls = 0
        override suspend fun searchStations(name: String, limit: Int): List<Station> { calls++; return behaviour() }
        override suspend fun topStations(limit: Int): List<Station> { calls++; return behaviour() }
        override suspend fun getTags(order: String, reverse: Boolean, limit: Int): List<Tag> = emptyList()
        override suspend fun stationsByTag(tag: String, limit: Int, offset: Int): List<Station> { calls++; return behaviour() }
        override suspend fun stationsByTagPath(tag: String, limit: Int, offset: Int): List<Station> { calls++; return behaviour() }
        override suspend fun stationsByCountryCode(code: String, limit: Int): List<Station> = emptyList()
        override suspend fun stationsByCountry(country: String, limit: Int): List<Station> = emptyList()
        override suspend fun stationsByGeo(lat: Double, lon: Double, radius: Double, limit: Int): List<Station> = emptyList()
        override suspend fun stationsByUuid(uuids: String): List<Station> = emptyList()
        override suspend fun getCountries(searchterm: String, limit: Int): List<Country> = emptyList()
        override suspend fun stationsByCountryFuzzy(country: String, limit: Int): List<Station> = emptyList()
    }

    private fun http(code: Int) = HttpException(
        Response.error<Any>(code, "".toResponseBody("application/json".toMediaType()))
    )

    private fun repository(vararg services: FakeService) = RadioRepository(
        servers = services.indices.map { "https://mirror$it.example/" },
        serviceFor = { base -> services[base.removePrefix("https://mirror").removeSuffix(".example/").toInt()] }
    )

    private fun station(name: String, votes: Int = 0) = Station(id = name, name = name, url = "https://$name")

    @Test
    fun `network failure on one mirror moves to the next`() = runTest {
        val first = FakeService { throw IOException("unreachable") }
        val second = FakeService { listOf(station("Second")) }
        val result = repository(first, second).topStations()
        assertEquals(listOf("Second"), result.map { it.name })
        assertEquals(1, first.calls)
        assertEquals(1, second.calls)
    }

    @Test
    fun `server error on one mirror moves to the next`() = runTest {
        val first = FakeService { throw http(503) }
        val second = FakeService { listOf(station("Second")) }
        assertEquals("Second", repository(first, second).topStations().single().name)
    }

    @Test
    fun `client error is not retried on other mirrors`() = runTest {
        val first = FakeService { throw http(400) }
        val second = FakeService { listOf(station("Second")) }
        assertThrows(HttpException::class.java) { kotlinx.coroutines.runBlocking { repository(first, second).topStations() } }
        assertEquals(1, first.calls)
        assertEquals(0, second.calls)
    }

    @Test
    fun `cancellation is not swallowed or retried`() = runTest {
        val first = FakeService { throw CancellationException("cancelled") }
        val second = FakeService { listOf(station("Second")) }
        assertThrows(CancellationException::class.java) { kotlinx.coroutines.runBlocking { repository(first, second).topStations() } }
        assertEquals(0, second.calls)
    }

    @Test
    fun `last error is reported when every mirror fails`() = runTest {
        val first = FakeService { throw IOException("a") }
        val second = FakeService { throw IOException("b") }
        val error = assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { repository(first, second).topStations() } }
        assertEquals("b", error.message)
    }

    @Test
    fun `top stations keep vote order`() = runTest {
        val service = FakeService { listOf(station("Zeta"), station("Alpha"), station("Mid")) }
        assertEquals(listOf("Zeta", "Alpha", "Mid"), repository(service).topStations().map { it.name })
    }

    @Test
    fun `search results are sorted and sanitised`() = runTest {
        val service = FakeService { listOf(Station(id = "1", name = "#Zeta Radio", url = "u"), Station(id = "2", name = "-Alpha", url = "u")) }
        val names = repository(service).searchByName("radio").map { it.name }
        assertEquals(listOf("Alpha", "Zeta Radio"), names)
    }

    @Test
    fun `a station listed once per stream appears once, keeping the first entry`() = runTest {
        val service = FakeService { listOf(Station(id = "a", name = "Jazz FM", url = "u"), Station(id = "b", name = " jazz fm ", url = "u"), Station(id = "c", name = "Other", url = "u")) }
        val result = repository(service).searchByName("jazz")
        assertEquals(listOf("Jazz FM", "Other"), result.map { it.name })
        assertEquals(listOf("a", "c"), result.map { it.id })
    }

    @Test
    fun `blank search does not touch the network`() = runTest {
        val service = FakeService { listOf(station("X")) }
        assertTrue(repository(service).searchByName("   ").isEmpty())
        assertEquals(0, service.calls)
    }

    @Test
    fun `by-tag query falls back to the path form`() = runTest {
        val service = FakeService { throw IOException("query form rejected") }
        val result = object : RadioBrowserService by service {
            override suspend fun stationsByTagPath(tag: String, limit: Int, offset: Int) = listOf(station("Path"))
        }
        val repo = RadioRepository(servers = listOf("https://mirror0.example/"), serviceFor = { result })
        assertEquals("Path", repo.stationsByTag("jazz").single().name)
    }
}
