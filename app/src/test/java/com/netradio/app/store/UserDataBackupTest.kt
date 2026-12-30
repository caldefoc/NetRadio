package com.netradio.app.store

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.netradio.app.data.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class UserDataBackupTest {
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

    private fun station(id: String, name: String = id) = Station(id = id, name = name, url = "https://$id")

    private fun backup(
        favourites: List<Station> = emptyList(),
        recents: List<SettingsStore.RecentEntry> = emptyList(),
        lists: List<SettingsStore.CustomList> = emptyList(),
        dark: Boolean? = null
    ) = Json { encodeDefaults = true }.encodeToString(
        UserDataBackup.BackupData(exportedAt = 0L, favourites = favourites, recents = recents, customLists = lists, darkTheme = dark)
    )

    @Test
    fun `export contains everything the app stores for the user`() = runTest {
        SettingsStore.setFavourites(context, listOf(station("a")))
        SettingsStore.setRecents(context, listOf(SettingsStore.RecentEntry("a", "a")))
        SettingsStore.addCustomList(context, "Jazz", listOf(station("b")))
        val text = UserDataBackup.export(context)
        val data = Json.decodeFromString<UserDataBackup.BackupData>(text)
        assertEquals(listOf("a"), data.favourites.map { it.id })
        assertEquals(listOf("a"), data.recents.map { it.id })
        assertEquals("Jazz", data.customLists.single().name)
        assertEquals(true, data.darkTheme)
    }

    @Test
    fun `import adds only what is missing and reports counts`() = runTest {
        SettingsStore.setFavourites(context, listOf(station("a")))
        val result = UserDataBackup.import(context, backup(favourites = listOf(station("a"), station("b"))))
        assertEquals(1, result.favourites)
        assertEquals(setOf("a", "b"), SettingsStore.favourites(context).first())
    }

    @Test
    fun `importing twice changes nothing`() = runTest {
        val text = backup(favourites = listOf(station("a")), recents = listOf(SettingsStore.RecentEntry("r1", "R1")))
        UserDataBackup.import(context, text)
        val second = UserDataBackup.import(context, text)
        assertEquals(0, second.favourites)
        assertEquals(0, second.recents)
    }

    @Test
    fun `import merges stations into a list with the same name`() = runTest {
        SettingsStore.addCustomList(context, "Jazz", listOf(station("a")))
        val imported = SettingsStore.CustomList("other-device-id", "jazz", listOf(station("a"), station("b")))
        val result = UserDataBackup.import(context, backup(lists = listOf(imported)))
        assertEquals(0, result.lists)
        assertEquals(1, result.stationsInLists)
        val lists = SettingsStore.customLists(context).first()
        assertEquals(1, lists.size)
        assertEquals(setOf("a", "b"), lists.single().stations.map { it.id }.toSet())
    }

    @Test
    fun `import creates lists that do not exist yet`() = runTest {
        val result = UserDataBackup.import(context, backup(lists = listOf(SettingsStore.CustomList("x", "Rock", listOf(station("a"), station("b"))))))
        assertEquals(1, result.lists)
        assertEquals(2, result.stationsInLists)
        assertEquals("Rock", SettingsStore.customLists(context).first().single().name)
    }

    @Test
    fun `import appends older recents after existing ones`() = runTest {
        SettingsStore.setRecents(context, listOf(SettingsStore.RecentEntry("new", "New")))
        UserDataBackup.import(context, backup(recents = listOf(SettingsStore.RecentEntry("old1", "O1"), SettingsStore.RecentEntry("old2", "O2"))))
        assertEquals(listOf("new", "old1", "old2"), SettingsStore.recent(context).first().map { it.id })
    }

    @Test
    fun `import applies the theme when the backup has one`() = runTest {
        UserDataBackup.import(context, backup(dark = false))
        assertFalse(SettingsStore.isDark(context).first())
    }

    @Test
    fun `import rejects files that are not a backup`() = runTest {
        assertThrows(Exception::class.java) { kotlinx.coroutines.runBlocking { UserDataBackup.import(context, "{not json") } }
        assertThrows(Exception::class.java) { kotlinx.coroutines.runBlocking { UserDataBackup.import(context, "[1,2,3]") } }
    }
}
