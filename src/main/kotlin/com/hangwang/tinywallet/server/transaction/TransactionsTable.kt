package com.hangwang.tinywallet.server.transaction

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

internal object TransactionsTable : Table("transactions") {
    val id = javaUUID("id")
    val chainId = long("chain_id")
    val transactionHash = varchar("transaction_hash", 66)
    val fromAddress = varchar("from_address", 42)
    val toAddress = varchar("to_address", 42)
    val valueWei = decimal("value_wei", precision = 78, scale = 0)
    val nonce = decimal("nonce", precision = 78, scale = 0)
    val status = enumerationByName<TransactionStatus>("status", 16)
    val blockNumber = decimal("block_number", precision = 78, scale = 0).nullable()
    val gasUsed = decimal("gas_used", precision = 78, scale = 0).nullable()
    val effectiveGasPrice = decimal("effective_gas_price", precision = 78, scale = 0).nullable()
    val submittedAt = timestampWithTimeZone("submitted_at")
    val updatedAt = timestampWithTimeZone("updated_at")

    override val primaryKey = PrimaryKey(id)
}
