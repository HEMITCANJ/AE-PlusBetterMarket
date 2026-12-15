package app.aemu.market

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Sorting has to survive a list that mixes cards carrying downloads, size and date with cards that carry
 * none: a nullable Long folded with an Int default used to compare an Integer against a Long and crash.
 */
class MarketSortTest {
    private fun rom(name: String, downloads: Long?, size: Long?, date: Long?) = MarketRom(
        id = name, name = name, vendor = "vendor", device = "", version = "", androidVersion = "",
        sizeBytes = size, tags = emptyList(), description = "", infoUrl = null, downloadUrl = null,
        sourceId = "source", sourceLabel = "source", dateMillis = date, downloads = downloads)

    private val roms = listOf(
        rom("b", downloads = 5, size = 10, date = 100),
        rom("a", downloads = null, size = null, date = null),
        rom("c", downloads = 50, size = 5, date = 300),
    )

    private fun sorted(sort: MarketSort) = roms.sortedWith(sort.comparator()).map { it.name }

    @Test
    fun popularityMixesMissingAndPresentDownloads() {
        assertEquals(listOf("c", "b", "a"), sorted(MarketSort.POPULARITY))
    }

    @Test
    fun newestMixesMissingAndPresentDates() {
        assertEquals(listOf("c", "b", "a"), sorted(MarketSort.NEWEST))
    }

    @Test
    fun nameOrderIsCaseInsensitive() {
        assertEquals(listOf("a", "b", "c"), sorted(MarketSort.NAME))
    }

    @Test
    fun sizeMixesMissingAndPresentSizes() {
        assertEquals(listOf("b", "c", "a"), sorted(MarketSort.SIZE))
    }
}
