package app.zapfile.feature.tool

import app.zapfile.ui.design.CardTransition
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.sharedContainer
import app.zapfile.ui.CoreText
import app.zapfile.ui.descriptionText
import app.zapfile.ui.labelText
import app.zapfile.ui.subtitleText
import app.zapfile.ui.titleText
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.zapfile.R
import app.zapfile.ui.FavouriteButton
import app.zapfile.convert.ConversionRunner
import app.zapfile.convert.EngineRegistry
import app.zapfile.convert.FileInspector
import app.zapfile.convert.PickedFile
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.options.Bundle
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.makesManyFiles
import app.zapfile.core.pdf.PageChecks
import app.zapfile.core.pdf.PageRanges
import app.zapfile.core.pdf.PageSelection
import app.zapfile.core.options.minFiles
import app.zapfile.core.options.optionGroups
import app.zapfile.core.options.MAX_BATCH_FILES
import app.zapfile.core.options.supportsBatch
import app.zapfile.core.options.takesManyFiles
import app.zapfile.ui.actionRes
import app.zapfile.ui.components.ToolIcon
import app.zapfile.ui.labelRes
import kotlinx.serialization.json.Json
import java.util.UUID

/** Keeps the chosen options when the phone is turned or the app is paused. */
private val OptionsSaver = Saver<ConversionOptions, String>(
    save = { Json.encodeToString(ConversionOptions.serializer(), it) },
    restore = { runCatching { Json.decodeFromString(ConversionOptions.serializer(), it) }.getOrNull() },
)

/**
 * One tool's screen: what it does, then pick a file, check it fits, choose options and start.
 * Everything about the tool (inputs, output, quality, warnings) comes from the matrix.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScreen(
    tool: Tool?,
    matrix: ConversionMatrix,
    engines: EngineRegistry,
    runner: ConversionRunner,
    initialUris: List<String>,
    onBack: () -> Unit,
    onOpenTool: (toolId: String, uris: List<String>) -> Unit,
    onStarted: (workId: UUID) -> Unit,
) {
    Scaffold(
        // Grows out of the card or row that was tapped (looks only).
        modifier = Modifier.sharedContainer(tool?.let { CardTransition.keyFor(it.id) }, Radii.medium),
        topBar = {
            TopAppBar(
                title = { Text(tool?.titleText().orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { if (tool != null) FavouriteButton(tool.id) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (tool != null) {
                ToolDetails(tool)
                ToolWork(tool, matrix, engines, runner, initialUris, onOpenTool, onStarted)
            }
        }
    }
}

/** The top part: icon, what it does, what goes in and out, and any warnings. */
@Composable
private fun ToolDetails(tool: Tool) {
    ToolIcon(tool)
    Text(text = tool.subtitleText(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Fact(
                stringResource(R.string.tool_works_with),
                if (tool.anyFile) stringResource(R.string.tool_any_files) else tool.inputs.map { it.labelText() }.joinToString(stringResource(R.string.list_separator)),
            )
            Fact(
                stringResource(R.string.tool_creates),
                when {
                    tool.kind == ToolKind.EXTRACT -> stringResource(R.string.tool_creates_folder)
                    else -> tool.output?.labelText() ?: stringResource(R.string.tool_same_type)
                },
            )
            Fact(stringResource(R.string.tool_quality), stringResource(tool.fidelity.labelRes()))
        }
    }
    CoreText.notes(LocalContext.current, tool)?.let { Note(it) }
    if (tool.minSdk > Build.VERSION.SDK_INT) Note(stringResource(R.string.tool_needs_newer_android))
}

