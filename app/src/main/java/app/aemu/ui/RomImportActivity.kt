/* Added for AEmulator Plus, 2026-12-16: the "Add ROM package" wizard — one entry that replaces the separate
 * "Import firmware file" and "Firmware library" menus. Three steps: choose a file (or an installed ROM), choose the
 * partitions to import, import. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aemu.AppPrefs
import app.aemu.R
import app.aemu.core.GuestImage
import app.aemu.importer.ScannedPartition

/**
 * The one entry that replaces "Import firmware file" and "Firmware library": a three-step wizard.
 * Started with [EXTRA_IMPORT] (a downloaded ROM) it opens on that file and goes straight to the partition list.
 */
class RomImportActivity : ComponentActivity() {
    private val model: LibraryModel by viewModels()

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppPrefs.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val preset = intent?.getStringExtra(EXTRA_IMPORT)?.takeIf { it.isNotEmpty() }?.let { Uri.fromFile(java.io.File(it)) }
        setContent { AemuTheme { RomImportWizard(model, preset, onClose = ::finish, onOpen = { id ->
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(ACTION_BOOT, id))
            finish()
        }) } }
    }

    companion object {
        /** A file to open the wizard on (the market's finished download); the wizard then starts at the partition list. */
        const val EXTRA_IMPORT = "import"

        fun start(ctx: Context, file: java.io.File? = null) {
            ctx.startActivity(Intent(ctx, RomImportActivity::class.java).apply {
                if (file != null) putExtra(EXTRA_IMPORT, file.absolutePath)
            })
        }
    }
}

/** The default selection of a scanned package: everything the importer would have used before the wizard existed. */
private fun defaultSelection(parts: List<ScannedPartition>): Set<String> =
    parts.filter { !it.optional }.map { it.key }.toSet()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RomImportWizard(model: LibraryModel, preset: Uri?, onClose: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val images by model.images.collectAsState()
    val scan by model.scan.collectAsState()
    val imp by model.import.collectAsState()

    var step by rememberSaveable { mutableStateOf(if (preset != null) 1 else 0) }
    var uris by remember { mutableStateOf(listOfNotNull(preset)) }
    var name by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var ticked by remember { mutableStateOf(emptySet<String>()) }
    // a machine made from an installed ROM is a container: it goes straight to the import step
    var containerOf by remember { mutableStateOf<GuestImage?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
        if (picked.isNotEmpty()) { uris = picked; name = ""; step = 1; model.scan(picked) }
    }

    // the scan of the chosen file fills the list and the default ticks
    LaunchedEffect(scan.partitions) {
        if (scan.partitions.isNotEmpty()) ticked = defaultSelection(scan.partitions)
    }

    fun goBack() {
        when {
            step == 2 -> step = 1
            step == 1 -> { model.cancelScan(); model.clearScan(); uris = emptyList(); step = 0 }
            else -> onClose()
        }
    }
    BackHandler { goBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.ri_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.ri_step_of, step + 1, 3), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::goBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.ri_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            WizardBar(
                step = step,
                canGoOn = when (step) { 0 -> uris.isNotEmpty(); 1 -> scan.partitions.isNotEmpty() && ticked.isNotEmpty(); else -> false },
                busy = scan.scanning || imp.active,
                onBack = ::goBack,
                onNext = {
                    when (step) {
                        0 -> { model.scan(uris); step = 1 }
                        1 -> { model.import(uris, selection = ticked, name = name); step = 2 }
                    }
                },
                onClose = onClose,
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            StepRail(step)
            AnimatedContent(step, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "step") { current ->
                when (current) {
                    0 -> FileStep(
                        images = images.filter { it.baseId.isEmpty() },
                        chosen = uris,
                        name = name,
                        onName = { name = it },
                        onPick = { pick.launch(arrayOf("*/*")) },
                        onInstalled = { containerOf = it; step = 2 },
                    )
                    1 -> PartitionStep(
                        scan = scan,
                        query = query,
                        onQuery = { query = it },
                        ticked = ticked,
                        onToggle = { key, required ->
                            if (!required) ticked = if (key in ticked) ticked - key else ticked + key
                        },
                        onAll = { ticked = scan.partitions.map { it.key }.toSet() },
                        onNone = { ticked = scan.partitions.filter { it.required }.map { it.key }.toSet() },
                        onDefault = { ticked = defaultSelection(scan.partitions) },
                    )
                    else -> ImportStep(imp = imp, containerOf = containerOf, onOpen = onOpen, onClose = onClose)
                }
            }
        }
    }

    // a machine made from an installed ROM: the same dialog the library used to open
    containerOf?.let { src ->
        ContainerDialog(src, images, onDismiss = { containerOf = null; step = 0 },
            onCreate = { from, newName, copy, settings ->
                containerOf = null
                model.clone(from, newName, copy, settings)
            })
    }
}

