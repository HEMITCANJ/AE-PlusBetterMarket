package app.aemu.market

/**
 * One ROM entry shown as a market card. Sources fill what they know: [version], [sizeBytes], [downloads] and
 * [dateMillis] may be null and the card then simply omits them.
 */
data class MarketRom(
    val id: String,
    val name: String,
    val vendor: String,
    val device: String,
    val version: String,
    val androidVersion: String,
    val sizeBytes: Long?,
    val tags: List<String>,
    val description: String,
    val infoUrl: String?,
    val downloadUrl: String?,
    val sourceId: String,
    val sourceLabel: String,
    val dateMillis: Long? = null,
    val downloads: Long? = null,
    /** Opaque key the source understands for on-demand detail loading. */
    val detailKey: String? = null,
)

/** A download inside a ROM's detail: one file or folder archive. [mirrors] lists every origin, primary first. */
data class MarketFile(val name: String, val sizeBytes: Long?, val dateMillis: Long?, val url: String,
    val downloads: Long? = null, val mirrors: List<MarketMirror> = emptyList())

/** One download origin for a file. */
data class MarketMirror(val label: String, val url: String)

/** What the detail sheet shows: the card plus long text and downloadable files. */
data class MarketDetail(val rom: MarketRom, val description: String, val notes: String,
    val files: List<MarketFile>, val mirrors: List<MarketMirror> = emptyList())

/** A pull target: one of the sites the market aggregates. */
interface MarketSource {
    val id: String
    val label: String
    /** The whole index of the source, fetched live. */
    suspend fun fetchIndex(): List<MarketRom>
}

/** Download acceleration for sourceforge.net links: the URL is nested behind a gh-proxy prefix. */
object SfProxy {
    const val DIRECT = 0
    const val V6 = 1
    const val CDN = 2
    private const val PREFIX_V6 = "https://v6.gh-proxy.org/sourceforge/"
    private const val PREFIX_CDN = "https://cdn.gh-proxy.org/sourceforge/"

    /** [url] with the gh-proxy prefix applied when [mode] accelerates sourceforge.net links. */
    fun wrap(url: String, mode: Int): String {
        if (!isSourceforge(url)) return url
        return when (mode) {
            V6 -> PREFIX_V6 + url
            CDN -> PREFIX_CDN + url
            else -> url
        }
    }

    fun isSourceforge(url: String): Boolean = url.startsWith("https://sourceforge.net/", true) ||
        url.startsWith("http://sourceforge.net/", true)

    /** The same URL tried direct first, then through the gh-proxy mirrors. Used when fetching SF pages. */
    fun fallbacks(url: String): List<String> = listOf(url, PREFIX_V6 + url, PREFIX_CDN + url)
}
