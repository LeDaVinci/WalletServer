package com.hangwang.tinywallet.server.database

import io.ktor.server.config.ApplicationConfig

data class DatabaseConfig(
    val jdbcUrl: String,
    val username: String,
    val password: String,
    val maximumPoolSize: Int,
    val connectionTimeoutMillis: Long,
)

fun ApplicationConfig.databaseConfig(): DatabaseConfig = DatabaseConfig(
    jdbcUrl = requiredString("app.database.jdbcUrl").also { jdbcUrl ->
        require(jdbcUrl.startsWith(POSTGRESQL_JDBC_PREFIX)) {
            "app.database.jdbcUrl must be a PostgreSQL JDBC URL"
        }
    },
    username = requiredString("app.database.username"),
    password = requiredString("app.database.password"),
    maximumPoolSize = intInRange(
        path = "app.database.maximumPoolSize",
        range = 1..MAXIMUM_POOL_SIZE,
    ),
    connectionTimeoutMillis = longInRange(
        path = "app.database.connectionTimeoutMillis",
        range = MINIMUM_CONNECTION_TIMEOUT_MILLIS..MAXIMUM_CONNECTION_TIMEOUT_MILLIS,
    ),
)

private fun ApplicationConfig.requiredString(path: String): String =
    property(path).getString().takeIf(String::isNotBlank)
        ?: error("$path must not be blank")

private fun ApplicationConfig.intInRange(path: String, range: IntRange): Int =
    property(path).getString().toIntOrNull()?.takeIf { it in range }
        ?: error("$path must be between ${range.first} and ${range.last}")

private fun ApplicationConfig.longInRange(path: String, range: LongRange): Long =
    property(path).getString().toLongOrNull()?.takeIf { it in range }
        ?: error("$path must be between ${range.first} and ${range.last}")

private const val POSTGRESQL_JDBC_PREFIX = "jdbc:postgresql://"
private const val MAXIMUM_POOL_SIZE = 100
private const val MINIMUM_CONNECTION_TIMEOUT_MILLIS = 250L
private const val MAXIMUM_CONNECTION_TIMEOUT_MILLIS = 60_000L
