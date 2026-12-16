/* Added for AEmulator Plus, 2026-12-16: what a ROM package holds, as the import wizard lists it before anything is written.
 * GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.importer

/**
 * One partition a ROM package carries, as the wizard's second step shows it. Nothing here is Android: [Importer] fills
 * [Importer.scanned] while it walks the package in its dry run, and the wizard hands the keys of the ticked ones back
 * as [Importer.selection].
 */
data class ScannedPartition(
    /** What [Importer.selection] holds for this partition: its mount point ("system", "vendor", "system/product", "cmnlib" ...) or "boot" / "recovery" / "vendor_boot". */
    val key: String,
    /** The file the partition came from, as the package names it ("system.img", "super: system", "payload.bin: vendor"). */
    val label: String,
    val size: Long,
    /** True when the guest cannot start without it. Only the system partition is required. */
    val required: Boolean,
    /**
     * True for a partition the importer never needed so far (SoC firmware blobs, modem, AVB metadata ...): it is listed
     * so the person can add it, and only read when it is ticked.
     */
    val optional: Boolean = false,
    /** Where it lands in the guest tree, or null for the boot-side images that are not part of the tree. */
    val mount: String? = null,
    /** True when the partition came out of a dynamic-partitions container ("super") rather than a file of its own. */
    val fromSuper: Boolean = false,
    /** True when the package carries the same partition more than once and the importer had to pick one. */
    val duplicate: Boolean = false,
) {
    /** What the wizard shows under the name: size, and where it goes. */
    fun describe(sizeText: (Long) -> String, mountText: (String) -> String): String {
        val parts = ArrayList<String>(3)
        parts += sizeText(size)
        if (mount != null) parts += mountText(mount)
        else parts += key
        return parts.joinToString(" · ")
    }
}
