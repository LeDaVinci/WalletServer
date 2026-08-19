package com.hangwang.tinywallet.server.rpc

import com.hangwang.tinywallet.server.plugins.createApplicationJson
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
import kotlinx.serialization.json.JsonPrimitive
import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EthereumRpcGatewayTest {
    @Test
    fun `valid upstream JSON-RPC response is returned`() = runBlocking {
        val client = jsonClient(
            content = """{"jsonrpc":"2.0","id":1,"result":"0xaa36a7"}""",
        )
        val gateway = gateway(client)

        val response = gateway.call(chainIdRequest())

        assertEquals("0xaa36a7", (response["result"] as JsonPrimitive).content)
        client.close()
    }

    @Test
    fun `mismatched upstream response id is rejected`() = runBlocking {
        val client = jsonClient(
            content = """{"jsonrpc":"2.0","id":2,"result":"0xaa36a7"}""",
        )
        val gateway = gateway(client)

        assertFailsWith<RpcUpstreamInvalidResponseException> {
            gateway.call(chainIdRequest())
        }
        client.close()
    }

    @Test
    fun `upstream HTTP error is rejected`() = runBlocking {
        val client = jsonClient(
            content = "rate limited",
            status = HttpStatusCode.TooManyRequests,
        )
        val gateway = gateway(client)

        val exception = assertFailsWith<RpcUpstreamHttpException> {
            gateway.call(chainIdRequest())
        }

        assertEquals(HttpStatusCode.TooManyRequests.value, exception.statusCode)
        client.close()
    }

    @Test
    fun `malformed upstream JSON-RPC error is rejected`() = runBlocking {
        val client = jsonClient(
            content = """{"jsonrpc":"2.0","id":1,"error":"failed"}""",
        )
        val gateway = gateway(client)

        assertFailsWith<RpcUpstreamInvalidResponseException> {
            gateway.call(chainIdRequest())
        }
        client.close()
    }

    private fun jsonClient(
        content: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ): HttpClient = HttpClient(
        MockEngine {
            respond(
                content = content,
                status = status,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        },
    ) {
        expectSuccess = false
        install(ContentNegotiation) {
            json(createApplicationJson())
        }
    }

    private fun gateway(client: HttpClient): EthereumRpcGateway = KtorEthereumRpcGateway(
        client = client,
        rpcUrl = "https://rpc.example.test",
        logger = LoggerFactory.getLogger(EthereumRpcGatewayTest::class.java),
    )

    private fun chainIdRequest(): EthereumRpcRequest = EthereumRpcRequest(
        jsonrpc = "2.0",
        method = "eth_chainId",
        id = JsonPrimitive(1),
    )
}
