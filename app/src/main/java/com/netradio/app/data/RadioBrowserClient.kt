package com.netradio.app.data

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import kotlin.random.Random

object RadioBrowserClient {
    private val servers = listOf(
        "https://all.api.radio-browser.info/",
        "https://de1.api.radio-browser.info/",
        "https://nl1.api.radio-browser.info/",
        "https://at1.api.radio-browser.info/"
    )

    private val json = Json {
        ignoreUnknownKeys = true
    }

    private val client: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        OkHttpClient.Builder()
            .addInterceptor(logging)
            .build()
    }

    val service: RadioBrowserService by lazy {
        val contentType = "application/json".toMediaType()
        Retrofit.Builder()
            .baseUrl(servers[Random.nextInt(servers.size)])
            .addConverterFactory(json.asConverterFactory(contentType))
            .client(client)
            .build()
            .create(RadioBrowserService::class.java)
    }

    fun serviceFor(baseUrl: String): RadioBrowserService {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .addConverterFactory(json.asConverterFactory(contentType))
            .client(client)
            .build()
            .create(RadioBrowserService::class.java)
    }

    fun serverList(): List<String> = servers
}
