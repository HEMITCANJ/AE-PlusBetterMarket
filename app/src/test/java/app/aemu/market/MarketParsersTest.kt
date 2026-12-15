package app.aemu.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for the pure market parsers: mirror listings, customrombay pages and SourceForge pages. */
class MarketParsersTest {

    private val size460 = (460.3 * 1024 * 1024).toLong() // "460.3 MB" / "460.3M"

    // ---- sizes and dates ----

    @Test
    fun sizeUnits() {
        assertEquals(size460, parseSizeBytes("460.3 MB"))
        assertEquals(size460, parseSizeBytes("460.3M"))
        assertEquals(482L * 1024 * 1024, parseSizeBytes("482M"))
        assertEquals(1234567L, parseSizeBytes("1234567"))
        assertEquals(2L * 1024 * 1024 * 1024, parseSizeBytes("2.0G"))
        assertNull(parseSizeBytes("-"))
        assertNull(parseSizeBytes(""))
        assertNull(parseSizeBytes("09 Dec 2026"))
    }

    @Test
    fun dates() {
        // fancyindex stamp
        assertTrue(parseDateMillis("09 Dec 2026 23:00:01 +0000")!! > 0)
        // nginx autoindex stamp
        assertTrue(parseDateMillis("09-Dec-2026 23:00")!! > 0)
        // customrombay index stamp: fractional seconds are dropped
        assertTrue(parseDateMillis("2024-11-22 11:27:52.520559")!! > 0)
        // sourceforge "Last Update" stamp
        assertTrue(parseDateMillis("2026-11-11")!! > 0)
        assertNull(parseDateMillis("not a date"))
    }

    // ---- mirror listings ----

    @Test
    fun fancyindexListing() {
        val html = """
            <table><tr>
            <td class="link"><a href="../">../</a></td></tr>
            <tr><td class="link"><a href="B2N/">B2N/</a></td>
            <td class="size">-</td>
            <td class="date">09 Dec 2026 23:00:01 +0000</td></tr>
            <tr><td class="link"><a href="lineage-22.2-nightly-cheetah-signed.zip">lineage-22.2-nightly-cheetah-signed.zip</a></td>
            <td class="size">460.3 MB</td>
            <td class="date">08 Dec 2026 21:12:00 +0000</td></tr>
            </table>
        """.trimIndent()
        val entries = MirrorListingParser.parse(html)
        assertEquals(2, entries.size)
        val dir = entries[0]
        assertEquals("B2N", dir.name)
        assertTrue(dir.isDir)
        val file = entries[1]
        assertEquals("lineage-22.2-nightly-cheetah-signed.zip", file.name)
        assertTrue(!file.isDir)
        assertEquals(size460, file.sizeBytes)
        assertTrue(file.dateMillis != null)
    }

    @Test
    fun legacyPreListing() {
        val html = """
            <pre><a href="../">../</a>
            <a href="alioth/">alioth/</a>                                        08-Dec-2026 21:12                   -
            <a href="lineage-21.0-nightly-cheetah.zip">lineage-21.0-nightly-cheetah.zip</a>          08-Dec-2026 21:12             460.3M
            </pre>
        """.trimIndent()
        val entries = MirrorListingParser.parse(html)
        assertEquals(2, entries.size)
        assertTrue(entries[0].isDir)
        assertEquals("alioth", entries[0].name)
        val file = entries[1]
        assertEquals(size460, file.sizeBytes)
        assertTrue(file.dateMillis != null)
    }

    @Test
    fun versionInfo() {
        // the trailing codename and "-signed" marker are not part of the version
        val (version, android) = LineageMirrorSource.versionInfo("lineage-22.2-20261208-nightly-cheetah-signed.zip")
        assertEquals("22.2-20261208-nightly", version)
        assertEquals("15", android)
        val (v2, a2) = LineageMirrorSource.versionInfo("lineage-21.0-nightly-cheetah.zip")
        assertEquals("21.0-nightly", v2)
        assertEquals("14", a2)
    }

    // ---- customrombay ----

