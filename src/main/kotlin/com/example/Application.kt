package com.example

import com.example.auth.SteamOpenId
import com.example.cache.FeedItem
import com.example.cache.FeedPage
import com.example.cache.SteamCacheService
import com.example.database.CacheRepository
import com.example.database.configureDatabases
import com.example.steam.SteamApiClient
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.origin
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import kotlinx.serialization.Serializable
import com.example.cache.decodeCursor

@Serializable
data class UserSession(val steamId: String)

fun Application.module() {
    val steamApiKey = System.getenv("STEAM_API_KEY")
        ?: error("STEAM_API_KEY is not set.")

    configureDatabases()

    val steamClient = SteamApiClient(apiKey = steamApiKey)
    val cacheRepository = CacheRepository()
    val steamCacheService = SteamCacheService(steamClient, cacheRepository)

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
                if (dbOk) "OK" else "DEGRADED: database unavailable",
                ContentType.Text.Plain,
                if (dbOk) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable
            )
        }

        get("/") {
            call.respondHtml(HttpStatusCode.OK) { page("Friend Feed", """<a href="/login">Войти через Steam</a>""") }
        }

        get("/login") {
            val origin = call.request.origin
            val scheme = origin.scheme.ifBlank { "http" }
            val host = origin.serverHost
            val port = origin.serverPort
            val realm = "$scheme://$host:$port"
            call.respondRedirect(SteamOpenId.buildLoginUrl(returnTo = "$realm/login/callback", realm = realm))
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

        get("/feed") {
            val session = call.sessions.get<UserSession>()
            if (session == null) {
                call.respondRedirect("/")
                return@get
            }

            val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 10)
                .coerceIn(1, 50)

            val feedPage = try {
                val friends = steamCacheService.getFriends(session.steamId)
                steamCacheService.buildFeedPage(friends.map { it.steamid }, cursor = null, limit = limit)
            } catch (e: Exception) {
                log.error("Feed failed for ${session.steamId}", e)
                call.respondHtml(HttpStatusCode.BadGateway) {
                    page("Ошибка", "<p>Steam недоступен, попробуй позже.</p><a href='/feed'>Повторить</a>")
                }
                return@get
            }

            call.respondHtml(HttpStatusCode.OK) {
                page("Лента друзей", renderFeedPage(session.steamId, feedPage, limit, isFirstPage = true))
            }
        }

        get("/feed/more") {
            val session = call.sessions.get<UserSession>()
                ?: return@get call.respondText("", status = HttpStatusCode.Unauthorized)

            val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 10)
                .coerceIn(1, 50)
            val cursor = call.request.queryParameters["cursor"]?.let(::decodeCursor)
                ?: return@get call.respondText("invalid cursor", status = HttpStatusCode.BadRequest)

            val feedPage = try {
                val friends = steamCacheService.getFriends(session.steamId)
                steamCacheService.buildFeedPage(friends.map { it.steamid }, cursor, limit)
            } catch (e: Exception) {
                log.error("Feed page failed for ${session.steamId}", e)
                return@get call.respondText("Steam unavailable", status = HttpStatusCode.BadGateway)
            }

            call.respondHtml(HttpStatusCode.OK) {
                buildString {
                    feedPage.items.forEach { append(renderCard(it)) }
                    feedPage.nextCursor?.let {
                        append(renderLoadMoreButton(it, limit))
                    }
                }
            }
        }
    }

    monitor.subscribe(ApplicationStopped) { steamClient.close() }
}


private fun esc(s: String?): String = (s ?: "")
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&#39;")

private fun page(title: String, body: String): String = """
<!doctype html>
<html lang="ru"><head><meta charset="utf-8"><title>${esc(title)}</title>
<style>
 body{font-family:system-ui,sans-serif;max-width:800px;margin:40px auto;padding:0 16px;background:#1b2838;color:#c7d5e0}
 a{color:#66c0f4}.card{border:1px solid #2a475e;border-radius:8px;padding:12px;margin:12px 0;background:#171a21}
 .on{color:#57cbde}.off{color:#898989}.muted{color:#8f98a0;font-size:.9em}
 img.av{width:40px;height:40px;border-radius:4px;vertical-align:middle;margin-right:8px}
</style></head><body>$body</body></html>
""".trimIndent()

