package com.cbse.boardprephub2027.offline

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

/**
 * Transparent local disk cache for verified HTTPS GET resources served from the study hub origin.
 * Allows previously visited pages, styles, scripts, and study data to render when offline.
 */
class OfflineCacheManager(cacheRootDir: File) {

    constructor(context: Context) : this(File(context.cacheDir, "web_mirror"))

    private val mirrorDir: File = cacheRootDir.apply { mkdirs() }

    data class CachedResource(
        val bytes: ByteArray,
        val mimeType: String,
        val encoding: String
    )

    fun hasCachedHomePage(homeUrl: String): Boolean {
        val key = cacheKeyForUrl(homeUrl)
        val bodyFile = File(mirrorDir, "$key.bin")
        val metaFile = File(mirrorDir, "$key.meta")
        return bodyFile.exists() && bodyFile.length() > 0 && metaFile.exists()
    }

    fun getCached(rawUrl: String): CachedResource? {
        val key = cacheKeyForUrl(rawUrl)
        val bodyFile = File(mirrorDir, "$key.bin")
        val metaFile = File(mirrorDir, "$key.meta")
        if (!bodyFile.exists() || !metaFile.exists()) return null

        return try {
            val metaLines = metaFile.readLines(StandardCharsets.UTF_8)
            val mimeType = metaLines.getOrNull(0)?.takeIf { it.isNotBlank() } ?: inferMimeType(rawUrl)
            val encoding = metaLines.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "UTF-8"
            val bytes = bodyFile.readBytes()
            if (bytes.isEmpty()) null else CachedResource(bytes, mimeType, encoding)
        } catch (_: IOException) {
            null
        }
    }

    fun fetchAndCache(rawUrl: String, requestHeaders: Map<String, String> = emptyMap()): CachedResource? {
        var connection: HttpsURLConnection? = null
        return try {
            val url = URL(rawUrl)
            connection = (url.openConnection() as? HttpsURLConnection) ?: return null
            connection.instanceFollowRedirects = true
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "GET"

            requestHeaders.forEach { (k, v) ->
                if (k.equals("Accept", ignoreCase = true) || k.equals("User-Agent", ignoreCase = true)) {
                    connection.setRequestProperty(k, v)
                }
            }

            val code = connection.responseCode
            if (code != HttpsURLConnection.HTTP_OK) {
                return null
            }

            val (parsedMime, parsedEncoding) = parseContentTypeHeader(
                header = connection.contentType,
                fallbackMime = inferMimeType(rawUrl)
            )

            val bytes = connection.inputStream.use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                val out = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_CACHED_RESOURCE_BYTES) {
                        return null
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }

            if (bytes.isEmpty()) return null
            saveAtomically(rawUrl, bytes, parsedMime, parsedEncoding)
            CachedResource(bytes, parsedMime, parsedEncoding)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    fun saveAtomically(rawUrl: String, bytes: ByteArray, mimeType: String, encoding: String) {
        val key = cacheKeyForUrl(rawUrl)
        val tmpBody = File(mirrorDir, "$key.bin.tmp")
        val tmpMeta = File(mirrorDir, "$key.meta.tmp")
        val targetBody = File(mirrorDir, "$key.bin")
        val targetMeta = File(mirrorDir, "$key.meta")

        try {
            tmpBody.writeBytes(bytes)
            tmpMeta.writeText("$mimeType\n$encoding\n", StandardCharsets.UTF_8)
            if (targetBody.exists()) targetBody.delete()
            if (targetMeta.exists()) targetMeta.delete()
            tmpBody.renameTo(targetBody)
            tmpMeta.renameTo(targetMeta)
        } catch (_: IOException) {
            tmpBody.delete()
            tmpMeta.delete()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 12_000
        private const val MAX_CACHED_RESOURCE_BYTES = 10 * 1024 * 1024 // 10 MB

        fun normalizeUrlForCache(rawUrl: String): String {
            val withoutFragment = rawUrl.substringBefore('#')
            // Unify root URL with or without trailing slash
            val schemeEnd = withoutFragment.indexOf("://")
            if (schemeEnd >= 0) {
                val pathStart = withoutFragment.indexOf('/', schemeEnd + 3)
                if (pathStart == -1) {
                    return "$withoutFragment/"
                }
            }
            return withoutFragment
        }

        fun cacheKeyForUrl(rawUrl: String): String {
            val normalized = normalizeUrlForCache(rawUrl)
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(normalized.toByteArray(StandardCharsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun parseContentTypeHeader(header: String?, fallbackMime: String = "application/octet-stream"): Pair<String, String> {
            if (header.isNullOrBlank()) return fallbackMime to "UTF-8"
            val parts = header.split(';').map { it.trim() }
            val mime = parts.firstOrNull()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: fallbackMime
            var charset = "UTF-8"
            for (part in parts.drop(1)) {
                if (part.startsWith("charset=", ignoreCase = true)) {
                    charset = part.substringAfter('=').trim().trim('"').ifBlank { "UTF-8" }
                }
            }
            return mime to charset
        }

        fun inferMimeType(rawUrl: String): String {
            val path = rawUrl.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
            return when {
                path.endsWith(".html") || path.endsWith(".htm") || path.endsWith("/") -> "text/html"
                path.endsWith(".css") -> "text/css"
                path.endsWith(".js") || path.endsWith(".mjs") -> "application/javascript"
                path.endsWith(".json") -> "application/json"
                path.endsWith(".svg") -> "image/svg+xml"
                path.endsWith(".png") -> "image/png"
                path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
                path.endsWith(".webp") -> "image/webp"
                path.endsWith(".woff2") -> "font/woff2"
                else -> "text/html"
            }
        }
    }
}
