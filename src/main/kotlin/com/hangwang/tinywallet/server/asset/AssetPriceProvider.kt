package com.hangwang.tinywallet.server.asset

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant

fun interface AssetPriceProvider {
    suspend fun ethereumUsdPrice(): AssetPrice
}

class CoinGeckoAssetPriceProvider(
    private val client: HttpClient,
    private val baseUrl: String,
    private val clock: Clock = Clock.systemUTC(),
) : AssetPriceProvider {
    override suspend fun ethereumUsdPrice(): AssetPrice {
        try {
            val response = client.get("${baseUrl.trimEnd('/')}/simple/price") {
                parameter("ids", "ethereum")
                parameter("vs_currencies", "usd")
                parameter("include_last_updated_at", "true")
            }
            if (!response.status.isSuccess()) {
                throw AssetPriceUpstreamException("Price upstream returned HTTP ${response.status.value}")
            }
            val ethereum = response.body<JsonObject>()["ethereum"] as? JsonObject
                ?: throw AssetPriceUpstreamException("Price upstream omitted ethereum")
            val price = ethereum["usd"]?.jsonPrimitive?.contentOrNull?.toBigDecimalOrNull()
                ?.takeIf { it.signum() >= 0 }
                ?: throw AssetPriceUpstreamException("Price upstream returned an invalid USD price")
            val updatedAt = ethereum["last_updated_at"]?.jsonPrimitive?.longOrNull
                ?.let(Instant::ofEpochSecond)
                ?: clock.instant()
            return AssetPrice(price, "USD", updatedAt)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (exception: AssetPriceUpstreamException) {
            throw exception
        } catch (exception: Exception) {
            throw AssetPriceUpstreamException("Price upstream request failed", exception)
        }
    }
}

class AssetPriceUpstreamException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
