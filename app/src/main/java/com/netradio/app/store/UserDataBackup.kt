package com.netradio.app.store

import android.content.Context
import com.netradio.app.data.Station
import com.netradio.app.data.favouriteKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object UserDataBackup {
    @Serializable
    data class BackupData(
        val app: String = "NetRadio",
        val version: Int = 1,
        val exportedAt: Long,
        val favourites: List<Station> = emptyList(),
        val recents: List<SettingsStore.RecentEntry> = emptyList(),
        val customLists: List<SettingsStore.CustomList> = emptyList(),
        val darkTheme: Boolean? = null
    )

    data class ImportResult(val favourites: Int, val recents: Int, val lists: Int, val stationsInLists: Int)

    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

    suspend fun export(context: Context): String {
        val data = BackupData(
            exportedAt = System.currentTimeMillis(),
            favourites = SettingsStore.favouriteStations(context).first(),
            recents = SettingsStore.recent(context).first(),
            customLists = SettingsStore.customLists(context).first(),
            darkTheme = SettingsStore.isDark(context).first()
        )
        return json.encodeToString(data)
    }

    // Imported items are merged into what is already on this device; nothing is removed.
    suspend fun import(context: Context, content: String): ImportResult {
        val data = json.decodeFromString<BackupData>(content)
        val existingFavs = SettingsStore.favouriteStations(context).first()
        val existingKeys = existingFavs.mapNotNull { it.favouriteKey() }.toSet()
        val newFavs = data.favourites.filterNot { it.favouriteKey() in existingKeys }
        if (newFavs.isNotEmpty()) SettingsStore.setFavourites(context, existingFavs + newFavs)

        val existingRecents = SettingsStore.recent(context).first()
        val recentIds = existingRecents.map { it.id }.toSet()
        val newRecents = data.recents.filterNot { it.id in recentIds }
        if (newRecents.isNotEmpty()) {
            SettingsStore.setRecents(context, (existingRecents + newRecents).take(20))
        }

        val existingLists = SettingsStore.customLists(context).first()
        var listsAdded = 0
        var stationsAdded = 0
        for (list in data.customLists) {
            val existing = existingLists.firstOrNull { it.name.equals(list.name, ignoreCase = true) }
            if (existing == null) {
                SettingsStore.addCustomList(context, list.name, list.stations)
                listsAdded++
                stationsAdded += list.stations.size
            } else {
                val present = existing.stations.mapNotNull { it.favouriteKey() }.toSet()
                val toAdd = list.stations.filterNot { it.favouriteKey() in present }
                toAdd.forEach { SettingsStore.addStationToList(context, existing.id, it) }
                stationsAdded += toAdd.size
            }
        }

        data.darkTheme?.let { SettingsStore.setDark(context, it) }
        return ImportResult(newFavs.size, newRecents.size, listsAdded, stationsAdded)
    }
}