private fun renderFeedPage(
    steamId: String,
    page: FeedPage,
    limit: Int,
    isFirstPage: Boolean
): String = buildString {
    append("<h1>Лента друзей</h1>")
    append("<p class='muted'>Вы вошли как ${esc(steamId)} · <a href='/logout'>выйти</a></p>")
    if (page.failedCount > 0) {
        append("<p class='muted'>Не удалось загрузить данные по ${page.failedCount} друзьям</p>")
    }

    append("<div id='feed-items'>")
    if (page.items.isEmpty() && isFirstPage) {
        append("<p>У вас нет друзей в Steam (или список скрыт настройками приватности).</p>")
    } else {
        page.items.forEach { append(renderCard(it)) }
    }
    append("</div>")

    if (page.nextCursor != null) {
        append(renderLoadMoreButton(page.nextCursor, limit))
        append("<script>${LOAD_MORE_JS}</script>")
    }
}

private fun renderLoadMoreButton(cursor: String, limit: Int): String =
    "<button id='load-more' class='more' data-cursor='${esc(cursor)}' data-limit='$limit'>" +
            "Показать ещё</button>"

private fun renderCard(item: FeedItem): String = buildString {
    val p = item.player
    val online = p.personastate != 0
    val status = when (p.personastate) {
        0 -> "Оффлайн"; 1 -> "Онлайн"; 2 -> "Занят"; 3 -> "Отошёл"; 4 -> "Спит"
        5 -> "Хочет играть"; 6 -> "Хочет обменяться"; else -> "Неизвестно"
    }
    append("<div class='card'>")
    p.avatarFull?.let { append("<img class='av' src='${esc(it)}' alt=''>") }
    append("<strong>${esc(p.personaname ?: p.steamid)}</strong>")
    append(" <span class='${if (online) "on" else "off"}'>$status</span>")

    p.gameExtraInfo?.let { append("<p>Сейчас играет: <strong>${esc(it)}</strong></p>") }

    when {
        item.gamesError -> append("<p class='muted'>Данные об играх временно недоступны</p>")
        item.games.isEmpty() -> append("<p class='muted'>Нет недавних игр (или профиль скрыт)</p>")
        else -> {
            append("<p class='muted'>Недавно играл:</p><ul>")
            item.games.take(5).forEach { g ->
                val time = g.playtimeTwoWeeks?.let { "$it мин за 2 недели" } ?: "нет данных"
                append("<li>${esc(g.name ?: "App ${g.appid}")} — $time</li>")
            }
            append("</ul>")
        }
    }
    append("</div>")
}

private val LOAD_MORE_JS = """
document.getElementById('load-more').addEventListener('click', async function() {
  const btn = this;
  btn.disabled = true;
  try {
    const limit = btn.dataset.limit || '10';
    const res = await fetch('/feed/more?cursor=' + encodeURIComponent(btn.dataset.cursor) + '&limit=' + limit);
    if (!res.ok) throw new Error('HTTP ' + res.status);
    const html = await res.text();
    const temp = document.createElement('div');
    temp.innerHTML = html;

    const cardsHtml = Array.from(temp.querySelectorAll('.card'))
      .map(c => c.outerHTML).join('');
    document.getElementById('feed-items').insertAdjacentHTML('beforeend', cardsHtml);

    const next = temp.querySelector('#load-more');
    if (next) {
      btn.dataset.cursor = next.dataset.cursor;
      btn.disabled = false;
    } else {
      btn.remove();
    }
  } catch (e) {
    btn.disabled = false;
    alert('Ошибка загрузки: ' + e.message);
  }
});
""".trimIndent()

private suspend inline fun io.ktor.server.application.ApplicationCall.respondHtml(
    status: HttpStatusCode,
    crossinline block: () -> String
) = respondText(block(), ContentType.Text.Html, status)