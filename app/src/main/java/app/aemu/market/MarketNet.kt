package app.aemu.market

import app.aemu.R
import app.aemu.core.AppLog
import app.aemu.core.SafeUrls
import app.aemu.core.localizedError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

/** HTTP fetching for the market sources: bounded body size, manual redirects, no HTTPS downgrade. */
object MarketHttp {
    private const val MAX_REDIRECTS = 6

    /** GET [url] and return the body as text, at most [maxBytes] of it. */
    suspend fun text(url: String, maxBytes: Int = 2 * 1024 * 1024, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            try { fetch(url, maxBytes, headers) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) {
                AppLog.e("MarketHttp", "GET $url failed", e)
                throw e
            }
        }

    private suspend fun fetch(url: String, maxBytes: Int, headers: Map<String, String>): String {
        var target = SafeUrls.valid(url) ?: localizedError("Invalid URL", R.string.market_err_invalid_url)
        repeat(MAX_REDIRECTS) { hop ->
            coroutineContext.ensureActive()
            val connection = URL(target).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 12_000
                connection.readTimeout = 20_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept", "application/json, text/html;q=0.9, */*;q=0.8")
                connection.setRequestProperty("Accept-Encoding", "gzip")
                connection.setRequestProperty("User-Agent", "AEmulator-PlusMarket/1.0")
                headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
                val code = connection.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    if (hop >= MAX_REDIRECTS - 1) localizedError("Too many redirects", R.string.market_err_too_many_redirects)
                    val location = connection.getHeaderField("Location")
                        ?: localizedError("Redirect without location", R.string.market_err_redirect_without_location)
                    val next = SafeUrls.valid(URL(URL(target), location).toExternalForm())
                        ?: localizedError("Unsafe redirect", R.string.market_err_unsafe_redirect)
                    if (target.startsWith("https:", true) && !next.startsWith("https:", true))
                        localizedError("HTTPS downgrade rejected", R.string.market_err_https_downgrade)
                    target = next
                } else {
                    require(code == 200) { "HTTP $code" }
                    if (connection.contentLengthLong > maxBytes) localizedError("Response too large", R.string.market_err_too_large)
                    val bytes = ByteArrayOutputStream()
                    // a gzipped body has no usable Content-Length, so the cap is enforced on what is decoded
                    val raw = connection.inputStream
                    val input = if (connection.contentEncoding.equals("gzip", true))
                        java.util.zip.GZIPInputStream(raw, 16 * 1024) else raw
                    input.use {
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = it.read(buffer)
                            if (n < 0) break
                            if (bytes.size() + n > maxBytes) localizedError("Response too large", R.string.market_err_too_large)
                            bytes.write(buffer, 0, n)
                        }
                    }
                    return bytes.toString("UTF-8")
                }
            } finally { connection.disconnect() }
        }
        localizedError("Too many redirects", R.string.market_err_too_many_redirects)
    }

    /**
     * [text] for the first URL of [urls] that answers. Every URL is asked at once and the first answer wins, so a
     * mirror that is slow or dead costs no more than the fastest one does; the losers are cancelled.
     */
    suspend fun textFallback(urls: List<String>, maxBytes: Int = 2 * 1024 * 1024): String {
        val distinct = urls.distinct()
        if (distinct.size == 1) return text(distinct.first(), maxBytes)
        return coroutineScope {
            val pending = distinct.map { url ->
                async {
                    try { Result.success(text(url, maxBytes)) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { Result.failure(e) }
                }
            }.toMutableList()
            var last: Exception? = null
            while (pending.isNotEmpty()) {
                val (deferred, outcome) = select { pending.forEach { d -> d.onAwait { d to it } } }
                pending.remove(deferred)
                val value = outcome.getOrNull()
                if (value != null) {
                    pending.forEach { it.cancel() }
                    return@coroutineScope value
                }
                last = outcome.exceptionOrNull() as? Exception
                    ?: IllegalStateException(outcome.exceptionOrNull()?.message ?: "Fetch failed")
            }
            throw last ?: IllegalStateException("No URL to fetch")
        }
    }
}

/** `suspendMap` with at most [limit] of [items] in flight at once. */
suspend fun <T, R> mapLimited(items: List<T>, limit: Int, transform: suspend (T) -> R): List<R> {
    val semaphore = Semaphore(limit)
    return coroutineScope {
        items.map { item ->
            async { semaphore.withPermit { transform(item) } }
        }.awaitAll()
    }
}

/** Sizes as mirror listings and file tables spell them: "460.3 MB", "1.2G", "1234567". */
fun parseSizeBytes(text: String): Long? {
    val s = text.trim()
    if (s.isEmpty() || s == "-") return null
    val plain = s.replace(",", "").toLongOrNull()
    if (plain != null) return plain
    val match = Regex("""^([\d.]+)\s*([KMGT]?)(?:i?B)?$""", RegexOption.IGNORE_CASE).find(s) ?: return null
    val value = match.groupValues[1].toDoubleOrNull() ?: return null
    val unit = match.groupValues[2].uppercase(Locale.ROOT)
    val factor = when (unit) {
        "K" -> 1024L; "M" -> 1024L * 1024; "G" -> 1024L * 1024 * 1024; "T" -> 1024L * 1024 * 1024 * 1024
        else -> 1L
    }
    return (value * factor).toLong()
}

/**
 * The date formats seen in the wild: "09 Dec 2026 23:00:01 +0000" (fancyindex), "09-Dec-2026 23:00" (nginx),
 * "2024-11-22 11:27:52.520559" (customrombay index), "2026-11-11" (sourceforge).
 */
fun parseDateMillis(text: String): Long? {
    // the fractional seconds of machine-readable stamps are dropped: SimpleDateFormat has no use for them
    val s = text.trim().replace(Regex("""(\d{2}:\d{2}:\d{2})\.\d+"""), "$1")
    if (s.isEmpty()) return null
    for (pattern in listOf("dd MMM yyyy HH:mm:ss Z", "dd-MMM-yyyy HH:mm", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd")) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(s)
        }.getOrNull()
        if (parsed != null) return parsed.time
    }
    return null
}

/** "2026-12-08" style stamps are what the file tables carry; used for the newest/oldest sort. */
fun dateFromMillis(millis: Long?): String = millis?.let {
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it))
} ?: ""
