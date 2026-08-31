package com.hangwang.tinywallet.server

import com.hangwang.tinywallet.server.database.DatabaseHealth
import com.hangwang.tinywallet.server.database.createAppDatabase
import com.hangwang.tinywallet.server.plugins.configureHTTP
import com.hangwang.tinywallet.server.plugins.configureMonitoring
import com.hangwang.tinywallet.server.plugins.configureRouting
import com.hangwang.tinywallet.server.plugins.configureSerialization
import com.hangwang.tinywallet.server.plugins.createApplicationJson
import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.createEthereumRpcGateway
import com.hangwang.tinywallet.server.transaction.ExposedTransactionRepository
import com.hangwang.tinywallet.server.transaction.RpcTransactionReceiptProvider
import com.hangwang.tinywallet.server.transaction.TransactionRepository
import com.hangwang.tinywallet.server.transaction.startPendingTransactionSync
import io.ktor.server.application.Application
import kotlinx.serialization.json.Json

fun Application.module() {
    val json = createApplicationJson()
    val database = createAppDatabase()
    val ethereumRpcGateway = createEthereumRpcGateway(json)
    val transactionRepository = ExposedTransactionRepository(database.database)
    configureApplication(
        ethereumRpcGateway = ethereumRpcGateway,
        databaseHealth = database,
        transactionRepository = transactionRepository,
        json = json,
    )
    startPendingTransactionSync(
        repository = transactionRepository,
        receiptProvider = RpcTransactionReceiptProvider(ethereumRpcGateway),
    )
}

internal fun Application.configureApplication(
    ethereumRpcGateway: EthereumRpcGateway,
    databaseHealth: DatabaseHealth,
    transactionRepository: TransactionRepository,
    json: Json = createApplicationJson(),
) {
    configureSerialization(json)
    configureMonitoring()
    configureHTTP()
    configureRouting(ethereumRpcGateway, databaseHealth, transactionRepository)
}
