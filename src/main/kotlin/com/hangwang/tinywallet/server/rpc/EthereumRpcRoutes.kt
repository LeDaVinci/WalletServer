package com.hangwang.tinywallet.server.rpc

import com.hangwang.tinywallet.server.model.ApiException
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

fun Route.ethereumRpcRoutes(gateway: EthereumRpcGateway) {
    route("/rpc/ethereum/sepolia") {
        install(RequestBodyLimit) {
            bodyLimit { MAX_RPC_REQUEST_BODY_BYTES }
        }

        post {
            val request = call.receive<EthereumRpcRequest>()
            request.validate()
            call.respond(gateway.call(request))
        }
    }
}

private fun EthereumRpcRequest.validate() {
    if (jsonrpc != JSON_RPC_VERSION) {
        throw ApiException(
            status = HttpStatusCode.BadRequest,
            errorCode = "INVALID_JSON_RPC_VERSION",
            message = "jsonrpc must be 2.0",
        )
    }
    if (method !in ALLOWED_ETHEREUM_RPC_METHODS) {
        throw ApiException(
            status = HttpStatusCode.Forbidden,
            errorCode = "RPC_METHOD_NOT_ALLOWED",
            message = "Ethereum RPC method is not allowed",
        )
    }
    if (!hasValidId() || !hasValidParams()) {
        throw ApiException(
            status = HttpStatusCode.BadRequest,
            errorCode = "INVALID_RPC_PARAMS",
            message = "Ethereum RPC request parameters are invalid",
        )
    }
}

private fun EthereumRpcRequest.hasValidId(): Boolean {
    val primitive = id as? JsonPrimitive ?: return false
    return primitive !is JsonNull && (primitive.isString || primitive.longOrNull != null)
}

private fun EthereumRpcRequest.hasValidParams(): Boolean = when (method) {
    "eth_chainId", "eth_maxPriorityFeePerGas" -> params.isEmpty()
    "eth_getBalance" -> params.matchesAddressAndTag(LATEST_BLOCK)
    "eth_getTransactionCount" -> params.matchesAddressAndTag(PENDING_BLOCK)
    "eth_getBlockByNumber" -> params.size == 2 &&
        params.stringAt(0) == LATEST_BLOCK &&
        params.booleanAt(1) == false
    "eth_estimateGas" -> params.matchesGasEstimate()
    "eth_sendRawTransaction" -> params.size == 1 && params.stringAt(0)?.matches(RAW_TRANSACTION_REGEX) == true
    "eth_getTransactionReceipt" -> params.size == 1 && params.stringAt(0)?.matches(HASH_REGEX) == true
    else -> false
}

private fun JsonArray.matchesAddressAndTag(expectedTag: String): Boolean =
    size == 2 && stringAt(0)?.matches(ADDRESS_REGEX) == true && stringAt(1) == expectedTag

private fun JsonArray.matchesGasEstimate(): Boolean {
    if (size != 1) return false
    val transaction = get(0) as? JsonObject ?: return false
    if (transaction.keys != GAS_ESTIMATE_FIELDS) return false
    return transaction.stringValue("from")?.matches(ADDRESS_REGEX) == true &&
        transaction.stringValue("to")?.matches(ADDRESS_REGEX) == true &&
        transaction.stringValue("value")?.matches(HEX_QUANTITY_REGEX) == true
}

private fun JsonArray.stringAt(index: Int): String? = (getOrNull(index) as? JsonPrimitive)
    ?.takeIf { it.isString }
    ?.contentOrNull

private fun JsonArray.booleanAt(index: Int): Boolean? = (getOrNull(index) as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.stringValue(key: String): String? = (get(key) as? JsonPrimitive)
    ?.takeIf { it.isString }
    ?.contentOrNull

internal const val MAX_RPC_REQUEST_BODY_BYTES = 128L * 1024L

private const val JSON_RPC_VERSION = "2.0"
private const val LATEST_BLOCK = "latest"
private const val PENDING_BLOCK = "pending"

private val GAS_ESTIMATE_FIELDS = setOf("from", "to", "value")
private val ADDRESS_REGEX = Regex("^0x[0-9a-fA-F]{40}$")
private val HASH_REGEX = Regex("^0x[0-9a-fA-F]{64}$")
private val HEX_QUANTITY_REGEX = Regex("^0x(?:0|[1-9a-fA-F][0-9a-fA-F]*)$")
private val RAW_TRANSACTION_REGEX = Regex("^0x(?:[0-9a-fA-F]{2})+$")

internal val ALLOWED_ETHEREUM_RPC_METHODS = setOf(
    "eth_chainId",
    "eth_estimateGas",
    "eth_getBalance",
    "eth_getBlockByNumber",
    "eth_getTransactionCount",
    "eth_getTransactionReceipt",
    "eth_maxPriorityFeePerGas",
    "eth_sendRawTransaction",
)
