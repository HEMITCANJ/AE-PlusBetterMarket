package app.aemu.market

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The market shows a stored list before the network answers, so a card read back from disk has to be the card
 * that was written: a null field must not come back as 0 or "", and the sort keys must survive.
 */
class MarketCacheJsonTest {

    private fun rom(
        id: String = "sourceforge:demo",
        sizeBytes: Long? = 1_234_567L,
        downloads: Long? = 42L,
        dateMillis: Long? = 1_700_000_000_000L,
        infoUrl: String? = "https://sourceforge.net/projects/demo/",
        downloadUrl: String? = null,
        detailKey: String? = "demo",
        detailPath: String? = "Xylobium/obiwan",
        tags: List<String> = listOf("SourceForge", "demo"),
    ) = MarketRom(
        id = id, name = "Demo ROM", vendor = "Demo", device = "obiwan",
        version = "20.2", androidVersion = "15", sizeBytes = sizeBytes, tags = tags,
        description = "a description", infoUrl = infoUrl, downloadUrl = downloadUrl,
        sourceId = "sourceforge", sourceLabel = "SourceForge.net",
        dateMillis = dateMillis, downloads = downloads, detailKey = detailKey, detailPath = detailPath,
    )

    @Test
    fun romSurvivesTheRoundTrip() {
        val original = rom()
        val back = MarketJson.romsFromJson(MarketJson.romsToJson(listOf(original)))
        assertEquals(listOf(original), back)
    }

    @Test
    fun nullFieldsStayNull() {
        val original = rom(sizeBytes = null, downloads = null, dateMillis = null,
            infoUrl = null, detailKey = null, detailPath = null)
        val back = MarketJson.romsFromJson(MarketJson.romsToJson(listOf(original))).single()
        assertNull(back.sizeBytes)
        assertNull(back.downloads)
        assertNull(back.dateMillis)
        assertNull(back.infoUrl)
        assertNull(back.detailKey)
        assertNull(back.detailPath)
        assertEquals(original, back)
    }

    @Test
    fun zeroAndEmptyAreNotTurnedIntoNull() {
        val original = rom(sizeBytes = 0L, downloads = 0L, dateMillis = 0L, tags = emptyList(),
            detailKey = "", detailPath = "")
        val back = MarketJson.romsFromJson(MarketJson.romsToJson(listOf(original))).single()
        assertEquals(0L, back.sizeBytes)
        assertEquals(0L, back.downloads)
        assertEquals(0L, back.dateMillis)
        assertEquals(emptyList<String>(), back.tags)
        assertEquals("", back.detailKey)
        assertEquals("", back.detailPath)
    }

    @Test
    fun everySortKeyKeepsItsValue() {
        val roms = listOf(
            rom(id = "a", downloads = 500L, dateMillis = 2L, sizeBytes = 30L),
            rom(id = "b", downloads = null, dateMillis = null, sizeBytes = null),
            rom(id = "c", downloads = 7L, dateMillis = 9L, sizeBytes = 1L),
        )
        val back = MarketJson.romsFromJson(MarketJson.romsToJson(roms))
        // the comparator that once crashed on mixed null / non-null lists has to see the same values
        assertEquals(roms.sortedWith(MarketSort.POPULARITY.comparator()).map { it.id },
            back.sortedWith(MarketSort.POPULARITY.comparator()).map { it.id })
        assertEquals(roms.sortedWith(MarketSort.SIZE.comparator()).map { it.id },
            back.sortedWith(MarketSort.SIZE.comparator()).map { it.id })
    }

    @Test
    fun filesSurviveTheRoundTrip() {
        val original = MarketFile(
            name = "Bliss-v20.2-obiwan.zip", sizeBytes = 1_073_741_824L, dateMillis = 1_700_000_000_000L,
            url = "https://sourceforge.net/projects/demo/files/rom.zip/download", downloads = 12L,
            mirrors = listOf(MarketMirror("mirrors.tuna.tsinghua.edu.cn", "https://mirrors.tuna.tsinghua.edu.cn/a"),
                MarketMirror("example.org", "https://example.org/b")),
        )
        assertEquals(listOf(original), MarketJson.filesFromJson(MarketJson.filesToJson(listOf(original))))
    }

    @Test
    fun fileWithoutOptionalFieldsSurvives() {
        val original = MarketFile(name = "rom.zip", sizeBytes = null, dateMillis = null, url = "https://example.org/rom.zip")
        val back = MarketJson.filesFromJson(MarketJson.filesToJson(listOf(original))).single()
        assertNull(back.sizeBytes)
        assertNull(back.dateMillis)
        assertNull(back.downloads)
        assertTrue(back.mirrors.isEmpty())
        assertEquals(original, back)
    }

    @Test
    fun anEmptyListStaysEmpty() {
        assertEquals(emptyList<MarketRom>(), MarketJson.romsFromJson(MarketJson.romsToJson(emptyList())))
        assertEquals(emptyList<MarketFile>(), MarketJson.filesFromJson(MarketJson.filesToJson(emptyList())))
    }

    @Test
    fun aMissingItemsArrayReadsAsEmpty() {
        assertEquals(emptyList<MarketRom>(), MarketJson.romsFromJson(null))
        assertEquals(emptyList<MarketFile>(), MarketJson.filesFromJson(JSONArray()))
    }

    @Test
    fun theDetailKeySeparatesSourcesAndFolders() {
        val root = rom(id = "1", detailKey = "demo", detailPath = "")
        val folder = rom(id = "2", detailKey = "demo", detailPath = "Xylobium/obiwan")
        val other = rom(id = "3", detailKey = "demo", detailPath = "Xylobium/other")
        val keys = listOf(root, folder, other).map { MarketCache.detailKeyOf(it) }
        assertEquals(3, keys.distinct().size)
        assertEquals(MarketCache.detailKeyOf(root), MarketCache.detailKeyOf(root.copy(id = "changed")))
    }
}
