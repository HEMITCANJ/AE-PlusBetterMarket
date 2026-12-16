package app.aemu.ui

import app.aemu.core.userMessage
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.aemu.AppPrefs
import app.aemu.R
import app.aemu.catalog.DownloadStatus
import app.aemu.catalog.RomDownloadService
import app.aemu.core.AppLog
import app.aemu.market.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RomMarketActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppPrefs.wrap(base))
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AppLog.i("Market", "market screen opened")
        setContent { AemuTheme { MarketScreen(::finish) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarketScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by MarketRepository.state.collectAsState()
    var revision by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(MarketSort.POPULARITY.name) }
    val sortMode = MarketSort.valueOf(sort)
    var detailRom by remember { mutableStateOf<MarketRom?>(null) }
    var proxyDialog by rememberSaveable { mutableStateOf(false) }
    var showLog by rememberSaveable { mutableStateOf(false) }
    // the in-app browser page and the card it pops up for a sourceforge link
    var browserOpen by rememberSaveable { mutableStateOf(false) }
    var browserRom by remember { mutableStateOf<MarketRom?>(null) }

    // the repository reports every failure in its state; nothing it throws may reach the composition
    // revision 0 is the first open: the stored list is shown at once and only stale sources are pulled again
    LaunchedEffect(revision) {
        try { MarketRepository.refresh(ctx, force = revision > 0) }
        catch (e: CancellationException) { throw e }
        catch (_: Throwable) { }
    }

    // a download button first checks the link: a file is handed to the importer, a web page opens in the browser
    val status by RomDownloadService.status.collectAsState()
    var dialogHidden by rememberSaveable { mutableStateOf(false) }
    val startDownload: (String) -> Unit = start@{ url ->
        val accelerated = SfProxy.wrap(url, AppPrefs.marketSfProxy(ctx))
        AppLog.i("Market", "download: $accelerated")
        if (!RomDownloadService.start(ctx, accelerated)) {
            android.widget.Toast.makeText(ctx, R.string.rom_dl_busy, android.widget.Toast.LENGTH_SHORT).show()
            return@start
        }
        dialogHidden = false
    }
    // while this screen is visible the service reports to it; otherwise it announces the result with a notification
    val life = LocalLifecycleOwner.current
    DisposableEffect(life) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) RomDownloadService.uiVisible = true
            else if (e == Lifecycle.Event.ON_STOP) RomDownloadService.uiVisible = false
        }
        RomDownloadService.uiVisible = life.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        life.lifecycle.addObserver(obs)
        onDispose { life.lifecycle.removeObserver(obs); RomDownloadService.uiVisible = false }
    }
    LaunchedEffect(status) {
        when (val s = status) {
            is DownloadStatus.Finished -> {
                RomDownloadService.consume()
                // the package stays in Download/AeDownload after the import: it is the user's file now
                ctx.startActivity(Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_IMPORT, s.file.absolutePath)
                    .putExtra(EXTRA_IMPORT_DELETE, false))
                (ctx as? android.app.Activity)?.finish()
            }
            is DownloadStatus.OpenInBrowser -> { RomDownloadService.consume(); openBrowser(ctx, s.url) }
            is DownloadStatus.Failed -> {
                RomDownloadService.consume()
                android.widget.Toast.makeText(ctx, ctx.getString(R.string.market_download_failed, s.message),
                    android.widget.Toast.LENGTH_LONG).show()
            }
            else -> {}
        }
    }

    if (showLog) {
        BackHandler { showLog = false }
        AppLogView(onClose = { showLog = false })
        return
    }

    val chips = remember(state.roms) {
        state.roms.flatMap { it.tags }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }.take(40)
    }
    val visible = remember(state.roms, query, filter, sort) {
        state.roms.asSequence()
            .filter { filter.isEmpty() || it.tags.contains(filter) || it.vendor == filter }
            .filter { query.isBlank() || it.name.contains(query, true) || it.device.contains(query, true) ||
                it.vendor.contains(query, true) || it.tags.any { tag -> tag.contains(query, true) } }
            .sortedWith(sortMode.comparator()).toList()
    }

    BackHandler(enabled = !browserOpen && (filter.isNotEmpty() || query.isNotEmpty())) {
        if (filter.isNotEmpty()) filter = "" else query = ""
    }

    if (browserOpen) {
        MarketBrowserScreen(MARKET_BROWSER_URL, onClose = { browserOpen = false },
            onRom = { browserRom = it })
    } else {
        Scaffold(topBar = {
            TopAppBar(title = {
                Column {
                    Text(stringResource(R.string.market_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.market_subtitle), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }, navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
            }, actions = {
                IconButton(onClick = { showLog = true }) { Icon(Icons.Rounded.Terminal, stringResource(R.string.log)) }
                IconButton(onClick = { proxyDialog = true }) { Icon(Icons.Rounded.Tune, stringResource(R.string.market_proxy)) }
                IconButton(onClick = { revision++ }, enabled = !state.loading) {
                    Icon(Icons.Rounded.Refresh, stringResource(R.string.market_refresh))
                }
            })
        }) { pad ->
            LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 320.dp),
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    MarketBrowserEntry(onOpen = { browserOpen = true })
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    TextField(value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.market_search_hint)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        shape = RoundedCornerShape(28.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                        modifier = Modifier.fillMaxWidth())
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(selected = filter.isEmpty(), onClick = { filter = "" },
                                label = { Text(stringResource(R.string.market_all)) },
                                leadingIcon = if (filter.isEmpty()) {
                                    { Icon(Icons.Rounded.Search, null, Modifier.size(16.dp)) }
                                } else null)
                        }
                        items(chips.size) { i ->
                            val chip = chips[i]
                            FilterChip(selected = filter == chip, onClick = { filter = if (filter == chip) "" else chip },
                                label = { Text(tagLabel(ctx, chip)) })
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.market_all_systems), style = MaterialTheme.typography.titleLarge)
                            Text(pluralStringResource(R.plurals.market_rom_count, visible.size, visible.size),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SortMenu(sortMode) { sort = it.name }
                    }
                }
                if (state.loading) item(span = { GridItemSpan(maxLineSpan) }) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (state.errors.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.market_load_failed, state.errors.joinToString(" · ")),
                                color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { revision++ }, enabled = !state.loading) {
                                Text(stringResource(R.string.market_retry))
                            }
                        }
                    }
                }
                if (!state.loading && visible.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(R.string.market_no_roms), Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // a stable key per card: a card that is still in the list is reused instead of rebuilt when the
                // list is re-sorted or another source publishes its cards
                items(visible, key = { it.id }, span = { GridItemSpan(1) }) { rom ->
                    MarketRomCard(rom,
                        onDetails = { detailRom = rom },
                        onDownload = { rom.downloadUrl?.let(startDownload) })
                }
                if (state.hasMore) item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        if (state.loadingMore) CircularProgressIndicator(Modifier.size(24.dp))
                        else TextButton(onClick = { scope.launch {
                            try { MarketRepository.loadMore(ctx) }
                            catch (e: CancellationException) { throw e }
                            catch (_: Throwable) { }
                        } }) {
                            Text(stringResource(R.string.market_load_more))
                        }
                    }
                }
            }
        }
    }

    detailRom?.let { rom -> MarketDetailSheet(rom, onDismiss = { detailRom = null }, onDownload = startDownload) }

    // a sourceforge link tapped in the in-app browser shows the market's own card instead of the website
    browserRom?.let { rom ->
        AlertDialog(
            onDismissRequest = { browserRom = null },
            title = { Text(stringResource(R.string.market_browser_card_title)) },
            text = {
                MarketRomCard(rom,
                    onDetails = { browserRom = null; detailRom = rom },
                    onDownload = { rom.downloadUrl?.let(startDownload) })
            },
            confirmButton = { TextButton(onClick = { browserRom = null }) { Text(stringResource(R.string.close)) } },
        )
    }

    if (proxyDialog) ProxyDialog(onDismiss = { proxyDialog = false })

    (status as? DownloadStatus.Running)?.takeIf { !dialogHidden }?.let { d ->
        AlertDialog(
            // no dismissing by a tap outside or Back: Hide or Cancel is the way out
            onDismissRequest = {},
            title = { Text(stringResource(if (d.name.isEmpty()) R.string.market_download_checking else R.string.market_download_title)) },
            text = { Column {
                if (d.name.isNotEmpty()) {
                    Text(d.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                }
                if (d.total > 0) LinearProgressIndicator(progress = { (d.done.toFloat() / d.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                if (d.name.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val sizes = if (d.total > 0) "${Formatter.formatShortFileSize(ctx, d.done)} / ${Formatter.formatShortFileSize(ctx, d.total)}"
                        else Formatter.formatShortFileSize(ctx, d.done)
                    Text(if (d.speed > 0) "$sizes (${Formatter.formatShortFileSize(ctx, d.speed)}/s)" else sizes,
                        style = MaterialTheme.typography.bodySmall)
                }
            } },
            // the download carries on in its notification while the dialog is hidden
            dismissButton = { TextButton(onClick = { dialogHidden = true }) { Text(stringResource(R.string.rom_dl_hide)) } },
            confirmButton = { TextButton(onClick = { RomDownloadService.cancel() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Status words of the customrombay tables get their translated form; everything else is a name and stays. */
@Composable
private fun tagLabel(ctx: Context, tag: String): String = when (tag) {
    "Official" -> stringResource(R.string.market_status_official)
    "Community" -> stringResource(R.string.market_status_community)
    "Discontinued" -> stringResource(R.string.market_status_discontinued)
    else -> tag
}

@Composable
private fun SortMenu(current: MarketSort, onPick: (MarketSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row {
        TextButton(onClick = { open = true }) {
            Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(current.label))
            Icon(Icons.Rounded.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MarketSort.entries.forEach { mode ->
                DropdownMenuItem(text = { Text(stringResource(mode.label)) },
                    onClick = { open = false; onPick(mode) })
            }
        }
    }
}

/** The ROM card: icon tile, name, vendor, version/size chips, tags, description and the details/download actions. */
@Composable
private fun MarketRomCard(rom: MarketRom, onDetails: () -> Unit, onDownload: () -> Unit) {
    val ctx = LocalContext.current
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Box {
            rom.dateMillis?.let { DateWatermark(it) }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(48.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Layers, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(rom.name, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(rom.vendor, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (rom.version.isNotBlank()) OutlinedChip(stringResource(R.string.market_version, rom.version))
                    rom.sizeBytes?.let { OutlinedChip(Formatter.formatShortFileSize(ctx, it)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rom.tags.take(3).forEach { tag -> FilledChip(tagLabel(ctx, tag)) }
                }
                if (rom.description.isNotBlank()) Text(rom.description, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDetails) {
                        Text(stringResource(R.string.market_details), style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton(onClick = onDownload, enabled = rom.downloadUrl != null,
                        shape = RoundedCornerShape(50)) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.market_download))
                    }
                }
            }
        }
    }
}

/** The big translucent month/day in the card corner, like a build stamp. */
@Composable
private fun DateWatermark(millis: Long) {
    // the two formatters are built once per card instead of on every recomposition while the list scrolls
    val stamp = remember(millis) {
        val date = Date(millis)
        SimpleDateFormat("MM", Locale.US).format(date) + "\n" + SimpleDateFormat("dd", Locale.US).format(date)
    }
    Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.BottomEnd) {
        Text(stamp, fontSize = 56.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
    }
}

@Composable
private fun OutlinedChip(text: String) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FilledChip(text: String) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The detail sheet: long text, install notes and every downloadable file, with the mirror to take them from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarketDetailSheet(rom: MarketRom, onDismiss: () -> Unit, onDownload: (String) -> Unit) {
    val ctx = LocalContext.current
    var detail by remember { mutableStateOf<MarketDetail?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var mirror by remember(rom.id) { mutableStateOf("") }
    LaunchedEffect(rom) {
        failure = null
        detail = try { MarketRepository.detail(ctx, rom) }
        catch (e: CancellationException) { throw e }
        catch (e: Throwable) {
            AppLog.e("Market", "details of ${rom.name} failed", e)
            failure = e.userMessage(ctx); null
        }
    }
    val d = detail
    val mirrorOptions = d?.files?.firstOrNull()?.mirrors.orEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.market_details_title), style = MaterialTheme.typography.titleLarge)
            Text(rom.name, style = MaterialTheme.typography.titleMedium)
            if (rom.device.isNotBlank()) Text(stringResource(R.string.market_device, rom.device),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val version = d?.rom?.version ?: rom.version
                if (version.isNotBlank()) OutlinedChip(stringResource(R.string.market_version, version))
                val android = d?.rom?.androidVersion ?: rom.androidVersion
                if (android.isNotBlank()) FilledChip("Android $android")
                rom.tags.take(4).forEach { tag -> FilledChip(tagLabel(ctx, tag)) }
            }
            val description = d?.description ?: rom.description
            if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.market_source, rom.sourceLabel), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (failure != null) Text(failure.orEmpty(), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)

            Text(stringResource(R.string.market_install_notes), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.market_install_generic), style = MaterialTheme.typography.bodyMedium)
            d?.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            if (d != null && d.files.isNotEmpty()) {
                Text(stringResource(R.string.market_files), style = MaterialTheme.typography.titleSmall)
                if (mirrorOptions.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.market_mirror), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    var open by remember { mutableStateOf(false) }
                    TextButton(onClick = { open = true }) {
                        Text(mirror.ifEmpty { mirrorOptions.first().label })
                        Icon(Icons.Rounded.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        mirrorOptions.forEach { option ->
                            DropdownMenuItem(text = { Text(option.label) },
                                onClick = { open = false; mirror = option.label })
                        }
                    }
                }
                d.files.forEach { file ->
                    val url = file.mirrors.firstOrNull { it.label == mirror }?.url ?: file.url
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                            val extras = listOfNotNull(file.sizeBytes?.let { Formatter.formatShortFileSize(ctx, it) },
                                file.dateMillis?.let { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it)) },
                                file.downloads?.let { stringResource(R.string.market_downloads, "%,d".format(it)) })
                            if (extras.isNotEmpty()) Text(extras.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onDownload(url) }) {
                            Icon(Icons.Rounded.Download, stringResource(R.string.market_download_rom, file.name))
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { (d?.rom ?: rom).downloadUrl?.let(onDownload) },
                    enabled = (d?.rom ?: rom).downloadUrl != null, shape = RoundedCornerShape(50)) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.market_download))
                }
                OutlinedButton(onClick = { (d?.rom ?: rom).infoUrl?.let { openBrowser(ctx, it) } },
                    enabled = (d?.rom ?: rom).infoUrl != null, shape = RoundedCornerShape(50)) {
                    Text(stringResource(R.string.market_open_source))
                }
                TextButton(onClick = { (d?.rom ?: rom).downloadUrl?.let { shareLink(ctx, it, rom.name) } }) {
                    Icon(Icons.Rounded.Share, stringResource(R.string.market_share_rom, rom.name))
                }
            }
        }
    }
}

