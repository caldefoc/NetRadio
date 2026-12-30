package com.netradio.app.store

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.netradio.app.data.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class SettingsStoreTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        SettingsStore.storeFactory = { store }
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun station(id: String?, name: String = id ?: "Radio", url: String? = "https://$id") =
        Station(id = id, name = name, url = url)

    @Test
    fun `legacy id-only favourites decode and migrate on first write`() = runTest {
        SettingsStore.storeFactory(context).edit { it[stringSetPreferencesKey("fav_set")] = setOf("a", "b") }
        assertEquals(setOf("a", "b"), SettingsStore.favourites(context).first())
        SettingsStore.toggleFavourite(context, station("a"))
        val remaining = SettingsStore.favouriteStations(context).first()
        assertEquals(listOf("b"), remaining.map { it.id })
        assertNull(SettingsStore.storeFactory(context).data.first()[stringSetPreferencesKey("fav_set")])
    }

    @Test
    fun `toggling a favourite twice removes it`() = runTest {
        val custom = station(null, name = "My Stream", url = "https://mystream")
        SettingsStore.toggleFavourite(context, custom)
        assertEquals(setOf("My Stream"), SettingsStore.favourites(context).first())
        SettingsStore.toggleFavourite(context, custom.copy(favicon = "https://logo"))
        assertTrue(SettingsStore.favourites(context).first().isEmpty())
    }

    @Test
    fun `recents keep the newest first, deduplicate and cap at twenty`() = runTest {
        repeat(25) { SettingsStore.addRecent(context, station("s$it")) }
        SettingsStore.addRecent(context, station("s10"))
        val recents = SettingsStore.recent(context).first()
        assertEquals(20, recents.size)
        assertEquals("s10", recents.first().id)
        assertEquals(20, recents.map { it.id }.toSet().size)
    }

    @Test
    fun `custom lists avoid duplicate stations and remove by identity`() = runTest {
        SettingsStore.addCustomList(context, "Road trip")
        val list = SettingsStore.customLists(context).first().single()
        val urlStation = station(null, name = "Mix", url = "https://mix")
        SettingsStore.addStationToList(context, list.id, urlStation)
        SettingsStore.addStationToList(context, list.id, urlStation.copy(tags = "jazz"))
        assertEquals(1, SettingsStore.customLists(context).first().single().stations.size)
        SettingsStore.removeStationFromList(context, list.id, urlStation.copy(favicon = "x"))
        assertEquals(0, SettingsStore.customLists(context).first().single().stations.size)
        SettingsStore.deleteCustomList(context, list.id)
        assertTrue(SettingsStore.customLists(context).first().isEmpty())
    }

    @Test
    fun `dark theme defaults to on and persists`() = runTest {
        assertTrue(SettingsStore.isDark(context).first())
        SettingsStore.setDark(context, false)
        assertFalse(SettingsStore.isDark(context).first())
    }
}
