package app.aemu.core

import java.net.URI

/** URL vetting shared by the downloader, the browser opener and the market sources. */
object SafeUrls {
    /** [value] when it is an http(s) URL without user info, else null. */
    fun valid(value: String): String? = runCatching {
        val s = value.trim()
        require(s.length in 1..8192)
        val uri = URI(s)
        require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true))
        require(!uri.host.isNullOrBlank() && uri.rawUserInfo == null)
        s
    }.getOrNull()
}