    @Test
    fun deviceIndex() {
        val json = """
            [
              {"title": "CustomRomBay.org - cheetah", "permalink": "/google-cheetah/", "contents": "Google Pixel 7 Pro"},
              {"title": "CustomRomBay.org - about", "permalink": "/about/", "contents": ""},
              {"title": "CustomRomBay.org - posts", "permalink": "/posts/", "contents": ""},
              {"title": "CustomRomBay.org - panther", "permalink": "/google-panther/", "contents": "Google Pixel 7"}
            ]
        """.trimIndent()
        val devices = CustomrombayParser.parseDeviceIndex(json)
        // /about/ and /posts/ are not device pages: their contents field is empty
        assertEquals(2, devices.size)
        assertEquals("cheetah", devices[0].codename)
        assertEquals("Google Pixel 7 Pro", devices[0].name)
        assertEquals("/google-panther/", devices[1].permalink)
    }

    @Test
    fun devicePage() {
        val html = """
            <html><h1>Google Pixel 7 Pro</h1>
            <p>A long enough blurb about the device and its ROM support.</p>
            <table>
            <tr>
              <td><a href="https://lineageos.org" class="text-xl no-underline">LineageOS</a></td>
              <td><a href="https://download.lineageos.org" class="no-underline">Official (Android: 14)</a></td>
            </tr>
            </table></html>
        """.trimIndent()
        val (blurb, rows) = CustomrombayParser.parseDevicePage(html)
        assertTrue(blurb.contains("blurb about the device"))
        assertEquals(1, rows.size)
        assertEquals("LineageOS", rows[0].name)
        assertEquals("Official", rows[0].status)
        assertEquals("14", rows[0].android)
    }

    // ---- sourceforge ----

    @Test
    fun sourceforgeSearch() {
        val html = """
            <li class="project-oss">
              <div class="result-heading-title"><h3>Pixel Experience</h3></div>
              <a href="/projects/pixel-experience/">project</a>
              <p class="subtitle">AOSP based ROM</p>
              <div class="description">Pixel Experience is a custom ROM with Google apps included.</div>
              <span>Downloads: 12,345 This Week</span>
              <span>Last Update: 2026-11-11</span>
            </li>
        """.trimIndent()
        val projects = SourceforgeParser.parseSearch(html)
        assertEquals(1, projects.size)
        val p = projects[0]
        assertEquals("Pixel Experience", p.name)
        assertEquals("pixel-experience", p.slug)
        assertEquals(12345L, p.downloadsWeek)
        assertTrue(p.updatedMillis != null)
    }

    @Test
    fun sourceforgeFiles() {
        val html = """
            <script>net.sf.files = {"rom.zip": {"name": "rom.zip", "type": "f", "downloads": 42,
              "download_url": "https://sourceforge.net/projects/demo/files/rom.zip/download"}, "_folder": {"name": "folder/", "type": "d", "downloads": 0, "download_url": ""}};</script>
            <table><tr>
              <td><a href="/projects/demo/files/rom.zip/">rom.zip</a></td><td>2026-01-29</td><td>460.3 MB</td>
            </tr></table>
        """.trimIndent()
        val files = SourceforgeParser.parseFiles(html)
        assertEquals(1, files.size) // the folder has no download_url and is dropped
        val f = files[0]
        assertEquals("rom.zip", f.name)
        assertEquals("https://sourceforge.net/projects/demo/files/rom.zip/download", f.url)
        assertEquals(size460, f.sizeBytes)
        assertEquals(42L, f.downloads)
        assertTrue(f.dateMillis != null)
    }

    // ---- gh-proxy wrapping ----

    @Test
    fun sfProxyWrap() {
        val url = "https://sourceforge.net/projects/demo/files/rom.zip/download"
        assertEquals(url, SfProxy.wrap(url, SfProxy.DIRECT))
        assertEquals("https://v6.gh-proxy.org/sourceforge/" + url, SfProxy.wrap(url, SfProxy.V6))
        assertEquals("https://cdn.gh-proxy.org/sourceforge/" + url, SfProxy.wrap(url, SfProxy.CDN))
        val other = "https://mirrors.tuna.tsinghua.edu.cn/lineage-rom/full/"
        assertEquals(other, SfProxy.wrap(other, SfProxy.V6))
        assertEquals(3, SfProxy.fallbacks(url).size)
        assertEquals(url, SfProxy.fallbacks(url)[0])
    }
}
