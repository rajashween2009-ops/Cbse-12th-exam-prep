package com.cbse.boardprephub2027.web

import android.net.Uri
import com.cbse.boardprephub2027.BuildConfig
import java.util.Locale

/**
 * Validates and classifies URLs encountered inside the application WebView.
 */
object UrlPolicy {

    const val HOME_URL: String = BuildConfig.HOME_URL
    const val ALLOWED_HOST: String = BuildConfig.ALLOWED_HOST

    private val BLOCKED_SCHEMES = setOf(
        "javascript",
        "file",
        "content",
        "data",
        "vbscript",
        "about"
    )

    private val SAFE_BACKUP_FILENAME = Regex("^[A-Za-z0-9._-]+$")

    enum class UrlAction {
        LOAD_IN_WEBVIEW,
        OPEN_EXTERNAL_BROWSER,
        OPEN_EXTERNAL_APP,
        BLOCK
    }

    fun classifyUrl(rawUrl: String?): UrlAction {
        if (rawUrl.isNullOrBlank()) return UrlAction.BLOCK
        val trimmed = rawUrl.trim()
        val uri = try {
            Uri.parse(trimmed)
        } catch (_: Exception) {
            return UrlAction.BLOCK
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return UrlAction.BLOCK
        if (scheme in BLOCKED_SCHEMES) return UrlAction.BLOCK

        return when (scheme) {
            "https" -> {
                val host = uri.host?.lowercase(Locale.ROOT) ?: return UrlAction.BLOCK
                if (host == ALLOWED_HOST) {
                    UrlAction.LOAD_IN_WEBVIEW
                } else {
                    UrlAction.OPEN_EXTERNAL_BROWSER
                }
            }
            "http" -> {
                val host = uri.host?.lowercase(Locale.ROOT) ?: return UrlAction.BLOCK
                // Never load cleartext inside WebView; allow external http links only in external browser
                if (host == ALLOWED_HOST) {
                    UrlAction.BLOCK
                } else {
                    UrlAction.OPEN_EXTERNAL_BROWSER
                }
            }
            "mailto", "tel" -> UrlAction.OPEN_EXTERNAL_APP
            else -> UrlAction.BLOCK
        }
    }

    /**
     * Pure JVM-safe variant using string parsing so unit tests can verify without Android Uri stubs.
     */
    fun classifyUrlString(rawUrl: String?): UrlAction {
        if (rawUrl.isNullOrBlank()) return UrlAction.BLOCK
        val trimmed = rawUrl.trim()
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return UrlAction.BLOCK

        val scheme = trimmed.substring(0, colonIdx).lowercase(Locale.ROOT)
        if (scheme in BLOCKED_SCHEMES) return UrlAction.BLOCK

        return when (scheme) {
            "https", "http" -> {
                val afterScheme = trimmed.substring(colonIdx + 1)
                if (!afterScheme.startsWith("//")) return UrlAction.BLOCK
                val hostPort = afterScheme.substring(2)
                    .substringBefore('/')
                    .substringBefore('?')
                    .substringBefore('#')
                val host = hostPort.substringBefore(':').lowercase(Locale.ROOT)
                if (host.isBlank()) return UrlAction.BLOCK
                if (host == ALLOWED_HOST) {
                    if (scheme == "https") UrlAction.LOAD_IN_WEBVIEW else UrlAction.BLOCK
                } else {
                    UrlAction.OPEN_EXTERNAL_BROWSER
                }
            }
            "mailto", "tel" -> UrlAction.OPEN_EXTERNAL_APP
            else -> UrlAction.BLOCK
        }
    }

    fun isCacheableSiteRequest(rawUrl: String?, method: String?): Boolean {
        if (!method.equals("GET", ignoreCase = true)) return false
        return classifyUrlString(rawUrl) == UrlAction.LOAD_IN_WEBVIEW
    }

    fun sanitizeBackupFilename(raw: String?): String {
        val candidate = raw?.trim().orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
        if (candidate.isBlank() || candidate.contains("..")) {
            return "CBSE_2027_PrepHub_Backup.json"
        }
        val clean = if (SAFE_BACKUP_FILENAME.matches(candidate)) {
            candidate
        } else {
            "CBSE_2027_PrepHub_Backup.json"
        }
        return if (clean.endsWith(".json", ignoreCase = true)) clean else "$clean.json"
    }
}
