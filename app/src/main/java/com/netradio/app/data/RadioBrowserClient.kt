package com.netradio.app.data

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.netradio.app.BuildConfig
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.ConcurrentHashMap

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
        val builder = OkHttpClient.Builder()
            // radio-browser.info asks clients to identify themselves
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "NetRadio/1.0 (Android)")
                        .build()
                )
            }
        if (BuildConfig.DEBUG) {
            builder.addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            })
        }
        builder.build()
    }

    private val services = ConcurrentHashMap<String, RadioBrowserService>()

    val service: RadioBrowserService by lazy { serviceFor(servers.first()) }

    fun serviceFor(baseUrl: String): RadioBrowserService =
        services.getOrPut(baseUrl) {
            val contentType = "application/json".toMediaType()
            Retrofit.Builder()
                .baseUrl(baseUrl)
                .addConverterFactory(json.asConverterFactory(contentType))
                .client(client)
                .build()
                .create(RadioBrowserService::class.java)
        }

    fun serverList(): List<String> = servers
}
