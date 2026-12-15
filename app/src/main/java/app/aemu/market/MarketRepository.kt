package app.aemu.market

import android.content.Context
import app.aemu.core.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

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

    private val sources: List<MarketSource> = listOf(CustomrombaySource, CustomromWorldSource,
        LineageMirrorSource, SourceforgeSource)

    /** Pulls every source at once. A source that fails only adds a line to [MarketUiState.errors]. */
    suspend fun refresh(ctx: Context) {
        _state.value = _state.value.copy(loading = true, errors = emptyList())
        val roms = mutableListOf<MarketRom>()
        val errors = mutableListOf<String>()
        coroutineScope {
            sources.map { source ->
                async {
                    try { roms.addAll(source.fetchIndex()) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { errors += "${source.label}: ${e.userMessage(ctx)}" }
                }
            }.forEach { it.await() }
        }
        _state.value = MarketUiState(loading = false, roms = roms.toList(), errors = errors.toList(),
            hasMore = CustomrombaySource.hasMore)
    }

    /** The next customrombay batch: more device pages pulled live, appended to the list. */
    suspend fun loadMore() {
        if (_state.value.loadingMore || !CustomrombaySource.hasMore) return
        _state.value = _state.value.copy(loadingMore = true)
        val more = runCatching { CustomrombaySource.nextBatch() }.getOrNull().orEmpty()
        _state.value = _state.value.copy(loadingMore = false,
            roms = _state.value.roms + more, hasMore = CustomrombaySource.hasMore)
    }

    /** Long description and downloadable files for one card, fetched live on open. */
    suspend fun detail(ctx: Context, rom: MarketRom): MarketDetail {
        return when (rom.sourceId) {
            LineageMirrorSource.id -> {
                val files = LineageMirrorSource.detail(rom.detailKey ?: rom.device)
                val (version, android) = files.firstOrNull()?.let { LineageMirrorSource.versionInfo(it.name) }
                    ?: ("" to "")
                MarketDetail(rom.copy(version = version, androidVersion = android),
                    description = rom.description, notes = "", files = files)
            }
            SourceforgeSource.id -> MarketDetail(rom,
                description = rom.description, notes = "", files = SourceforgeSource.detail(rom.detailKey ?: ""))
            else -> MarketDetail(rom, description = rom.description, notes = "", files = emptyList())
        }
    }
}
