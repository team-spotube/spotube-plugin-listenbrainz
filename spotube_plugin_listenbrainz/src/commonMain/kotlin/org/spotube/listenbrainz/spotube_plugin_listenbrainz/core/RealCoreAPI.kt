package org.spotube.listenbrainz.spotube_plugin_listenbrainz.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.swiftzer.semver.SemVer
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.plugin_apis.scrobble.ListenbrainzAuthStorageKeys
import org.spotube.plugin_interfaces.host_apis.HttpMethod
import org.spotube.plugin_interfaces.host_apis.PersistedStorageAPI
import org.spotube.plugin_interfaces.host_apis.WebViewAPI
import org.spotube.plugin_interfaces.plugin_apis.core.CoreAPI
import org.spotube.plugin_interfaces.plugin_apis.core.PluginUpdateInfo

class RealCoreAPI(
    private val webViewAPI: WebViewAPI,
    private val storage: PersistedStorageAPI,
    private val service: Listenbrainz,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : CoreAPI {
    override val requiresAuthentication: Boolean = true

    private val _loggedInFlow = MutableStateFlow(false)
    override val loggedInFlow: StateFlow<Boolean> = _loggedInFlow.asStateFlow()

    init {
        scope.launch {
            _loggedInFlow.value = hasStoredSession()
        }
    }

    override suspend fun checkPluginUpdates(currentVersion: SemVer): PluginUpdateInfo? {
        val response = try {
            service.httpClientAPI.request(
                method = HttpMethod.Get,
                url = GITHUB_LATEST_RELEASE_URL,
                requestHeaders = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "X-GitHub-Api-Version" to "2022-11-28",
                    "User-Agent" to "spotube-plugin-listenbrainz",
                ),
                body = null,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return null
        }
        if (response.statusCode !in 200..299) return null

        val release = runCatching { Json.parseToJsonElement(response.body.orEmpty()).jsonObject }
            .getOrNull()
            ?: return null
        val tag = release.text("tag_name") ?: return null
        val version = RELEASE_TAG.matchEntire(tag)?.groupValues?.get(1)
            ?.let { runCatching { SemVer.parse(it) }.getOrNull() }
            ?: return null
        if (version <= currentVersion) return null

        val downloadUrl = release["assets"]?.jsonArray
            ?.map { it.jsonObject }
            ?.firstOrNull { it.text("name") == RELEASE_ASSET_NAME }
            ?.text("browser_download_url")
            ?: return null

        return PluginUpdateInfo(
            latestVersion = version.toString(),
            directDownloadUrl = downloadUrl,
            releaseNotes = release.text("body") ?: "See ${release.text("html_url").orEmpty()}",
        )
    }

    override fun supportMarkdownText(currentVersion: SemVer): String =
        """
        This plugin sends scrobbles to **ListenBrainz** (or any ListenBrainz-compatible server such as Maloja or Koito).

        To connect your account, copy your **User Token** from [listenbrainz.org/settings](https://listenbrainz.org/settings/) and paste it into the sign-in form.
        """.trimIndent()

    override suspend fun login() = coroutineScope {
        val submissions = Channel<String>(Channel.UNLIMITED)
        val webViewMessages = launch(start = CoroutineStart.UNDISPATCHED) {
            webViewAPI.webviewCreatedFlow().first()
            webViewAPI.postMessagesFlow().collect { message -> submissions.send(message) }
        }

        try {
            webViewAPI.navigateToHTML(LISTENBRAINZ_LOGIN_PAGE)
            while (true) {
                val message = submissions.receive()
                val credentials = runCatching { Json.parseToJsonElement(message).jsonObject }
                    .getOrNull()
                    ?: continue
                if (credentials["type"]?.jsonPrimitive?.contentOrNull != LOGIN_MESSAGE_TYPE) continue

                try {
                    val userToken = credentials.requiredText("userToken", "user token").trim()
                    val apiBaseUrl = Listenbrainz.normalizeApiBaseUrl(credentials.text("apiBaseUrl"))

                    val username = service.validateToken(userToken = userToken, apiBaseUrl = apiBaseUrl)
                    webViewAPI.evaluateJavaScript("document.getElementById('userToken').value = ''")

                    storage.putString(ListenbrainzAuthStorageKeys.USER_TOKEN, userToken)
                    if (username.isNotBlank()) {
                        storage.putString(ListenbrainzAuthStorageKeys.USERNAME, username)
                    } else {
                        storage.remove(ListenbrainzAuthStorageKeys.USERNAME)
                    }
                    if (apiBaseUrl != Listenbrainz.DEFAULT_API_BASE_URL) {
                        storage.putString(ListenbrainzAuthStorageKeys.API_BASE_URL, apiBaseUrl)
                    } else {
                        storage.remove(ListenbrainzAuthStorageKeys.API_BASE_URL)
                    }

                    _loggedInFlow.value = true
                    return@coroutineScope
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    val messageText = error.message ?: "Unable to sign in to ListenBrainz"
                    webViewAPI.evaluateJavaScript("window.showLoginError(${messageText.asJavaScriptString()})")
                }
            }
        } finally {
            webViewMessages.cancel()
            submissions.cancel()
            webViewAPI.exitWebView()
        }
    }

    override suspend fun logout() {
        storage.remove(ListenbrainzAuthStorageKeys.USER_TOKEN)
        storage.remove(ListenbrainzAuthStorageKeys.USERNAME)
        storage.remove(ListenbrainzAuthStorageKeys.API_BASE_URL)
        _loggedInFlow.value = false
    }

    private suspend fun hasStoredSession(): Boolean =
        !storage.getString(ListenbrainzAuthStorageKeys.USER_TOKEN).isNullOrBlank()

    private fun JsonObject.text(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.requiredText(key: String, label: String): String =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: error("Please provide your ListenBrainz $label")

    private fun String.asJavaScriptString(): String = buildString {
        append('"')
        for (character in this@asJavaScriptString) {
            when (character) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(character)
            }
        }
        append('"')
    }

    private companion object {
        const val LOGIN_MESSAGE_TYPE = "listenbrainz-login"
        const val GITHUB_LATEST_RELEASE_URL =
            "https://api.github.com/repos/team-spotube/spotube-plugin-listenbrainz/releases/latest"
        const val RELEASE_ASSET_NAME = "spotube-plugin-listenbrainz.smplug"
        val RELEASE_TAG = Regex("""^v(\d+\.\d+\.\d+.*)$""")
    }
}
