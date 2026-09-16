package com.hangwang.tinywallet.server.plugins

import com.hangwang.tinywallet.server.asset.AssetCatalogService
import com.hangwang.tinywallet.server.asset.assetRoutes
import com.hangwang.tinywallet.server.database.DatabaseHealth
import com.hangwang.tinywallet.server.model.HealthResponse
import com.hangwang.tinywallet.server.model.ReadinessResponse
import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.ethereumRpcRoutes
import com.hangwang.tinywallet.server.transaction.TransactionRepository
import com.hangwang.tinywallet.server.transaction.transactionRoutes
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.config.ApplicationConfig
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

private const val SERVICE_NAME = "tinywallet-server"
private const val SERVICE_VERSION = "0.6.0"

fun Application.configureRouting(
    ethereumRpcGateway: EthereumRpcGateway,
    databaseHealth: DatabaseHealth,
    transactionRepository: TransactionRepository,
    assetCatalogService: AssetCatalogService,
) {
    val appEnvironment = environment.config.stringOrDefault("app.environment", "local")

    routing {
        route("/api/v1") {
            get("/health") {
                call.respond(
                    HealthResponse(
                        status = "ok",
                        service = SERVICE_NAME,
                        version = SERVICE_VERSION,
                        environment = appEnvironment,
                    ),
                )
            }

            get("/ready") {
                val databaseIsHealthy = runCatching { databaseHealth.isHealthy() }
                    .onFailure { cause -> environment.log.warn("Database readiness check failed", cause) }
                    .getOrDefault(false)
                val status = if (databaseIsHealthy) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable
                call.respond(
                    status,
                    ReadinessResponse(
                        status = if (databaseIsHealthy) "ready" else "not_ready",
                        service = SERVICE_NAME,
                        version = SERVICE_VERSION,
                        environment = appEnvironment,
                        database = if (databaseIsHealthy) "up" else "down",
                    ),
                )
            }

            ethereumRpcRoutes(ethereumRpcGateway)
            transactionRoutes(transactionRepository)
            assetRoutes(assetCatalogService)
        }
    }
}

private fun ApplicationConfig.stringOrDefault(path: String, default: String): String =
    propertyOrNull(path)?.getString() ?: default
