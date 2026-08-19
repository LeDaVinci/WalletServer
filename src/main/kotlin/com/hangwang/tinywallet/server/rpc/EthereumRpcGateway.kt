package com.hangwang.tinywallet.server.rpc

import io.ktor.client.HttpClient
import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.slf4j.Logger
import java.io.IOException

interface EthereumRpcGateway {
    suspend fun call(request: EthereumRpcRequest): JsonObject
}

class KtorEthereumRpcGateway(
    private val client: HttpClient,
    private val rpcUrl: String,
    private val logger: Logger,
) : EthereumRpcGateway {
    override suspend fun call(request: EthereumRpcRequest): JsonObject {
        val startedAtNanos = System.nanoTime()
        return try {
            val response = try {
                client.post(rpcUrl) {
                    contentType(ContentType.Application.Json)
                    setBody(request)
                }
            } catch (exception: HttpRequestTimeoutException) {
                throw RpcUpstreamTimeoutException(exception)
            } catch (exception: ConnectTimeoutException) {
                throw RpcUpstreamTimeoutException(exception)
            } catch (exception: SocketTimeoutException) {
                throw RpcUpstreamTimeoutException(exception)
            } catch (exception: java.net.SocketTimeoutException) {
                throw RpcUpstreamTimeoutException(exception)
            } catch (exception: IOException) {
                throw RpcUpstreamUnavailableException(exception)
            }

            if (!response.status.isSuccess()) {
                throw RpcUpstreamHttpException(response.status.value)
            }

            val rpcResponse = try {
                response.body<JsonObject>()
            } catch (exception: SerializationException) {
                throw RpcUpstreamInvalidResponseException(exception)
            } catch (exception: NoTransformationFoundException) {
                throw RpcUpstreamInvalidResponseException(exception)
            }
            if (!rpcResponse.isValidResponseTo(request)) {
                throw RpcUpstreamInvalidResponseException(
                    IllegalStateException("Invalid JSON-RPC response envelope"),
                )
            }
            rpcResponse
        } finally {
            logger.info(
                "Ethereum RPC method={} durationMs={}",
                request.method,
                (System.nanoTime() - startedAtNanos) / NANOS_PER_MILLISECOND,
            )
        }
    }

    private companion object {
        const val NANOS_PER_MILLISECOND = 1_000_000L
    }
}

private fun JsonObject.isValidResponseTo(request: EthereumRpcRequest): Boolean {
    val hasResult = containsKey("result")
    val hasError = containsKey("error")
    val hasValidEnvelope = (get("jsonrpc") as? JsonPrimitive)?.contentOrNull == "2.0" &&
        get("id") == request.id &&
        hasResult.xor(hasError)
    if (!hasValidEnvelope) return false
    if (!hasError) return true

    val error = get("error") as? JsonObject ?: return false
    val code = error["code"] as? JsonPrimitive
    val message = error["message"] as? JsonPrimitive
    return code?.intOrNull != null && message?.isString == true
}

class RpcUpstreamTimeoutException(cause: Throwable) : RuntimeException(cause)

class RpcUpstreamUnavailableException(cause: Throwable) : RuntimeException(cause)

class RpcUpstreamHttpException(val statusCode: Int) : RuntimeException("Upstream HTTP $statusCode")

class RpcUpstreamInvalidResponseException(cause: Throwable) : RuntimeException(cause)
