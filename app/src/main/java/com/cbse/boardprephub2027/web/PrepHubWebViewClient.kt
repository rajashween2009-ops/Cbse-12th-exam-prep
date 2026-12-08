package com.cbse.boardprephub2027.web

import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.cbse.boardprephub2027.offline.OfflineCacheManager
import java.io.ByteArrayInputStream

/**
 * Secures WebView navigation, mirrors study-hub HTTPS GET assets for offline use,
 * and routes external links cleanly to the system browser / Custom Tabs.
 */
class PrepHubWebViewClient(
    private val cacheManager: OfflineCacheManager,
    private val isOnlineProvider: () -> Boolean,
    private val onExternalUrl: (String, UrlPolicy.UrlAction) -> Unit,
    private val onPageStartedCallback: () -> Unit,
    private val onPageFinishedCallback: (servedFromOfflineCache: Boolean) -> Unit,
    private val onMainFrameError: (description: String, isSslError: Boolean) -> Unit,
    private val onOfflineCacheServed: (Boolean) -> Unit,
    private val onRendererGone: () -> Unit
) : WebViewClient() {

    @Volatile
    private var lastNavigationUsedOfflineCache = false

    @Volatile
    private var currentLoadFailed = false

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString()
        return when (val action = UrlPolicy.classifyUrl(url)) {
            UrlPolicy.UrlAction.LOAD_IN_WEBVIEW -> false
            UrlPolicy.UrlAction.OPEN_EXTERNAL_BROWSER,
            UrlPolicy.UrlAction.OPEN_EXTERNAL_APP -> {
                if (!url.isNullOrBlank()) {
                    onExternalUrl(url, action)
                }
                true
            }
            UrlPolicy.UrlAction.BLOCK -> true
        }
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
        val url = request?.url?.toString() ?: return null
        val method = request.method
        if (!UrlPolicy.isCacheableSiteRequest(url, method)) {
            return null
        }

        val online = isOnlineProvider()
        if (online) {
            val fresh = cacheManager.fetchAndCache(url, request.requestHeaders ?: emptyMap())
            if (fresh != null) {
                if (request.isForMainFrame) {
                    lastNavigationUsedOfflineCache = false
                    onOfflineCacheServed(false)
                }
                return toWebResourceResponse(fresh)
            }
        }

        // Offline or transient network failure: fall back to cached mirror if available
        val cached = cacheManager.getCached(url)
        if (cached != null) {
            if (request.isForMainFrame) {
                lastNavigationUsedOfflineCache = true
                onOfflineCacheServed(true)
            }
            return toWebResourceResponse(cached)
        }

        return null
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        currentLoadFailed = false
        onPageStartedCallback()
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        if (currentLoadFailed) return
        if (view != null && UrlPolicy.classifyUrl(url) == UrlPolicy.UrlAction.LOAD_IN_WEBVIEW) {
            // Preserve Blob URLs briefly so DownloadListener can read JSON backup content
            // before storage.js calls URL.revokeObjectURL(url).
            view.evaluateJavascript(
                """
                (function() {
                  if (window.__prepHubBlobHooked) return;
                  window.__prepHubBlobHooked = true;
                  var origRevoke = URL.revokeObjectURL.bind(URL);
                  URL.revokeObjectURL = function(u) {
                    setTimeout(function() { origRevoke(u); }, 5000);
                  };
                })();
                """.trimIndent(),
                null
            )
        }
        onPageFinishedCallback(lastNavigationUsedOfflineCache)
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?
    ) {
        super.onReceivedError(view, request, error)
        if (request?.isForMainFrame == true) {
            currentLoadFailed = true
            val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                ?: "Unable to connect to the study hub."
            onMainFrameError(desc, false)
        }
    }

    override fun onReceivedHttpError(
        view: WebView?,
        request: WebResourceRequest?,
        errorResponse: WebResourceResponse?
    ) {
        super.onReceivedHttpError(view, request, errorResponse)
        if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 500) {
            currentLoadFailed = true
            onMainFrameError("Server returned HTTP ${errorResponse?.statusCode}.", false)
        }
    }

    override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?
    ) {
        // Never ignore TLS/SSL validation failures.
        handler?.cancel()
        currentLoadFailed = true
        onMainFrameError("Secure HTTPS connection verification failed.", true)
    }

    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
        onRendererGone()
        return true
    }

    private fun toWebResourceResponse(resource: OfflineCacheManager.CachedResource): WebResourceResponse {
        return WebResourceResponse(
            resource.mimeType,
            resource.encoding,
            200,
            "OK",
            mapOf("Cache-Control" to "no-cache"),
            ByteArrayInputStream(resource.bytes)
        )
    }
}
