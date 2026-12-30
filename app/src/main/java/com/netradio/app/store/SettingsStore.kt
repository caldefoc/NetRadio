package com.netradio.app.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.stringPreferencesKey
import com.netradio.app.data.Station
import com.netradio.app.data.favouriteKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore("settings")

object SettingsStore {
    // Swapped out in tests so each test gets its own file.
    internal var storeFactory: (Context) -> DataStore<Preferences> = { it.dataStore }

    private fun store(context: Context) = storeFactory(context)

    private val DARK = booleanPreferencesKey("dark")
    private val FAV_SET = stringSetPreferencesKey("fav_set") // legacy: ids only, migrated on first write
    private val FAV_JSON = stringPreferencesKey("fav_json")
    private val RECENT_JSON = stringPreferencesKey("recent_json")

    fun isDark(context: Context): Flow<Boolean> =
        store(context).data.map { it[DARK] ?: true }

    suspend fun setDark(context: Context, value: Boolean) {
        store(context).edit { it[DARK] = value }
    }

    private fun decodeFavourites(prefs: androidx.datastore.preferences.core.Preferences): List<Station> {
        prefs[FAV_JSON]?.let { json ->
            return runCatching { Json.decodeFromString<List<Station>>(json) }.getOrElse { emptyList() }
        }
        return prefs[FAV_SET]?.map { Station(id = it, name = it) } ?: emptyList()
    }

    fun favouriteStations(context: Context): Flow<List<Station>> =
        store(context).data.map { prefs -> decodeFavourites(prefs) }

    fun favourites(context: Context): Flow<Set<String>> =
        favouriteStations(context).map { list -> list.mapNotNull { it.favouriteKey() }.toSet() }

    suspend fun setFavourites(context: Context, stations: List<Station>) {
        store(context).edit { prefs ->
            prefs[FAV_JSON] = Json.encodeToString(stations)
            prefs.remove(FAV_SET)
        }
    }

    suspend fun toggleFavourite(context: Context, station: Station) {
        val key = station.favouriteKey() ?: return
        store(context).edit { prefs ->
            val current = decodeFavourites(prefs).toMutableList()
            val index = current.indexOfFirst { it.favouriteKey() == key }
            if (index >= 0) current.removeAt(index) else current.add(station)
            prefs[FAV_JSON] = Json.encodeToString(current)
            prefs.remove(FAV_SET)
        }
    }

    @Serializable
    data class RecentEntry(val id: String, val name: String? = null, val favicon: String? = null, val url: String? = null)

    @Serializable
    data class CustomList(val id: String, val name: String, val stations: List<Station> = emptyList())

    private val CUSTOM_LISTS_JSON = stringPreferencesKey("custom_lists_json")

    fun customLists(context: Context): Flow<List<CustomList>> =
        store(context).data.map { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
        }

    suspend fun addCustomList(context: Context, name: String, stations: List<Station> = emptyList()) {
        val id = java.util.UUID.randomUUID().toString()
        store(context).edit { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
            val newList = list + CustomList(id, name, stations)
            prefs[CUSTOM_LISTS_JSON] = Json.encodeToString(newList)
        }
    }

    suspend fun deleteCustomList(context: Context, listId: String) {
        store(context).edit { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
            val newList = list.filterNot { it.id == listId }
            prefs[CUSTOM_LISTS_JSON] = Json.encodeToString(newList)
        }
    }

    suspend fun addStationToList(context: Context, listId: String, station: Station) {
        store(context).edit { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
            val newList = list.map { cl ->
                if (cl.id == listId) {
                    val exists = cl.stations.any { it.sameAs(station) }
                    if (!exists) cl.copy(stations = cl.stations + station) else cl
                } else cl
            }
            prefs[CUSTOM_LISTS_JSON] = Json.encodeToString(newList)
        }
    }

    suspend fun removeStationFromList(context: Context, listId: String, station: Station) {
        store(context).edit { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
            val newList = list.map { cl ->
                if (cl.id == listId) {
                    cl.copy(stations = cl.stations.filterNot { it.sameAs(station) })
                } else cl
            }
            prefs[CUSTOM_LISTS_JSON] = Json.encodeToString(newList)
        }
    }

    // Ids are compared only when both are non-null, so two id-less stations never match on null == null.
    private fun Station.sameAs(other: Station): Boolean =
        (id != null && id == other.id) ||
            (url != null && url == other.url && name == other.name)

    fun recent(context: Context): Flow<List<RecentEntry>> =
        store(context).data.map { prefs ->
            val json = prefs[RECENT_JSON] ?: "[]"
            runCatching { Json.decodeFromString<List<RecentEntry>>(json) }.getOrElse { emptyList() }
        }

    suspend fun setRecents(context: Context, entries: List<RecentEntry>) {
        store(context).edit { prefs ->
            prefs[RECENT_JSON] = Json.encodeToString(entries.take(20))
        }
    }

    suspend fun addRecent(context: Context, station: Station) {
        val id = station.favouriteKey() ?: return
        store(context).edit { prefs ->
            val json = prefs[RECENT_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<RecentEntry>>(json) }.getOrElse { emptyList() }
            val newList = list.filterNot { it.id == id }.toMutableList()
            val url = station.urlResolved ?: station.url
            newList.add(0, RecentEntry(id = id, name = station.name, favicon = station.favicon, url = url))
            prefs[RECENT_JSON] = Json.encodeToString(newList.take(20))
        }
    }
}
