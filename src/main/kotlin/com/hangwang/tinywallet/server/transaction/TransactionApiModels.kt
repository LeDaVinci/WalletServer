package com.hangwang.tinywallet.server.transaction

import kotlinx.serialization.Serializable

@Serializable
data class CreateTransactionRequest(
    val chainId: Long,
    val transactionHash: String,
    val fromAddress: String,
    val toAddress: String,
    val valueWei: String,
    val nonce: String,
)

@Serializable
data class TransactionResponse(
    val id: String,
    val chainId: Long,
    val transactionHash: String,
    val fromAddress: String,
    val toAddress: String,
    val valueWei: String,
    val nonce: String,
    val status: String,
    val blockNumber: String? = null,
    val gasUsed: String? = null,
    val effectiveGasPrice: String? = null,
    val submittedAt: String,
    val updatedAt: String,
)

@Serializable
data class TransactionPageResponse(
    val items: List<TransactionResponse>,
    val page: Int,
    val pageSize: Int,
    val totalItems: Long,
    val totalPages: Long,
)

internal fun WalletTransaction.toResponse(): TransactionResponse = TransactionResponse(
    id = id.toString(),
    chainId = chainId,
    transactionHash = transactionHash,
    fromAddress = fromAddress,
    toAddress = toAddress,
    valueWei = valueWei.toString(),
    nonce = nonce.toString(),
    status = status.name,
    blockNumber = blockNumber?.toString(),
    gasUsed = gasUsed?.toString(),
    effectiveGasPrice = effectiveGasPrice?.toString(),
    submittedAt = submittedAt.toString(),
    updatedAt = updatedAt.toString(),
)

internal fun TransactionPage.toResponse(): TransactionPageResponse = TransactionPageResponse(
    items = items.map(WalletTransaction::toResponse),
    page = page,
    pageSize = pageSize,
    totalItems = totalItems,
    totalPages = if (totalItems == 0L) 0L else (totalItems + pageSize - 1L) / pageSize,
)
