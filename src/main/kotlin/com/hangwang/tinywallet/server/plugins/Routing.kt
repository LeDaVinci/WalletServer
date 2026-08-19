package com.hangwang.tinywallet.server.plugins

import com.hangwang.tinywallet.server.model.HealthResponse
import com.hangwang.tinywallet.server.rpc.EthereumRpcGateway
import com.hangwang.tinywallet.server.rpc.ethereumRpcRoutes
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.config.ApplicationConfig
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

private const val SERVICE_NAME = "tinywallet-server"
private const val SERVICE_VERSION = "0.2.0"

fun Application.configureRouting(ethereumRpcGateway: EthereumRpcGateway) {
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

            ethereumRpcRoutes(ethereumRpcGateway)
        }
    }
}

private fun ApplicationConfig.stringOrDefault(path: String, default: String): String =
    propertyOrNull(path)?.getString() ?: default
