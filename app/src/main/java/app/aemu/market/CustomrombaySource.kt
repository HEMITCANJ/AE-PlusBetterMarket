package app.aemu.market

import org.json.JSONArray

/** One device from the customrombay.org index. */
data class CrbDevice(val name: String, val codename: String, val permalink: String)

/** One ROM row of a device page: name, where it points, its status and Android version. */
data class CrbRomRow(val name: String, val url: String, val status: String, val android: String)

/** Parses customrombay.org pages. Pure functions so the tests can feed them fixtures. */
object CustomrombayParser {
    /** `index.json`: every page of the site; the device pages are what the market wants. */
    fun parseDeviceIndex(json: String): List<CrbDevice> {
        val array = JSONArray(json)
        val devices = mutableListOf<CrbDevice>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val permalink = o.optString("permalink")
            val name = o.optString("contents").trim()
            // device pages are "/brand-codename/"; "/about/", "/" and "/posts/..." are not
            if (name.isEmpty() || !permalink.startsWith("/") || !permalink.endsWith("/") || permalink.count { it == '/' } != 2) continue
            val title = o.optString("title")
            val codename = title.substringAfter(" - ", "").trim().ifEmpty {
                permalink.trim('/').substringAfter('-', "")
            }
            devices += CrbDevice(name, codename, permalink)
        }
        return devices
    }

    /** A device page: the device blurb plus its custom ROM table. */
    fun parseDevicePage(html: String): Pair<String, List<CrbRomRow>> {
        val h1 = Regex("""<h1[^>]*>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), " ")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        val body = html.substringAfter("</h1>", html)
        val blurb = Regex("""<p>\s*([^<]{20,})</p>""").find(body)?.groupValues?.get(1)?.trim().orEmpty()
            .ifEmpty { h1 }
        val rows = mutableListOf<CrbRomRow>()
        for (match in Regex("""<tr>(.*?)</tr>""", RegexOption.DOT_MATCHES_ALL).findAll(html)) {
            val row = match.groupValues[1]
            val links = Regex("""<a\s+href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL).findAll(row)
                .map { it.groupValues[1] to it.groupValues[2].replace(Regex("<[^>]+>"), "").trim() }.toList()
            if (links.size < 2) continue
            val (home, romName) = links[0]
            val (target, statusText) = links[1]
            if (romName.isEmpty() || statusText.isEmpty()) continue
            val android = Regex("""Android:\s*(\d+)""").find(statusText)?.groupValues?.get(1) ?: ""
            val status = statusText.substringBefore("(").trim()
            rows += CrbRomRow(romName, target.ifEmpty { home }, status, android)
        }
        return blurb to rows
    }
}

/**
 * customrombay.org: 800+ devices with their custom ROM tables. The index is one request; the device pages are
 * fetched in batches on demand, so the market opens fast and "load more" pulls the next batch live.
 */
object CustomrombaySource : MarketSource {
    override val id = "customrombay"
    override val label = "Customrombay.org"
    private const val BASE = "https://customrombay.org"
    private const val INDEX_URL = "$BASE/index.json"
    private const val BATCH = 12

    private var queue: List<CrbDevice> = emptyList()
    private var next = 0

    /** The device index plus the first batch of ROM rows. */
    override suspend fun fetchIndex(): List<MarketRom> {
        val json = MarketHttp.text(INDEX_URL, 512 * 1024)
        queue = CustomrombayParser.parseDeviceIndex(json)
        next = 0
        return nextBatch() ?: emptyList()
    }

    /** True while device pages are left to pull. */
    val hasMore: Boolean get() = next < queue.size

    /**
     * Fills the device queue when the cards on screen came from the cache and the index was never pulled in
     * this process, so "load more" still works after a cached start. The first batch is already on screen, so
     * the queue resumes after it.
     */
    private suspend fun ensureQueue() {
        if (queue.isNotEmpty()) return
        queue = CustomrombayParser.parseDeviceIndex(MarketHttp.text(INDEX_URL, 512 * 1024))
        next = minOf(BATCH, queue.size)
    }

    /** The next [BATCH] device pages as ROM cards, or null when the index is exhausted. */
    suspend fun nextBatch(): List<MarketRom>? {
        ensureQueue()
        if (!hasMore) return null
        val batch = queue.subList(next, minOf(next + BATCH, queue.size)).toList()
        next += batch.size
        val roms = mapLimited(batch, 8) { device ->
            runCatching {
                val html = MarketHttp.text(BASE + device.permalink, 256 * 1024)
                val (blurb, rows) = CustomrombayParser.parseDevicePage(html)
                rows.map { row -> romOf(device, row, blurb) }
            }.getOrElse { emptyList() }
        }
        return roms.flatten()
    }

    private fun romOf(device: CrbDevice, row: CrbRomRow, blurb: String) = MarketRom(
        id = "$id:${device.permalink}:${row.name}",
        name = "${row.name} for ${device.name}",
        vendor = row.name,
        device = if (device.codename.isEmpty()) device.name else "${device.name} (${device.codename})",
        version = "",
        androidVersion = row.android,
        sizeBytes = null,
        tags = listOfNotNull(row.name, row.android.takeIf { it.isNotEmpty() }?.let { "Android $it" }, row.status),
        description = blurb,
        infoUrl = row.url,
        downloadUrl = row.url,
        sourceId = id,
        sourceLabel = label,
        detailKey = device.permalink,
    )
}
