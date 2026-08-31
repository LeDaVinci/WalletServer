package com.hangwang.tinywallet.server.transaction

import java.math.BigInteger
import java.time.Instant
import java.util.UUID

class InMemoryTransactionRepository : TransactionRepository {
    private val transactions = linkedMapOf<Pair<Long, String>, WalletTransaction>()

    override suspend fun savePending(transaction: NewPendingTransaction): SaveTransactionResult {
        val key = transaction.chainId to transaction.transactionHash
        val existing = transactions[key]
        if (existing != null) {
            if (!existing.matches(transaction)) throw TransactionConflictException()
            return SaveTransactionResult(existing, created = false)
        }
        val stored = WalletTransaction(
            id = UUID.randomUUID(),
            chainId = transaction.chainId,
            transactionHash = transaction.transactionHash,
            fromAddress = transaction.fromAddress,
            toAddress = transaction.toAddress,
            valueWei = transaction.valueWei,
            nonce = transaction.nonce,
            status = TransactionStatus.PENDING,
            blockNumber = null,
            gasUsed = null,
            effectiveGasPrice = null,
            submittedAt = transaction.submittedAt,
            updatedAt = transaction.submittedAt,
        )
        transactions[key] = stored
        return SaveTransactionResult(stored, created = true)
    }

    override suspend fun find(chainId: Long, transactionHash: String): WalletTransaction? =
        transactions[chainId to transactionHash]

    override suspend fun findByAddress(
        chainId: Long,
        address: String,
        status: TransactionStatus?,
        page: Int,
        pageSize: Int,
    ): TransactionPage {
        val matching = transactions.values
            .filter { transaction ->
                transaction.chainId == chainId &&
                    (transaction.fromAddress == address || transaction.toAddress == address) &&
                    (status == null || transaction.status == status)
            }
            .sortedWith(compareByDescending<WalletTransaction> { it.submittedAt }.thenByDescending { it.id })
        return TransactionPage(
            items = matching.drop((page - 1) * pageSize).take(pageSize),
            page = page,
            pageSize = pageSize,
            totalItems = matching.size.toLong(),
        )
    }

    override suspend fun findPending(chainId: Long, limit: Int): List<WalletTransaction> = transactions.values
        .filter { it.chainId == chainId && it.status == TransactionStatus.PENDING }
        .sortedBy(WalletTransaction::updatedAt)
        .take(limit)

    override suspend fun markPendingChecked(chainId: Long, transactionHash: String) {
        val key = chainId to transactionHash
        val existing = transactions[key]?.takeIf { it.status == TransactionStatus.PENDING } ?: return
        transactions[key] = existing.copy(updatedAt = Instant.now())
    }

    override suspend fun updateReceipt(
        chainId: Long,
        transactionHash: String,
        succeeded: Boolean,
        blockNumber: BigInteger,
        gasUsed: BigInteger,
        effectiveGasPrice: BigInteger,
    ): WalletTransaction? {
        val key = chainId to transactionHash
        val existing = transactions[key] ?: return null
        return existing.copy(
            status = if (succeeded) TransactionStatus.CONFIRMED else TransactionStatus.FAILED,
            blockNumber = blockNumber,
            gasUsed = gasUsed,
            effectiveGasPrice = effectiveGasPrice,
            updatedAt = Instant.now(),
        ).also { transactions[key] = it }
    }
}

private fun WalletTransaction.matches(transaction: NewPendingTransaction): Boolean =
    chainId == transaction.chainId &&
        transactionHash == transaction.transactionHash &&
        fromAddress == transaction.fromAddress &&
        toAddress == transaction.toAddress &&
        valueWei == transaction.valueWei &&
        nonce == transaction.nonce
