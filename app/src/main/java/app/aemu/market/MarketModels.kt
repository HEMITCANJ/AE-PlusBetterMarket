package app.aemu.market

import androidx.annotation.StringRes
import app.aemu.R
import java.util.Locale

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
    /** Folder inside the source's file tree the detail sheet lists; empty or null means the root. */
    val detailPath: String? = null,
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

/** The order the market list is shown in. */
enum class MarketSort(@StringRes val label: Int) {
    POPULARITY(R.string.market_sort_popularity),
    NEWEST(R.string.market_sort_newest),
    NAME(R.string.market_sort_name),
    SIZE(R.string.market_sort_size),
}

/**
 * The comparator of a sort order. Every key is a Long: a nullable Long folded with an Int default returns the
 * common supertype of both, and the sort then compares an Integer with a Long and throws as soon as the list
 * mixes cards that have the value with cards that do not.
 */
fun MarketSort.comparator(): Comparator<MarketRom> = when (this) {
    MarketSort.POPULARITY -> compareByDescending<MarketRom> { it.downloads ?: -1L }
        .thenByDescending { it.dateMillis ?: 0L }
    MarketSort.NEWEST -> compareByDescending<MarketRom> { it.dateMillis ?: 0L }
    MarketSort.NAME -> compareBy<MarketRom> { it.name.lowercase(Locale.ROOT) }
    MarketSort.SIZE -> compareByDescending<MarketRom> { it.sizeBytes ?: -1L }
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
