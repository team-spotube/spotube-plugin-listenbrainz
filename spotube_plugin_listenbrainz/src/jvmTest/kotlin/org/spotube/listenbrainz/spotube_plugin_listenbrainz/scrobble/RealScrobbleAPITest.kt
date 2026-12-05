package org.spotube.listenbrainz.spotube_plugin_listenbrainz.scrobble

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.LISTENBRAINZ_PLUGIN_VERSION
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.Listenbrainz
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.plugin_apis.scrobble.ListenbrainzAuthStorageKeys
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.plugin_apis.scrobble.RealScrobbleAPI
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.test_utils.FakeHttpClientAPI
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.test_utils.FakePersistedStorageAPI
import org.spotube.plugin_interfaces.host_apis.HttpMethod
import org.spotube.plugin_interfaces.host_apis.HttpResponse
import org.spotube.plugin_interfaces.plugin_apis.scrobble.ScrobbleTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RealScrobbleAPITest {
    @Test
    fun scrobbleSendsValidListenBrainzPayload() = runTest {
        val http = FakeHttpClientAPI {
            HttpResponse(statusCode = 200, headers = emptyMap(), body = """{"status":"ok"}""")
        }
        val storage = FakePersistedStorageAPI(
            mapOf(ListenbrainzAuthStorageKeys.USER_TOKEN to "test-token-123"),
        )
        val api = RealScrobbleAPI(Listenbrainz(http), storage)

        api.scrobble(
            ScrobbleTrack(
                timestamp = 1_700_000_000L,
                trackId = "track-1",
                artistId = "artist-1",
                albumId = "album-1",
                trackName = "Never Gonna Give You Up",
                artistName = "Rick Astley",
                albumName = "Whenever You Need Somebody",
                streamingProvider = "spotify",
                durationMs = 213_000L,
            ),
        )

        assertEquals(1, http.requests.size)
        val request = http.requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://api.listenbrainz.org/1/submit-listens", request.url)
        assertEquals("Token test-token-123", request.headers["Authorization"])
        assertEquals("application/json", request.headers["Content-Type"])

        val body = Json.parseToJsonElement(assertNotNull(request.body)).jsonObject
        assertEquals("single", body["listen_type"]?.jsonPrimitive?.content)

        val item = body["payload"]!!.jsonArray.single().jsonObject
        assertEquals(1_700_000_000L, item["listened_at"]?.jsonPrimitive?.long)

        val metadata = item["track_metadata"]!!.jsonObject
        assertEquals("Rick Astley", metadata["artist_name"]?.jsonPrimitive?.content)
        assertEquals("Never Gonna Give You Up", metadata["track_name"]?.jsonPrimitive?.content)
        assertEquals("Whenever You Need Somebody", metadata["release_name"]?.jsonPrimitive?.content)

        val additionalInfo = metadata["additional_info"]!!.jsonObject
        assertEquals("Spotube", additionalInfo["media_player"]?.jsonPrimitive?.content)
        assertEquals("Spotube ListenBrainz Plugin", additionalInfo["submission_client"]?.jsonPrimitive?.content)
        assertEquals(LISTENBRAINZ_PLUGIN_VERSION, additionalInfo["submission_client_version"]?.jsonPrimitive?.content)
        assertEquals(213_000L, additionalInfo["duration_ms"]?.jsonPrimitive?.long)
        assertEquals("spotify.com", additionalInfo["music_service"]?.jsonPrimitive?.content)
        assertFalse("music_service_name" in additionalInfo)
    }

    @Test
    fun scrobbleOmitsOptionalNullOrUnknownFields() = runTest {
        val http = FakeHttpClientAPI {
            HttpResponse(statusCode = 200, headers = emptyMap(), body = """{"status":"ok"}""")
        }
        val storage = FakePersistedStorageAPI(
            mapOf(ListenbrainzAuthStorageKeys.USER_TOKEN to "test-token-123"),
        )
        val api = RealScrobbleAPI(Listenbrainz(http), storage)

        api.scrobble(
            ScrobbleTrack(
                timestamp = 1_700_000_050L,
                trackId = "/music/song.flac",
                artistId = "",
                albumId = null,
                trackName = "Local Song",
                artistName = "Local Artist",
                albumName = "   ",
                streamingProvider = "local",
                durationMs = 0L,
            ),
        )

        val body = Json.parseToJsonElement(assertNotNull(http.requests.single().body)).jsonObject
        val metadata = body["payload"]!!.jsonArray.single().jsonObject["track_metadata"]!!.jsonObject
        assertFalse("release_name" in metadata)

        val additionalInfo = metadata["additional_info"]!!.jsonObject
        assertFalse("duration_ms" in additionalInfo)
        assertFalse("music_service" in additionalInfo)
        assertFalse("music_service_name" in additionalInfo)
    }

    @Test
    fun scrobbleUsesMusicServiceNameForCustomProviderAndCustomServerUrl() = runTest {
        val http = FakeHttpClientAPI {
            HttpResponse(statusCode = 200, headers = emptyMap(), body = """{"status":"ok"}""")
        }
        val storage = FakePersistedStorageAPI(
            mapOf(
                ListenbrainzAuthStorageKeys.USER_TOKEN to "custom-token",
                ListenbrainzAuthStorageKeys.API_BASE_URL to "https://maloja.example.com/apis/listenbrainz/",
            ),
        )
        val api = RealScrobbleAPI(Listenbrainz(http), storage)

        api.scrobble(
            ScrobbleTrack(
                timestamp = 1_700_000_100L,
                trackId = "t1",
                artistId = "a1",
                albumId = null,
                trackName = "Track",
                artistName = "Artist",
                albumName = null,
                streamingProvider = "bandcamp",
                durationMs = 120_000L,
            ),
        )

        val request = http.requests.single()
        assertEquals("https://maloja.example.com/apis/listenbrainz/1/submit-listens", request.url)
        val additionalInfo = Json.parseToJsonElement(assertNotNull(request.body))
            .jsonObject["payload"]!!.jsonArray.single()
            .jsonObject["track_metadata"]!!.jsonObject["additional_info"]!!.jsonObject
        assertFalse("music_service" in additionalInfo)
        assertEquals("bandcamp", additionalInfo["music_service_name"]?.jsonPrimitive?.content)
    }

    @Test
    fun scrobbleFailsWhenNotLoggedIn() = runTest {
        val http = FakeHttpClientAPI {
            HttpResponse(statusCode = 200, headers = emptyMap(), body = """{"status":"ok"}""")
        }
        val api = RealScrobbleAPI(Listenbrainz(http), FakePersistedStorageAPI())

        val error = assertFailsWith<IllegalStateException> {
            api.scrobble(
                ScrobbleTrack(
                    timestamp = 1_700_000_000L,
                    trackId = "t1",
                    artistId = "a1",
                    albumId = null,
                    trackName = "Track",
                    artistName = "Artist",
                    albumName = null,
                    streamingProvider = "youtube",
                    durationMs = 180_000L,
                ),
            )
        }
        assertTrue(error.message.orEmpty().contains("log in", ignoreCase = true))
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun scrobbleSurfacesListenBrainzApiError() = runTest {
        val http = FakeHttpClientAPI {
            HttpResponse(
                statusCode = 401,
                headers = emptyMap(),
                body = """{"code": 401, "error": "You need to provide an Authorization header."}""",
            )
        }
        val storage = FakePersistedStorageAPI(
            mapOf(ListenbrainzAuthStorageKeys.USER_TOKEN to "expired-token"),
        )
        val api = RealScrobbleAPI(Listenbrainz(http), storage)

        val error = assertFailsWith<IllegalStateException> {
            api.scrobble(
                ScrobbleTrack(
                    timestamp = 1_700_000_000L,
                    trackId = "t1",
                    artistId = "a1",
                    albumId = null,
                    trackName = "Track",
                    artistName = "Artist",
                    albumName = null,
                    streamingProvider = "youtube_music",
                    durationMs = 180_000L,
                ),
            )
        }
        assertTrue(error.message.orEmpty().contains("HTTP 401"))
        assertTrue(error.message.orEmpty().contains("Authorization header"))
    }
}
