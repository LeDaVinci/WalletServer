package com.hangwang.tinywallet.server.transaction

import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.EthereumRpcRequest
import io.ktor.server.config.MapApplicationConfig
import java.math.BigInteger
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PendingTransactionSyncTest {
    @Test
    fun `receipt provider returns null while transaction is pending`() = runBlocking {
        val provider = RpcTransactionReceiptProvider(
            StubReceiptGateway { request -> rpcResponse(request, JsonNull) },
        )

        assertNull(provider.getReceipt(transactionHash(1)))
    }

    @Test
    fun `receipt provider parses a mined transaction`() = runBlocking {
        val provider = RpcTransactionReceiptProvider(
            StubReceiptGateway { request ->
                rpcResponse(
                    request,
                    buildJsonObject {
                        put("status", "0x1")
                        put("blockNumber", "0x10")
                        put("gasUsed", "0x5208")
                        put("effectiveGasPrice", "0x3b9aca00")
                    },
                )
            },
        )

        assertEquals(
            EthereumTransactionReceipt(
                succeeded = true,
                blockNumber = BigInteger.valueOf(16),
                gasUsed = BigInteger.valueOf(21_000),
                effectiveGasPrice = BigInteger.valueOf(1_000_000_000),
            ),
            provider.getReceipt(transactionHash(1)),
        )
    }

    @Test
    fun `synchronizer isolates failures and updates mined transactions`() = runBlocking {
        val repository = InMemoryTransactionRepository()
        repeat(4) { index -> repository.savePending(pendingTransaction(index + 1)) }
        val synchronizer = PendingTransactionSynchronizer(
            repository = repository,
            receiptProvider = TransactionReceiptProvider { hash ->
                when (hash) {
                    transactionHash(1) -> receipt(succeeded = true)
                    transactionHash(2) -> receipt(succeeded = false)
                    transactionHash(3) -> null
                    else -> error("temporary RPC failure")
                }
            },
            chainId = SEPOLIA_CHAIN_ID,
            batchSize = 10,
            logger = LoggerFactory.getLogger("PendingTransactionSyncTest"),
        )

        val result = synchronizer.syncOnce()

        assertEquals(PendingSyncResult(4, 1, 1, 1, 1), result)
        assertEquals(TransactionStatus.CONFIRMED, repository.find(SEPOLIA_CHAIN_ID, transactionHash(1))?.status)
        assertEquals(TransactionStatus.FAILED, repository.find(SEPOLIA_CHAIN_ID, transactionHash(2))?.status)
        assertEquals(TransactionStatus.PENDING, repository.find(SEPOLIA_CHAIN_ID, transactionHash(3))?.status)
        assertEquals(TransactionStatus.PENDING, repository.find(SEPOLIA_CHAIN_ID, transactionHash(4))?.status)
    }

    @Test
    fun `reads valid pending sync configuration`() {
        val config = validConfig().pendingSyncConfig()

        assertEquals(PendingSyncConfig(true, SEPOLIA_CHAIN_ID, 15_000, 100), config)
    }

    @Test
    fun `rejects an unsafe polling interval`() {
        val config = validConfig().apply {
            put("app.transactions.pendingSync.intervalMillis", "10")
        }

        assertFailsWith<IllegalStateException> { config.pendingSyncConfig() }
    }

    private fun pendingTransaction(index: Int) = NewPendingTransaction(
        chainId = SEPOLIA_CHAIN_ID,
        transactionHash = transactionHash(index),
        fromAddress = "0x${"a".repeat(40)}",
        toAddress = "0x${"b".repeat(40)}",
        valueWei = BigInteger.valueOf(index.toLong()),
        nonce = BigInteger.valueOf(index.toLong()),
        submittedAt = Instant.parse("2026-08-24T00:00:00Z").plusSeconds(index.toLong()),
    )

    private fun receipt(succeeded: Boolean) = EthereumTransactionReceipt(
        succeeded = succeeded,
        blockNumber = BigInteger.TEN,
        gasUsed = BigInteger.valueOf(21_000),
        effectiveGasPrice = BigInteger.valueOf(1_000_000_000),
    )

    private fun validConfig() = MapApplicationConfig(
        "app.transactions.pendingSync.enabled" to "true",
        "app.transactions.pendingSync.chainId" to SEPOLIA_CHAIN_ID.toString(),
        "app.transactions.pendingSync.intervalMillis" to "15000",
        "app.transactions.pendingSync.batchSize" to "100",
    )

    private companion object {
        const val SEPOLIA_CHAIN_ID = 11_155_111L
    }
}

private class StubReceiptGateway(
    private val response: (EthereumRpcRequest) -> JsonObject,
) : EthereumRpcGateway {
    override suspend fun call(request: EthereumRpcRequest): JsonObject = response(request)
}

private fun rpcResponse(request: EthereumRpcRequest, result: kotlinx.serialization.json.JsonElement) =
    buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", request.id)
        put("result", result)
    }

private fun transactionHash(index: Int): String = "0x${index.toString(16).padStart(64, '0')}"
