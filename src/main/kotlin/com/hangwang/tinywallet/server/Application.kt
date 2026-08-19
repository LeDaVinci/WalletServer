package com.hangwang.tinywallet.server

import com.hangwang.tinywallet.server.plugins.configureHTTP
import com.hangwang.tinywallet.server.plugins.configureMonitoring
import com.hangwang.tinywallet.server.plugins.configureRouting
import com.hangwang.tinywallet.server.plugins.configureSerialization
import com.hangwang.tinywallet.server.plugins.createApplicationJson
import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.createEthereumRpcGateway
import io.ktor.server.application.Application
import kotlinx.serialization.json.Json

fun Application.module() {
    val json = createApplicationJson()
    configureApplication(
        ethereumRpcGateway = createEthereumRpcGateway(json),
        json = json,
    )
}

internal fun Application.configureApplication(
    ethereumRpcGateway: EthereumRpcGateway,
    json: Json = createApplicationJson(),
) {
    configureSerialization(json)
    configureMonitoring()
    configureHTTP()
    configureRouting(ethereumRpcGateway)
}
