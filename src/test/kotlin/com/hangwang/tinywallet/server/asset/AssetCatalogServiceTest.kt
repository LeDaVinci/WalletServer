package com.hangwang.tinywallet.server.asset

import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AssetCatalogServiceTest {
    @Test
    fun `caches a fresh price`() = runBlocking {
        var requests = 0
        val service = AssetCatalogService(
            priceProvider = {
                requests += 1
                PRICE
            },
            cacheTtl = Duration.ofMinutes(1),
            clock = CLOCK,
        )

        val first = service.nativeAsset(CHAIN_ID, "usd")
        val second = service.nativeAsset(CHAIN_ID, "USD")

        assertEquals(1, requests)
        assertEquals("3210.5", first.price)
        assertFalse(first.priceStale)
        assertEquals(first, second)
    }

    @Test
    fun `returns stale cache when refresh fails`() = runBlocking {
        var requests = 0
        val clock = MutableClock(NOW)
        val provider = AssetPriceProvider {
            requests += 1
            if (requests == 1) PRICE
            else throw AssetPriceUpstreamException("unavailable")
        }
        val service = AssetCatalogService(
            priceProvider = provider,
            cacheTtl = Duration.ofMinutes(1),
            clock = clock,
        )

        service.nativeAsset(CHAIN_ID, "usd")
        clock.instant = NOW.plusSeconds(61)
        val stale = service.nativeAsset(CHAIN_ID, "usd")

        assertTrue(stale.priceStale)
        assertEquals("3210.5", stale.price)
    }

    private class MutableClock(var instant: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId): Clock = this
        override fun instant(): Instant = instant
    }

    @Test
    fun `rejects unsupported chain`() = runBlocking {
        val service = AssetCatalogService({ PRICE }, Duration.ofMinutes(1), CLOCK)

        assertFailsWith<IllegalArgumentException> { service.nativeAsset(1L, "usd") }
    }

    private companion object {
        const val CHAIN_ID = 11_155_111L
        val NOW: Instant = Instant.parse("2026-09-02T00:00:00Z")
        val CLOCK: Clock = Clock.fixed(NOW, ZoneOffset.UTC)
        val PRICE = AssetPrice(BigDecimal("3210.50"), "USD", NOW)
    }
}
