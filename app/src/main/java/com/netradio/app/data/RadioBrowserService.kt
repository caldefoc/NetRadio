package com.netradio.app.data

import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Path

interface RadioBrowserService {
    @GET("json/stations/search")
    suspend fun searchStations(
        @Query("name") name: String,
        @Query("limit") limit: Int = 30
    ): List<Station>

    @GET("json/stations/topvote")
    suspend fun topStations(
        @Query("limit") limit: Int = 30
    ): List<Station>

    @GET("json/tags")
    suspend fun getTags(
        @Query("order") order: String = "stationcount",
        @Query("reverse") reverse: Boolean = true,
        @Query("limit") limit: Int = 100
    ): List<Tag>

    @GET("json/stations/bytag")
    suspend fun stationsByTag(
        @Query("tag") tag: String,
        @Query("limit") limit: Int = 30,
        @Query("offset") offset: Int = 0
    ): List<Station>

    @GET("json/stations/bytag/{tag}")
    suspend fun stationsByTagPath(
        @Path("tag") tag: String,
        @Query("limit") limit: Int = 30,
        @Query("offset") offset: Int = 0
    ): List<Station>

    @GET("json/stations/bycountrycodeexact/{countrycode}")
    suspend fun stationsByCountryCode(
        @Path("countrycode") code: String,
        @Query("limit") limit: Int = 100
    ): List<Station>

    @GET("json/stations/bycountryexact/{country}")
    suspend fun stationsByCountry(
        @Path("country") country: String,
        @Query("limit") limit: Int = 100
    ): List<Station>

    @GET("json/stations/bygeo")
    suspend fun stationsByGeo(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("radius") radius: Double,
        @Query("limit") limit: Int = 100
    ): List<Station>

    @GET("json/stations/byuuid")
    suspend fun stationsByUuid(
        @Query("uuids") uuids: String
    ): List<Station>

    @GET("json/countries")
    suspend fun getCountries(
        @Query("searchterm") searchterm: String,
        @Query("limit") limit: Int = 100
    ): List<Country>

    @GET("json/stations/bycountry/{country}")
    suspend fun stationsByCountryFuzzy(
        @Path("country") country: String,
        @Query("limit") limit: Int = 100
    ): List<Station>
}
