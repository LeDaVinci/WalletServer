package com.hangwang.tinywallet.server.asset

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration

class AssetCatalogService(
    private val priceProvider: AssetPriceProvider,
    private val cacheTtl: Duration,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val cacheMutex = Mutex()
    private var cachedPrice: CachedPrice? = null

    suspend fun nativeAsset(chainId: Long, currency: String): NativeAssetResponse {
        require(chainId == SEPOLIA_CHAIN_ID) { "Unsupported chainId" }
        require(currency.equals("usd", ignoreCase = true)) { "Unsupported currency" }
        val cached = cachedPrice
        if (cached != null && cached.isFresh()) return cached.price.toResponse(stale = false)

        return cacheMutex.withLock {
            val refreshedCache = cachedPrice
            if (refreshedCache != null && refreshedCache.isFresh()) {
                return@withLock refreshedCache.price.toResponse(stale = false)
            }
            try {
                priceProvider.ethereumUsdPrice().also {
                    cachedPrice = CachedPrice(price = it, fetchedAt = clock.instant())
                }.toResponse(stale = false)
            } catch (exception: AssetPriceUpstreamException) {
                refreshedCache?.price?.toResponse(stale = true) ?: throw exception
            }
        }
    }

    private fun CachedPrice.isFresh(): Boolean =
        Duration.between(fetchedAt, clock.instant()) <= cacheTtl

    private fun AssetPrice.toResponse(stale: Boolean) = NativeAssetResponse(
        chainId = SEPOLIA_CHAIN_ID,
        name = "Ethereum",
        symbol = "ETH",
        decimals = 18,
        price = value.stripTrailingZeros().toPlainString(),
        currency = currency,
        priceUpdatedAt = updatedAt.toString(),
        priceStale = stale,
    )

    private companion object {
        const val SEPOLIA_CHAIN_ID = 11_155_111L
    }

    private data class CachedPrice(val price: AssetPrice, val fetchedAt: java.time.Instant)
}
