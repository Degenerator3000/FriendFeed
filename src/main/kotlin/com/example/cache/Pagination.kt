package com.example.cache

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

@Serializable
data class FeedCursor(
    val online: Int,
    val playtime: Int,
    val steamId: String
)

private val json = Json { ignoreUnknownKeys = true }

fun FeedItem.isOnlineInt(): Int = if (player.personastate != 0) 1 else 0
fun FeedItem.totalPlaytime(): Int = games.sumOf { it.playtimeTwoWeeks ?: 0 }

fun FeedItem.toCursor(): FeedCursor = FeedCursor(
    online = isOnlineInt(),
    playtime = totalPlaytime(),
    steamId = player.steamid
)

fun encodeCursor(c: FeedCursor): String =
    Base64.getUrlEncoder().withoutPadding()
        .encodeToString(json.encodeToString(FeedCursor.serializer(), c).toByteArray())

fun decodeCursor(s: String): FeedCursor? = try {
    String(Base64.getUrlDecoder().decode(s))
        .let { json.decodeFromString(FeedCursor.serializer(), it) }
} catch (_: Exception) {
    null
}

fun compareFeedItems(a: FeedItem, b: FeedItem): Int {
    val ao = a.isOnlineInt(); val bo = b.isOnlineInt()
    if (ao != bo) return bo - ao
    val ap = a.totalPlaytime(); val bp = b.totalPlaytime()
    if (ap != bp) return bp - ap
    return a.player.steamid.compareTo(b.player.steamid)
}

fun compareCursor(a: FeedCursor, b: FeedCursor): Int {
    if (a.online != b.online) return b.online - a.online
    if (a.playtime != b.playtime) return b.playtime - a.playtime
    return a.steamId.compareTo(b.steamId)
}

fun FeedItem.isAfter(cursor: FeedCursor): Boolean =
    compareCursor(toCursor(), cursor) > 0