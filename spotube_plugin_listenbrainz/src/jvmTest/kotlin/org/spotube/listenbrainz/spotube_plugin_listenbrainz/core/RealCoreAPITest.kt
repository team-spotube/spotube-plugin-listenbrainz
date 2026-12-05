package org.spotube.listenbrainz.spotube_plugin_listenbrainz.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.swiftzer.semver.SemVer
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.plugin_apis.scrobble.ListenbrainzAuthStorageKeys
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.test_utils.FakeHttpClientAPI
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.test_utils.FakePersistedStorageAPI
import org.spotube.listenbrainz.spotube_plugin_listenbrainz.test_utils.FakeWebViewAPI
import org.spotube.plugin_interfaces.host_apis.HttpMethod
import org.spotube.plugin_interfaces.host_apis.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RealCoreAPITest {
    @Test
    fun loggedInFlowReflectsStoredSessionOnInit() = runTest {
        val storage = FakePersistedStorageAPI(
            mapOf(ListenbrainzAuthStorageKeys.USER_TOKEN to "stored-token"),
        )
        val http = FakeHttpClientAPI { HttpResponse(200, emptyMap(), "{}") }
        val core = RealCoreAPI(FakeWebViewAPI(), storage, Listenbrainz(http), scope = this)

        advanceUntilIdle()
        assertTrue(core.loggedInFlow.value)
    }

    @Test
    fun loginShowsErrorForInvalidTokenThenSucceedsWithValidToken() = runTest {
        val http = FakeHttpClientAPI { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://api.listenbrainz.org/1/validate-token", request.url)
            if (request.headers["Authorization"] == "Token bad-token") {
                HttpResponse(
                    statusCode = 200,
                    headers = emptyMap(),
                    body = """{"code":200,"message":"Token invalid.","valid":false}""",
                )
            } else {
                HttpResponse(
                    statusCode = 200,
                    headers = emptyMap(),
                    body = """{"code":200,"message":"Token valid.","valid":true,"user_name":"alice"}""",
                )
            }
        }
        val webView = FakeWebViewAPI()
        val storage = FakePersistedStorageAPI()
        val core = RealCoreAPI(webView, storage, Listenbrainz(http), scope = this)
        advanceUntilIdle()
        assertFalse(core.loggedInFlow.value)

        val loginJob = launch { core.login() }
        advanceUntilIdle()

        assertEquals(1, webView.navigatedHtml.size)
        assertTrue(webView.navigatedHtml.single().contains("ListenBrainz"))

        webView.emitPostMessage("""{"type":"listenbrainz-login","userToken":"bad-token","apiBaseUrl":""}""")
        advanceUntilIdle()
        assertFalse(core.loggedInFlow.value)
        assertTrue(webView.evaluatedScripts.any { it.contains("window.showLoginError(\"Token invalid.\")") })

        webView.emitPostMessage("""{"type":"listenbrainz-login","userToken":"good-token","apiBaseUrl":""}""")
        advanceUntilIdle()
        loginJob.join()

        assertTrue(core.loggedInFlow.value)
        assertEquals("good-token", storage.getString(ListenbrainzAuthStorageKeys.USER_TOKEN))
        assertEquals("alice", storage.getString(ListenbrainzAuthStorageKeys.USERNAME))
        assertNull(storage.getString(ListenbrainzAuthStorageKeys.API_BASE_URL))
        assertEquals(1, webView.exitCount)
        assertTrue(webView.evaluatedScripts.any { it.contains("getElementById('userToken').value = ''") })
    }

    @Test
    fun loginStoresCustomServerUrlAndLogoutClearsAllAuthKeys() = runTest {
        val http = FakeHttpClientAPI { request ->
            assertEquals("https://lb.example.org/1/validate-token", request.url)
            HttpResponse(
                statusCode = 200,
                headers = emptyMap(),
                body = """{"code":200,"message":"Token valid.","valid":true,"user_name":"bob"}""",
            )
        }
        val webView = FakeWebViewAPI()
        val storage = FakePersistedStorageAPI()
        val core = RealCoreAPI(webView, storage, Listenbrainz(http), scope = this)
        advanceUntilIdle()

        val loginJob = launch { core.login() }
        advanceUntilIdle()
        webView.emitPostMessage(
            """{"type":"listenbrainz-login","userToken":"selfhosted-token","apiBaseUrl":"https://lb.example.org/"}""",
        )
        advanceUntilIdle()
        loginJob.join()

        assertEquals("https://lb.example.org", storage.getString(ListenbrainzAuthStorageKeys.API_BASE_URL))
        assertTrue(core.loggedInFlow.value)

        core.logout()
        assertFalse(core.loggedInFlow.value)
        assertNull(storage.getString(ListenbrainzAuthStorageKeys.USER_TOKEN))
        assertNull(storage.getString(ListenbrainzAuthStorageKeys.USERNAME))
        assertNull(storage.getString(ListenbrainzAuthStorageKeys.API_BASE_URL))
    }

    @Test
    fun checkPluginUpdatesReturnsUpdateWhenNewerReleaseExists() = runTest {
        val http = FakeHttpClientAPI {
            HttpResponse(
                statusCode = 200,
                headers = emptyMap(),
                body = """
                {
                  "tag_name": "v0.2.0",
                  "body": "Bug fixes and improvements",
                  "html_url": "https://github.com/team-spotube/spotube-plugin-listenbrainz/releases/tag/v0.2.0",
                  "assets": [
                    {
                      "name": "spotube-plugin-listenbrainz.smplug",
                      "browser_download_url": "https://github.com/team-spotube/spotube-plugin-listenbrainz/releases/download/v0.2.0/spotube-plugin-listenbrainz.smplug"
                    }
                  ]
                }
                """.trimIndent(),
            )
        }
        val core = RealCoreAPI(FakeWebViewAPI(), FakePersistedStorageAPI(), Listenbrainz(http), scope = this)

        val update = assertNotNull(core.checkPluginUpdates(SemVer.parse("0.1.0")))
        assertEquals("0.2.0", update.latestVersion)
        assertEquals(
            "https://github.com/team-spotube/spotube-plugin-listenbrainz/releases/download/v0.2.0/spotube-plugin-listenbrainz.smplug",
            update.directDownloadUrl,
        )
        assertEquals("Bug fixes and improvements", update.releaseNotes)

        assertNull(core.checkPluginUpdates(SemVer.parse("0.2.0")))
        assertNull(core.checkPluginUpdates(SemVer.parse("0.3.0")))
    }

    @Test
    fun supportMarkdownTextMentionsListenBrainzSettings() = runTest {
        val http = FakeHttpClientAPI { HttpResponse(200, emptyMap(), "{}") }
        val core = RealCoreAPI(FakeWebViewAPI(), FakePersistedStorageAPI(), Listenbrainz(http), scope = this)

        val text = core.supportMarkdownText(SemVer.parse("0.1.0"))
        assertTrue(text.contains("ListenBrainz"))
        assertTrue(text.contains("listenbrainz.org/settings"))
    }
}