/** The three step chips of the left rail, as the reference screens show them. */
@Composable
private fun StepRail(step: Int) {
    val labels = listOf(R.string.ri_step_file, R.string.ri_step_partitions, R.string.ri_step_import)
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, res ->
            val done = i < step
            val current = i == step
            Surface(
                shape = MaterialTheme.shapes.large,
                color = when { current -> MaterialTheme.colorScheme.secondaryContainer; done -> MaterialTheme.colorScheme.surfaceContainerLow; else -> MaterialTheme.colorScheme.surface },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(26.dp).clip(CircleShape)
                            .background(if (current || done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (done) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                        else Text("${i + 1}", style = MaterialTheme.typography.labelMedium,
                            color = if (current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(res), style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Step 1: the file to import, the machine's name, and the ROMs already installed. */
@Composable
private fun FileStep(
    images: List<GuestImage>,
    chosen: List<Uri>,
    name: String,
    onName: (String) -> Unit,
    onPick: () -> Unit,
    onInstalled: (GuestImage) -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.ri_pick_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.ri_pick_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                chosen.firstOrNull()?.lastPathSegment?.substringAfterLast('/')
                                    ?: stringResource(R.string.ri_pick_none),
                                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(stringResource(R.string.ri_pick_kinds), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        if (chosen.isEmpty()) Button(onClick = onPick, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.ri_pick_file)) }
                        else OutlinedButton(onClick = onPick, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.ri_pick_change)) }
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = onName,
                        label = { Text(stringResource(R.string.ri_vm_name)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.ri_parts_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
        }
        item {
            Column(Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.ri_installed_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.ri_installed_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (images.isEmpty()) {
            item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ri_installed_empty), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
            }
        } else {
            items(images, key = { it.id }) { img ->
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable { onInstalled(img) },
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(img.release.take(4), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(img.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${img.displayVersion} · ${Formatter.formatShortFileSize(ctx, img.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** Step 2: every partition in the package, with the ones to import ticked. */
@Composable
private fun PartitionStep(
    scan: ScanState,
    query: String,
    onQuery: (String) -> Unit,
    ticked: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    onAll: () -> Unit,
    onNone: () -> Unit,
    onDefault: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val visible = remember(scan.partitions, query) {
        if (query.isBlank()) scan.partitions else scan.partitions.filter { it.key.contains(query.trim(), true) || it.label.contains(query.trim(), true) }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.ri_parts_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.ri_parts_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(stringResource(R.string.ri_parts_search)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onAll) { Text(stringResource(R.string.ri_parts_all)) }
                TextButton(onClick = onNone) { Text(stringResource(R.string.ri_parts_none)) }
                TextButton(onClick = onDefault) { Text(stringResource(R.string.ri_parts_default)) }
                Spacer(Modifier.weight(1f))
                Text(stringResource(R.string.ri_parts_count, ticked.size, scan.partitions.size),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider()
        when {
            scan.scanning -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.ri_parts_scanning), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            scan.error != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.ri_parts_scan_failed, scan.error), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error)
            }
            scan.partitions.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.ri_parts_empty), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(visible, key = { it.key }) { part ->
                    PartitionRow(part, ticked = part.key in ticked || part.required,
                        onToggle = { onToggle(part.key, part.required) }, sizeText = { Formatter.formatShortFileSize(ctx, it) })
                }
            }
        }
    }
}

@Composable
private fun PartitionRow(part: ScannedPartition, ticked: Boolean, onToggle: () -> Unit, sizeText: (Long) -> String) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = ticked, onCheckedChange = { onToggle() }, enabled = !part.required)
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(part.key, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (part.required) {
                    Spacer(Modifier.width(8.dp))
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.errorContainer) {
                        Text(stringResource(R.string.ri_parts_required), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                if (part.optional) {
                    Spacer(Modifier.width(8.dp))
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Text(stringResource(R.string.ri_parts_optional), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
            val note = when {
                part.required -> stringResource(R.string.ri_parts_required_note)
                part.key == "boot" -> stringResource(R.string.ri_parts_boot_note)
                part.key == "recovery" -> stringResource(R.string.ri_parts_recovery_note)
                part.mount != null -> stringResource(R.string.ri_parts_mount, part.mount)
                else -> null
            }
            val details = buildList {
                if (part.size >= 0) add(sizeText(part.size))
                if (note != null) add(note)
                if (part.fromSuper) add(stringResource(R.string.ri_parts_from_super))
                if (part.duplicate) add(stringResource(R.string.ri_parts_duplicate))
            }.joinToString(" · ")
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
}

/** Step 3: the import itself. */
@Composable
private fun ImportStep(imp: ImportState, containerOf: GuestImage?, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                imp.error != null -> {
                    Icon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                    Text(stringResource(R.string.ri_import_failed), style = MaterialTheme.typography.titleMedium)
                    Text(imp.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                imp.active -> {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.ri_import_title), style = MaterialTheme.typography.titleMedium)
                    Text(imp.step, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (imp.progress in 0f..1f) LinearWavyProgressIndicator(progress = { imp.progress }, modifier = Modifier.fillMaxWidth())
                    else LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.ri_import_sub), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                imp.done != null -> {
                    Icon(Icons.Rounded.Android, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                    Text(stringResource(R.string.ri_import_done), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.ri_import_summary, imp.done.name, imp.done.displayVersion, imp.done.skin),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = { onOpen(imp.done.id) }, shape = MaterialTheme.shapes.medium) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ri_import_open))
                    }
                }
                else -> {
                    // a container of an installed ROM is being made: the dialog is up, nothing to show behind it
                    Text(containerOf?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** The bottom bar: back on the left, the step's action on the right. */
@Composable
private fun WizardBar(step: Int, canGoOn: Boolean, busy: Boolean, onBack: () -> Unit, onNext: () -> Unit, onClose: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = if (step == 0) onClose else onBack,
                enabled = !busy,
                shape = MaterialTheme.shapes.extraLarge,
            ) { Text(stringResource(if (step == 0) R.string.ri_close else R.string.ri_back)) }
            Button(
                onClick = onNext,
                enabled = canGoOn && !busy,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.weight(1f).height(52.dp),
            ) { Text(stringResource(if (step == 0) R.string.ri_next else R.string.ri_import_start)) }
        }
    }
}
