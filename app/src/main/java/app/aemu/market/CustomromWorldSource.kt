package app.aemu.market

import org.json.JSONArray

/**
 * customrom.world: the site's own public Supabase table of ROM pages (rom_name, rom_version, android_version,
 * rom_type, official_status, codename, brand, model, slug, ...). Unknown columns are ignored, missing ones stay
 * empty, so the mapping survives schema additions.
 */
object CustomromWorldSource : MarketSource {
    override val id = "customromworld"
    override val label = "Customrom.world"
    private const val API = "https://hagqzvzjgwcsvokujyuu.supabase.co/rest/v1/roms"
    // the site's publishable (anon) key: public by design, the same one its own front-end ships
    private const val KEY = "sb_publishable_SGP5JdFgP1iQU3ccUBrS-Q_MxH3KcyB"
    private const val SITE = "https://customrom.world"

    override suspend fun fetchIndex(): List<MarketRom> {
        val text = MarketHttp.text("$API?select=*&limit=400&order=created_at.desc",
            maxBytes = 4 * 1024 * 1024,
            headers = mapOf("apikey" to KEY))
        return parse(text)
    }

    fun parse(json: String): List<MarketRom> {
        val array = JSONArray(json)
        val roms = mutableListOf<MarketRom>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            fun text(key: String): String = if (o.isNull(key)) "" else o.optString(key).trim()
            val romName = text("rom_name")
            val slug = text("slug")
            if (romName.isEmpty() && slug.isEmpty()) continue
            val brand = text("brand")
            val model = text("model").ifEmpty { text("device_name") }
            val codename = text("codename")
            val android = text("android_version").substringAfter("Android ").trim()
            val romType = text("rom_type")
            val status = text("official_status")
            val name = when {
                model.isNotEmpty() -> "$romName / $model"
                codename.isNotEmpty() -> "$romName for $codename"
                else -> romName
            }
            val info = if (brand.isNotEmpty() && model.isNotEmpty() && slug.isNotEmpty())
                "$SITE/devices/${encodePath(brand)}/${encodePath(model)}/${encodePath(slug)}" else "$SITE/"
            roms += MarketRom(
                id = "$id:$i:$slug",
                name = name,
                vendor = romName,
                device = listOf(model, if (codename.isEmpty()) "" else "($codename)")
                    .filter { it.isNotEmpty() }.joinToString(" "),
                version = text("rom_version"),
                androidVersion = android,
                sizeBytes = null,
                tags = listOfNotNull(romName, android.takeIf { it.isNotEmpty() }?.let { "Android $it" },
                    romType.takeIf { it.isNotEmpty() }, status.takeIf { it.isNotEmpty() }),
                description = text("description").ifEmpty { text("summary") },
                infoUrl = info,
                downloadUrl = text("download_url").ifEmpty { text("rom_url") }.ifEmpty { null },
                sourceId = id,
                sourceLabel = label,
                dateMillis = parseDateMillis(text("created_at").replace('T', ' ').removeSuffix("Z")),
                detailKey = slug.ifEmpty { null },
            )
        }
        return roms
    }

    private fun encodePath(value: String) = value.trim().replace(" ", "-")
}
