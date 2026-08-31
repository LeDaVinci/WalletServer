package com.hangwang.tinywallet.server.model

import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val status: String,
    val service: String,
    val version: String,
    val environment: String,
)

@Serializable
data class ReadinessResponse(
    val status: String,
    val service: String,
    val version: String,
    val environment: String,
    val database: String,
)
