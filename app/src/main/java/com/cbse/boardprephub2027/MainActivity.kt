package com.cbse.boardprephub2027

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import com.cbse.boardprephub2027.databinding.ActivityMainBinding
import com.cbse.boardprephub2027.offline.NetworkMonitor
import com.cbse.boardprephub2027.offline.OfflineCacheManager
import com.cbse.boardprephub2027.web.BackupDownloadBridge
import com.cbse.boardprephub2027.web.PrepHubWebChromeClient
import com.cbse.boardprephub2027.web.PrepHubWebViewClient
import com.cbse.boardprephub2027.web.UrlPolicy
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var cacheManager: OfflineCacheManager
    private lateinit var networkMonitor: NetworkMonitor

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingBackupJson: String? = null
    private var initialSplashHeld = true
    private var hasCompletedInitialLoad = false
    private var isShowingErrorOverlay = false
    private var lastBackPressTimeMs = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val releaseSplashRunnable = Runnable { initialSplashHeld = false }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val callback = filePathCallback
        filePathCallback = null
        if (callback != null) {
            if (uri != null) {
                callback.onReceiveValue(arrayOf(uri))
            } else {
                callback.onReceiveValue(null)
            }
        }
    }

    private val createBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val json = pendingBackupJson
        pendingBackupJson = null
        if (uri == null || json.isNullOrBlank()) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(StandardCharsets.UTF_8))
            }
            Toast.makeText(
                this,
                getString(R.string.download_saved, uri.lastPathSegment ?: "backup.json"),
                Toast.LENGTH_LONG
            ).show()
        } catch (e: IOException) {
            Toast.makeText(
                this,
                getString(R.string.download_failed, e.localizedMessage ?: "write error"),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        splashScreen.setKeepOnScreenCondition { initialSplashHeld }
        mainHandler.postDelayed(releaseSplashRunnable, MAX_SPLASH_HOLD_MS)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemWindowInsets()
        updateSystemBarsAppearance(isDarkThemeActive())

        cacheManager = OfflineCacheManager(this)
        networkMonitor = NetworkMonitor(this) { isOnline ->
            handleConnectivityChange(isOnline)
        }

        configureWebView()
        setupOverlayActions()
        setupBackNavigation()

        if (savedInstanceState != null) {
            val restored = binding.webView.restoreState(savedInstanceState)
            if (restored != null) {
                hasCompletedInitialLoad = true
                initialSplashHeld = false
                binding.loadingOverlay.visibility = View.GONE
            } else {
                loadInitialSite()
            }
        } else {
            loadInitialSite()
        }
    }

    override fun onStart() {
        super.onStart()
        networkMonitor.register()
        updateConnectionStatusLabel(networkMonitor.isOnline())
    }

    override fun onResume() {
        super.onResume()
        binding.webView.onResume()
        binding.webView.resumeTimers()
    }

    override fun onPause() {
        binding.webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onStop() {
        networkMonitor.unregister()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        binding.webView.saveState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateSystemBarsAppearance(isDarkThemeActive(newConfig))
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(releaseSplashRunnable)
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        binding.webView.apply {
            stopLoading()
            removeJavascriptInterface(BackupDownloadBridge.BRIDGE_NAME)
            webChromeClient = null
            destroy()
        }
        super.onDestroy()
    }

    private fun applySystemWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(
                left = insets.left,
                top = insets.top,
                right = insets.right,
                bottom = insets.bottom
            )
            windowInsets
        }
    }

    private fun isDarkThemeActive(config: Configuration = resources.configuration): Boolean {
        return (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    private fun updateSystemBarsAppearance(darkMode: Boolean) {
        val controller = WindowInsetsControllerCompat(window, binding.rootContainer)
        controller.isAppearanceLightStatusBars = !darkMode
        controller.isAppearanceLightNavigationBars = !darkMode
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val webView = binding.webView
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            cacheMode = if (networkMonitor.isOnline()) {
                WebSettings.LOAD_DEFAULT
            } else {
                WebSettings.LOAD_CACHE_ELSE_NETWORK
            }
        }

        webView.addJavascriptInterface(
            BackupDownloadBridge(
                webViewProvider = { binding.webView },
                onBackupReceived = { filename, json -> saveBackupToDownloads(filename, json) }
            ),
            BackupDownloadBridge.BRIDGE_NAME
        )

        webView.webViewClient = PrepHubWebViewClient(
            cacheManager = cacheManager,
            isOnlineProvider = { networkMonitor.isOnline() },
            onExternalUrl = { url, action -> openExternalUrl(url, action) },
            onPageStartedCallback = {
                isShowingErrorOverlay = false
                binding.offlineOverlay.visibility = View.GONE
                binding.topProgressBar.visibility = View.VISIBLE
            },
            onPageFinishedCallback = { servedFromOfflineCache ->
                hasCompletedInitialLoad = true
                initialSplashHeld = false
                binding.loadingOverlay.visibility = View.GONE
                binding.topProgressBar.visibility = View.GONE
                binding.offlineBanner.visibility = if (servedFromOfflineCache) View.VISIBLE else View.GONE
                syncSystemBarsWithWebTheme()
            },
            onMainFrameError = { description, isSslError ->
                initialSplashHeld = false
                binding.loadingOverlay.visibility = View.GONE
                binding.topProgressBar.visibility = View.GONE
                if (!hasCompletedInitialLoad || !cacheManager.hasCachedHomePage(UrlPolicy.HOME_URL)) {
                    showOfflineOverlay(description, isSslError)
                } else if (!networkMonitor.isOnline()) {
                    binding.offlineBanner.visibility = View.VISIBLE
                } else {
                    showOfflineOverlay(description, isSslError)
                }
            },
            onOfflineCacheServed = { cached ->
                mainHandler.post {
                    binding.offlineBanner.visibility = if (cached) View.VISIBLE else View.GONE
                }
            },
            onRendererGone = {
                Toast.makeText(this, "Reloading study session…", Toast.LENGTH_SHORT).show()
                loadInitialSite()
            }
        )

        webView.webChromeClient = PrepHubWebChromeClient(
            onProgressUpdate = { progress ->
                binding.topProgressBar.progress = progress
                if (progress >= 85) {
                    initialSplashHeld = false
                    binding.loadingOverlay.visibility = View.GONE
                }
                if (progress >= 100) {
                    binding.topProgressBar.visibility = View.GONE
                }
            },
            onOpenFileChooser = { callback, acceptTypes ->
                launchImportFileChooser(callback, acceptTypes)
            },
            onNewWindowUrl = { url ->
                when (val action = UrlPolicy.classifyUrl(url)) {
                    UrlPolicy.UrlAction.LOAD_IN_WEBVIEW -> binding.webView.loadUrl(url)
                    UrlPolicy.UrlAction.OPEN_EXTERNAL_BROWSER,
                    UrlPolicy.UrlAction.OPEN_EXTERNAL_APP -> openExternalUrl(url, action)
                    UrlPolicy.UrlAction.BLOCK -> Unit
                }
            }
        )

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        }
    }

    private fun setupOverlayActions() {
        binding.retryButton.setOnClickListener {
            retryLoad()
        }
        binding.offlineBannerRetry.setOnClickListener {
            retryLoad()
        }
        binding.openBrowserButton.setOnClickListener {
            openExternalUrl(UrlPolicy.HOME_URL, UrlPolicy.UrlAction.OPEN_EXTERNAL_BROWSER)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isShowingErrorOverlay) {
                    finish()
                    return
                }
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                    return
                }
                // Check website SPA state: confirm before exiting an active timed mock,
                // return to dashboard if on another study tab, or double-back to exit.
                binding.webView.evaluateJavascript(
                    """
                    (function() {
                      var mockActive = (typeof mockInProgress !== 'undefined' && mockInProgress === true);
                      var activeTab = (typeof appState !== 'undefined' && appState.activeTab) ? appState.activeTab : 'dashboard';
                      return JSON.stringify({ mockActive: mockActive, activeTab: activeTab });
                    })();
                    """.trimIndent()
                ) { rawResult ->
                    val state = parseWebNavigationState(rawResult)
                    when {
                        state.mockActive -> showMockExitConfirmation()
                        state.activeTab != "dashboard" -> {
                            binding.webView.evaluateJavascript(
                                "if (typeof switchTab === 'function') { switchTab('dashboard'); }",
                                null
                            )
                        }
                        else -> handleDoubleBackExit()
                    }
                }
            }
        })
    }

    private data class WebNavState(val mockActive: Boolean, val activeTab: String)

    private fun parseWebNavigationState(rawResult: String?): WebNavState {
        return try {
            val unquoted = rawResult?.trim().orEmpty()
            val jsonText = if (unquoted.startsWith("\"") && unquoted.endsWith("\"")) {
                JSONObject("{\"v\":$unquoted}").getString("v")
            } else {
                unquoted
            }
            val obj = JSONObject(jsonText)
            WebNavState(
                mockActive = obj.optBoolean("mockActive", false),
                activeTab = obj.optString("activeTab", "dashboard")
            )
        } catch (_: Exception) {
            WebNavState(mockActive = false, activeTab = "dashboard")
        }
    }

    private fun showMockExitConfirmation() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.mock_exit_title)
            .setMessage(R.string.mock_exit_message)
            .setNegativeButton(R.string.action_stay, null)
            .setPositiveButton(R.string.action_exit) { _, _ -> finish() }
            .show()
    }

    private fun handleDoubleBackExit() {
        val now = System.currentTimeMillis()
        if (now - lastBackPressTimeMs <= BACK_EXIT_WINDOW_MS) {
            finish()
        } else {
            lastBackPressTimeMs = now
            Toast.makeText(this, R.string.back_press_again, Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadInitialSite() {
        val online = networkMonitor.isOnline()
        binding.webView.settings.cacheMode = if (online) {
            WebSettings.LOAD_DEFAULT
        } else {
            WebSettings.LOAD_CACHE_ELSE_NETWORK
        }

        if (!online && !cacheManager.hasCachedHomePage(UrlPolicy.HOME_URL)) {
            initialSplashHeld = false
            binding.loadingOverlay.visibility = View.GONE
            showOfflineOverlay(getString(R.string.offline_message_uncached), isSslError = false)
            return
        }

        isShowingErrorOverlay = false
        binding.offlineOverlay.visibility = View.GONE
        binding.loadingOverlay.visibility = View.VISIBLE
        binding.webView.loadUrl(UrlPolicy.HOME_URL)
    }

    private fun retryLoad() {
        val online = networkMonitor.isOnline()
        binding.webView.settings.cacheMode = if (online) {
            WebSettings.LOAD_DEFAULT
        } else {
            WebSettings.LOAD_CACHE_ELSE_NETWORK
        }

        if (!online && !cacheManager.hasCachedHomePage(UrlPolicy.HOME_URL)) {
            updateConnectionStatusLabel(false)
            Toast.makeText(this, R.string.offline_title, Toast.LENGTH_SHORT).show()
            return
        }

        isShowingErrorOverlay = false
        binding.offlineOverlay.visibility = View.GONE
        binding.loadingOverlay.visibility = View.VISIBLE
        if (binding.webView.url.isNullOrBlank()) {
            binding.webView.loadUrl(UrlPolicy.HOME_URL)
        } else {
            binding.webView.reload()
        }
    }

    private fun handleConnectivityChange(isOnline: Boolean) {
        updateConnectionStatusLabel(isOnline)
        binding.webView.settings.cacheMode = if (isOnline) {
            WebSettings.LOAD_DEFAULT
        } else {
            WebSettings.LOAD_CACHE_ELSE_NETWORK
        }

        if (isOnline && isShowingErrorOverlay) {
            retryLoad()
        } else if (isOnline && binding.offlineBanner.visibility == View.VISIBLE) {
            binding.offlineBanner.visibility = View.GONE
        } else if (!isOnline && hasCompletedInitialLoad) {
            binding.offlineBanner.visibility = View.VISIBLE
        }
    }

    private fun showOfflineOverlay(reason: String, isSslError: Boolean) {
        isShowingErrorOverlay = true
        binding.offlineOverlay.visibility = View.VISIBLE
        val online = networkMonitor.isOnline()
        binding.offlineTitle.setText(
            if (isSslError) R.string.offline_message_error else R.string.offline_title
        )
        binding.offlineMessage.text = when {
            isSslError -> reason
            !cacheManager.hasCachedHomePage(UrlPolicy.HOME_URL) -> getString(R.string.offline_message_uncached)
            else -> getString(R.string.offline_message_error)
        }
        updateConnectionStatusLabel(online)
    }

    private fun updateConnectionStatusLabel(isOnline: Boolean) {
        binding.connectionStatusText.text = if (isOnline) {
            "Internet connection detected. Tap Retry if the page does not load automatically."
        } else {
            "No internet connection detected. Waiting to reconnect automatically…"
        }
    }

    private fun syncSystemBarsWithWebTheme() {
        binding.webView.evaluateJavascript(
            "document.documentElement.classList.contains('dark')"
        ) { result ->
            val webDark = result?.trim() == "true"
            val dark = webDark || isDarkThemeActive()
            updateSystemBarsAppearance(dark)
        }
    }

    private fun launchImportFileChooser(
        callback: ValueCallback<Array<Uri>>,
        acceptTypes: Array<String>
    ): Boolean {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = callback
        return try {
            val mimeFilter = if (acceptTypes.any { it.contains("json", ignoreCase = true) }) {
                arrayOf("application/json", "text/plain", "*/*")
            } else {
                arrayOf("*/*")
            }
            fileChooserLauncher.launch(mimeFilter)
            true
        } catch (_: ActivityNotFoundException) {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            Toast.makeText(this, R.string.file_upload_error, Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun handleDownload(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String
    ) {
        if (url.startsWith("blob:", ignoreCase = true)) {
            val safeName = UrlPolicy.sanitizeBackupFilename(
                URLUtil.guessFileName(url, contentDisposition, mimeType)
            )
            val escapedUrl = JSONObject.quote(url)
            val escapedName = JSONObject.quote(safeName)
            binding.webView.evaluateJavascript(
                """
                (function() {
                  fetch($escapedUrl)
                    .then(function(r) { return r.text(); })
                    .then(function(txt) {
                      if (window.${BackupDownloadBridge.BRIDGE_NAME}) {
                        window.${BackupDownloadBridge.BRIDGE_NAME}.saveBackupJson($escapedName, txt);
                      }
                    })
                    .catch(function() {});
                })();
                """.trimIndent(),
                null
            )
            return
        }

        if (UrlPolicy.classifyUrl(url) == UrlPolicy.UrlAction.BLOCK) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val request = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mimeType)
                    addRequestHeader("User-Agent", userAgent)
                    setTitle(filename)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
                }
                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this, getString(R.string.download_saved, filename), Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                openExternalUrl(url, UrlPolicy.UrlAction.OPEN_EXTERNAL_BROWSER)
            }
        } else {
            openExternalUrl(url, UrlPolicy.UrlAction.OPEN_EXTERNAL_BROWSER)
        }
    }

    private fun saveBackupToDownloads(filename: String, jsonContent: String) {
        val safeName = UrlPolicy.sanitizeBackupFilename(filename)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("MediaStore insert returned null")
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(jsonContent.toByteArray(StandardCharsets.UTF_8))
                } ?: throw IOException("Could not open download stream")
                Toast.makeText(this, getString(R.string.download_saved, safeName), Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    getString(R.string.download_failed, e.localizedMessage ?: "error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            pendingBackupJson = jsonContent
            createBackupLauncher.launch(safeName)
        }
    }

    private fun openExternalUrl(url: String, action: UrlPolicy.UrlAction) {
        if (action == UrlPolicy.UrlAction.BLOCK) return
        val uri = Uri.parse(url)
        try {
            if (action == UrlPolicy.UrlAction.OPEN_EXTERNAL_BROWSER &&
                (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true))
            ) {
                CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .build()
                    .launchUrl(this, uri)
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.external_link_error, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val MAX_SPLASH_HOLD_MS = 1600L
        private const val BACK_EXIT_WINDOW_MS = 2000L
    }
}
