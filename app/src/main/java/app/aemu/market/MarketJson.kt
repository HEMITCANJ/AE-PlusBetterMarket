package app.aemu.market

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads and writes the market's cache files. Pure: no Android types, so the round trip is covered by unit tests.
 * A field that is null on the way out comes back as null, never as 0 or "".
 */
object MarketJson {

    fun romsToJson(roms: List<MarketRom>): JSONArray = JSONArray(roms.map { romToJson(it) })

    fun romsFromJson(items: JSONArray?): List<MarketRom> =
        items?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::romFrom) } }.orEmpty()

    fun filesToJson(files: List<MarketFile>): JSONArray = JSONArray(files.map { fileToJson(it) })

    fun filesFromJson(items: JSONArray?): List<MarketFile> =
        items?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::fileFrom) } }.orEmpty()

    private fun JSONObject.putOrNull(key: String, value: String?): JSONObject =
        if (value == null) put(key, JSONObject.NULL) else put(key, value)

    private fun JSONObject.putOrNull(key: String, value: Long?): JSONObject =
        if (value == null) put(key, JSONObject.NULL) else put(key, value)

    /**
     * The value, or null only when the key is absent or JSON null. An empty string is a value: a card whose
     * folder is "" points at the project root, and reading it back as null would lose that.
     */
    private fun JSONObject.stringOrNull(key: String): String? = if (isNull(key)) null else optString(key)

    private fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else optLong(key)

    private fun JSONArray.strings(): List<String> =
        (0 until length()).mapNotNull { optString(it).takeIf(String::isNotEmpty) }

    private fun romToJson(rom: MarketRom) = JSONObject()
        .put("id", rom.id).put("name", rom.name).put("vendor", rom.vendor).put("device", rom.device)
        .put("version", rom.version).put("androidVersion", rom.androidVersion)
        .putOrNull("sizeBytes", rom.sizeBytes)
        .put("tags", JSONArray(rom.tags))
        .put("description", rom.description)
        .putOrNull("infoUrl", rom.infoUrl).putOrNull("downloadUrl", rom.downloadUrl)
        .put("sourceId", rom.sourceId).put("sourceLabel", rom.sourceLabel)
        .putOrNull("dateMillis", rom.dateMillis).putOrNull("downloads", rom.downloads)
        .putOrNull("detailKey", rom.detailKey).putOrNull("detailPath", rom.detailPath)

    private fun romFrom(o: JSONObject) = MarketRom(
        id = o.optString("id"),
        name = o.optString("name"),
        vendor = o.optString("vendor"),
        device = o.optString("device"),
        version = o.optString("version"),
        androidVersion = o.optString("androidVersion"),
        sizeBytes = o.longOrNull("sizeBytes"),
        tags = o.optJSONArray("tags")?.strings().orEmpty(),
        description = o.optString("description"),
        infoUrl = o.stringOrNull("infoUrl"),
        downloadUrl = o.stringOrNull("downloadUrl"),
        sourceId = o.optString("sourceId"),
        sourceLabel = o.optString("sourceLabel"),
        dateMillis = o.longOrNull("dateMillis"),
        downloads = o.longOrNull("downloads"),
        detailKey = o.stringOrNull("detailKey"),
        detailPath = o.stringOrNull("detailPath"),
    )

    private fun fileToJson(file: MarketFile) = JSONObject()
        .put("name", file.name).putOrNull("sizeBytes", file.sizeBytes).putOrNull("dateMillis", file.dateMillis)
        .put("url", file.url).putOrNull("downloads", file.downloads)
        .put("mirrors", JSONArray(file.mirrors.map { JSONObject().put("label", it.label).put("url", it.url) }))

    private fun fileFrom(o: JSONObject) = MarketFile(
        name = o.optString("name"),
        sizeBytes = o.longOrNull("sizeBytes"),
        dateMillis = o.longOrNull("dateMillis"),
        url = o.optString("url"),
        downloads = o.longOrNull("downloads"),
        mirrors = o.optJSONArray("mirrors")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                array.optJSONObject(i)?.let { MarketMirror(it.optString("label"), it.optString("url")) }
            }
        }.orEmpty(),
    )
}
