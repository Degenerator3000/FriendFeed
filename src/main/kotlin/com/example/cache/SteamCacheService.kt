package com.example.cache

import com.example.database.CacheRepository
import com.example.steam.FriendEntry
import com.example.steam.PlayerSummary
import com.example.steam.RecentlyPlayedGame
import com.example.steam.SteamApiClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.slf4j.LoggerFactory
import com.example.cache.FeedCursor
import com.example.cache.compareFeedItems
import com.example.cache.encodeCursor
import com.example.cache.isAfter
import com.example.cache.toCursor
import kotlin.compareTo

data class FeedItem(
    val player: PlayerSummary,
    val games: List<RecentlyPlayedGame>,
    val gamesError: Boolean = false
)

data class FeedResult(
    val items: List<FeedItem>,
    val failedCount: Int
)

data class FeedPage(
    val items: List<FeedItem>,
    val nextCursor: String?,
    val failedCount: Int
)

class SteamCacheService(
    private val steamApiClient: SteamApiClient,
    private val cacheRepository: CacheRepository,
    private val maxConcurrency: Int = 8
) {
    private val log = LoggerFactory.getLogger(SteamCacheService::class.java)

    suspend fun buildFeedPage(
        friendIds: List<String>,
        cursor: FeedCursor?,
        limit: Int
    ): FeedPage = coroutineScope {
        val full = buildFeed(friendIds)
        val filtered = if (cursor == null) full.items
        else full.items.filter { it.isAfter(cursor) }
        val page = filtered.take(limit)
        val hasMore = filtered.size > limit
        val next = if (hasMore && page.isNotEmpty())
            encodeCursor(page.last().toCursor())
        else null
        FeedPage(page, next, full.failedCount)
    }

    suspend fun getFriends(userSteamId: String): List<FriendEntry> {
        cacheRepository.getCachedFriends(userSteamId)?.let { return it }

        val ids = steamApiClient.getFriendIds(userSteamId)
        val friends = ids.map { FriendEntry(steamid = it) }
        cacheRepository.cacheFriends(userSteamId, friends)
        return friends
    }

    suspend fun getPlayerSummaries(steamIds: List<String>): List<PlayerSummary> {
        if (steamIds.isEmpty()) return emptyList()

        val cached = cacheRepository.getCachedPlayerSummaries(steamIds)
        val missing = steamIds.filterNot { cached.containsKey(it) }

        val fresh = if (missing.isEmpty()) emptyMap() else {
            val loaded = steamApiClient.getPlayerSummaries(missing)
            cacheRepository.cachePlayerSummaries(loaded)
            loaded.associateBy { it.steamid }
        }

        return steamIds.map { id ->
            cached[id] ?: fresh[id] ?: PlayerSummary(steamid = id)
        }
    }

    suspend fun getRecentlyPlayedGames(steamId: String): List<RecentlyPlayedGame> {
        cacheRepository.getCachedRecentlyPlayedGames(steamId)?.let { return it }

        val games = steamApiClient.getRecentlyPlayedGames(steamId)
        cacheRepository.cacheRecentlyPlayedGames(steamId, games)
        return games
    }

    suspend fun buildFeed(friendIds: List<String>): FeedResult = coroutineScope {
        if (friendIds.isEmpty()) return@coroutineScope FeedResult(emptyList(), 0)

        val summaries = runCatching { getPlayerSummaries(friendIds) }
            .getOrElse {
                log.warn("GetPlayerSummaries failed, fallback to bare ids", it)
                friendIds.map { PlayerSummary(steamid = it) }
            }
            .associateBy { it.steamid }

        val gate = Semaphore(maxConcurrency)

        val items = friendIds.map { id ->
            async {
                val gamesResult = gate.withPermit {
                    runCatching { getRecentlyPlayedGames(id) }
                }
                gamesResult.onFailure { log.warn("Recently played failed for {}: {}", id, it.message) }

                FeedItem(
                    player = summaries[id] ?: PlayerSummary(steamid = id),
                    games = gamesResult.getOrDefault(emptyList()),
                    gamesError = gamesResult.isFailure
                )
            }
        }.awaitAll()

        FeedResult(
            items = items.sortedWith(::compareFeedItems),
            failedCount = items.count { it.gamesError }
        )
    }
}