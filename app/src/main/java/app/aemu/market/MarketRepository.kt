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
import java.util.concurrent.CopyOnWriteArrayList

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

    /**
     * Pulls every source at once. A source that fails only adds a line to [MarketUiState.errors]; nothing
     * escapes this function, so a dead source can never take the screen down with it. Every source that
     * answers publishes its cards right away, so a slow source never holds the fast ones back.
     */
    suspend fun refresh(ctx: Context) {
        AppLog.i("Market", "refresh: pulling ${sources.size} sources")
        _state.value = _state.value.copy(loading = true, errors = emptyList())
        // the sources answer side by side on IO threads: plain lists would be corrupted by concurrent adds
        val roms = CopyOnWriteArrayList<MarketRom>()
        val errors = CopyOnWriteArrayList<String>()
        val lock = Any()
        fun publish(loading: Boolean) = synchronized(lock) {
            _state.value = MarketUiState(loading = loading, roms = roms.toList(), errors = errors.toList(),
                hasMore = CustomrombaySource.hasMore)
        }
        try {
            // parsing a mirror listing is heavy work: keep it off the main thread
            withContext(Dispatchers.IO) {
                coroutineScope {
                    sources.map { source ->
                        async {
                            try {
                                val list = source.fetchIndex()
                                roms.addAll(list)
                                AppLog.i("Market", "${source.label}: ${list.size} ROMs")
                            } catch (e: CancellationException) { throw e }
                            catch (e: Throwable) {
                                errors += "${source.label}: ${e.userMessage(ctx)}"
                                AppLog.e("Market", "${source.label} failed", e)
                            }
                            publish(loading = true)
                        }
                    }.forEach { it.await() }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Throwable) {
            errors += e.userMessage(ctx)
            AppLog.e("Market", "refresh failed", e)
        }
        publish(loading = false)
        AppLog.i("Market", "refresh done: ${roms.size} ROMs, ${errors.size} failed sources")
    }

    /** The next customrombay batch: more device pages pulled live, appended to the list. */
    suspend fun loadMore() {
        if (_state.value.loadingMore || !CustomrombaySource.hasMore) return
        _state.value = _state.value.copy(loadingMore = true)
        val more = try {
            withContext(Dispatchers.IO) { CustomrombaySource.nextBatch() }.orEmpty()
        } catch (e: CancellationException) { throw e }
        catch (e: Throwable) { AppLog.e("Market", "load more failed", e); emptyList() }
        AppLog.i("Market", "load more: ${more.size} ROMs")
        _state.value = _state.value.copy(loadingMore = false,
            roms = _state.value.roms + more, hasMore = CustomrombaySource.hasMore)
    }

    /** Long description and downloadable files for one card, fetched live on open. */
    suspend fun detail(ctx: Context, rom: MarketRom): MarketDetail = withContext(Dispatchers.IO) {
        when (rom.sourceId) {
            LineageMirrorSource.id -> {
                val files = LineageMirrorSource.detail(rom.detailKey ?: rom.device)
                val (version, android) = files.firstOrNull()?.let { LineageMirrorSource.versionInfo(it.name) }
                    ?: ("" to "")
                MarketDetail(rom.copy(version = version, androidVersion = android),
                    description = rom.description, notes = "", files = files)
            }
            SourceforgeSource.id -> MarketDetail(rom,
                description = rom.description, notes = "",
                files = SourceforgeSource.detail(rom.detailKey ?: "", rom.detailPath.orEmpty()))
            else -> MarketDetail(rom, description = rom.description, notes = "", files = emptyList())
        }
    }
}
