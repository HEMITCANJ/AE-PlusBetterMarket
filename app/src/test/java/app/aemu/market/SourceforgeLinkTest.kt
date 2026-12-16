package app.aemu.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The in-app browser hands every sourceforge link to the market instead of following it, so the link has to be read
 * into a project, a folder and a file: a download link, a file page, a folder and a mirror link each look different.
 */
class SourceforgeLinkTest {

    @Test
    fun downloadLinkIsAFile() {
        val url = "https://sourceforge.net/projects/blissroms/files/Xylobium/obiwan/" +
            "Bliss-v20.2-obiwan-OFFICIAL-gapps-20261115.zip/download"
        val link = SourceforgeLinkParser.parse(url)!!
        assertEquals("blissroms", link.slug)
        assertEquals("Xylobium/obiwan", link.folder)
        assertEquals("Bliss-v20.2-obiwan-OFFICIAL-gapps-20261115.zip", link.fileName)
        assertEquals(url, link.downloadUrl)
    }

    @Test
    fun filePageBecomesItsDownloadLink() {
        val link = SourceforgeLinkParser.parse(
            "https://sourceforge.net/projects/blissroms/files/Xylobium/obiwan/Bliss-v20.2-obiwan.zip/")!!
        assertEquals("Xylobium/obiwan", link.folder)
        assertEquals("Bliss-v20.2-obiwan.zip", link.fileName)
        assertEquals("https://sourceforge.net/projects/blissroms/files/Xylobium/obiwan/Bliss-v20.2-obiwan.zip/download",
            link.downloadUrl)
    }

    @Test
    fun folderLinkHasNoFile() {
        val link = SourceforgeLinkParser.parse("https://sourceforge.net/projects/blissroms/files/Xylobium/")!!
        assertEquals("blissroms", link.slug)
        assertEquals("Xylobium", link.folder)
        assertNull(link.fileName)
        assertNull(link.downloadUrl)
    }

    @Test
    fun projectRootIsAnEmptyFolder() {
        val link = SourceforgeLinkParser.parse("https://sourceforge.net/projects/blissroms/files/")!!
        assertEquals("blissroms", link.slug)
        assertEquals("", link.folder)
        assertNull(link.fileName)
    }

    @Test
    fun folderWithADotInItsNameStaysAFolder() {
        // "v20.2" is a folder, not a file: its tail carries no letters
        val link = SourceforgeLinkParser.parse("https://sourceforge.net/projects/demo/files/v20.2/")!!
        assertEquals("v20.2", link.folder)
        assertNull(link.fileName)
    }

    @Test
    fun mirrorLinkIsAlreadyADownload() {
        val url = "https://downloads.sourceforge.net/project/blissroms/Xylobium/obiwan/Bliss-v20.2-obiwan.zip?viasf=1"
        val link = SourceforgeLinkParser.parse(url)!!
        assertEquals("blissroms", link.slug)
        assertEquals("Xylobium/obiwan", link.folder)
        assertEquals("Bliss-v20.2-obiwan.zip", link.fileName)
        assertEquals(url, link.downloadUrl)
    }

    @Test
    fun escapedFolderNamesAreDecoded() {
        val link = SourceforgeLinkParser.parse("https://sourceforge.net/projects/demo/files/Lineage%20OS/")!!
        assertEquals("Lineage OS", link.folder)
    }

    @Test
    fun onlySourceforgeLinksAreRead() {
        assertTrue(SourceforgeLinkParser.isSourceforge("https://sourceforge.net/projects/demo/"))
        assertTrue(SourceforgeLinkParser.isSourceforge("https://jaist.dl.sourceforge.net/project/demo/rom.zip"))
        assertFalse(SourceforgeLinkParser.isSourceforge("https://blissroms.org/downloads/obiwan"))
        assertNull(SourceforgeLinkParser.parse("https://blissroms.org/downloads/obiwan"))
        assertNull(SourceforgeLinkParser.parse("https://sourceforge.net/directory/?q=android%20rom"))
    }

    @Test
    fun theCardOfALinkCarriesItsFolderAndFile() {
        val link = SourceforgeLinkParser.parse(
            "https://sourceforge.net/projects/blissroms/files/Xylobium/obiwan/Bliss-v20.2-obiwan.zip/download")!!
        val rom = SourceforgeSource.romOf(link)
        assertEquals("Bliss-v20.2-obiwan.zip", rom.name)
        assertEquals(SourceforgeSource.id, rom.sourceId)
        assertEquals("blissroms", rom.detailKey)
        assertEquals("Xylobium/obiwan", rom.detailPath)
        assertEquals(link.downloadUrl, rom.downloadUrl)
    }

    @Test
    fun folderSegmentsAreEscapedBackForTheDetailUrl() {
        assertEquals("Lineage%20OS", SourceforgeLinkParser.encodeSegment("Lineage OS"))
    }
}
