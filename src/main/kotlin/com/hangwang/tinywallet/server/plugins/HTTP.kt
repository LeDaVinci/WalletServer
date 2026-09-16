package com.hangwang.tinywallet.server.plugins

import com.hangwang.tinywallet.server.asset.AssetPriceUpstreamException
import com.hangwang.tinywallet.server.model.ApiError
import com.hangwang.tinywallet.server.model.ApiException
import com.hangwang.tinywallet.server.rpc.RpcUpstreamHttpException
import com.hangwang.tinywallet.server.rpc.RpcUpstreamInvalidResponseException
import com.hangwang.tinywallet.server.rpc.RpcUpstreamTimeoutException
import com.hangwang.tinywallet.server.rpc.RpcUpstreamUnavailableException
import com.hangwang.tinywallet.server.transaction.TransactionConflictException
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond

fun Application.configureHTTP() {
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            call.respond(
                cause.status,
                ApiError(
                    code = cause.errorCode,
                    message = cause.message,
                ),
            )
        }

        exception<BadRequestException> { call, cause ->
            call.application.environment.log.debug("Invalid request body", cause)
            call.respond(
                HttpStatusCode.BadRequest,
                ApiError(
                    code = "INVALID_REQUEST",
                    message = "Invalid request body",
                ),
            )
        }

        exception<PayloadTooLargeException> { call, _ ->
            call.respond(
                HttpStatusCode.PayloadTooLarge,
                ApiError(
                    code = "PAYLOAD_TOO_LARGE",
                    message = "Request body is too large",
                ),
            )
        }

        exception<TransactionConflictException> { call, _ ->
            call.respond(
                HttpStatusCode.Conflict,
                ApiError(
                    code = "TRANSACTION_CONFLICT",
                    message = "Transaction hash already exists with different data",
                ),
            )
        }

        exception<AssetPriceUpstreamException> { call, cause ->
            call.application.environment.log.warn("Asset price upstream unavailable", cause)
            call.respond(
                HttpStatusCode.BadGateway,
                ApiError(
                    code = "PRICE_UPSTREAM_UNAVAILABLE",
                    message = "Asset price is temporarily unavailable",
                ),
            )
        }

        exception<RpcUpstreamTimeoutException> { call, cause ->
            call.application.environment.log.warn(
                "Ethereum RPC upstream timed out type={}",
                cause.cause?.javaClass?.simpleName,
            )
            call.respond(
                HttpStatusCode.GatewayTimeout,
                ApiError(
                    code = "RPC_UPSTREAM_TIMEOUT",
                    message = "Ethereum RPC upstream timed out",
                ),
            )
        }

        exception<RpcUpstreamUnavailableException> { call, cause ->
            call.application.environment.log.warn(
                "Ethereum RPC upstream unavailable type={}",
                cause.cause?.javaClass?.simpleName,
            )
            call.respond(
                HttpStatusCode.BadGateway,
                ApiError(
                    code = "RPC_UPSTREAM_UNAVAILABLE",
                    message = "Ethereum RPC upstream unavailable",
                ),
            )
        }

        exception<RpcUpstreamHttpException> { call, cause ->
            call.application.environment.log.warn(
                "Ethereum RPC upstream returned HTTP {}",
                cause.statusCode,
            )
            call.respond(
                HttpStatusCode.BadGateway,
                ApiError(
                    code = "RPC_UPSTREAM_HTTP_ERROR",
                    message = "Ethereum RPC upstream returned an HTTP error",
                ),
            )
        }

        exception<RpcUpstreamInvalidResponseException> { call, cause ->
            call.application.environment.log.warn(
                "Ethereum RPC upstream returned invalid JSON type={}",
                cause.cause?.javaClass?.simpleName,
            )
            call.respond(
                HttpStatusCode.BadGateway,
                ApiError(
                    code = "RPC_UPSTREAM_INVALID_RESPONSE",
                    message = "Ethereum RPC upstream returned an invalid response",
                ),
            )
        }

        status(HttpStatusCode.NotFound) { call, status ->
            call.respond(
                status,
                ApiError(
                    code = "NOT_FOUND",
                    message = "Resource not found",
                ),
            )
        }

        status(HttpStatusCode.PayloadTooLarge) { call, status ->
            call.respond(
                status,
                ApiError(
                    code = "PAYLOAD_TOO_LARGE",
                    message = "Request body is too large",
                ),
            )
        }

        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Unhandled server error", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiError(
                    code = "INTERNAL_ERROR",
                    message = "Internal server error",
                ),
            )
        }
    }
}
