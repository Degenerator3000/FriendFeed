package com.example.auth

import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*

object SteamOpenId {

    private const val OPENID_URL = "https://steamcommunity.com/openid/login"
    private const val OPENID_NS = "http://specs.openid.net/auth/2.0"
    private const val IDENTIFIER_SELECT = "http://specs.openid.net/auth/2.0/identifier_select"

    fun buildLoginUrl(returnTo: String, realm: String): String {
        val params = listOf(
            "openid.ns" to OPENID_NS,
            "openid.mode" to "checkid_setup",
            "openid.claimed_id" to IDENTIFIER_SELECT,
            "openid.identity" to IDENTIFIER_SELECT,
            "openid.return_to" to returnTo,
            "openid.realm" to realm
        )
        val query = params.joinToString("&") { (k, v) ->
            "$k=${v.encodeURLParameter()}"
        }
        return "$OPENID_URL?$query"
    }

    suspend fun verify(responseParams: Map<String, String>): String? {
        if (responseParams["openid.mode"] != "id_res") return null

        val claimedId = responseParams["openid.claimed_id"] ?: return null
        val steamId = claimedId.substringAfterLast("/id/", "")
        if (steamId.isBlank()) return null

        val verifyParams = responseParams
            .filterKeys { it.startsWith("openid.") }
            .toMutableMap()
            .apply { this["openid.mode"] = "check_authentication" }

        val body = verifyParams.entries.joinToString("&") { (k, v) ->
            "$k=${v.encodeURLParameter()}"
        }

        val client = HttpClient()
        return try {
            val response = client.post(OPENID_URL) {
                contentType(ContentType.Application.FormUrlEncoded)
                setBody(body)
            }
            val text = response.bodyAsText()
            if (text.contains("is_valid:true")) steamId else null
        } catch (e: Exception) {
            null
        } finally {
            client.close()
        }
    }
}