package com.hangwang.tinywallet.server.asset

import com.hangwang.tinywallet.server.configureApplication
import com.hangwang.tinywallet.server.database.DatabaseHealth
import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.EthereumRpcRequest
import com.hangwang.tinywallet.server.transaction.InMemoryTransactionRepository
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class AssetRoutesTest {
    @Test
    fun `returns native asset metadata and price`() = testApplication {
        application {
            configureApplication(
                ethereumRpcGateway = NoOpGateway,
                databaseHealth = DatabaseHealth { true },
                transactionRepository = InMemoryTransactionRepository(),
                assetCatalogService = AssetCatalogService(
                    priceProvider = {
                        AssetPrice(BigDecimal("3210.50"), "USD", Instant.parse("2026-09-02T00:00:00Z"))
                    },
                    cacheTtl = Duration.ofMinutes(1),
                ),
            )
        }
        val client = createClient { install(ContentNegotiation) { json() } }

        val response = client.get("/api/v1/assets/native?chainId=11155111&currency=usd")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("ETH", response.body<NativeAssetResponse>().symbol)
        assertEquals("3210.5", response.body<NativeAssetResponse>().price)
    }

    @Test
    fun `rejects unsupported chain`() = testApplication {
        application {
            configureApplication(
                ethereumRpcGateway = NoOpGateway,
                databaseHealth = DatabaseHealth { true },
                transactionRepository = InMemoryTransactionRepository(),
                assetCatalogService = AssetCatalogService(
                    { AssetPrice(BigDecimal.ONE, "USD", Instant.now()) },
                    Duration.ofMinutes(1),
                ),
            )
        }

        val response = client.get("/api/v1/assets/native?chainId=1")

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }
}

private data object NoOpGateway : EthereumRpcGateway {
    override suspend fun call(request: EthereumRpcRequest): JsonObject = error("Unexpected RPC call")
}
