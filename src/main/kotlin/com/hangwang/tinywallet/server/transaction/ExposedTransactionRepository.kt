package com.hangwang.tinywallet.server.transaction

import java.math.BigDecimal
import java.math.BigInteger
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update

class ExposedTransactionRepository(
    private val database: Database,
) : TransactionRepository {
    override suspend fun savePending(transaction: NewPendingTransaction): SaveTransactionResult = dbQuery {
        val id = UUID.randomUUID()
        val now = transaction.submittedAt.atOffset(ZoneOffset.UTC)
        val inserted = TransactionsTable.insertIgnore {
            it[TransactionsTable.id] = id
            it[chainId] = transaction.chainId
            it[transactionHash] = transaction.transactionHash
            it[fromAddress] = transaction.fromAddress
            it[toAddress] = transaction.toAddress
            it[valueWei] = transaction.valueWei.toBigDecimal()
            it[nonce] = transaction.nonce.toBigDecimal()
            it[status] = TransactionStatus.PENDING
            it[submittedAt] = now
            it[updatedAt] = now
        }.insertedCount > 0

        val stored = findQuery(transaction.chainId, transaction.transactionHash)
            ?: error("Transaction insert completed without a readable row")
        if (!inserted && !stored.matches(transaction)) {
            throw TransactionConflictException()
        }
        SaveTransactionResult(stored, inserted)
    }

    override suspend fun find(chainId: Long, transactionHash: String): WalletTransaction? = dbQuery {
        findQuery(chainId, transactionHash)
    }

    override suspend fun findByAddress(
        chainId: Long,
        address: String,
        status: TransactionStatus?,
        page: Int,
        pageSize: Int,
    ): TransactionPage = dbQuery {
        val addressCondition = (TransactionsTable.fromAddress eq address) or
            (TransactionsTable.toAddress eq address)
        val condition = if (status == null) {
            (TransactionsTable.chainId eq chainId) and addressCondition
        } else {
            (TransactionsTable.chainId eq chainId) and addressCondition and
                (TransactionsTable.status eq status)
        }
        val query = TransactionsTable.selectAll().where { condition }
        val totalItems = query.count()
        val offset = (page.toLong() - 1L) * pageSize
        val items = query
            .orderBy(
                TransactionsTable.submittedAt to SortOrder.DESC,
                TransactionsTable.id to SortOrder.DESC,
            )
            .limit(pageSize)
            .offset(offset)
            .map { row: ResultRow -> row.toTransaction() }
        TransactionPage(items, page, pageSize, totalItems)
    }

    override suspend fun findPending(chainId: Long, limit: Int): List<WalletTransaction> = dbQuery {
        TransactionsTable.selectAll()
            .where {
                (TransactionsTable.chainId eq chainId) and
                    (TransactionsTable.status eq TransactionStatus.PENDING)
            }
            .orderBy(TransactionsTable.updatedAt to SortOrder.ASC)
            .limit(limit)
            .map { row: ResultRow -> row.toTransaction() }
    }

    override suspend fun markPendingChecked(chainId: Long, transactionHash: String) {
        dbQuery {
            TransactionsTable.update({
                (TransactionsTable.chainId eq chainId) and
                    (TransactionsTable.transactionHash eq transactionHash) and
                    (TransactionsTable.status eq TransactionStatus.PENDING)
            }) {
                it[updatedAt] = OffsetDateTime.now(ZoneOffset.UTC)
            }
        }
    }

    override suspend fun updateReceipt(
        chainId: Long,
        transactionHash: String,
        succeeded: Boolean,
        blockNumber: BigInteger,
        gasUsed: BigInteger,
        effectiveGasPrice: BigInteger,
    ): WalletTransaction? = dbQuery {
        TransactionsTable.update({
            (TransactionsTable.chainId eq chainId) and
                (TransactionsTable.transactionHash eq transactionHash) and
                (TransactionsTable.status eq TransactionStatus.PENDING)
        }) {
            it[status] = if (succeeded) TransactionStatus.CONFIRMED else TransactionStatus.FAILED
            it[TransactionsTable.blockNumber] = blockNumber.toBigDecimal()
            it[TransactionsTable.gasUsed] = gasUsed.toBigDecimal()
            it[TransactionsTable.effectiveGasPrice] = effectiveGasPrice.toBigDecimal()
            it[updatedAt] = OffsetDateTime.now(ZoneOffset.UTC)
        }
        findQuery(chainId, transactionHash)
    }

    private fun findQuery(chainId: Long, transactionHash: String): WalletTransaction? =
        TransactionsTable.selectAll()
            .where {
                (TransactionsTable.chainId eq chainId) and
                    (TransactionsTable.transactionHash eq transactionHash)
            }
            .limit(1)
            .singleOrNull()
            ?.let { row: ResultRow -> row.toTransaction() }

    private suspend fun <T> dbQuery(block: suspend () -> T): T =
        suspendTransaction(db = database) { block() }
}

private fun ResultRow.toTransaction(): WalletTransaction = WalletTransaction(
    id = this[TransactionsTable.id],
    chainId = this[TransactionsTable.chainId],
    transactionHash = this[TransactionsTable.transactionHash],
    fromAddress = this[TransactionsTable.fromAddress],
    toAddress = this[TransactionsTable.toAddress],
    valueWei = this[TransactionsTable.valueWei].toBigIntegerExact(),
    nonce = this[TransactionsTable.nonce].toBigIntegerExact(),
    status = this[TransactionsTable.status],
    blockNumber = this[TransactionsTable.blockNumber]?.toBigIntegerExact(),
    gasUsed = this[TransactionsTable.gasUsed]?.toBigIntegerExact(),
    effectiveGasPrice = this[TransactionsTable.effectiveGasPrice]?.toBigIntegerExact(),
    submittedAt = this[TransactionsTable.submittedAt].toInstant(),
    updatedAt = this[TransactionsTable.updatedAt].toInstant(),
)

private fun WalletTransaction.matches(transaction: NewPendingTransaction): Boolean =
    chainId == transaction.chainId &&
        transactionHash == transaction.transactionHash &&
        fromAddress == transaction.fromAddress &&
        toAddress == transaction.toAddress &&
        valueWei == transaction.valueWei &&
        nonce == transaction.nonce

private fun BigInteger.toBigDecimal(): BigDecimal = BigDecimal(this)
