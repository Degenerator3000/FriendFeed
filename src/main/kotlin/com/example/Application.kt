package com.example

import com.example.steam.SteamApiClient
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Application.module() {
    val steamApiKey = System.getenv("STEAM_API_KEY")
        ?: error("STEAM_API_KEY is not set. Pass it as an environment variable.")

    val steamClient = SteamApiClient(apiKey = steamApiKey)

    routing {
        get("/health") {
            call.respondText("OK", ContentType.Text.Plain, HttpStatusCode.OK)
        }

        get("/debug/steam/{steamId}") {
            val steamId = call.parameters["steamId"]
                ?: return@get call.respondText(
                    "steamId is required",
                    status = HttpStatusCode.BadRequest
                )

            try {
                val friendIds = steamClient.getFriendIds(steamId)
                val rawFriends = steamClient.getRaw(
                    "/ISteamUser/GetFriendList/v1/?steamid=$steamId&relationship=friend"
                )
                call.respondText(
                    buildString {
                        appendLine("=== RAW FriendList ===")
                        appendLine(rawFriends)
                        appendLine()
                        appendLine("=== Parsed friend count: ${friendIds.size} ===")
                    },
                    ContentType.Text.Plain
                )
            } catch (e: Exception) {
                call.respondText(
                    "Steam API error: ${e.message}",
                    status = HttpStatusCode.BadGateway
                )
            }
        }
    }

    monitor.subscribe(ApplicationStopped) {
        steamClient.close()
    }
}