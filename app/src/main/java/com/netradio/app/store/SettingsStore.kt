package com.netradio.app.store

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.stringPreferencesKey
import com.netradio.app.data.Station
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore("settings")

object SettingsStore {
    private val DARK = booleanPreferencesKey("dark")
    private val FAV_SET = stringSetPreferencesKey("fav_set")
    private val RECENT_JSON = stringPreferencesKey("recent_json")

    fun isDark(context: Context): Flow<Boolean> =
        context.dataStore.data.map { it[DARK] ?: true }

    suspend fun setDark(context: Context, value: Boolean) {
        context.dataStore.edit { it[DARK] = value }
    }

    fun favourites(context: Context): Flow<Set<String>> =
        context.dataStore.data.map { it[FAV_SET] ?: emptySet() }

    suspend fun toggleFavourite(context: Context, station: Station) {
        val id = station.id ?: station.name ?: station.urlResolved ?: station.url ?: return
        context.dataStore.edit { prefs ->
            val set = prefs[FAV_SET]?.toMutableSet() ?: mutableSetOf()
            if (set.contains(id)) set.remove(id) else set.add(id)
            prefs[FAV_SET] = set
        }
    }

    @Serializable
    data class RecentEntry(val id: String, val name: String? = null, val favicon: String? = null, val url: String? = null)

    @Serializable
    data class CustomList(val id: String, val name: String, val stations: List<Station> = emptyList())

    private val CUSTOM_LISTS_JSON = stringPreferencesKey("custom_lists_json")

    fun customLists(context: Context): Flow<List<CustomList>> =
        context.dataStore.data.map { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
        }

    suspend fun addCustomList(context: Context, name: String) {
        val id = java.util.UUID.randomUUID().toString()
        context.dataStore.edit { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
            val newList = list + CustomList(id, name)
            prefs[CUSTOM_LISTS_JSON] = Json.encodeToString(newList)
        }
    }

    suspend fun deleteCustomList(context: Context, listId: String) {
        context.dataStore.edit { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
            val newList = list.filterNot { it.id == listId }
            prefs[CUSTOM_LISTS_JSON] = Json.encodeToString(newList)
        }
    }

    suspend fun addStationToList(context: Context, listId: String, station: Station) {
        context.dataStore.edit { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
            val newList = list.map { cl ->
                if (cl.id == listId) {
                    val exists = cl.stations.any { it.id == station.id || (it.url == station.url && it.name == station.name) }
                    if (!exists) cl.copy(stations = cl.stations + station) else cl
                } else cl
            }
            prefs[CUSTOM_LISTS_JSON] = Json.encodeToString(newList)
        }
    }

    suspend fun removeStationFromList(context: Context, listId: String, station: Station) {
        context.dataStore.edit { prefs ->
            val json = prefs[CUSTOM_LISTS_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<CustomList>>(json) }.getOrElse { emptyList() }
            val newList = list.map { cl ->
                if (cl.id == listId) {
                    cl.copy(stations = cl.stations.filterNot { it.id == station.id || (it.url == station.url && it.name == station.name) })
                } else cl
            }
            prefs[CUSTOM_LISTS_JSON] = Json.encodeToString(newList)
        }
    }

    fun recent(context: Context): Flow<List<RecentEntry>> =
        context.dataStore.data.map { prefs ->
            val json = prefs[RECENT_JSON] ?: "[]"
            runCatching { Json.decodeFromString<List<RecentEntry>>(json) }.getOrElse { emptyList() }
        }

    suspend fun addRecent(context: Context, station: Station) {
        val id = station.id ?: station.name ?: station.urlResolved ?: station.url ?: return
        context.dataStore.edit { prefs ->
            val json = prefs[RECENT_JSON] ?: "[]"
            val list = runCatching { Json.decodeFromString<List<RecentEntry>>(json) }.getOrElse { emptyList() }
            val newList = list.filterNot { it.id == id }.toMutableList()
            val url = station.urlResolved ?: station.url
            newList.add(0, RecentEntry(id = id, name = station.name, favicon = station.favicon, url = url))
            prefs[RECENT_JSON] = Json.encodeToString(newList.take(20))
        }
    }
}
