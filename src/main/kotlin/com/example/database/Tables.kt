package com.example.database

import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.javatime.timestamp
import java.time.Instant

object FriendsTable : Table("friends") {
    val userSteamId = varchar("user_steam_id", 20)
    val friendSteamId = varchar("friend_steam_id", 20)
    val relationship = varchar("relationship", 50).nullable()
    val friendSince = long("friend_since").nullable()
    val createdAt = timestamp("created_at").clientDefault { Instant.now() }

    override val primaryKey = PrimaryKey(userSteamId, friendSteamId)
}

object FriendCacheTable : Table("friend_cache") {
    val userSteamId = varchar("user_steam_id", 20)
    val fetchedAt = timestamp("fetched_at").nullable()

    override val primaryKey = PrimaryKey(userSteamId)
}

object PlayerSummariesTable : Table("player_summaries") {
    val steamId = varchar("steam_id", 20)
    val personaName = varchar("persona_name", 255).nullable()
    val avatarFull = text("avatar_full").nullable()
    val personaState = integer("persona_state").default(0)
    val gameExtraInfo = varchar("game_extra_info", 255).nullable()
    val gameId = varchar("game_id", 50).nullable()
    val updatedAt = timestamp("updated_at").clientDefault { Instant.now() }

    override val primaryKey = PrimaryKey(steamId)
}

object RecentlyPlayedGamesTable : Table("recently_played_games") {
    val steamId = varchar("steam_id", 20)
    val appId = long("app_id")
    val name = varchar("name", 255).nullable()
    val playtime2Weeks = integer("playtime_2weeks").nullable()
    val playtimeForever = integer("playtime_forever").nullable()
    val imgIconUrl = varchar("img_icon_url", 255).nullable()
    val updatedAt = timestamp("updated_at").clientDefault { Instant.now() }

    override val primaryKey = PrimaryKey(steamId, appId)
}

object RecentGamesCacheTable : Table("recent_games_cache") {
    val steamId = varchar("steam_id", 20)
    val fetchedAt = timestamp("fetched_at").nullable()

    override val primaryKey = PrimaryKey(steamId)
}