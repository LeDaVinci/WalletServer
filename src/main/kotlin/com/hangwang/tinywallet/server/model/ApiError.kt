package com.hangwang.tinywallet.server.model

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

@Serializable
data class ApiError(
    val code: String,
    val message: String,
)

class ApiException(
    val status: HttpStatusCode,
    val errorCode: String,
    override val message: String,
) : RuntimeException(message)
