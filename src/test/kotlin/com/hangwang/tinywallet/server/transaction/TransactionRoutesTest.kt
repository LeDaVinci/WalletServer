package com.hangwang.tinywallet.server.transaction

import com.hangwang.tinywallet.server.configureApplication
import com.hangwang.tinywallet.server.database.DatabaseHealth
import com.hangwang.tinywallet.server.model.ApiError
import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.EthereumRpcRequest
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class TransactionRoutesTest {
    @Test
    fun `creates and reads a pending transaction`() = testApplication {
        applicationWith(InMemoryTransactionRepository())
        val client = createClient { install(ContentNegotiation) { json() } }

        val createResponse = client.post(TRANSACTIONS_PATH) {
            contentType(ContentType.Application.Json)
            setBody(validRequest())
        }

        assertEquals(HttpStatusCode.Created, createResponse.status)
        val created = createResponse.body<TransactionResponse>()
        assertEquals(TRANSACTION_HASH.lowercase(), created.transactionHash)
        assertEquals(FROM_ADDRESS.lowercase(), created.fromAddress)
        assertEquals("PENDING", created.status)

        val detailResponse = client.get("$TRANSACTIONS_PATH/${created.transactionHash}?chainId=$CHAIN_ID")
        assertEquals(HttpStatusCode.OK, detailResponse.status)
        assertEquals(created, detailResponse.body())
    }

    @Test
    fun `repeating the same transaction is idempotent`() = testApplication {
        applicationWith(InMemoryTransactionRepository())
        val client = createClient { install(ContentNegotiation) { json() } }

        val first = client.post(TRANSACTIONS_PATH) {
            contentType(ContentType.Application.Json)
            setBody(validRequest())
        }
        val second = client.post(TRANSACTIONS_PATH) {
            contentType(ContentType.Application.Json)
            setBody(validRequest())
        }

        assertEquals(HttpStatusCode.Created, first.status)
        assertEquals(HttpStatusCode.OK, second.status)
        assertEquals(first.body<TransactionResponse>().id, second.body<TransactionResponse>().id)
    }

    @Test
    fun `rejects conflicting data for an existing transaction hash`() = testApplication {
        applicationWith(InMemoryTransactionRepository())
        val client = createClient { install(ContentNegotiation) { json() } }
        client.post(TRANSACTIONS_PATH) {
            contentType(ContentType.Application.Json)
            setBody(validRequest())
        }

        val response = client.post(TRANSACTIONS_PATH) {
            contentType(ContentType.Application.Json)
            setBody(validRequest().copy(valueWei = "2"))
        }

        assertEquals(HttpStatusCode.Conflict, response.status)
        assertEquals(
            ApiError(
                code = "TRANSACTION_CONFLICT",
                message = "Transaction hash already exists with different data",
            ),
            response.body(),
        )
    }

    @Test
    fun `lists address transactions with pagination metadata`() = testApplication {
        applicationWith(InMemoryTransactionRepository())
        val client = createClient { install(ContentNegotiation) { json() } }
        repeat(3) { index ->
            client.post(TRANSACTIONS_PATH) {
                contentType(ContentType.Application.Json)
                setBody(validRequest(index))
            }
        }

        val response = client.get(
            "$TRANSACTIONS_PATH?chainId=$CHAIN_ID&address=$FROM_ADDRESS&page=2&pageSize=2&status=pending",
        )

        assertEquals(HttpStatusCode.OK, response.status)
        val page = response.body<TransactionPageResponse>()
        assertEquals(1, page.items.size)
        assertEquals(2, page.page)
        assertEquals(2, page.pageSize)
        assertEquals(3, page.totalItems)
        assertEquals(2, page.totalPages)
    }

    @Test
    fun `rejects malformed transaction data`() = testApplication {
        applicationWith(InMemoryTransactionRepository())
        val client = createClient { install(ContentNegotiation) { json() } }

        val response = client.post(TRANSACTIONS_PATH) {
            contentType(ContentType.Application.Json)
            setBody(validRequest().copy(valueWei = "-1"))
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("INVALID_TRANSACTION", response.body<ApiError>().code)
    }

    private fun io.ktor.server.testing.ApplicationTestBuilder.applicationWith(
        repository: TransactionRepository,
    ) {
        application {
            configureApplication(
                ethereumRpcGateway = NoOpEthereumRpcGateway,
                databaseHealth = DatabaseHealth { true },
                transactionRepository = repository,
            )
        }
    }

    private fun validRequest(index: Int = 0) = CreateTransactionRequest(
        chainId = CHAIN_ID,
        transactionHash = "0x${index.toString(16).padStart(64, '0')}".let {
            if (index == 0) TRANSACTION_HASH else it
        },
        fromAddress = FROM_ADDRESS,
        toAddress = TO_ADDRESS,
        valueWei = "1",
        nonce = index.toString(),
    )

    private companion object {
        const val CHAIN_ID = 11_155_111L
        const val TRANSACTIONS_PATH = "/api/v1/transactions"
        const val TRANSACTION_HASH = "0xAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        const val FROM_ADDRESS = "0xBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"
        const val TO_ADDRESS = "0xCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC"
    }
}

private data object NoOpEthereumRpcGateway : EthereumRpcGateway {
    override suspend fun call(request: EthereumRpcRequest): JsonObject = error("Unexpected RPC call")
}
