package com.example.steam

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.logging.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.Json

class SteamApiClient(
    private val apiKey: String,
    private val baseUrl: String = "https://api.steampowered.com"
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = false
    }

    private val client = HttpClient(CIO) {
        expectSuccess = false

        install(ContentNegotiation) {
            json(json)
        }

        install(HttpTimeout) {
            requestTimeoutMillis = 10_000
            connectTimeoutMillis = 5_000
            socketTimeoutMillis = 10_000
        }

        install(Logging) {
            logger = Logger.DEFAULT
            level = LogLevel.INFO
        }

        install(HttpRequestRetry) {
            retryOnServerErrors(maxRetries = 3)
            exponentialDelay(respectRetryAfterHeader = true)
        }

        defaultRequest {
            url(baseUrl)
            url {
                parameters.append("key", apiKey)
                parameters.append("format", "json")
            }
        }
    }

    suspend fun getRaw(endpoint: String): String {
        val response = client.get(endpoint)
        return response.bodyAsText()
    }

    suspend fun getFriendIds(steamId: String): List<String> {
        val response = client.get("/ISteamUser/GetFriendList/v1/") {
            parameter("steamid", steamId)
            parameter("relationship", "friend")
        }
        ensureSuccess(response)
        val body: FriendListResponse = response.body()
        return body.friendslist?.friends?.map { it.steamid } ?: emptyList()
    }

    suspend fun getPlayerSummaries(steamIds: List<String>): List<PlayerSummary> {
        if (steamIds.isEmpty()) return emptyList()

        return steamIds.chunked(100).flatMap { chunk ->
            val response = client.get("/ISteamUser/GetPlayerSummaries/v2/") {
                parameter("steamids", chunk.joinToString(","))
            }
            ensureSuccess(response)
            val body: PlayerSummariesResponse = response.body()
            body.response?.players ?: emptyList()
        }
    }

    suspend fun getRecentlyPlayedGames(steamId: String): List<RecentlyPlayedGame> {
        val response = client.get("/IPlayerService/GetRecentlyPlayedGames/v1/") {
            parameter("steamid", steamId)
        }
        ensureSuccess(response)
        val body: RecentlyPlayedGamesResponse = response.body()
        return body.response?.games ?: emptyList()
    }

    private suspend fun ensureSuccess(response: HttpResponse) {
        if (!response.status.isSuccess()) {
            val body = response.bodyAsText()
            error("Steam API returned ${response.status}: $body")
        }
    }

    fun close() = client.close()
}