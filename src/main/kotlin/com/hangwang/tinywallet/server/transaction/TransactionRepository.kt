package com.hangwang.tinywallet.server.transaction

import java.math.BigInteger

interface TransactionRepository {
    suspend fun savePending(transaction: NewPendingTransaction): SaveTransactionResult

    suspend fun find(chainId: Long, transactionHash: String): WalletTransaction?

    suspend fun findByAddress(
        chainId: Long,
        address: String,
        status: TransactionStatus?,
        page: Int,
        pageSize: Int,
    ): TransactionPage

    suspend fun findPending(chainId: Long, limit: Int): List<WalletTransaction>

    suspend fun markPendingChecked(chainId: Long, transactionHash: String)

    suspend fun updateReceipt(
        chainId: Long,
        transactionHash: String,
        succeeded: Boolean,
        blockNumber: BigInteger,
        gasUsed: BigInteger,
        effectiveGasPrice: BigInteger,
    ): WalletTransaction?
}
