package com.hangwang.tinywallet.server.database

import io.ktor.server.config.MapApplicationConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DatabaseConfigTest {
    @Test
    fun `reads valid database configuration`() {
        val config = validConfig().databaseConfig()

        assertEquals("jdbc:postgresql://localhost:5432/tinywallet", config.jdbcUrl)
        assertEquals("tinywallet", config.username)
        assertEquals("secret", config.password)
        assertEquals(10, config.maximumPoolSize)
        assertEquals(5_000L, config.connectionTimeoutMillis)
    }

    @Test
    fun `rejects a non PostgreSQL JDBC URL`() {
        val config = validConfig().apply {
            put("app.database.jdbcUrl", "jdbc:h2:mem:tinywallet")
        }

        assertFailsWith<IllegalArgumentException> { config.databaseConfig() }
    }

    @Test
    fun `rejects an excessive connection pool`() {
        val config = validConfig().apply {
            put("app.database.maximumPoolSize", "101")
        }

        assertFailsWith<IllegalStateException> { config.databaseConfig() }
    }

    private fun validConfig() = MapApplicationConfig(
        "app.database.jdbcUrl" to "jdbc:postgresql://localhost:5432/tinywallet",
        "app.database.username" to "tinywallet",
        "app.database.password" to "secret",
        "app.database.maximumPoolSize" to "10",
        "app.database.connectionTimeoutMillis" to "5000",
    )
}
