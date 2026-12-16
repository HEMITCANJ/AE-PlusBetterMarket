package app.aemu.market

import android.content.Context
import app.aemu.core.AppLog
import app.aemu.core.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** What the market screen shows: the merged ROM list plus loading state and per-source failures. */
data class MarketUiState(
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val roms: List<MarketRom> = emptyList(),
    val errors: List<String> = emptyList(),
    val hasMore: Boolean = false,
)

/** Aggregates every market source: live pulls, merged cards, per-source failures kept apart. */
object MarketRepository {
    private val _state = MutableStateFlow(MarketUiState())
    val state: StateFlow<MarketUiState> = _state

    private val sources: List<MarketSource> = listOf(CustomrombaySource, LineageMirrorSource,
        SourceforgeSource)

    /** What each source last answered, so a source that is still pulling never drops the others' cards. */
    private val bySource = LinkedHashMap<String, List<MarketRom>>()
    private val errorsBySource = LinkedHashMap<String, String>()

    /** True while a pull is in flight; a second refresh waits instead of racing the first. */
    @Volatile private var refreshing = false

    private fun publish(loading: Boolean) {
        val roms = bySource.values.flatten()
        _state.value = MarketUiState(loading = loading, roms = roms, errors = errorsBySource.values.toList(),
            hasMore = CustomrombaySource.hasMore)
    }

    /**
     * Shows what is on disk at once and then pulls every source behind it. [force] skips the fresh-cache shortcut:
     * the sources are always asked, but a cached answer is already on screen while they answer.
     *
     * A source that fails only adds a line to [MarketUiState.errors]; nothing escapes this function, so a dead
     * source can never take the screen down with it. Every source that answers publishes its cards right away,
     * so a slow source never holds the fast ones back.
     */
    suspend fun refresh(ctx: Context, force: Boolean = false) {
        if (refreshing) {
            AppLog.i("Market", "refresh: a pull is already running")
            return
        }
        refreshing = true
        try {
            AppLog.i("Market", "refresh: pulling ${sources.size} sources (force=$force)")
            bySource.clear()
            errorsBySource.clear()
            // the stored answer goes on screen before the network is touched
            val cached = withContext(Dispatchers.IO) {
                sources.mapNotNull { source -> MarketCache.readIndex(ctx, source.id)?.let { source to it } }
            }
            val stale = cached.filter { !it.second.fresh(MarketCache.INDEX_TTL_MS) }.map { it.first.id }.toSet()
            if (!force && cached.isNotEmpty() && stale.isEmpty()) {
                cached.forEach { (source, entry) ->
                    bySource[source.id] = entry.value
                    AppLog.i("Market", "${source.label}: ${entry.value.size} ROMs from cache")
                }
                publish(loading = false)
                return
            }
            cached.forEach { (source, entry) -> bySource[source.id] = entry.value }
            // a stale cache is shown while its source is asked again; a fresh one only when the user forced it
            cached.filter { force || it.first.id in stale }.forEach { (source, entry) ->
                bySource[source.id] = entry.value
                AppLog.i("Market", "${source.label}: ${entry.value.size} ROMs from cache, refreshing")
            }
            publish(loading = true)

            withContext(Dispatchers.IO) {
                coroutineScope {
                    sources.map { source ->
                        async {
                            try {
                                val list = source.fetchIndex()
                                bySource[source.id] = list
                                errorsBySource.remove(source.id)
                                MarketCache.writeIndex(ctx, source.id, list)
                                AppLog.i("Market", "${source.label}: ${list.size} ROMs")
                            } catch (e: CancellationException) { throw e }
                            catch (e: Throwable) {
                                // a source that fails keeps whatever the cache holds for it; the error line says so
                                if (bySource[source.id].isNullOrEmpty()) errorsBySource[source.id] = "${source.label}: ${e.userMessage(ctx)}"
                                AppLog.e("Market", "${source.label} failed", e)
                            }
                            publish(loading = true)
                        }
                    }.forEach { it.await() }
                }
            }
            publish(loading = false)
            AppLog.i("Market", "refresh done: ${_state.value.roms.size} ROMs, ${errorsBySource.size} failed sources")
        } finally {
            refreshing = false
        }
    }

    /** The next customrombay batch: more device pages pulled live, appended to the list. */
    suspend fun loadMore(ctx: Context) {
        if (_state.value.loadingMore || !CustomrombaySource.hasMore) return
        _state.value = _state.value.copy(loadingMore = true)
        val more = try {
            withContext(Dispatchers.IO) { CustomrombaySource.nextBatch() }.orEmpty()
        } catch (e: CancellationException) { throw e }
        catch (e: Throwable) { AppLog.e("Market", "load more failed", e); emptyList() }
        AppLog.i("Market", "load more: ${more.size} ROMs")
        if (more.isNotEmpty()) {
            // a cached start resumes after the first batch, so a card that is already listed is never added twice
            val merged = (bySource[CustomrombaySource.id].orEmpty() + more).distinctBy { it.id }
            bySource[CustomrombaySource.id] = merged
            withContext(Dispatchers.IO) { MarketCache.writeIndex(ctx, CustomrombaySource.id, merged) }
        }
        _state.value = _state.value.copy(loadingMore = false, roms = bySource.values.flatten(),
            hasMore = CustomrombaySource.hasMore)
    }

    /**
     * Long description and downloadable files for one card. The stored list is returned at once when it is still
     * fresh, so coming back to a card never pulls its folder a second time.
     */
    suspend fun detail(ctx: Context, rom: MarketRom): MarketDetail = withContext(Dispatchers.IO) {
        val key = MarketCache.detailKeyOf(rom)
        MarketCache.readDetail(ctx, key)?.takeIf { it.fresh(MarketCache.DETAIL_TTL_MS) }?.let { entry ->
            AppLog.i("Market", "details of ${rom.name}: ${entry.value.size} files from cache")
            return@withContext detailOf(rom, entry.value)
        }
        val files = pullDetail(rom)
        MarketCache.writeDetail(ctx, key, files)
        detailOf(rom, files)
    }

    private suspend fun pullDetail(rom: MarketRom): List<MarketFile> = when (rom.sourceId) {
        LineageMirrorSource.id -> LineageMirrorSource.detail(rom.detailKey ?: rom.device)
        SourceforgeSource.id -> SourceforgeSource.detail(rom.detailKey ?: "", rom.detailPath.orEmpty())
        else -> emptyList()
    }

    private fun detailOf(rom: MarketRom, files: List<MarketFile>): MarketDetail = when (rom.sourceId) {
        LineageMirrorSource.id -> {
            val (version, android) = files.firstOrNull()?.let { LineageMirrorSource.versionInfo(it.name) }
                ?: ("" to "")
            MarketDetail(rom.copy(version = version, androidVersion = android),
                description = rom.description, notes = "", files = files)
        }
        else -> MarketDetail(rom, description = rom.description, notes = "", files = files)
    }
}
