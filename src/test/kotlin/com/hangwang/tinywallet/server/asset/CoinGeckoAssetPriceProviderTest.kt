package com.hangwang.tinywallet.server.asset

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CoinGeckoAssetPriceProviderTest {
    @Test
    fun `parses ethereum USD price`() = runBlocking {
        val provider = provider(
            status = HttpStatusCode.OK,
            body = """{"ethereum":{"usd":2414.53,"last_updated_at":1788318940}}""",
        )

        val price = provider.ethereumUsdPrice()

        assertEquals(BigDecimal("2414.53"), price.value)
        assertEquals("USD", price.currency)
        assertEquals(1788318940L, price.updatedAt.epochSecond)
    }

    @Test
    fun `rejects upstream HTTP error`() = runBlocking {
        val provider = provider(HttpStatusCode.TooManyRequests, "{}")

        assertFailsWith<AssetPriceUpstreamException> { provider.ethereumUsdPrice() }
    }

    private fun provider(status: HttpStatusCode, body: String): CoinGeckoAssetPriceProvider {
        val client = HttpClient(MockEngine) {
            expectSuccess = false
            engine {
                addHandler {
                    respond(
                        content = body,
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            }
            install(ContentNegotiation) { json() }
        }
        return CoinGeckoAssetPriceProvider(client, "https://price.test/api/v3")
    }
}