/** SourceForge download acceleration: direct, through gh-proxy V6 or through the gh-proxy CDN mirror. */
@Composable
private fun ProxyDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var mode by rememberSaveable { mutableStateOf(AppPrefs.marketSfProxy(ctx)) }
    val options = listOf(SfProxy.DIRECT to R.string.market_proxy_direct,
        SfProxy.V6 to R.string.market_proxy_v6, SfProxy.CDN to R.string.market_proxy_cdn)
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.market_proxy)) },
        text = { Column {
            options.forEach { (value, label) ->
                Row(Modifier.fillMaxWidth().clickable {
                    mode = value; AppPrefs.setMarketSfProxy(ctx, value); onDismiss()
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == value, onClick = {
                        mode = value; AppPrefs.setMarketSfProxy(ctx, value); onDismiss()
                    })
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(label))
                }
            }
        } },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

private fun shareLink(ctx: Context, url: String, name: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, name)
        putExtra(Intent.EXTRA_TEXT, url)
    }
    try {
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) { }
}

/** The app log on the device itself: read, copy, clear. The newest part is what a failure is read from. */
@Composable
private fun AppLogView(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(AppLog.read().takeLast(64 * 1024)) }
    Surface(Modifier.fillMaxSize(), color = Color(0xF0101410), contentColor = Color(0xFFE2E3DD)) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.log), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { text = AppLog.read().takeLast(64 * 1024) }) {
                    Icon(Icons.Rounded.Refresh, stringResource(R.string.market_refresh))
                }
                IconButton(onClick = { copyLog(ctx, text) }) {
                    Icon(Icons.Rounded.ContentCopy, stringResource(R.string.log_copy))
                }
                IconButton(onClick = { AppLog.clear(); text = "" }) {
                    Icon(Icons.Rounded.Delete, stringResource(R.string.app_log_clear))
                }
                FilledTonalIconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.close)) }
            }
            Spacer(Modifier.height(8.dp))
            SelectionContainer {
                Text(text.ifEmpty { stringResource(R.string.app_log_empty) },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
            }
        }
    }
}

private fun copyLog(ctx: Context, text: String) {
    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
    cm.setPrimaryClip(android.content.ClipData.newPlainText("AEmulator log", text))
    android.widget.Toast.makeText(ctx, R.string.log_copied, android.widget.Toast.LENGTH_SHORT).show()
}
