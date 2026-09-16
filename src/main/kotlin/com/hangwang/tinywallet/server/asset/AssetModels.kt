package com.hangwang.tinywallet.server.asset

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.Instant

data class AssetPrice(
    val value: BigDecimal,
    val currency: String,
    val updatedAt: Instant,
)

@Serializable
data class NativeAssetResponse(
    val chainId: Long,
    val name: String,
    val symbol: String,
    val decimals: Int,
    val price: String,
    val currency: String,
    val priceUpdatedAt: String,
    val priceStale: Boolean,
)
