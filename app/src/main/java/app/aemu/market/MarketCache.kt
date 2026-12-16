package app.aemu.market

import android.content.Context
import android.util.AtomicFile
import app.aemu.core.AppLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * On-disk copy of what the market pulled, so opening the market again (or coming back to a card) shows the
 * previous answer at once instead of pulling it a second time. Entries carry the time they were written:
 * [Entry.fresh] says whether they may still be used without asking the source again.
 *
 * The files are written atomically: a process killed mid-write leaves the previous file, never a half one.
 */
object MarketCache {
    /** A cached index or detail list with the time it was stored. */
    data class Entry<T>(val value: T, val storedAt: Long) {
        fun fresh(ttlMs: Long): Boolean = System.currentTimeMillis() - storedAt < ttlMs
    }

    /** An index older than this is still shown, but the source is asked again behind it. */
    const val INDEX_TTL_MS = 30 * 60_000L
    /** A file list of one card: these change rarely, so a day is short enough. */
    const val DETAIL_TTL_MS = 24 * 3600_000L

    private fun dir(ctx: Context): File = File(ctx.filesDir, "market-cache").apply { mkdirs() }

    private fun indexFile(ctx: Context, sourceId: String): File =
        File(dir(ctx), "index-" + safeName(sourceId) + ".json")

    private fun detailFile(ctx: Context, key: String): File =
        File(dir(ctx), "detail-" + safeName(key) + "-" + (key.hashCode().toUInt().toString(16)) + ".json")

    /** A file name that is safe on every file system and short enough to keep the path valid. */
    private fun safeName(raw: String): String {
        val cleaned = raw.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")
        return cleaned.take(60).ifEmpty { "x" }
    }

    fun readIndex(ctx: Context, sourceId: String): Entry<List<MarketRom>>? =
        read(indexFile(ctx, sourceId)) { MarketJson.romsFromJson(it.optJSONArray("items")) }

    fun writeIndex(ctx: Context, sourceId: String, roms: List<MarketRom>) {
        write(indexFile(ctx, sourceId)) { MarketJson.romsToJson(roms) }
    }

    fun readDetail(ctx: Context, key: String): Entry<List<MarketFile>>? =
        read(detailFile(ctx, key)) { MarketJson.filesFromJson(it.optJSONArray("items")) }

    fun writeDetail(ctx: Context, key: String, files: List<MarketFile>) {
        write(detailFile(ctx, key)) { MarketJson.filesToJson(files) }
    }

    /** The cache key of a card's file list: the source plus the folder it points at. */
    fun detailKeyOf(rom: MarketRom): String =
        listOf(rom.sourceId, rom.detailKey.orEmpty(), rom.detailPath.orEmpty()).joinToString("|")

    private fun <T> read(file: File, parse: (JSONObject) -> List<T>): Entry<List<T>>? = runCatching {
        if (!file.isFile) return null
        val root = JSONObject(file.readText())
        val storedAt = root.optLong("storedAt", 0L)
        if (storedAt <= 0L) return null
        Entry(parse(root), storedAt)
    }.getOrElse {
        AppLog.i("Market", "cache read of ${file.name} failed: ${it.message}")
        null
    }

    private fun write(file: File, items: () -> JSONArray) {
        runCatching {
            val atomic = AtomicFile(file)
            val stream = atomic.startWrite()
            try {
                val root = JSONObject().put("storedAt", System.currentTimeMillis()).put("items", items())
                stream.write(root.toString().toByteArray(Charsets.UTF_8))
                atomic.finishWrite(stream)
            } catch (e: Throwable) { atomic.failWrite(stream); throw e }
        }.onFailure { AppLog.i("Market", "cache write of ${file.name} failed: ${it.message}") }
    }
}
