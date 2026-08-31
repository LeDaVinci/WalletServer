package com.hangwang.tinywallet.server.transaction

import java.math.BigInteger
import java.time.Instant
import java.util.UUID

enum class TransactionStatus {
    PENDING,
    CONFIRMED,
    FAILED,
}

data class WalletTransaction(
    val id: UUID,
    val chainId: Long,
    val transactionHash: String,
    val fromAddress: String,
    val toAddress: String,
    val valueWei: BigInteger,
    val nonce: BigInteger,
    val status: TransactionStatus,
    val blockNumber: BigInteger?,
    val gasUsed: BigInteger?,
    val effectiveGasPrice: BigInteger?,
    val submittedAt: Instant,
    val updatedAt: Instant,
)

data class NewPendingTransaction(
    val chainId: Long,
    val transactionHash: String,
    val fromAddress: String,
    val toAddress: String,
    val valueWei: BigInteger,
    val nonce: BigInteger,
    val submittedAt: Instant,
)

data class TransactionPage(
    val items: List<WalletTransaction>,
    val page: Int,
    val pageSize: Int,
    val totalItems: Long,
)

data class SaveTransactionResult(
    val transaction: WalletTransaction,
    val created: Boolean,
)

class TransactionConflictException : RuntimeException("Transaction hash already exists with different data")
