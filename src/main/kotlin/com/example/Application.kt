package com.example

import com.example.auth.SteamOpenId
import com.example.cache.FeedItem
import com.example.cache.SteamCacheService
import com.example.cache.decodeCursor
import com.example.database.CacheRepository
import com.example.database.configureDatabases
import com.example.steam.SteamApiClient
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.http.content.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.origin
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import kotlinx.serialization.Serializable

@Serializable
data class UserSession(val steamId: String)

@Serializable
data class FeedApiResponse(
    val steamId: String,
    val items: List<FeedItem>,
    val nextCursor: String?,
    val failedCount: Int,
    val groups: List<SteamCacheService.GameGroup>,
    val trends: List<SteamCacheService.GameTrend>
)

@Serializable
data class FeedPageApiResponse(
    val items: List<FeedItem>,
    val nextCursor: String?,
    val failedCount: Int
)

@Serializable
data class RefreshApiResponse(val ok: Boolean, val retryAfter: Int? = null)

fun Application.module() {
    val steamApiKey = System.getenv("STEAM_API_KEY") ?: error("STEAM_API_KEY is not set.")
    configureDatabases()

    val steamClient = SteamApiClient(apiKey = steamApiKey)
    val cacheRepository = CacheRepository()
    val steamCacheService = SteamCacheService(steamClient, cacheRepository)

    install(ContentNegotiation) { json() }

    install(Sessions) {
        cookie<UserSession>("user_session") {
            cookie.path = "/"
            cookie.maxAgeInSeconds = 60 * 60 * 24
            cookie.httpOnly = true
        }
    }

    routing {
        get("/health") {
            val dbOk = cacheRepository.isReady()
            call.respondText(
                if (dbOk) "OK" else "DEGRADED",
                ContentType.Text.Plain,
                if (dbOk) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable
            )
        }

        get("/login") {
            val origin = call.request.origin
            val scheme = origin.scheme.ifBlank { "http" }
            val realm = "$scheme://${origin.serverHost}:${origin.serverPort}"
            call.respondRedirect(SteamOpenId.buildLoginUrl("$realm/login/callback", realm))
        }

        get("/login/callback") {
            val params = call.request.queryParameters.entries().associate { it.key to it.value.first() }
            val steamId = SteamOpenId.verify(params)
            if (steamId == null) {
                call.respondText("Steam authentication failed.", status = HttpStatusCode.Unauthorized)
                return@get
            }
            call.sessions.set(UserSession(steamId))
            call.respondRedirect("/feed")
        }

        get("/logout") {
            call.sessions.clear<UserSession>()
            call.respondRedirect("/")
        }

        route("/api") {
            get("/feed") {
                val session = call.sessions.get<UserSession>()
                    ?: return@get call.respond(HttpStatusCode.Unauthorized)
                val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 10).coerceIn(1, 50)
                try {
                    val friendIds = steamCacheService.getFriends(session.steamId).map { it.steamid }
                    val page = steamCacheService.buildFeedPage(friendIds, null, limit)
                    val groups = steamCacheService.getCurrentGameGroups(friendIds)
                    val trends = steamCacheService.getGameTrends(friendIds, 5)
                    call.respond(FeedApiResponse(
                        steamId = session.steamId,
                        items = page.items,
                        nextCursor = page.nextCursor,
                        failedCount = page.failedCount,
                        groups = groups,
                        trends = trends
                    ))
                } catch (e: Exception) {
                    log.error("Feed failed for ${session.steamId}", e)
                    call.respond(HttpStatusCode.BadGateway, mapOf("error" to "Steam unavailable"))
                }
            }

            get("/feed/more") {
                val session = call.sessions.get<UserSession>()
                    ?: return@get call.respond(HttpStatusCode.Unauthorized)
                val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 10).coerceIn(1, 50)
                val cursor = call.request.queryParameters["cursor"]?.let(::decodeCursor)
                    ?: return@get call.respond(HttpStatusCode.BadRequest, mapOf("error" to "invalid cursor"))
                try {
                    val friendIds = steamCacheService.getFriends(session.steamId).map { it.steamid }
                    val page = steamCacheService.buildFeedPage(friendIds, cursor, limit)
                    call.respond(FeedPageApiResponse(page.items, page.nextCursor, page.failedCount))
                } catch (e: Exception) {
                    log.error("Feed page failed", e)
                    call.respond(HttpStatusCode.BadGateway, mapOf("error" to "Steam unavailable"))
                }
            }

            post("/feed/refresh") {
                val session = call.sessions.get<UserSession>()
                    ?: return@post call.respond(HttpStatusCode.Unauthorized)
                if (steamCacheService.refreshForUser(session.steamId)) {
                    call.respond(RefreshApiResponse(true))
                } else {
                    call.respond(
                        HttpStatusCode.TooManyRequests,
                        RefreshApiResponse(false, steamCacheService.refreshRetryAfter(session.steamId))
                    )
                }
            }
        }
        staticResources("/", "static", index = "index.html")
        staticResources("/feed", "static", index = "feed.html")
        staticResources("/css", "static/css")
        staticResources("/js", "static/js")
    }

    monitor.subscribe(ApplicationStopped) { steamClient.close() }
}