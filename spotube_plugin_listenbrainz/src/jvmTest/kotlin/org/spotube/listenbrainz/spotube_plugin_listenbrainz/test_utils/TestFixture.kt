package org.spotube.listenbrainz.spotube_plugin_listenbrainz.test_utils

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.spotube.plugin_interfaces.host_apis.Cookie
import org.spotube.plugin_interfaces.host_apis.HttpClientAPI
import org.spotube.plugin_interfaces.host_apis.HttpMethod
import org.spotube.plugin_interfaces.host_apis.HttpResponse
import org.spotube.plugin_interfaces.host_apis.PersistedStorageAPI
import org.spotube.plugin_interfaces.host_apis.WebViewAPI

data class RecordedHttpRequest(
    val method: HttpMethod,
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
)

class FakeHttpClientAPI(
    private val handler: suspend (RecordedHttpRequest) -> HttpResponse,
) : HttpClientAPI {
    val requests = mutableListOf<RecordedHttpRequest>()

    override suspend fun request(
        method: HttpMethod,
        url: String,
        requestHeaders: Map<String, String>?,
        body: String?,
    ): HttpResponse {
        val recorded = RecordedHttpRequest(
            method = method,
            url = url,
            headers = requestHeaders.orEmpty(),
            body = body,
        )
        requests += recorded
        return handler(recorded)
    }
}

class FakePersistedStorageAPI(
    initialValues: Map<String, String> = emptyMap(),
) : PersistedStorageAPI {
    private val data = initialValues.toMutableMap()

    override suspend fun putString(key: String, value: String) {
        data[key] = value
    }

    override suspend fun getString(key: String): String? = data[key]

    override suspend fun remove(key: String) {
        data.remove(key)
    }

    override suspend fun getKeys(): List<String> = data.keys.toList()
}

class FakeWebViewAPI : WebViewAPI {
    val navigatedUrls = mutableListOf<String>()
    val navigatedHtml = mutableListOf<String>()
    val evaluatedScripts = mutableListOf<String>()
    var exitCount: Int = 0
        private set

    private val createdFlow = MutableSharedFlow<Unit>(replay = 1)
    private val urlFlow = MutableSharedFlow<String>(extraBufferCapacity = 16)
    private val messagesFlow = MutableSharedFlow<String>(extraBufferCapacity = 16)

    override fun navigateTo(url: String) {
        navigatedUrls += url
    }

    override fun navigateToHTML(html: String) {
        navigatedHtml += html
        createdFlow.tryEmit(Unit)
    }

    override suspend fun getCookies(url: String): List<Cookie> = emptyList()

    override suspend fun evaluateJavaScript(script: String): String? {
        evaluatedScripts += script
        return null
    }

    override fun urlChangeFlow(): Flow<String> = urlFlow

    override fun webviewCreatedFlow(): Flow<Unit> = createdFlow

    override fun postMessagesFlow(): Flow<String> = messagesFlow

    override fun exitWebView() {
        exitCount += 1
    }

    suspend fun emitPostMessage(message: String) {
        messagesFlow.emit(message)
    }
}
