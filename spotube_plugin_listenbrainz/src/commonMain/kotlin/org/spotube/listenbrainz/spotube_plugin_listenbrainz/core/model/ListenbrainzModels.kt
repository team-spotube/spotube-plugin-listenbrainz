package org.spotube.listenbrainz.spotube_plugin_listenbrainz.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ListenbrainzValidateTokenResponse(
    val code: Int? = null,
    val message: String? = null,
    val valid: Boolean = false,
    @SerialName("user_name")
    val userName: String? = null,
    val error: String? = null,
)

@Serializable
data class ListenbrainzSubmitListensRequest(
    @SerialName("listen_type")
    val listenType: String = "single",
    val payload: List<ListenbrainzListenPayload>,
)

@Serializable
data class ListenbrainzListenPayload(
    @SerialName("listened_at")
    val listenedAt: Long,
    @SerialName("track_metadata")
    val trackMetadata: ListenbrainzTrackMetadata,
)

@Serializable
data class ListenbrainzTrackMetadata(
    @SerialName("artist_name")
    val artistName: String,
    @SerialName("track_name")
    val trackName: String,
    @SerialName("release_name")
    val releaseName: String? = null,
    @SerialName("additional_info")
    val additionalInfo: ListenbrainzAdditionalInfo? = null,
)

@Serializable
data class ListenbrainzAdditionalInfo(
    @SerialName("media_player")
    val mediaPlayer: String = "Spotube",
    @SerialName("submission_client")
    val submissionClient: String = "Spotube ListenBrainz Plugin",
    @SerialName("submission_client_version")
    val submissionClientVersion: String,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
    @SerialName("music_service")
    val musicService: String? = null,
    @SerialName("music_service_name")
    val musicServiceName: String? = null,
)

@Serializable
data class ListenbrainzErrorResponse(
    val code: Int? = null,
    val error: String? = null,
    val message: String? = null,
)
