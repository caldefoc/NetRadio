package com.netradio.app.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.netradio.app.data.Station
import com.netradio.app.data.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

private val Context.cacheStore by preferencesDataStore("cache")

object CacheStore {
    private val POPULAR_JSON = stringPreferencesKey("popular_json")
    private val TAGS_JSON = stringPreferencesKey("tags_json")
    private val SEARCH_HISTORY_JSON = stringPreferencesKey("search_history_json")

    fun popular(context: Context): Flow<List<Station>> =
        context.cacheStore.data.map { prefs ->
            val json = prefs[POPULAR_JSON] ?: "[]"
            runCatching { Json.decodeFromString<List<Station>>(json) }.getOrElse { emptyList() }
        }

    suspend fun setPopular(context: Context, stations: List<Station>) {
        context.cacheStore.edit { prefs ->
            prefs[POPULAR_JSON] = Json.encodeToString(stations)
        }
    }

    fun tags(context: Context): Flow<List<Tag>> =
        context.cacheStore.data.map { prefs ->
            val json = prefs[TAGS_JSON] ?: "[]"
            runCatching { Json.decodeFromString<List<Tag>>(json) }.getOrElse { emptyList() }
        }

    suspend fun setTags(context: Context, tags: List<Tag>) {
        context.cacheStore.edit { prefs ->
            prefs[TAGS_JSON] = Json.encodeToString(tags)
        }
    }

    fun recentSearches(context: Context): Flow<List<String>> =
        context.cacheStore.data.map { prefs ->
            val json = prefs[SEARCH_HISTORY_JSON] ?: "[]"
            runCatching { Json.decodeFromString<List<String>>(json) }.getOrElse { emptyList() }
        }

    suspend fun addRecentSearch(context: Context, query: String) {
        if (query.isBlank()) return
        context.cacheStore.edit { prefs ->
            val json = prefs[SEARCH_HISTORY_JSON] ?: "[]"
            val current = runCatching { Json.decodeFromString<List<String>>(json) }.getOrElse { emptyList() }
            val newHistory = (listOf(query) + current).distinct().take(20)
            prefs[SEARCH_HISTORY_JSON] = Json.encodeToString(newHistory)
        }
    }
}
