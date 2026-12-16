package app.aemu.market

/** One row of a mirror's directory listing. */
data class MirrorEntry(val name: String, val sizeBytes: Long?, val dateMillis: Long?, val isDir: Boolean)

/** Parses nginx fancyindex (TUNA) and plain nginx autoindex listings. Pure, testable. */
object MirrorListingParser {
    fun parse(html: String): List<MirrorEntry> {
        val entries = mutableListOf<MirrorEntry>()
        val rowPattern = Regex("""<tr[^>]*>(.*?)</tr>""", RegexOption.DOT_MATCHES_ALL)
        val linkPattern = Regex("""<a\s+href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        for (row in rowPattern.findAll(html)) {
            val cells = Regex("""<td[^>]*>(.*?)</td>""", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1])
                .map { it.groupValues[1] }.toList()
            val link = linkPattern.find(cells.firstOrNull() ?: row.groupValues[1]) ?: continue
            val href = link.groupValues[1]
            if (href == "../" || href.startsWith("?") || href.startsWith("/")) continue
            val shown = link.groupValues[2].replace(Regex("<[^>]+>"), "").trim().removeSuffix("/")
            if (shown.isEmpty()) continue
            // size and date cells are found whole: scanning words would read "09" of a date as a size
            var size: Long? = null
            var date: Long? = null
            for (cell in cells.drop(1)) {
                val text = cell.replace(Regex("<[^>]+>"), " ").trim()
                if (date == null) date = parseDateMillis(text)
                if (size == null) size = parseSizeBytes(text)
            }
            entries += MirrorEntry(name = shown.ifEmpty { href.removeSuffix("/") },
                sizeBytes = size, dateMillis = date, isDir = href.endsWith("/"))
        }
        if (entries.isEmpty()) entries += parsePre(html)
        return entries
    }

    /** Legacy autoindex: `<pre>` with one `href` per line, date and size in fixed columns. */
    private fun parsePre(html: String): List<MirrorEntry> {
        val pre = Regex("""<pre[^>]*>(.*?)</pre>""", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1) ?: return emptyList()
        // the tail must stay on the link's own line: `\s*` would swallow the line break and eat the next entry
        return Regex("""<a\s+href="([^"]+)"[^>]*>(.*?)</a>[ \t]*(.*)""").findAll(pre).mapNotNull { m ->
            val href = m.groupValues[1]
            if (href == "../" || href.startsWith("?")) return@mapNotNull null
            val tail = m.groupValues[3].replace(Regex("<[^>]+>"), " ")
            MirrorEntry(name = m.groupValues[2].trim().removeSuffix("/").ifEmpty { href.removeSuffix("/") },
                sizeBytes = tail.split(Regex("\\s+")).mapNotNull { parseSizeBytes(it) }.firstOrNull(),
                dateMillis = parseDateMillis(tail.trim()),
                isDir = href.endsWith("/"))
        }.toList()
    }
}

/**
 * The LineageOS `lineage-rom/full` mirrors. All mirrors describe the same ROM set, so the market merges them:
 * one card per device codename, downloads offered from every mirror that carries the device.
 */
object LineageMirrorSource : MarketSource {
    override val id = "lineage"
    override val label = "LineageOS mirrors"
    data class Mirror(val host: String, val base: String)

    /**
     * TUNA is the only mirror that still serves `lineage-rom/full/`: the LZU and Tencent Cloud copies answer 404
     * for that path, so a card built from them would offer download links that go nowhere.
     */
    val MIRRORS = listOf(
        Mirror("mirrors.tuna.tsinghua.edu.cn", "https://mirrors.tuna.tsinghua.edu.cn/lineage-rom/full/"),
    )

    /** device codename -> date of its newest build, per mirror. */
    private var byMirror: Map<Mirror, Map<String, Long?>> = emptyMap()

    override suspend fun fetchIndex(): List<MarketRom> {
        val fetched = mapLimited(MIRRORS, 3) { mirror ->
            runCatching {
                val html = MarketHttp.text(mirror.base, 1024 * 1024)
                mirror to MirrorListingParser.parse(html).filter { it.isDir }
                    .associate { it.name to it.dateMillis }
            }.getOrNull()
        }.filterNotNull()
        if (fetched.isEmpty()) throw IllegalStateException("No LineageOS mirror answered")
        byMirror = fetched.toMap()
        val codenames = linkedSetOf<String>()
        byMirror.values.forEach { codenames.addAll(it.keys) }
        return codenames.map { codename ->
            val newest = byMirror.values.mapNotNull { it[codename] }.maxOrNull()
            val hosts = byMirror.filterValues { codename in it.keys }.keys.map { it.host }
            MarketRom(
                id = "$id:$codename",
                name = "LineageOS for $codename",
                vendor = "LineageOS",
                device = codename,
                version = "",
                androidVersion = "",
                sizeBytes = null,
                tags = listOf("LineageOS"),
                description = "lineage-rom/full · " + hosts.joinToString(" · "),
                infoUrl = byMirror.filterValues { codename in it.keys }.keys.first().base + codename + "/",
                downloadUrl = null,
                sourceId = id,
                sourceLabel = label,
                dateMillis = newest,
                detailKey = codename,
            )
        }
    }

    /** The device's build files, downloaded from the first mirror that answers, with the others as mirrors. */
    suspend fun detail(codename: String): List<MarketFile> {
        val mirrors = byMirror.filterValues { codename in it.keys }.keys.toList()
            .ifEmpty { MIRRORS }
        var files: List<MirrorEntry> = emptyList()
        var base = ""
        var host = ""
        for (mirror in mirrors) {
            try {
                val html = MarketHttp.text(mirror.base + codename + "/", 1024 * 1024)
                val parsed = MirrorListingParser.parse(html).filter { !it.isDir }
                if (parsed.isNotEmpty()) {
                    files = parsed; base = mirror.base; host = mirror.host
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { }
            if (files.isNotEmpty()) break
        }
        return files.map { entry ->
            val primary = MarketMirror(host, base + codename + "/" + entry.name)
            val others = mirrors.filter { it.host != host }
                .map { MarketMirror(it.host, it.base + codename + "/" + entry.name) }
            MarketFile(entry.name, entry.sizeBytes, entry.dateMillis,
                primary.url, mirrors = listOf(primary) + others)
        }
    }

    /** Build version and Android version out of a `lineage-22.2-20261208-nightly-cheetah-signed.zip` name. */
    fun versionInfo(fileName: String): Pair<String, String> {
        val stem = fileName.removeSuffix(".zip").removeSuffix(".img").removeSuffix(".zip.md5sum")
        val version = stem.removePrefix("lineage-").substringBefore("-signed").substringBeforeLast("-")
        val major = Regex("""^(\d+)""").find(stem.removePrefix("lineage-"))?.groupValues?.get(1)?.toIntOrNull()
        return version to (major?.let { ANDROID_OF_LINEAGE[it] } ?: "")
    }

    private val ANDROID_OF_LINEAGE = mapOf(15 to "8.1", 16 to "9", 17 to "10", 18 to "11", 19 to "12",
        20 to "13", 21 to "14", 22 to "15", 23 to "16", 24 to "17")
}
