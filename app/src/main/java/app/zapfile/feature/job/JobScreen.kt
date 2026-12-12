package app.zapfile.feature.job

import app.zapfile.ui.titleText
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.work.Data
import androidx.work.WorkInfo
import app.zapfile.R
import app.zapfile.ui.design.rememberGlassState
import app.zapfile.ui.design.Spacing
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.GlassTone
import app.zapfile.ui.design.GlassSurface
import app.zapfile.ui.design.GlassState
import app.zapfile.ui.components.GlassTopBarSpace
import app.zapfile.ui.components.GlassTopBar
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import app.zapfile.convert.ConversionRunner
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.ui.FileActions
import app.zapfile.ui.failureMessageRes
import kotlinx.coroutines.launch
import java.util.UUID

private sealed interface JobWatch {
    data object Loading : JobWatch
    data class Answer(val info: WorkInfo?) : JobWatch
}

/**
 * A conversion in progress, then its result.
 * Leaving this screen does not stop the work: it carries on in the background.
 */
@Composable
fun JobScreen(
    workId: UUID,
    tool: Tool?,
    runner: ConversionRunner,
    onBack: () -> Unit,
    onConvertAnother: () -> Unit,
) {
    // Loading until WorkManager answers the first time; null after that means the job is gone.
    val watch by produceState<JobWatch>(JobWatch.Loading, workId) {
        runner.observe(workId).collect { value = JobWatch.Answer(it) }
    }

    // Looks: a calm page with soft colour glows; the cards and the top bar are frosted glass over it.
    val glass = rememberGlassState()
    val scroll = rememberScrollState()
    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
        LocalJobGlass provides glass,
    ) {
    Box(Modifier.fillMaxSize()) {
        JobBackground(glass)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + GlassTopBarSpace)
                .navigationBarsPadding()
                .padding(horizontal = Spacing.screenEdge, vertical = Spacing.m),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            val current = (watch as? JobWatch.Answer)?.info
            when {
                watch == JobWatch.Loading -> Working(0, onCancel = { runner.cancel(workId) })
                current == null -> Message(Icons.Outlined.Info, stringResource(R.string.job_gone), onBack)
                current.state == WorkInfo.State.SUCCEEDED && current.outputData.getBoolean(ConversionRunner.KEY_BATCH, false) -> {
                    val entries = remember(workId) { runner.batchResults(workId).orEmpty() }
                    BatchFinished(entries, onConvertAnother)
                }
                current.state == WorkInfo.State.SUCCEEDED -> Finished(current.outputData, tool?.kind == ToolKind.COMPRESS, onConvertAnother)
                current.state == WorkInfo.State.FAILED -> Failed(current.outputData, onBack)
                current.state == WorkInfo.State.CANCELLED -> Cancelled(onBack)
                else -> Working(
                    current.progress.getInt(ConversionRunner.KEY_PROGRESS, 0),
                    onCancel = { runner.cancel(workId) },
                    batchIndex = current.progress.getInt(ConversionRunner.KEY_BATCH_INDEX, -1),
                    batchTotal = current.progress.getInt(ConversionRunner.KEY_BATCH_TOTAL, 0),
                    batchName = current.progress.getString(ConversionRunner.KEY_BATCH_NAME),
                    onSkip = { runner.skipCurrent(workId) },
                )
            }
        }
        GlassTopBar(
            title = tool?.titleText().orEmpty(),
            glass = glass,
            scrolled = scroll.value > 0,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            },
        )
    }
    }
}

/** The glass this screen's cards blur (the page's background). */
internal val LocalJobGlass = staticCompositionLocalOf<GlassState?> { null }

/** A frosted card for the progress and the result. Solid when glass is off. */
@Composable
internal fun JobCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GlassSurface(
        state = LocalJobGlass.current,
        modifier = modifier.fillMaxWidth(),
        shape = Radii.extraLarge,
        cornerRadius = Radii.extraLargeDp,
        tone = GlassTone.Card,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.l),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
            content = content,
        )
    }
}

@Composable
private fun Working(
    percent: Int,
    onCancel: () -> Unit,
    batchIndex: Int = -1,
    batchTotal: Int = 0,
    batchName: String? = null,
    onSkip: () -> Unit = {},
) {
    val batch = batchIndex >= 0 && batchTotal > 1
    Spacer(Modifier.height(Spacing.s))
    JobCard {
    Text(stringResource(R.string.job_working), style = MaterialTheme.typography.headlineSmall)
    ProgressRing(percent)
    if (batch) {
        Text(stringResource(R.string.batch_working, batchIndex + 1, batchTotal), style = MaterialTheme.typography.titleMedium)
        batchName?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        OutlinedButton(onClick = onSkip, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.batch_skip)) }
    }
    Text(
        stringResource(R.string.job_leave_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    OutlinedButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(if (batch) R.string.batch_cancel_all else R.string.cancel))
    }
    }
}

