package com.hangwang.tinywallet.server.rpc

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import kotlinx.serialization.json.Json

fun Application.createEthereumRpcGateway(json: Json): EthereumRpcGateway {
    val rpcUrl = environment.config.property("app.ethereum.sepolia.rpcUrl").getString()
    val configuredRequestTimeoutMillis = environment.config
        .property("app.ethereum.sepolia.requestTimeoutMillis")
        .getString()
        .toLongOrNull()
        ?.takeIf { it > 0L }
        ?: error("app.ethereum.sepolia.requestTimeoutMillis must be a positive integer")

    val client = HttpClient(CIO) {
        expectSuccess = false
        install(ContentNegotiation) {
            json(json)
        }
        install(HttpTimeout) {
            connectTimeoutMillis = minOf(configuredRequestTimeoutMillis, MAX_CONNECT_TIMEOUT_MILLIS)
            requestTimeoutMillis = configuredRequestTimeoutMillis
            socketTimeoutMillis = configuredRequestTimeoutMillis
        }
    }
    monitor.subscribe(ApplicationStopped) {
        client.close()
    }

    return KtorEthereumRpcGateway(
        client = client,
        rpcUrl = rpcUrl,
        logger = environment.log,
    )
}

private const val MAX_CONNECT_TIMEOUT_MILLIS = 5_000L
