package com.example

import com.example.auth.SteamOpenId
import com.example.steam.SteamApiClient
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.origin
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import kotlinx.serialization.Serializable

@Serializable
data class UserSession(val steamId: String)

fun Application.module() {
    val steamApiKey = System.getenv("STEAM_API_KEY")
        ?: error("STEAM_API_KEY is not set.")

    val steamClient = SteamApiClient(apiKey = steamApiKey)

    install(Sessions) {
        cookie<UserSession>("user_session") {
            cookie.path = "/"
            cookie.maxAgeInSeconds = 60 * 60 * 24
            cookie.httpOnly = true
        }
    }

    routing {
        get("/health") {
            call.respondText("OK", ContentType.Text.Plain, HttpStatusCode.OK)
        }

        get("/") {
            call.respondText(
                """
                <!DOCTYPE html>
                <html><body style="font-family:sans-serif;text-align:center;padding-top:80px">
                  <h1>Friend Feed</h1>
                  <p><a href="/login">
                    <img src="https://steamcommunity-a.akamaihd.net/public/images/signinthroughsteam/sits_01.png"
                         alt="Sign in through Steam">
                  </a></p>
                </body></html>
                """.trimIndent(),
                ContentType.Text.Html
            )
        }

        // Редирект на Steam OpenID
        get("/login") {
            val origin = call.request.origin
            val scheme = if (origin.scheme.isNullOrBlank()) "http" else origin.scheme
            val host = origin.serverHost
            val port = origin.serverPort

            val realm = "$scheme://$host:$port"
            val returnTo = "$realm/login/callback"

            val loginUrl = SteamOpenId.buildLoginUrl(returnTo = returnTo, realm = realm)
            call.respondRedirect(loginUrl)
        }

        get("/login/callback") {
            val params = call.request.queryParameters
                .entries()
                .associate { it.key to it.value.first() }

            val steamId = SteamOpenId.verify(params)

            if (steamId == null) {
                call.respondText(
                    "Steam authentication failed. Попробуйте ещё раз.",
                    status = HttpStatusCode.Unauthorized
                )
                return@get
            }

            call.sessions.set(UserSession(steamId))
            call.respondRedirect("/feed")
        }

        get("/feed") {
            val session = call.sessions.get<UserSession>()
            if (session == null) {
                call.respondRedirect("/")
                return@get
            }

            call.respondText(
                """
                <!DOCTYPE html>
                <html><body style="font-family:sans-serif;padding:40px">
                  <h1>Лента (заглушка)</h1>
                  <p>Вы вошли как <code>${session.steamId}</code></p>
                  <p><a href="/">На главную</a></p>
                </body></html>
                """.trimIndent(),
                ContentType.Text.Html
            )
        }
    }

    monitor.subscribe(ApplicationStopped) {
        steamClient.close()
    }
}