/** The bottom part: picking files, checking them, options and the start button. */
@Composable
private fun ToolWork(
    tool: Tool,
    matrix: ConversionMatrix,
    engines: EngineRegistry,
    runner: ConversionRunner,
    initialUris: List<String>,
    onOpenTool: (String, List<String>) -> Unit,
    onStarted: (UUID) -> Unit,
) {
    val context = LocalContext.current
    val sdk = Build.VERSION.SDK_INT
    val many = tool.takesManyFiles || tool.supportsBatch
    val batch = !tool.takesManyFiles && tool.supportsBatch

    if (!engines.isReady(tool) || tool.minSdk > sdk) {
        if (!engines.isReady(tool)) Note(stringResource(R.string.tool_coming_next_update))
        BigButton(stringResource(R.string.choose_file), enabled = false, onClick = {})
        return
    }

    var uris by rememberSaveable { mutableStateOf(initialUris) }
    var options by rememberSaveable(stateSaver = OptionsSaver) { mutableStateOf(ConversionOptions()) }
    var askedForNotifications by rememberSaveable { mutableStateOf(false) }

    // Look at each new file once: name, size and what it really is.
    val inspected = remember { mutableStateMapOf<String, PickedFile>() }
    LaunchedEffect(uris) {
        uris.filterNot { it in inspected }.forEach { inspected[it] = FileInspector.inspect(context, it.toUri()) }
    }
    val files = uris.mapNotNull { inspected[it] }
    val checking = files.size < uris.size
    fun fits(file: PickedFile) = file.readable && (tool.anyFile || (file.format != null && matrix.accepts(tool, file.format, sdk)))

    // The system file picker, showing only files this tool can use. No storage permission needed.
    val mimeTypes = remember(tool) {
        if (tool.anyFile) return@remember arrayOf("*/*")
        val types = tool.inputs.flatMap { it.mimeTypes }.toMutableList()
        // Old .doc files are shown too, so picking one gives a kind explanation instead of an invisible file.
        if (FileFormat.DOCX in tool.inputs) types += "application/msword"
        // Phones often label 7Z and GZ files as "unknown data"; show those too, the app checks them anyway.
        if (tool.kind == ToolKind.EXTRACT) types += "application/octet-stream"
        types.distinct().toTypedArray()
    }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            uris = listOf(uri.toString())
            options = options.copy(pageEdits = emptyList()) // page changes belong to the old file
        }
    }
    var showOrganizer by rememberSaveable { mutableStateOf(false) }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
        if (picked.isNotEmpty()) uris = (uris + picked.map { it.toString() }).distinct()
    }
    val pick = { if (many) pickMany.launch(mimeTypes) else pickOne.launch(mimeTypes) }

    val start = { chosen: ConversionOptions ->
        val id = runner.start(tool, files, chosen)
        onStarted(id)
    }
    // Extract Archive: the person picks the folder to unpack into. The app keeps permission to write there.
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val chosen = options.copy(destinationFolder = tree.toString())
            options = chosen
            start(chosen)
        }
    }
    // Android 13+ asks once whether the app may show the progress notification. Either answer is fine.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start(options) }
    val onStart = {
        val needsAsking = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedForNotifications &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        val onlyFile = files.singleOrNull()
        val intoFolder = tool.makesManyFiles && options.bundle == Bundle.FOLDER && onlyFile?.pageCount != 1
        when {
            tool.kind == ToolKind.EXTRACT || intoFolder -> pickFolder.launch(null)
            needsAsking -> {
                askedForNotifications = true
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> start(options)
        }
    }

    if (uris.isEmpty()) {
        BigButton(stringResource(if (many) R.string.choose_files else R.string.choose_file), onClick = pick)
        return
    }

    // The chosen files.
    FilesCard(
        files = files,
        checking = checking,
        many = many,
        movable = many && !batch,
        fits = ::fits,
        onMove = { from, to ->
            uris = uris.toMutableList().apply { add(to, removeAt(from)) }
        },
        onRemove = { index -> uris = uris.toMutableList().apply { removeAt(index) } },
    )
    if (checking) return

    val single = files.singleOrNull()
    val allFit = files.isNotEmpty() && files.all(::fits)
    when {
        !many && single != null && !fits(single) -> Mismatch(single, tool, matrix, engines, sdk, onOpenTool)
        many && !allFit -> Note(stringResource(R.string.files_some_dont_fit))
        batch && files.size > MAX_BATCH_FILES -> Note(stringResource(R.string.batch_too_many, MAX_BATCH_FILES), isProblem = true)
        batch && files.size > 1 -> Hint(stringResource(R.string.batch_hint, files.size))
        many && files.size > 1 -> Hint(stringResource(R.string.file_order_hint))
    }

    if (many) {
        OutlinedButton(onClick = pick, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_more_files))
        }
    } else {
        TextButton(onClick = pick) { Text(stringResource(R.string.choose_other_file)) }
    }

    if (allFit) {
        val facts = FileFacts(single?.pageCount, single?.imageWidth, single?.imageHeight, single?.durationSeconds, single?.sheetNames.orEmpty())
        ToolOptionsCard(
            groups = tool.optionGroups,
            options = options,
            onChange = { options = it },
            toolId = tool.id,
            facts = facts,
            onOrganize = { showOrganizer = true },
        )
        if (files.size < tool.minFiles) Hint(stringResource(R.string.merge_needs_two))
        val problem = PageChecks.check(tool, options, facts.pageCount, facts.imageWidth, facts.imageHeight)
        // A wrong page list is already shown in red under the pages box; other problems are said here.
        val shownInField = options.pageRanges.isNotBlank() && facts.pageCount != null &&
            PageRanges.parse(options.pageRanges, facts.pageCount) is PageSelection.Problem
        if (problem != null && !shownInField) Hint(CoreText.problem(LocalContext.current, problem))
        BigButton(
            text = stringResource(tool.actionRes(options)),
            enabled = files.size >= tool.minFiles && problem == null && files.size <= MAX_BATCH_FILES,
            onClick = onStart,
        )
        if (showOrganizer && single != null) {
            PageOrganizer(
                uri = single.uri,
                initial = options.pageEdits,
                onDone = { edits ->
                    options = options.copy(pageEdits = edits)
                    showOrganizer = false
                },
                onDismiss = { showOrganizer = false },
            )
        }
    }
}

