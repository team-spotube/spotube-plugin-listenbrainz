package org.spotube.listenbrainz.spotube_plugin_listenbrainz.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.model.ListenbrainzAdditionalInfo
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.model.ListenbrainzErrorResponse
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.model.ListenbrainzListenPayload
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.model.ListenbrainzSubmitListensRequest
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.model.ListenbrainzTrackMetadata
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.model.ListenbrainzValidateTokenResponse
import org.spotube.plugin_interfaces.host_apis.HttpClientAPI
import org.spotube.plugin_interfaces.host_apis.HttpMethod
import org.spotube.plugin_interfaces.plugin_apis.scrobble.ScrobbleTrack

/**
 * ListenBrainz API v1 client.
 *
 * Supports both the official ListenBrainz server (`https://api.listenbrainz.org`) and
 * self-hosted or ListenBrainz-compatible servers (e.g. Maloja, Koito).
 */
class Listenbrainz(
    val httpClientAPI: HttpClientAPI,
) {
    /**
     * Validates a ListenBrainz user token against `/1/validate-token` and returns the
     * associated username (or empty string if a compatible server omits `user_name`).
     */
    suspend fun validateToken(
        userToken: String,
        apiBaseUrl: String = DEFAULT_API_BASE_URL,
    ): String {
        val token = userToken.trim()
        require(token.isNotBlank()) { "Please provide your ListenBrainz user token" }
        val baseUrl = normalizeApiBaseUrl(apiBaseUrl)

        val response = httpClientAPI.request(
            method = HttpMethod.Get,
            url = "$baseUrl/1/validate-token",
            requestHeaders = mapOf(
                "Authorization" to "Token $token",
                "Accept" to "application/json",
                "User-Agent" to USER_AGENT,
            ),
            body = null,
        )

        val responseBody = response.body.orEmpty()
        if (response.statusCode !in 200..299) {
            val detail = parseApiError(responseBody)
            throw IllegalStateException(
                "ListenBrainz token validation failed with HTTP ${response.statusCode}" +
                    (detail?.let { ": $it" } ?: ""),
            )
        }

        val parsed = runCatching {
            json.decodeFromString<ListenbrainzValidateTokenResponse>(responseBody)
        }.getOrElse {
            throw IllegalStateException("Unexpected response from ListenBrainz while validating token")
        }

        if (!parsed.valid) {
            val reason = parsed.message?.takeIf(String::isNotBlank)
                ?: parsed.error?.takeIf(String::isNotBlank)
                ?: "Invalid ListenBrainz user token"
            throw IllegalStateException(reason)
        }

        return parsed.userName?.trim().orEmpty()
    }

    /**
     * Submits a completed listen to `/1/submit-listens` as a `single` listen.
     */
    suspend fun submitListen(
        userToken: String,
        track: ScrobbleTrack,
        apiBaseUrl: String = DEFAULT_API_BASE_URL,
    ) {
        require(track.trackName.isNotBlank()) { "A track title is required to scrobble" }
        require(track.artistName.isNotBlank()) { "An artist name is required to scrobble" }
        require(track.timestamp > 0) { "A valid epoch timestamp is required to scrobble" }

        val token = userToken.trim()
        require(token.isNotBlank()) { "ListenBrainz user token is not configured; log in to ListenBrainz first" }
        val baseUrl = normalizeApiBaseUrl(apiBaseUrl)

        val (musicService, musicServiceName) = resolveMusicService(track.streamingProvider)
        val payload = ListenbrainzSubmitListensRequest(
            listenType = "single",
            payload = listOf(
                ListenbrainzListenPayload(
                    listenedAt = track.timestamp,
                    trackMetadata = ListenbrainzTrackMetadata(
                        artistName = track.artistName.trim(),
                        trackName = track.trackName.trim(),
                        releaseName = track.albumName?.trim()?.takeIf(String::isNotBlank),
                        additionalInfo = ListenbrainzAdditionalInfo(
                            submissionClientVersion = LISTENBRAINZ_PLUGIN_VERSION,
                            durationMs = track.durationMs?.takeIf { it > 0 },
                            musicService = musicService,
                            musicServiceName = musicServiceName,
                        ),
                    ),
                ),
            ),
        )

        val response = httpClientAPI.request(
            method = HttpMethod.Post,
            url = "$baseUrl/1/submit-listens",
            requestHeaders = mapOf(
                "Authorization" to "Token $token",
                "Content-Type" to "application/json",
                "Accept" to "application/json",
                "User-Agent" to USER_AGENT,
            ),
            body = json.encodeToString(payload),
        )

        if (response.statusCode !in 200..299) {
            val detail = parseApiError(response.body.orEmpty())
            throw IllegalStateException(
                "ListenBrainz scrobble request failed with HTTP ${response.statusCode}" +
                    (detail?.let { ": $it" } ?: ""),
            )
        }
    }

    private fun parseApiError(body: String): String? {
        if (body.isBlank()) return null
        val parsed = runCatching { json.decodeFromString<ListenbrainzErrorResponse>(body) }.getOrNull()
        val message = parsed?.error?.takeIf(String::isNotBlank)
            ?: parsed?.message?.takeIf(String::isNotBlank)
        return message ?: body.trim().take(200).takeIf(String::isNotBlank)
    }

    companion object {
        const val DEFAULT_API_BASE_URL = "https://api.listenbrainz.org"
        const val USER_AGENT = "SpotubeListenBrainzPlugin/$LISTENBRAINZ_PLUGIN_VERSION"

        @OptIn(ExperimentalSerializationApi::class)
        internal val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }

        fun normalizeApiBaseUrl(rawUrl: String?): String {
            val trimmed = rawUrl?.trim()?.trimEnd('/').orEmpty()
            if (trimmed.isEmpty()) return DEFAULT_API_BASE_URL

            val lower = trimmed.lowercase()
            require(lower.startsWith("https://") || lower.startsWith("http://")) {
                "Custom server URL must start with https:// or http://"
            }
            val afterScheme = trimmed.substringAfter("://")
            val host = afterScheme.substringBefore('/').substringBefore(':')
            require(host.isNotBlank() && !host.any(Char::isWhitespace)) {
                "Custom server URL must include a valid host"
            }
            return trimmed
        }

        internal fun resolveMusicService(streamingProvider: String): Pair<String?, String?> {
            val normalized = streamingProvider.trim().lowercase()
            if (normalized.isEmpty() || normalized == "local" || normalized == "unknown") {
                return null to null
            }
            val knownDomain = when (normalized) {
                "spotify" -> "spotify.com"
                "apple_music" -> "music.apple.com"
                "youtube_music" -> "music.youtube.com"
                "youtube" -> "youtube.com"
                "deezer" -> "deezer.com"
                "tidal" -> "tidal.com"
                "soundcloud" -> "soundcloud.com"
                "amazon_music" -> "music.amazon.com"
                "pandora" -> "pandora.com"
                else -> null
            }
            return if (knownDomain != null) {
                knownDomain to null
            } else {
                null to normalized
            }
        }
    }
}
