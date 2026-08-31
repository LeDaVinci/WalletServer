package com.hangwang.tinywallet.server.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database

fun interface DatabaseHealth {
    suspend fun isHealthy(): Boolean
}

class AppDatabase internal constructor(
    private val dataSource: HikariDataSource,
    val database: Database,
) : DatabaseHealth, AutoCloseable {
    override suspend fun isHealthy(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            dataSource.connection.use { connection ->
                connection.isValid(DATABASE_VALIDATION_TIMEOUT_SECONDS)
            }
        }.getOrDefault(false)
    }

    override fun close() {
        dataSource.close()
    }
}

fun Application.createAppDatabase(): AppDatabase {
    val config = environment.config.databaseConfig()
    val dataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = config.jdbcUrl
            username = config.username
            password = config.password
            maximumPoolSize = config.maximumPoolSize
            connectionTimeout = config.connectionTimeoutMillis
            validationTimeout = minOf(config.connectionTimeoutMillis, MAX_VALIDATION_TIMEOUT_MILLIS)
            initializationFailTimeout = config.connectionTimeoutMillis
            poolName = DATABASE_POOL_NAME
        },
    )

    try {
        val flyway = Flyway.configure()
            .dataSource(dataSource)
            .locations(MIGRATION_LOCATION)
            .validateMigrationNaming(true)
            .load()
        val migrationResult = flyway.migrate()
        environment.log.info(
            "Database migrations completed executed={} schemaVersion={}",
            migrationResult.migrationsExecuted,
            flyway.info().current()?.version,
        )
        val database = Database.connect(dataSource)
        return AppDatabase(dataSource, database).also { appDatabase ->
            monitor.subscribe(ApplicationStopped) { appDatabase.close() }
        }
    } catch (throwable: Throwable) {
        dataSource.close()
        throw throwable
    }
}

private const val DATABASE_POOL_NAME = "tinywallet-database"
private const val MIGRATION_LOCATION = "classpath:db/migration"
private const val MAX_VALIDATION_TIMEOUT_MILLIS = 3_000L
private const val DATABASE_VALIDATION_TIMEOUT_SECONDS = 3