/** The list of chosen files. With several files, each can be moved or removed. */
@Composable
private fun FilesCard(
    files: List<PickedFile>,
    checking: Boolean,
    many: Boolean,
    /** False for batches: each file is converted on its own, so the order doesn't matter. */
    movable: Boolean,
    fits: (PickedFile) -> Boolean,
    onMove: (from: Int, to: Int) -> Unit,
    onRemove: (Int) -> Unit,
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        files.forEachIndexed { index, file ->
            val ok = fits(file)
            val details = buildList {
                file.format?.let { add(CoreText.formatLabel(context, it)) }
                file.pageCount?.let { add(context.resources.getQuantityString(R.plurals.pdf_page_count, it, it)) }
                if (file.imageWidth != null && file.imageHeight != null) add("${file.imageWidth} × ${file.imageHeight}")
                if (file.size >= 0) add(Formatter.formatShortFileSize(context, file.size))
            }.joinToString(" · ")
            ListItem(
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                leadingContent = {
                    Icon(
                        if (ok) Icons.AutoMirrored.Outlined.InsertDriveFile else Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                },
                headlineContent = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(if (ok || !many) details else stringResource(R.string.file_doesnt_fit))
                },
                trailingContent = if (many) {
                    {
                        Row {
                            if (movable) {
                                IconButton(onClick = { onMove(index, index - 1) }, enabled = index > 0) {
                                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = stringResource(R.string.file_move_up))
                                }
                                IconButton(onClick = { onMove(index, index + 1) }, enabled = index < files.lastIndex) {
                                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = stringResource(R.string.file_move_down))
                                }
                            }
                            IconButton(onClick = { onRemove(index) }) {
                                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.file_remove))
                            }
                        }
                    }
                } else {
                    null
                },
            )
        }
        if (checking) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.file_checking))
            }
        }
    }
}

/** The file does not fit this tool: say why, kindly, and offer the tools that do fit. */
@Composable
private fun Mismatch(
    file: PickedFile,
    tool: Tool,
    matrix: ConversionMatrix,
    engines: EngineRegistry,
    sdk: Int,
    onOpenTool: (String, List<String>) -> Unit,
) {
    val format = file.format
    val message = when {
        !file.readable -> stringResource(R.string.file_unreadable)
        file.oldOfficeFile -> stringResource(R.string.file_old_word)
        format == null -> stringResource(R.string.file_unknown_type)
        format.minSdkToRead > sdk -> stringResource(R.string.file_needs_newer_android, format.labelText())
        else -> stringResource(R.string.file_wrong_type, format.descriptionText(), tool.titleText(), joinWithOr(tool.inputs.map { it.labelText() }))
    }
    Note(message, isProblem = true)

    if (format == null || !file.readable) return
    val others = matrix.toolsFor(format, sdk).filter { it.id != tool.id }
    if (others.isEmpty()) {
        Hint(stringResource(R.string.file_no_tools))
        return
    }
    Text(
        stringResource(R.string.file_try_these),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.fillMaxWidth(),
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        others.forEach { other ->
            ListItem(
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                leadingContent = { ToolIcon(other) },
                headlineContent = { Text(other.titleText()) },
                supportingContent = {
                    Text(if (engines.isReady(other)) other.subtitleText() else stringResource(R.string.tool_coming_short))
                },
                modifier = Modifier.clickable { onOpenTool(other.id, listOf(file.uri.toString())) },
            )
        }
    }
}

/** "JPG, PNG or HEIC" */
@Composable
private fun joinWithOr(labels: List<String>): String {
    if (labels.size <= 1) return labels.joinToString()
    return labels.dropLast(1).joinToString(stringResource(R.string.list_separator)) + " " + stringResource(R.string.or_word) + " " + labels.last()
}

@Composable
private fun BigButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
    ) {
        Icon(Icons.Outlined.FileOpen, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A calm, plain-language heads-up. Never a pop-up. */
@Composable
internal fun Note(text: String, isProblem: Boolean = false) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (isProblem) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        } else {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (isProblem) Icons.Outlined.ErrorOutline else Icons.Outlined.Info, contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
