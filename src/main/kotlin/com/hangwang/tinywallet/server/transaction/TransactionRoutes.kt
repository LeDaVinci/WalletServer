package com.hangwang.tinywallet.server.transaction

import com.hangwang.tinywallet.server.model.ApiException
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import java.math.BigInteger
import java.time.Clock

fun Route.transactionRoutes(
    repository: TransactionRepository,
    clock: Clock = Clock.systemUTC(),
) {
    route("/transactions") {
        install(RequestBodyLimit) {
            bodyLimit { MAX_TRANSACTION_REQUEST_BODY_BYTES }
        }

        post {
            val request = call.receive<CreateTransactionRequest>()
            val pending = request.toPendingTransaction(clock)
            val result = repository.savePending(pending)
            call.respond(
                if (result.created) HttpStatusCode.Created else HttpStatusCode.OK,
                result.transaction.toResponse(),
            )
        }

        get {
            val chainId = call.request.queryParameters.requiredPositiveLong("chainId")
            val address = call.request.queryParameters.requiredAddress("address")
            val status = call.request.queryParameters.optionalStatus("status")
            val page = call.request.queryParameters.positiveInt("page", DEFAULT_PAGE)
            val pageSize = call.request.queryParameters.positiveInt("pageSize", DEFAULT_PAGE_SIZE)
            if (pageSize > MAX_PAGE_SIZE) invalidQuery("pageSize must be between 1 and $MAX_PAGE_SIZE")

            call.respond(
                repository.findByAddress(chainId, address, status, page, pageSize).toResponse(),
            )
        }

        get("/{transactionHash}") {
            val chainId = call.request.queryParameters.requiredPositiveLong("chainId")
            val transactionHash = call.parameters["transactionHash"]
                ?.takeIf { it.matches(TRANSACTION_HASH_REGEX) }
                ?.lowercase()
                ?: invalidQuery("transactionHash is invalid")
            val transaction = repository.find(chainId, transactionHash)
                ?: throw ApiException(
                    status = HttpStatusCode.NotFound,
                    errorCode = "TRANSACTION_NOT_FOUND",
                    message = "Transaction not found",
                )
            call.respond(transaction.toResponse())
        }
    }
}

private fun CreateTransactionRequest.toPendingTransaction(clock: Clock): NewPendingTransaction {
    if (chainId <= 0L) invalidRequest("chainId must be positive")
    val normalizedHash = transactionHash.normalized(TRANSACTION_HASH_REGEX)
        ?: invalidRequest("transactionHash is invalid")
    val normalizedFromAddress = fromAddress.normalized(ADDRESS_REGEX)
        ?: invalidRequest("fromAddress is invalid")
    val normalizedToAddress = toAddress.normalized(ADDRESS_REGEX)
        ?: invalidRequest("toAddress is invalid")
    val parsedValueWei = valueWei.ethereumQuantityOrNull()
        ?: invalidRequest("valueWei must be a non-negative decimal integer with at most 78 digits")
    val parsedNonce = nonce.ethereumQuantityOrNull()
        ?: invalidRequest("nonce must be a non-negative decimal integer with at most 78 digits")
    return NewPendingTransaction(
        chainId = chainId,
        transactionHash = normalizedHash,
        fromAddress = normalizedFromAddress,
        toAddress = normalizedToAddress,
        valueWei = parsedValueWei,
        nonce = parsedNonce,
        submittedAt = clock.instant(),
    )
}

private fun String.normalized(regex: Regex): String? = takeIf { it.matches(regex) }?.lowercase()

private fun String.ethereumQuantityOrNull(): BigInteger? = takeIf {
    it.matches(DECIMAL_QUANTITY_REGEX) && it.length <= MAX_ETHEREUM_DECIMAL_DIGITS
}?.toBigIntegerOrNull()

private fun io.ktor.http.Parameters.requiredPositiveLong(name: String): Long =
    get(name)?.toLongOrNull()?.takeIf { it > 0L }
        ?: invalidQuery("$name must be a positive integer")

private fun io.ktor.http.Parameters.requiredAddress(name: String): String =
    get(name)?.normalized(ADDRESS_REGEX) ?: invalidQuery("$name is invalid")

private fun io.ktor.http.Parameters.optionalStatus(name: String): TransactionStatus? {
    val rawValue = get(name) ?: return null
    return runCatching { TransactionStatus.valueOf(rawValue.uppercase()) }.getOrNull()
        ?: invalidQuery("$name must be PENDING, CONFIRMED, or FAILED")
}

private fun io.ktor.http.Parameters.positiveInt(name: String, default: Int): Int =
    get(name)?.toIntOrNull()?.takeIf { it > 0 } ?: if (get(name) == null) default else {
        invalidQuery("$name must be a positive integer")
    }

private fun invalidRequest(message: String): Nothing = throw ApiException(
    status = HttpStatusCode.BadRequest,
    errorCode = "INVALID_TRANSACTION",
    message = message,
)

private fun invalidQuery(message: String): Nothing = throw ApiException(
    status = HttpStatusCode.BadRequest,
    errorCode = "INVALID_QUERY",
    message = message,
)

internal const val MAX_TRANSACTION_REQUEST_BODY_BYTES = 16L * 1024L
private const val DEFAULT_PAGE = 1
private const val DEFAULT_PAGE_SIZE = 20
private const val MAX_PAGE_SIZE = 100
private const val MAX_ETHEREUM_DECIMAL_DIGITS = 78
private val ADDRESS_REGEX = Regex("^0x[0-9a-fA-F]{40}$")
private val TRANSACTION_HASH_REGEX = Regex("^0x[0-9a-fA-F]{64}$")
private val DECIMAL_QUANTITY_REGEX = Regex("^(?:0|[1-9][0-9]*)$")
