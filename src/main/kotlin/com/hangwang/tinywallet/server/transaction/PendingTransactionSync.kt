package com.hangwang.tinywallet.server.transaction

import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.EthereumRpcRequest
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.config.ApplicationConfig
import java.math.BigInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.slf4j.Logger

data class EthereumTransactionReceipt(
    val succeeded: Boolean,
    val blockNumber: BigInteger,
    val gasUsed: BigInteger,
    val effectiveGasPrice: BigInteger,
)

fun interface TransactionReceiptProvider {
    suspend fun getReceipt(transactionHash: String): EthereumTransactionReceipt?
}

class RpcTransactionReceiptProvider(
    private val gateway: EthereumRpcGateway,
) : TransactionReceiptProvider {
    override suspend fun getReceipt(transactionHash: String): EthereumTransactionReceipt? {
        val response = gateway.call(
            EthereumRpcRequest(
                jsonrpc = JSON_RPC_VERSION,
                method = GET_TRANSACTION_RECEIPT_METHOD,
                params = JsonArray(listOf(JsonPrimitive(transactionHash))),
                id = JsonPrimitive(PENDING_SYNC_REQUEST_ID),
            ),
        )
        response["error"]?.let { error ->
            throw ReceiptRpcException("Ethereum RPC returned an error: $error")
        }
        val result = response["result"] ?: throw ReceiptRpcException("Ethereum RPC response has no result")
        if (result is JsonNull) return null
        val receipt = result as? JsonObject ?: throw ReceiptRpcException("Transaction receipt is not an object")
        val status = receipt.requiredHexQuantity("status")
        if (status != BigInteger.ZERO && status != BigInteger.ONE) {
            throw ReceiptRpcException("Transaction receipt has an invalid status")
        }
        return EthereumTransactionReceipt(
            succeeded = status == BigInteger.ONE,
            blockNumber = receipt.requiredHexQuantity("blockNumber"),
            gasUsed = receipt.requiredHexQuantity("gasUsed"),
            effectiveGasPrice = receipt.requiredHexQuantity("effectiveGasPrice"),
        )
    }
}

