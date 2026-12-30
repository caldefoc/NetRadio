package com.netradio.app.data

import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

class RadioRepository(
    private val servers: List<String> = RadioBrowserClient.serverList(),
    private val serviceFor: (String) -> RadioBrowserService = RadioBrowserClient::serviceFor
){
    // Moves to the next mirror on network failures and server-side errors; client or
    // decoding errors would fail identically on every mirror, so the loop stops there.
    private suspend fun <T> withFallback(block: suspend (RadioBrowserService) -> T): T {
        var lastError: Exception? = null
        for (base in servers) {
            val svc = serviceFor(base)
            try {
                return block(svc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val isNetwork = e is IOException
                val isServerError = e is HttpException && e.code() >= 500
                if (!isNetwork && !isServerError) break
            }
        }
        throw lastError ?: RuntimeException("Unknown error")
    }

    private fun String?.sanitize(maxLength: Int = 200): String? {
        if (this == null) return null
        // Strip leading non-alphanumeric characters (e.g. "#", "-", spaces)
        // Keep the rest of the string intact
        val stripped = this.dropWhile { !it.isLetterOrDigit() }
        val s = if (stripped.isBlank()) this.trim() else stripped.trim()
        return if (s.length > maxLength) s.take(maxLength) else s
    }

    suspend fun searchByName(query: String, limit: Int = 30): List<Station> {
        if (query.isBlank()) return emptyList()
        return withFallback { it.searchStations(name = query, limit = limit) }
            .map { it.copy(name = it.name.sanitize(75), tags = it.tags.sanitize(100)) }
            .sortedBy { it.name }
    }

    // Returned in vote order; re-sorting alphabetically would hide the ranking.
    suspend fun topStations(limit: Int = 30): List<Station> {
        return withFallback { it.topStations(limit) }
            .map { it.copy(name = it.name.sanitize(75), tags = it.tags.sanitize(100)) }
    }

    suspend fun tags(limit: Int = 100): List<Tag> {
        return withFallback { it.getTags(limit = limit) }
    }

    suspend fun stationsByTag(tag: String, limit: Int = 100, offset: Int = 0): List<Station> {
        return withFallback { svc ->
            try {
                svc.stationsByTag(tag = tag, limit = limit, offset = offset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                svc.stationsByTagPath(tag = tag, limit = limit, offset = offset)
            }
        }.map { it.copy(name = it.name.sanitize(75), tags = it.tags.sanitize(100)) }
         .sortedBy { it.name }
    }

    suspend fun stationsByCountry(countryCode: String, limit: Int = 100): List<Station> {
        return withFallback { it.stationsByCountryCode(countryCode, limit) }
            .map { it.copy(name = it.name.sanitize(75), tags = it.tags.sanitize(100)) }
            .sortedBy { it.name }
    }

    suspend fun stationsByCountryName(country: String, limit: Int = 100): List<Station> {
        val lower = country.trim().lowercase()
        
        // 1. Direct code mapping for common aliases
        val codeAliases = mapOf(
            "uk" to "GB",
            "u.k." to "GB",
            "united kingdom" to "GB",
            "great britain" to "GB",
            "britain" to "GB",
            "england" to "GB",
            "scotland" to "GB",
            "wales" to "GB",
            "northern ireland" to "GB",
            "usa" to "US",
            "u.s.a." to "US",
            "us" to "US",
            "u.s." to "US",
            "united states" to "US",
            "america" to "US"
        )
        
        codeAliases[lower]?.let { code ->
            return stationsByCountry(code, limit)
        }

        // 2. Lookup in country list
        val countries = withFallback { it.getCountries("", 500) }
        
        // Try exact match by name
        var match = countries.firstOrNull { it.name.equals(country, ignoreCase = true) }
        
        // Try match by name containing (if exact fails)
        if (match == null) {
            match = countries.sortedByDescending { it.stationCount }.firstOrNull { 
                it.name.contains(country, ignoreCase = true) 
            }
        }
        
        // Try match by code (if user entered "DE" or "FR")
        if (match == null && country.length == 2) {
             match = countries.firstOrNull { it.code?.equals(country, ignoreCase = true) == true }
        }

        match?.code?.takeIf { it.isNotBlank() }?.let { code ->
            return stationsByCountry(code, limit)
        }

        // 3. Fallback to fuzzy search if no country found or no code
        return withFallback { it.stationsByCountryFuzzy(country, limit) }
            .map { it.copy(name = it.name.sanitize(75), tags = it.tags.sanitize(100)) }
            .sortedBy { it.name }
    }

    suspend fun stationsByUuids(uuids: List<String>): List<Station> {
        if (uuids.isEmpty()) return emptyList()
        return withFallback { it.stationsByUuid(uuids.joinToString(",")) }
    }
}
