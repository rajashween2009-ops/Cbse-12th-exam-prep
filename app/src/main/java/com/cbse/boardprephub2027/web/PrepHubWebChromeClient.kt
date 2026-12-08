package com.cbse.boardprephub2027.web

import android.net.Uri
import android.os.Message
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView

/**
 * Handles WebView loading progress, HTML file input selection (JSON backup import),
 * and target="_blank" window requests safely.
 */
class PrepHubWebChromeClient(
    private val onProgressUpdate: (Int) -> Unit,
    private val onOpenFileChooser: (
        callback: ValueCallback<Array<Uri>>,
        acceptTypes: Array<String>
    ) -> Boolean,
    private val onNewWindowUrl: (String) -> Unit
) : WebChromeClient() {

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        onProgressUpdate(newProgress)
    }

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?
    ): Boolean {
        if (filePathCallback == null) return false
        val acceptTypes = fileChooserParams?.acceptTypes
            ?.filter { it.isNotBlank() }
            ?.toTypedArray()
            ?: arrayOf("application/json", "*/*")
        return onOpenFileChooser(filePathCallback, acceptTypes)
    }

    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?
    ): Boolean {
        val hitTest = view?.hitTestResult
        val extraUrl = hitTest?.extra
        if (!extraUrl.isNullOrBlank()) {
            onNewWindowUrl(extraUrl)
            return false
        }
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val context = view?.context ?: return false
        val tempWebView = WebView(context)
        tempWebView.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(
                subView: WebView?,
                request: android.webkit.WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString()
                if (!url.isNullOrBlank()) {
                    onNewWindowUrl(url)
                }
                subView?.destroy()
                return true
            }
        }
        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
    }
}
