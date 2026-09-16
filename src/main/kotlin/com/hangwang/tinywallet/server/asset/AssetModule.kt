package com.hangwang.tinywallet.server.asset

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import kotlinx.serialization.json.Json
import java.time.Duration

fun Application.createAssetCatalogService(json: Json): AssetCatalogService {
    val baseUrl = environment.config.property("app.assets.priceBaseUrl").getString()
    val configuredRequestTimeoutMillis = environment.config.property("app.assets.requestTimeoutMillis")
        .getString().toLongOrNull()?.takeIf { it > 0L }
        ?: error("app.assets.requestTimeoutMillis must be a positive integer")
    val cacheTtlSeconds = environment.config.property("app.assets.cacheTtlSeconds")
        .getString().toLongOrNull()?.takeIf { it > 0L }
        ?: error("app.assets.cacheTtlSeconds must be a positive integer")
    val client = HttpClient(CIO) {
        expectSuccess = false
        install(ContentNegotiation) { json(json) }
        install(HttpTimeout) {
            connectTimeoutMillis = minOf(configuredRequestTimeoutMillis, 5_000L)
            requestTimeoutMillis = configuredRequestTimeoutMillis
            socketTimeoutMillis = configuredRequestTimeoutMillis
        }
    }
    monitor.subscribe(ApplicationStopped) { client.close() }
    return AssetCatalogService(
        priceProvider = CoinGeckoAssetPriceProvider(client, baseUrl),
        cacheTtl = Duration.ofSeconds(cacheTtlSeconds),
    )
}
