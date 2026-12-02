package com.example.database

import com.example.steam.FriendEntry
import com.example.steam.PlayerSummary
import com.example.steam.RecentlyPlayedGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.transactions.transaction
import java.time.Duration
import java.time.Instant
import com.example.cache.SteamCacheService
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.countDistinct
import org.jetbrains.exposed.sql.sum

class CacheRepository(
    private val friendsTtl: Duration = Duration.ofMinutes(30),
    private val playersTtl: Duration = Duration.ofMinutes(15),
    private val gamesTtl: Duration = Duration.ofMinutes(60)
) {
    private suspend fun <T> db(block: () -> T): T =
        withContext(Dispatchers.IO) { transaction { block() } }


    suspend fun getCachedFriends(userSteamId: String): List<FriendEntry>? = db {
        val cutoff = Instant.now().minus(friendsTtl)
        val fresh = FriendCacheTable.selectAll()
            .where { (FriendCacheTable.userSteamId eq userSteamId) and (FriendCacheTable.fetchedAt greaterEq cutoff) }
            .any()
        if (!fresh) return@db null

        FriendsTable.selectAll()
            .where { FriendsTable.userSteamId eq userSteamId }
            .map {
                FriendEntry(
                    steamid = it[FriendsTable.friendSteamId],
                    relationship = it[FriendsTable.relationship],
                    friendSince = it[FriendsTable.friendSince]
                )
            }
    }

    suspend fun cacheFriends(userSteamId: String, friends: List<FriendEntry>) = db {
        FriendsTable.deleteWhere { FriendsTable.userSteamId eq userSteamId }
        FriendsTable.batchInsert(friends) { friend ->
            this[FriendsTable.userSteamId] = userSteamId
            this[FriendsTable.friendSteamId] = friend.steamid
            this[FriendsTable.relationship] = friend.relationship
            this[FriendsTable.friendSince] = friend.friendSince
            this[FriendsTable.createdAt] = Instant.now()
        }
        upsertMarker(FriendCacheTable, FriendCacheTable.userSteamId, FriendCacheTable.fetchedAt, userSteamId)
    }


    suspend fun getCachedPlayerSummaries(steamIds: List<String>): Map<String, PlayerSummary> {
        if (steamIds.isEmpty()) return emptyMap()
        return db {
            val cutoff = Instant.now().minus(playersTtl)
            PlayerSummariesTable.selectAll()
                .where {
                    (PlayerSummariesTable.steamId inList steamIds) and
                            (PlayerSummariesTable.updatedAt greaterEq cutoff)
                }
                .associate { row ->
                    val id = row[PlayerSummariesTable.steamId]
                    id to PlayerSummary(
                        steamid = id,
                        personaname = row[PlayerSummariesTable.personaName],
                        avatarFull = row[PlayerSummariesTable.avatarFull],
                        personastate = row[PlayerSummariesTable.personaState],
                        gameExtraInfo = row[PlayerSummariesTable.gameExtraInfo],
                        gameId = row[PlayerSummariesTable.gameId]
                    )
                }
        }
    }

    suspend fun cachePlayerSummaries(players: List<PlayerSummary>) {
        if (players.isEmpty()) return
        db {
            val now = Instant.now()
            val ids = players.map { it.steamid }
            val existing = PlayerSummariesTable.selectAll()
                .where { PlayerSummariesTable.steamId inList ids }
                .map { it[PlayerSummariesTable.steamId] }
                .toSet()

            val (toUpdate, toInsert) = players.partition { it.steamid in existing }

            toInsert.forEach { p ->
                PlayerSummariesTable.insert {
                    it[steamId] = p.steamid
                    it[personaName] = p.personaname
                    it[avatarFull] = p.avatarFull
                    it[personaState] = p.personastate
                    it[gameExtraInfo] = p.gameExtraInfo
                    it[gameId] = p.gameId
                    it[updatedAt] = now
                }
            }
            toUpdate.forEach { p ->
                PlayerSummariesTable.update({ PlayerSummariesTable.steamId eq p.steamid }) {
                    it[personaName] = p.personaname
                    it[avatarFull] = p.avatarFull
                    it[personaState] = p.personastate
                    it[gameExtraInfo] = p.gameExtraInfo
                    it[gameId] = p.gameId
                    it[updatedAt] = now
                }
            }
        }
    }


    suspend fun getCachedRecentlyPlayedGames(steamId: String): List<RecentlyPlayedGame>? = db {
        val cutoff = Instant.now().minus(gamesTtl)
        val fresh = RecentGamesCacheTable.selectAll()
            .where { (RecentGamesCacheTable.steamId eq steamId) and (RecentGamesCacheTable.fetchedAt greaterEq cutoff) }
            .any()
        if (!fresh) return@db null

        RecentlyPlayedGamesTable.selectAll()
            .where { RecentlyPlayedGamesTable.steamId eq steamId }
            .orderBy(RecentlyPlayedGamesTable.playtime2Weeks to SortOrder.DESC)
            .map {
                RecentlyPlayedGame(
                    appid = it[RecentlyPlayedGamesTable.appId],
                    name = it[RecentlyPlayedGamesTable.name],
                    playtimeTwoWeeks = it[RecentlyPlayedGamesTable.playtime2Weeks],
                    playtimeForever = it[RecentlyPlayedGamesTable.playtimeForever],
                    imgIconUrl = it[RecentlyPlayedGamesTable.imgIconUrl]
                )
            }
    }

    suspend fun findGameTrends(steamIds: List<String>, limit: Int): List<SteamCacheService.GameTrend> = db {
        if (steamIds.isEmpty()) return@db emptyList()
        val cnt = RecentlyPlayedGamesTable.steamId.countDistinct()
        val total = RecentlyPlayedGamesTable.playtime2Weeks.sum()
        RecentlyPlayedGamesTable
            .select(RecentlyPlayedGamesTable.name, cnt, total)
            .where {
                (RecentlyPlayedGamesTable.steamId inList steamIds) and
                        RecentlyPlayedGamesTable.playtime2Weeks.isNotNull() and
                        RecentlyPlayedGamesTable.name.isNotNull()
            }
            .groupBy(RecentlyPlayedGamesTable.name)
            .orderBy(total to SortOrder.DESC)
            .limit(limit)
            .mapNotNull { row ->
                val name = row[RecentlyPlayedGamesTable.name] ?: return@mapNotNull null
                SteamCacheService.GameTrend(
                    gameName = name,
                    friendCount = row[cnt].toInt(),
                    totalPlaytime = row[total] ?: 0
                )
            }
    }

    suspend fun invalidateForFriends(friendIds: List<String>) {
        if (friendIds.isEmpty()) return
        db {
            PlayerSummariesTable.deleteWhere { PlayerSummariesTable.steamId inList friendIds }
            RecentGamesCacheTable.deleteWhere { RecentGamesCacheTable.steamId inList friendIds }
        }
    }

    suspend fun cacheRecentlyPlayedGames(steamId: String, games: List<RecentlyPlayedGame>) = db {
        RecentlyPlayedGamesTable.deleteWhere { RecentlyPlayedGamesTable.steamId eq steamId }
        RecentlyPlayedGamesTable.batchInsert(games) { game ->
            this[RecentlyPlayedGamesTable.steamId] = steamId
            this[RecentlyPlayedGamesTable.appId] = game.appid
            this[RecentlyPlayedGamesTable.name] = game.name
            this[RecentlyPlayedGamesTable.playtime2Weeks] = game.playtimeTwoWeeks
            this[RecentlyPlayedGamesTable.playtimeForever] = game.playtimeForever
            this[RecentlyPlayedGamesTable.imgIconUrl] = game.imgIconUrl
            this[RecentlyPlayedGamesTable.updatedAt] = Instant.now()
        }
        upsertMarker(RecentGamesCacheTable, RecentGamesCacheTable.steamId, RecentGamesCacheTable.fetchedAt, steamId)
    }


    suspend fun isReady(): Boolean = runCatching {
        withContext(Dispatchers.IO) { transaction { exec("SELECT 1") { it.next(); it.getInt(1) } } }
    }.isSuccess

    private fun upsertMarker(
        table: Table,
        keyCol: Column<String>,
        tsCol: Column<Instant?>,
        key: String
    ) {
        val updated = table.update({ keyCol eq key }) { it[tsCol] = Instant.now() }
        if (updated == 0) {
            table.insert {
                it[keyCol] = key
                it[tsCol] = Instant.now()
            }
        }
    }
}