class PendingTransactionSynchronizer(
    private val repository: TransactionRepository,
    private val receiptProvider: TransactionReceiptProvider,
    private val chainId: Long,
    private val batchSize: Int,
    private val logger: Logger,
) {
    suspend fun syncOnce(): PendingSyncResult {
        val transactions = repository.findPending(chainId, batchSize)
        var confirmed = 0
        var failed = 0
        var stillPending = 0
        var errors = 0

        transactions.forEach { transaction ->
            try {
                val receipt = receiptProvider.getReceipt(transaction.transactionHash)
                if (receipt == null) {
                    stillPending++
                } else {
                    repository.updateReceipt(
                        chainId = transaction.chainId,
                        transactionHash = transaction.transactionHash,
                        succeeded = receipt.succeeded,
                        blockNumber = receipt.blockNumber,
                        gasUsed = receipt.gasUsed,
                        effectiveGasPrice = receipt.effectiveGasPrice,
                    )
                    if (receipt.succeeded) confirmed++ else failed++
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                errors++
                logger.warn(
                    "Pending transaction sync failed hash={} type={}",
                    transaction.transactionHash.redactedHash(),
                    exception.javaClass.simpleName,
                )
            } finally {
                try {
                    repository.markPendingChecked(transaction.chainId, transaction.transactionHash)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (exception: Exception) {
                    logger.warn(
                        "Pending transaction check timestamp update failed hash={} type={}",
                        transaction.transactionHash.redactedHash(),
                        exception.javaClass.simpleName,
                    )
                }
            }
        }
        return PendingSyncResult(
            inspected = transactions.size,
            confirmed = confirmed,
            failed = failed,
            stillPending = stillPending,
            errors = errors,
        )
    }
}

data class PendingSyncResult(
    val inspected: Int,
    val confirmed: Int,
    val failed: Int,
    val stillPending: Int,
    val errors: Int,
)

data class PendingSyncConfig(
    val enabled: Boolean,
    val chainId: Long,
    val intervalMillis: Long,
    val batchSize: Int,
)

fun Application.startPendingTransactionSync(
    repository: TransactionRepository,
    receiptProvider: TransactionReceiptProvider,
) {
    val config = environment.config.pendingSyncConfig()
    if (!config.enabled) {
        environment.log.info("Pending transaction sync is disabled")
        return
    }
    val synchronizer = PendingTransactionSynchronizer(
        repository = repository,
        receiptProvider = receiptProvider,
        chainId = config.chainId,
        batchSize = config.batchSize,
        logger = environment.log,
    )
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    monitor.subscribe(ApplicationStopping) { scope.cancel() }
    scope.launch {
        while (isActive) {
            try {
                val result = synchronizer.syncOnce()
                if (result.inspected > 0) {
                    environment.log.info(
                        "Pending transaction sync completed inspected={} confirmed={} failed={} pending={} errors={}",
                        result.inspected,
                        result.confirmed,
                        result.failed,
                        result.stillPending,
                        result.errors,
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                environment.log.warn(
                    "Pending transaction sync cycle failed type={}",
                    exception.javaClass.simpleName,
                )
            }
            delay(config.intervalMillis)
        }
    }
    environment.log.info(
        "Pending transaction sync started chainId={} intervalMs={} batchSize={}",
        config.chainId,
        config.intervalMillis,
        config.batchSize,
    )
}

internal fun ApplicationConfig.pendingSyncConfig(): PendingSyncConfig = PendingSyncConfig(
    enabled = property("app.transactions.pendingSync.enabled").getString().toBooleanStrictOrNull()
        ?: error("app.transactions.pendingSync.enabled must be true or false"),
    chainId = positiveLong("app.transactions.pendingSync.chainId"),
    intervalMillis = property("app.transactions.pendingSync.intervalMillis").getString().toLongOrNull()
        ?.takeIf { it in MIN_PENDING_SYNC_INTERVAL_MILLIS..MAX_PENDING_SYNC_INTERVAL_MILLIS }
        ?: error(
            "app.transactions.pendingSync.intervalMillis must be between " +
                "$MIN_PENDING_SYNC_INTERVAL_MILLIS and $MAX_PENDING_SYNC_INTERVAL_MILLIS",
        ),
    batchSize = property("app.transactions.pendingSync.batchSize").getString().toIntOrNull()
        ?.takeIf { it in 1..MAX_PENDING_SYNC_BATCH_SIZE }
        ?: error("app.transactions.pendingSync.batchSize must be between 1 and $MAX_PENDING_SYNC_BATCH_SIZE"),
)

private fun ApplicationConfig.positiveLong(path: String): Long =
    property(path).getString().toLongOrNull()?.takeIf { it > 0L }
        ?: error("$path must be a positive integer")

private fun JsonObject.requiredHexQuantity(name: String): BigInteger {
    val rawValue = (get(name) as? JsonPrimitive)?.contentOrNull
        ?.takeIf { it.matches(HEX_QUANTITY_REGEX) }
        ?: throw ReceiptRpcException("Transaction receipt has an invalid $name")
    return rawValue.removePrefix("0x").toBigInteger(16)
}

private fun String.redactedHash(): String = if (length <= 14) this else "${take(8)}…${takeLast(6)}"

class ReceiptRpcException(message: String) : RuntimeException(message)

private const val JSON_RPC_VERSION = "2.0"
private const val GET_TRANSACTION_RECEIPT_METHOD = "eth_getTransactionReceipt"
private const val PENDING_SYNC_REQUEST_ID = "pending-transaction-sync"
private const val MAX_PENDING_SYNC_BATCH_SIZE = 500
private const val MIN_PENDING_SYNC_INTERVAL_MILLIS = 1_000L
private const val MAX_PENDING_SYNC_INTERVAL_MILLIS = 3_600_000L
private val HEX_QUANTITY_REGEX = Regex("^0x(?:0|[1-9a-fA-F][0-9a-fA-F]*)$")
