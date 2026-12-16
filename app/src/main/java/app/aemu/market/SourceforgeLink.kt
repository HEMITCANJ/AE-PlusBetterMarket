package app.aemu.market

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * A sourceforge.net link as the market reads it: which project, which folder inside it, which file.
 *
 * The in-app browser hands every sourceforge link to the market instead of following it, so one tap on a ROM page
 * opens the market's own card rather than the sourceforge website.
 */
data class SfLink(
    val slug: String,
    /** Folder inside the project, without leading or trailing slash; empty for the project root. */
    val folder: String,
    /** The file the link points at, or null when the link is a folder or the project itself. */
    val fileName: String?,
    /** Where the file is downloaded from, or null when the link is not a file. */
    val downloadUrl: String?,
    /** The link as it was tapped. */
    val url: String,
)

/** Reads sourceforge.net links. Pure, testable. */
object SourceforgeLinkParser {
    /** True for sourceforge.net itself and for its download mirrors (`downloads.`, `*.dl.sourceforge.net`). */
    fun isSourceforge(url: String): Boolean {
        val host = host(url) ?: return false
        return host == "sourceforge.net" || host.endsWith(".sourceforge.net")
    }

    /** The project, folder and file of [url], or null when it is not a sourceforge project link. */
    fun parse(url: String): SfLink? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host != "sourceforge.net" && !host.endsWith(".sourceforge.net")) return null
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }.map { decode(it) }
        // /projects/<slug>/files/<path…>[/download]
        val projects = segments.indexOf("projects")
        if (projects >= 0 && segments.size > projects + 1) {
            val rest = segments.drop(projects + 2)
            return link(segments[projects + 1], if (rest.firstOrNull() == "files") rest.drop(1) else rest, url,
                direct = false)
        }
        // /project/<slug>/<path…>: a download mirror hands the file out directly
        val project = segments.indexOf("project")
        if (project >= 0 && segments.size > project + 1) {
            return link(segments[project + 1], segments.drop(project + 2), url, direct = true)
        }
        return null
    }

    private fun link(slug: String, rest: List<String>, url: String, direct: Boolean): SfLink? {
        if (slug.isEmpty()) return null
        // "…/<file>/download" is the download link of a file; the file itself is the segment before it
        val isDownload = rest.lastOrNull()?.equals("download", true) == true
        val parts = if (isDownload) rest.dropLast(1) else rest
        val last = parts.lastOrNull()
        val file = when {
            last == null -> null
            isDownload -> last
            hasExtension(last) -> last
            else -> null
        }
        val folder = (if (file == null) parts else parts.dropLast(1)).joinToString("/")
        val download = when {
            file == null -> null
            isDownload || direct -> url
            else -> downloadUrlOf(url)
        }
        return SfLink(slug = slug, folder = folder, fileName = file, downloadUrl = download, url = url)
    }

    /** The `/download` form of a file page: what the market hands to the downloader. */
    private fun downloadUrlOf(url: String): String {
        val base = url.substringBefore('#').substringBefore('?')
        return if (base.endsWith("/")) base + "download" else "$base/download"
    }

    /** `Bliss-v20.2-obiwan.zip` has an extension, `Xylobium` and `v20.2` do not. */
    private fun hasExtension(segment: String): Boolean {
        val dot = segment.lastIndexOf('.')
        if (dot < 1 || dot == segment.length - 1) return false
        val ext = segment.substring(dot + 1)
        return ext.length in 1..8 && ext.all { it.isLetterOrDigit() } && ext.any { it.isLetter() }
    }

    private fun host(url: String): String? =
        runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT) }.getOrNull()

    private fun decode(segment: String): String =
        runCatching { URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrDefault(segment)

    /** One folder segment for a sourceforge URL. */
    fun encodeSegment(segment: String): String =
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
}
