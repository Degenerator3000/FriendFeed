package com.example.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.application.*
import io.ktor.util.*
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.transactions.transaction
import javax.sql.DataSource

private val DataSourceKey = AttributeKey<DataSource>("steamfeed-datasource")

fun Application.configureDatabases() {
    val cfg = environment.config.config("storage")

    val url = System.getenv("DB_URL") ?: cfg.property("jdbcURL").getString()
    val user = System.getenv("DB_USER") ?: cfg.property("user").getString()
    val pass = System.getenv("DB_PASSWORD") ?: cfg.property("password").getString()

    val hikari = HikariConfig().apply {
        jdbcUrl = url
        username = user
        password = pass
        driverClassName = "org.postgresql.Driver"
        maximumPoolSize = cfg.propertyOrNull("poolSize")?.getString()?.toInt() ?: 10
        isAutoCommit = false
        transactionIsolation = "TRANSACTION_READ_COMMITTED"
        connectionTimeout = 10_000
        initializationFailTimeout = -1   // не падать, если БД ещё поднимается
        validate()
    }

    val dataSource = HikariDataSource(hikari)
    attributes.put(DataSourceKey, dataSource)
    Database.connect(dataSource)

    awaitDatabaseAndMigrate()

    log.info("Database ready: {}", url)
    monitor.subscribe(ApplicationStopped) { dataSource.close() }
}

private fun Application.awaitDatabaseAndMigrate(attempts: Int = 15, delayMs: Long = 2_000) {
    repeat(attempts) { i ->
        try {
            transaction {
                SchemaUtils.createMissingTablesAndColumns(
                    FriendsTable,
                    FriendCacheTable,
                    PlayerSummariesTable,
                    RecentlyPlayedGamesTable,
                    RecentGamesCacheTable
                )
            }
            return
        } catch (e: Exception) {
            log.warn("DB not ready (${i + 1}/$attempts): ${e.message}")
            Thread.sleep(delayMs)
        }
    }
    error("Database is unreachable after $attempts attempts")
}