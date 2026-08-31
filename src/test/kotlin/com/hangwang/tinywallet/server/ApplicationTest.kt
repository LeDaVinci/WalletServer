package com.hangwang.tinywallet.server

import com.hangwang.tinywallet.server.database.DatabaseHealth
import com.hangwang.tinywallet.server.model.ApiError
import com.hangwang.tinywallet.server.model.HealthResponse
import com.hangwang.tinywallet.server.model.ReadinessResponse
import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.EthereumRpcRequest
import com.hangwang.tinywallet.server.rpc.MAX_RPC_REQUEST_BODY_BYTES
import com.hangwang.tinywallet.server.rpc.RpcUpstreamTimeoutException
import com.hangwang.tinywallet.server.transaction.InMemoryTransactionRepository
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

class ApplicationTest {
    private val healthyDatabase = DatabaseHealth { true }
    private val transactionRepository = InMemoryTransactionRepository()

    @Test
    fun `health endpoint returns service status`() = testApplication {
        val gateway = StubEthereumRpcGateway()
        application { configureApplication(gateway, healthyDatabase, transactionRepository) }
        val client = jsonClient()

        val response = client.get("/api/v1/health")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            HealthResponse(
                status = "ok",
                service = "tinywallet-server",
                version = "0.5.0",
                environment = "local",
            ),
            response.body(),
        )
    }

    @Test
    fun `readiness endpoint reports a healthy database`() = testApplication {
        application {
            configureApplication(StubEthereumRpcGateway(), healthyDatabase, transactionRepository)
        }
        val client = jsonClient()

        val response = client.get("/api/v1/ready")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            ReadinessResponse(
                status = "ready",
                service = "tinywallet-server",
                version = "0.5.0",
                environment = "local",
                database = "up",
            ),
            response.body(),
        )
    }

    @Test
    fun `readiness endpoint rejects traffic when database is unavailable`() = testApplication {
        application {
            configureApplication(
                StubEthereumRpcGateway(),
                DatabaseHealth { false },
                transactionRepository,
            )
        }
        val client = jsonClient()

        val response = client.get("/api/v1/ready")

        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertEquals(
            ReadinessResponse(
                status = "not_ready",
                service = "tinywallet-server",
                version = "0.5.0",
                environment = "local",
                database = "down",
            ),
            response.body(),
        )
    }

    @Test
    fun `allowed RPC method is forwarded without changing response`() = testApplication {
        val upstreamResponse = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 7)
            put("result", "0xaa36a7")
        }
        val gateway = StubEthereumRpcGateway(response = upstreamResponse)
        application { configureApplication(gateway, healthyDatabase, transactionRepository) }
        val client = jsonClient()
        val request = EthereumRpcRequest(
            jsonrpc = "2.0",
            method = "eth_chainId",
            id = JsonPrimitive(7),
        )

        val response = client.post(RPC_PATH) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(upstreamResponse, response.body())
        assertEquals(listOf(request), gateway.requests)
    }

    @Test
    fun `RPC method outside allowlist is rejected`() = testApplication {
        val gateway = StubEthereumRpcGateway()
        application { configureApplication(gateway, healthyDatabase, transactionRepository) }
        val client = jsonClient()

        val response = client.post(RPC_PATH) {
            contentType(ContentType.Application.Json)
            setBody(
                EthereumRpcRequest(
                    jsonrpc = "2.0",
                    method = "debug_traceTransaction",
                    id = JsonPrimitive(1),
                ),
            )
        }

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(
            ApiError(
                code = "RPC_METHOD_NOT_ALLOWED",
                message = "Ethereum RPC method is not allowed",
            ),
            response.body(),
        )
        assertEquals(emptyList(), gateway.requests)
    }

    @Test
    fun `allowed RPC method with unsafe parameters is rejected`() = testApplication {
        val gateway = StubEthereumRpcGateway()
        application { configureApplication(gateway, healthyDatabase, transactionRepository) }
        val client = jsonClient()

        val response = client.post(RPC_PATH) {
            contentType(ContentType.Application.Json)
            setBody(
                EthereumRpcRequest(
                    jsonrpc = "2.0",
                    method = "eth_getBlockByNumber",
                    params = JsonArray(listOf(JsonPrimitive("latest"), JsonPrimitive(true))),
                    id = JsonPrimitive(1),
                ),
            )
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(
            ApiError(
                code = "INVALID_RPC_PARAMS",
                message = "Ethereum RPC request parameters are invalid",
            ),
            response.body(),
        )
        assertEquals(emptyList(), gateway.requests)
    }

    @Test
    fun `invalid JSON-RPC version is rejected`() = testApplication {
        val gateway = StubEthereumRpcGateway()
        application { configureApplication(gateway, healthyDatabase, transactionRepository) }
        val client = jsonClient()

        val response = client.post(RPC_PATH) {
            contentType(ContentType.Application.Json)
            setBody(
                EthereumRpcRequest(
                    jsonrpc = "1.0",
                    method = "eth_chainId",
                    id = JsonPrimitive(1),
                ),
            )
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(
            ApiError(
                code = "INVALID_JSON_RPC_VERSION",
                message = "jsonrpc must be 2.0",
            ),
            response.body(),
        )
    }

    @Test
    fun `upstream timeout is mapped to gateway timeout`() = testApplication {
        val gateway = StubEthereumRpcGateway(
            failure = RpcUpstreamTimeoutException(IllegalStateException("timeout")),
        )
        application { configureApplication(gateway, healthyDatabase, transactionRepository) }
        val client = jsonClient()

        val response = client.post(RPC_PATH) {
            contentType(ContentType.Application.Json)
            setBody(
                EthereumRpcRequest(
                    jsonrpc = "2.0",
                    method = "eth_chainId",
                    id = JsonPrimitive(1),
                ),
            )
        }

        assertEquals(HttpStatusCode.GatewayTimeout, response.status)
        assertEquals(
            ApiError(
                code = "RPC_UPSTREAM_TIMEOUT",
                message = "Ethereum RPC upstream timed out",
            ),
            response.body(),
        )
    }

    @Test
    fun `oversized RPC body is rejected`() = testApplication {
        application {
            configureApplication(StubEthereumRpcGateway(), healthyDatabase, transactionRepository)
        }
        val client = jsonClient()

        val response = client.post(RPC_PATH) {
            contentType(ContentType.Application.Json)
            setBody("x".repeat(MAX_RPC_REQUEST_BODY_BYTES.toInt() + 1))
        }

        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        assertEquals(
            ApiError(
                code = "PAYLOAD_TOO_LARGE",
                message = "Request body is too large",
            ),
            response.body(),
        )
    }

    @Test
    fun `unknown route returns structured error`() = testApplication {
        application {
            configureApplication(StubEthereumRpcGateway(), healthyDatabase, transactionRepository)
        }
        val client = jsonClient()

        val response = client.get("/missing")

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(
            ApiError(
                code = "NOT_FOUND",
                message = "Resource not found",
            ),
            response.body(),
        )
    }

    private fun ApplicationTestBuilder.jsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json()
        }
    }

    private companion object {
        const val RPC_PATH = "/api/v1/rpc/ethereum/sepolia"
    }
}

private class StubEthereumRpcGateway(
    private val response: JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", 1)
        put("result", "0x1")
    },
    private val failure: RuntimeException? = null,
) : EthereumRpcGateway {
    val requests = mutableListOf<EthereumRpcRequest>()

    override suspend fun call(request: EthereumRpcRequest): JsonObject {
        requests += request
        failure?.let { throw it }
        return response
    }
}
