package com.netradio.app.data

import java.net.UnknownHostException

class RadioRepository(
    private val api: RadioBrowserService = RadioBrowserClient.service
){
    private suspend fun <T> withFallback(block: suspend (RadioBrowserService) -> T): T {
        val servers = RadioBrowserClient.serverList()
        var lastError: Exception? = null
        for (base in servers) {
            val svc = RadioBrowserClient.serviceFor(base)
            try {
                return block(svc)
            } catch (e: Exception) {
                lastError = e
                val isNetwork = e is UnknownHostException || (e.cause is UnknownHostException)
                if (!isNetwork) break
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

    suspend fun topStations(limit: Int = 30): List<Station> {
        return withFallback { it.topStations(limit) }
            .map { it.copy(name = it.name.sanitize(75), tags = it.tags.sanitize(100)) }
            .sortedBy { it.name }
    }

    suspend fun tags(limit: Int = 100): List<Tag> {
        return withFallback { it.getTags(limit = limit) }
    }

    suspend fun stationsByTag(tag: String, limit: Int = 100, offset: Int = 0): List<Station> {
        return withFallback { svc ->
            runCatching { svc.stationsByTag(tag = tag, limit = limit, offset = offset) }
                .recoverCatching { svc.stationsByTagPath(tag = tag, limit = limit, offset = offset) }
                .getOrThrow()
        }.map { it.copy(name = it.name.sanitize(75), tags = it.tags.sanitize(100)) }
         .sortedBy { it.name }
    }

    suspend fun nearby(lat: Double, lon: Double, limit: Int = 30): List<Station> {
        val local = withFallback { svc ->
            runCatching { svc.stationsByGeo(lat = lat, lon = lon, radius = 500.0, limit = 200) }
                .getOrElse { emptyList() }
        }
        val pool = if (local.isNotEmpty()) local else withFallback { svc ->
            val ie = runCatching { svc.stationsByCountryCode("IE", 200) }.getOrElse { emptyList() }
            val gb = runCatching { svc.stationsByCountryCode("GB", 200) }.getOrElse { emptyList() }
            (ie + gb).distinctBy { it.id ?: it.urlResolved ?: it.url ?: it.name }
        }
        return pool
            .sortedBy {
                val dlat = if (it.geoLat != null) it.geoLat - lat else 0.0
                val dlon = if (it.geoLong != null) it.geoLong - lon else 0.0
                if (it.geoLat != null && it.geoLong != null) dlat * dlat + dlon * dlon else Double.MAX_VALUE
            }
            .take(limit)
            .map { it.copy(name = it.name.sanitize(75), tags = it.tags.sanitize(100)) }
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
