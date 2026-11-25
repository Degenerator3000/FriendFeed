package com.example.steam

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FriendListResponse(
    val friendslist: FriendsList? = null
)

@Serializable
data class FriendsList(
    val friends: List<FriendEntry> = emptyList()
)

@Serializable
data class FriendEntry(
    val steamid: String,
    val relationship: String? = null,
    @SerialName("friend_since") val friendSince: Long? = null
)

@Serializable
data class PlayerSummariesResponse(
    val response: PlayerSummariesBody? = null
)

@Serializable
data class PlayerSummariesBody(
    val players: List<PlayerSummary> = emptyList()
)

@Serializable
data class PlayerSummary(
    val steamid: String,
    val personaname: String? = null,
    @SerialName("avatarfull") val avatarFull: String? = null,
    val personastate: Int = 0,          // 0 offline, 1 online, 2 busy, 3 away, 4 snooze
    @SerialName("gameextrainfo") val gameExtraInfo: String? = null,
    @SerialName("gameid") val gameId: String? = null
)

@Serializable
data class RecentlyPlayedGamesResponse(
    val response: RecentlyPlayedGamesBody? = null
)

@Serializable
data class RecentlyPlayedGamesBody(
    @SerialName("total_count") val totalCount: Int = 0,
    val games: List<RecentlyPlayedGame> = emptyList()
)

@Serializable
data class RecentlyPlayedGame(
    val appid: Long,
    val name: String? = null,
    @SerialName("playtime_2weeks") val playtimeTwoWeeks: Int? = null,
    @SerialName("playtime_forever") val playtimeForever: Int? = null,
    @SerialName("img_icon_url") val imgIconUrl: String? = null
)