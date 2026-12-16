package app.aemu.market

import org.json.JSONObject

/** A SourceForge project as the directory search lists it. */
data class SfProject(val name: String, val slug: String, val subtitle: String, val description: String,
    val downloadsWeek: Long?, val updatedMillis: Long?)

/** Parses sourceforge.net pages. Pure, testable. */
object SourceforgeParser {
    /** The `/directory/?q=…` results: one project card per `<li class="project-oss">`. */
    fun parseSearch(html: String): List<SfProject> {
        val projects = mutableListOf<SfProject>()
        val blockPattern = Regex("""<li[^>]*class="[^"]*project-oss[^"]*"[^>]*>(.*?)</li>""", RegexOption.DOT_MATCHES_ALL)
        for (block in blockPattern.findAll(html)) {
            val b = block.groupValues[1]
            val name = Regex("""class="result-heading-title">\s*<h3>(.*?)</h3>""", RegexOption.DOT_MATCHES_ALL)
                .find(b)?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim() ?: continue
            val slug = Regex("""href="/projects/([^/"]+)/"""").find(b)?.groupValues?.get(1) ?: continue
            val subtitle = Regex("""class="subtitle">\s*(.*?)\s*</p>""", RegexOption.DOT_MATCHES_ALL)
                .find(b)?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim().orEmpty()
            val description = Regex("""class="description">\s*(.*?)\s*</div>""", RegexOption.DOT_MATCHES_ALL)
                .find(b)?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            val text = b.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ")
            val downloads = Regex("""Downloads:\s*([\d,]+)\s*This Week""").find(text)
                ?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()
            val updated = parseDateMillis(Regex("""Last Update:\s*(\d{4}-\d{2}-\d{2})""").find(text)
                ?.groupValues?.get(1) ?: "")
            projects += SfProject(name, slug, subtitle, description, downloads, updated)
        }
        return projects
    }

    /** A `/files/` page: the `net.sf.files` table (name, type, downloads, download_url) plus size/date cells. */
    fun parseFiles(html: String): List<MarketFile> {
        val json = extractJson(html, "net.sf.files = ") ?: return emptyList()
        // the visible table is where sizes and dates live
        val extras = mutableMapOf<String, Pair<Long?, Long?>>()
        for (row in Regex("""<tr[^>]*>(.*?)</tr>""", RegexOption.DOT_MATCHES_ALL).findAll(html)) {
            val cells = Regex("""<td[^>]*>(.*?)</td>""", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1])
                .map { it.groupValues[1].replace(Regex("<[^>]+>"), " ").trim() }.toList()
            val name = cells.firstOrNull()?.let {
                Regex("""<a\s+href="[^"]*"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
                    .find(row.groupValues[1])?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim()
            } ?: continue
            var size: Long? = null
            var date: Long? = null
            for (cell in cells.drop(1)) {
                if (date == null) date = parseDateMillis(cell)
                if (size == null) size = parseSizeBytes(cell)
            }
            if (size != null || date != null) extras[name.removeSuffix("/")] = size to date
        }
        val files = mutableListOf<MarketFile>()
        for (key in json.keys()) {
            val o = json.optJSONObject(key) ?: continue
            val name = o.optString("name").ifEmpty { key }
            val url = o.optString("download_url")
            if (name.isEmpty() || url.isEmpty()) continue
            val (size, date) = extras[name.removeSuffix("/")] ?: (null to null)
            files += MarketFile(name = name, sizeBytes = size, dateMillis = date, url = url,
                downloads = o.optLong("downloads", -1).takeIf { it >= 0 })
        }
        return files
    }

    /** The first balanced `{…}` object after [marker] in [html]. */
    private fun extractJson(html: String, marker: String): JSONObject? {
        val start = html.indexOf(marker)
        if (start < 0) return null
        var i = html.indexOf('{', start + marker.length)
        if (i < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        val out = StringBuilder()
        while (i < html.length) {
            val c = html[i]
            out.append(c)
            when {
                escaped -> escaped = false
                c == '\\' && inString -> escaped = true
                c == '"' -> inString = !inString
                !inString && c == '{' -> depth++
                !inString && c == '}' -> { depth--; if (depth == 0) break }
            }
            i++
        }
        return runCatching { JSONObject(out.toString()) }.getOrNull()
    }
}

/**
 * sourceforge.net: ROM projects found through the live directory search. Pages are fetched direct and fall back
 * to the gh-proxy mirrors; downloads get the acceleration the user picked in the market settings.
 */
object SourceforgeSource : MarketSource {
    override val id = "sourceforge"
    override val label = "SourceForge.net"
    private const val SEARCH = "https://sourceforge.net/directory/?q=android%20rom"

    override suspend fun fetchIndex(): List<MarketRom> {
        val html = MarketHttp.textFallback(SfProxy.fallbacks(SEARCH), 2 * 1024 * 1024)
        return SourceforgeParser.parseSearch(html).map { p ->
            MarketRom(
                id = "$id:${p.slug}",
                name = p.name,
                vendor = "SourceForge",
                device = "",
                version = "",
                androidVersion = "",
                sizeBytes = null,
                tags = listOf("SourceForge"),
                description = listOf(p.subtitle, p.description).filter { it.isNotEmpty() }
                    .joinToString(" — ").take(400),
                infoUrl = "https://sourceforge.net/projects/${p.slug}/",
                downloadUrl = null,
                sourceId = id,
                sourceLabel = label,
                dateMillis = p.updatedMillis,
                downloads = p.downloadsWeek,
                detailKey = p.slug,
            )
        }
    }

    /** The project's file tree: every entry is downloadable (folders download as an archive). */
    suspend fun detail(slug: String, path: String = ""): List<MarketFile> {
        if (slug.isEmpty()) return emptyList()
        val folder = path.split('/').filter { it.isNotEmpty() }
            .joinToString("/") { SourceforgeLinkParser.encodeSegment(it) }
        val url = "https://sourceforge.net/projects/$slug/files/" + if (folder.isEmpty()) "" else "$folder/"
        val html = MarketHttp.textFallback(SfProxy.fallbacks(url), 2 * 1024 * 1024)
        return SourceforgeParser.parseFiles(html)
    }

    /**
     * The card of a sourceforge link the in-app browser intercepted: the file itself when the link is a download,
     * otherwise the folder it points at (its files are listed when the detail sheet opens).
     */
    fun romOf(link: SfLink): MarketRom {
        val folderName = link.folder.substringAfterLast('/')
        val name = link.fileName ?: folderName.ifEmpty { link.slug }
        return MarketRom(
            id = "$id:${link.slug}:${link.folder}:${link.fileName.orEmpty()}",
            name = name,
            vendor = link.slug,
            device = listOf(link.slug, link.folder).filter { it.isNotEmpty() }.joinToString(" / "),
            version = "",
            androidVersion = "",
            sizeBytes = null,
            tags = listOf("SourceForge", link.slug),
            description = link.url,
            infoUrl = link.url,
            downloadUrl = link.downloadUrl,
            sourceId = id,
            sourceLabel = label,
            detailKey = link.slug,
            detailPath = link.folder,
        )
    }
}