@Composable
private fun Finished(data: Data, shrinks: Boolean, onConvertAnother: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uri = data.getString(ConversionRunner.KEY_OUTPUT_URI)?.toUri() ?: return
    val name = data.getString(ConversionRunner.KEY_OUTPUT_NAME).orEmpty()
    val mime = data.getString(ConversionRunner.KEY_OUTPUT_MIME) ?: "*/*"
    val before = data.getLong(ConversionRunner.KEY_SIZE_BEFORE, 0)
    val after = data.getLong(ConversionRunner.KEY_SIZE_AFTER, 0)
    val alreadySmall = data.getBoolean(ConversionRunner.KEY_ALREADY_SMALL, false)
    val inDownloads = data.getBoolean(ConversionRunner.KEY_IN_DOWNLOADS, false)
    // Extract Archive makes a folder, not one file.
    val isFolder = mime == DocumentsContract.Document.MIME_TYPE_DIR
    val fileCount = data.getInt(ConversionRunner.KEY_FILE_COUNT, 1)

    // "Save as": the person picks a place, then we copy the file there.
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { target ->
        if (target != null) scope.launch {
            val ok = FileActions.copy(context, uri, target)
            Toast.makeText(context, if (ok) R.string.saved_copy else R.string.save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    ResultIcon(Icons.Outlined.CheckCircle, MaterialTheme.colorScheme.primary, celebrate = true)
    JobCard {
    Text(stringResource(R.string.result_done), style = MaterialTheme.typography.headlineSmall)
    Text(name, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)

    // File details stay on a solid panel so they are easy to read.
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            SizeFact(stringResource(R.string.result_before), Formatter.formatShortFileSize(context, before), Modifier.weight(1f))
            SizeFact(stringResource(R.string.result_after), Formatter.formatShortFileSize(context, after), Modifier.weight(1f))
        }
        if (shrinks && !isFolder && before > 0 && after in 1 until before) {
            val saved = ((before - after) * 100 / before).toInt()
            Text(
                stringResource(R.string.result_smaller, saved),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
        }
    }
    Text(
        when {
            isFolder -> stringResource(R.string.result_extracted, fileCount, name)
            alreadySmall -> stringResource(R.string.result_already_small)
            inDownloads -> stringResource(R.string.result_saved_downloads)
            else -> stringResource(R.string.result_saved_app)
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )

    Button(onClick = { FileActions.open(context, uri, mime) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Icon(Icons.Outlined.FileOpen, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (isFolder) R.string.open_folder else R.string.open))
    }
    if (!isFolder) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { FileActions.share(context, uri, mime) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Share, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.share))
        }
        OutlinedButton(onClick = { saveAs.launch(name) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.SaveAlt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.save_as))
        }
    }
    TextButton(onClick = onConvertAnother) { Text(stringResource(R.string.convert_another)) }
    }
}

@Composable
private fun SizeFact(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun Failed(data: Data, onBack: () -> Unit) {
    Spacer(Modifier.height(Spacing.s))
    ResultIcon(Icons.Outlined.ErrorOutline, MaterialTheme.colorScheme.error, celebrate = false)
    JobCard {
    Text(stringResource(R.string.job_failed_title), style = MaterialTheme.typography.headlineSmall)
    Text(
        stringResource(failureMessageRes(data.getString(ConversionRunner.KEY_REASON))),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
    )
    Button(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.try_again)) }
    }
}

@Composable
private fun Cancelled(onBack: () -> Unit) {
    Spacer(Modifier.height(Spacing.s))
    ResultIcon(Icons.Outlined.DoNotDisturbOn, LocalContentColor.current, celebrate = false)
    JobCard {
    Text(stringResource(R.string.job_cancelled_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.job_cancelled_message), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    Button(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.back)) }
    }
}

@Composable
private fun Message(icon: ImageVector, text: String, onBack: () -> Unit) {
    Spacer(Modifier.height(Spacing.s))
    JobCard {
    Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp))
    Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    Button(onClick = onBack) { Text(stringResource(R.string.back)) }
    }
}
