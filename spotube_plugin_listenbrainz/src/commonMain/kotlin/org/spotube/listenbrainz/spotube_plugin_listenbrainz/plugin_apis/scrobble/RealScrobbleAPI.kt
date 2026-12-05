package org.spotube.listenbrainz.spotube_plugin_listenbrainz.plugin_apis.scrobble

import org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.Listenbrainz
import org.spotube.plugin_interfaces.host_apis.PersistedStorageAPI
import org.spotube.plugin_interfaces.plugin_apis.scrobble.ScrobbleAPI
import org.spotube.plugin_interfaces.plugin_apis.scrobble.ScrobbleTrack

object ListenbrainzAuthStorageKeys {
    const val USER_TOKEN = "listenbrainz.user_token"
    const val USERNAME = "listenbrainz.username"
    const val API_BASE_URL = "listenbrainz.api_base_url"
}

/**
 * Sends playback records to ListenBrainz (or a configured ListenBrainz-compatible server)
 * using the user token persisted by [org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.RealCoreAPI].
 */
class RealScrobbleAPI(
    private val service: Listenbrainz,
    private val storage: PersistedStorageAPI,
) : ScrobbleAPI {
    override suspend fun scrobble(track: ScrobbleTrack) {
        val userToken = storage.getString(ListenbrainzAuthStorageKeys.USER_TOKEN)
            ?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException("ListenBrainz user token is not configured; log in to ListenBrainz first")

        val apiBaseUrl = Listenbrainz.normalizeApiBaseUrl(
            storage.getString(ListenbrainzAuthStorageKeys.API_BASE_URL),
        )

        service.submitListen(
            userToken = userToken,
            track = track,
            apiBaseUrl = apiBaseUrl,
        )
    }
}
