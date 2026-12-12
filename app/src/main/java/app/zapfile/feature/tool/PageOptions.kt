package app.zapfile.feature.tool

import app.zapfile.ui.CoreText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.zapfile.R
import app.zapfile.convert.AiUpscaler
import app.zapfile.core.image.AiTiles
import app.zapfile.core.image.UpscaleMath
import app.zapfile.core.model.PageTools
import app.zapfile.core.options.Bundle
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.ImageDpis
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.PageRotations
import app.zapfile.core.options.SplitMode
import app.zapfile.core.options.UpscaleFactors
import app.zapfile.core.options.UpscaleMethod
import app.zapfile.core.pdf.PageChecks
import app.zapfile.core.pdf.PageRanges
import app.zapfile.core.pdf.PageSelection

/** What the screen knows about the picked file, for the page and picture settings. */
data class FileFacts(
    val pageCount: Int?,
    val imageWidth: Int?,
    val imageHeight: Int?,
    val durationSeconds: Double? = null,
    val sheetNames: List<String> = emptyList(),
)

/** How many pages at a time Split PDF offers for "every few pages". */
private val SplitEveryChoices = listOf(2, 3, 4, 5, 10)

/** Settings for the PDF page tools, PDF to pictures and Enlarge Picture. */
@Composable
internal fun PageToolOptions(
    toolId: String,
    groups: Set<OptionGroup>,
    options: ConversionOptions,
    facts: FileFacts,
    onChange: (ConversionOptions) -> Unit,
    onOrganize: () -> Unit,
) {
    val pageCount = facts.pageCount
    if (pageCount != null && (OptionGroup.SPLIT in groups || OptionGroup.PAGE_RANGE in groups || OptionGroup.PAGE_ROTATE in groups ||
            OptionGroup.PDF_EXPORT in groups || OptionGroup.PAGE_ORGANIZER in groups)
    ) {
        Text(pluralStringResource(R.plurals.pdf_page_count, pageCount, pageCount), style = MaterialTheme.typography.labelLarge)
    }

    if (OptionGroup.SPLIT in groups) {
        Choice(
            label = R.string.option_split_how,
            choices = listOf(SplitMode.EACH_PAGE, SplitMode.EVERY_N, SplitMode.RANGES),
            selected = options.splitMode,
            text = {
                when (it) {
                    SplitMode.EACH_PAGE -> R.string.split_each_page
                    SplitMode.EVERY_N -> R.string.split_every_n
                    SplitMode.RANGES -> R.string.split_ranges
                }
            },
            onSelect = { onChange(options.copy(splitMode = it)) },
        )
        when (options.splitMode) {
            SplitMode.EVERY_N -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SplitEveryChoices.forEach { n ->
                    FilterChip(
                        selected = options.splitEvery == n,
                        onClick = { onChange(options.copy(splitEvery = n)) },
                        label = { Text(stringResource(R.string.split_every_value, n)) },
                    )
                }
            }
            SplitMode.RANGES -> {
                PagesField(options.pageRanges, pageCount, R.string.pages_to_split, onValue = { onChange(options.copy(pageRanges = it)) })
                SmallHint(stringResource(R.string.split_ranges_hint))
            }
            SplitMode.EACH_PAGE -> Unit
        }
        PageChecks.splitCount(options, pageCount)?.takeIf { it > 1 }?.let { count ->
            SmallHint(pluralStringResource(R.plurals.split_makes, count, count))
        }
        BundleChoice(options, onChange)
    }

    if (OptionGroup.PAGE_RANGE in groups) {
        val delete = toolId == PageTools.DELETE
        PagesField(
            options.pageRanges, pageCount,
            if (delete) R.string.pages_to_delete else R.string.pages_to_keep,
            onValue = { onChange(options.copy(pageRanges = it)) },
        )
        SmallHint(stringResource(R.string.pages_field_hint))
    }

    if (OptionGroup.PAGE_ROTATE in groups) {
        Choice(
            label = R.string.option_rotate_pages,
            choices = PageRotations,
            selected = options.pageRotation,
            text = {
                when (it) {
                    90 -> R.string.page_turn_right
                    270 -> R.string.page_turn_left
                    else -> R.string.page_turn_around
                }
            },
            onSelect = { onChange(options.copy(pageRotation = it)) },
        )
        WhichPages(options, pageCount, onChange)
    }

    if (OptionGroup.PAGE_ORGANIZER in groups) {
        if (options.pageEdits.isNotEmpty()) {
            val removed = (pageCount ?: options.pageEdits.size) - options.pageEdits.size
            val turned = options.pageEdits.count { it.rotation % 360 != 0 }
            SmallHint(stringResource(R.string.organize_summary, options.pageEdits.size, removed.coerceAtLeast(0), turned))
        }
        FilledTonalButton(onClick = onOrganize, enabled = pageCount != null, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.GridView, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.organize_open))
        }
        if (pageCount == null) SmallHint(stringResource(R.string.organize_cant_preview))
    }

    if (OptionGroup.PDF_EXPORT in groups) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.option_picture_sharpness), style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ImageDpis.forEachIndexed { index, dpi ->
                    SegmentedButton(
                        selected = options.imageDpi == dpi,
                        onClick = { onChange(options.copy(imageDpi = dpi)) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = ImageDpis.size),
                    ) {
                        Text(
                            stringResource(
                                when (dpi) {
                                    96 -> R.string.dpi_screen
                                    150 -> R.string.dpi_good
                                    else -> R.string.dpi_print
                                },
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            SmallHint(stringResource(R.string.dpi_hint, options.imageDpi))
        }
        if (pageCount != 1) {
            WhichPages(options, pageCount, onChange)
            BundleChoice(options, onChange)
        }
    }

    if (OptionGroup.UPSCALE in groups) {
        val width = facts.imageWidth
        val height = facts.imageHeight
        Choice(
            label = R.string.option_enlarge_mode,
            choices = listOf(true, false),
            selected = options.upscaleAi,
            text = { if (it) R.string.enlarge_ai else R.string.enlarge_fast },
            onSelect = { onChange(options.copy(upscaleAi = it)) },
        )
        SmallHint(stringResource(if (options.upscaleAi) R.string.enlarge_ai_hint else R.string.enlarge_fast_hint))
        if (options.upscaleAi && width != null && height != null) {
            val context = LocalContext.current
            val seconds = AiTiles.count(width, height) * AiUpscaler.msPerTile(context) / 1000
            val text = when {
                seconds < 60 -> stringResource(R.string.enlarge_ai_time_seconds, seconds.coerceAtLeast(1))
                else -> pluralStringResource(R.plurals.enlarge_ai_time_minutes, ((seconds + 59) / 60).toInt(), ((seconds + 59) / 60).toInt())
            }
            if (seconds >= 120) Note(text) else SmallHint(text)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.option_enlarge_by), style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                UpscaleFactors.forEachIndexed { index, factor ->
                    SegmentedButton(
                        selected = options.upscaleFactor == factor,
                        onClick = { onChange(options.copy(upscaleFactor = factor)) },
                        enabled = width == null || height == null || UpscaleMath.fits(width, height, factor),
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = UpscaleFactors.size),
                    ) { Text(stringResource(R.string.enlarge_factor, factor), maxLines = 1) }
                }
            }
            if (width != null && height != null) {
                val (w, h) = UpscaleMath.target(width, height, options.upscaleFactor)
                SmallHint(stringResource(R.string.enlarge_result_size, width, height, w, h))
                val largest = UpscaleMath.largestFactor(width, height)
                if (largest != null && largest < UpscaleFactors.max()) {
                    SmallHint(stringResource(R.string.enlarge_limited, largest))
                }
            }
        }
        if (!options.upscaleAi) {
            Choice(
                label = R.string.option_enlarge_method,
                choices = UpscaleMethod.entries,
                selected = options.upscaleMethod,
                text = { if (it == UpscaleMethod.LANCZOS) R.string.enlarge_lanczos else R.string.enlarge_bicubic },
                onSelect = { onChange(options.copy(upscaleMethod = it)) },
            )
            SmallHint(stringResource(R.string.enlarge_method_hint))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.enlarge_sharpen), style = MaterialTheme.typography.labelLarge)
                    SmallHint(stringResource(R.string.enlarge_sharpen_hint))
                }
                Switch(checked = options.upscaleSharpen, onCheckedChange = { onChange(options.copy(upscaleSharpen = it)) })
            }
        }
    }
}

/** "All pages" or "Only some pages", with the pages box for the second. */
@Composable
private fun WhichPages(options: ConversionOptions, pageCount: Int?, onChange: (ConversionOptions) -> Unit) {
    Choice(
        label = R.string.option_which_pages,
        choices = listOf(true, false),
        selected = options.allPages,
        text = { if (it) R.string.pages_all else R.string.pages_some },
        onSelect = { onChange(options.copy(allPages = it)) },
    )
    if (!options.allPages) {
        PagesField(options.pageRanges, pageCount, R.string.pages_to_use, onValue = { onChange(options.copy(pageRanges = it)) })
        SmallHint(stringResource(R.string.pages_field_hint))
    }
}

/** One ZIP file, or straight into a folder. */
@Composable
private fun BundleChoice(options: ConversionOptions, onChange: (ConversionOptions) -> Unit) {
    Choice(
        label = R.string.option_bundle,
        choices = Bundle.entries,
        selected = options.bundle,
        text = { if (it == Bundle.ZIP) R.string.bundle_zip else R.string.bundle_folder },
        onSelect = { onChange(options.copy(bundle = it)) },
    )
    SmallHint(stringResource(if (options.bundle == Bundle.ZIP) R.string.bundle_zip_hint else R.string.bundle_folder_hint))
}

/** The box for typing pages like "1-3, 5". Says straight away if something is wrong. */
@Composable
private fun PagesField(value: String, pageCount: Int?, label: Int, onValue: (String) -> Unit) {
    val problem = if (value.isBlank() || pageCount == null) null else (PageRanges.parse(value, pageCount) as? PageSelection.Problem)?.let { CoreText.problem(LocalContext.current, it) }
    OutlinedTextField(
        value = value,
        onValueChange = { typed -> onValue(typed.filter { it.isDigit() || it in " ,;-–—" || it.isLetter() }.take(200)) },
        label = { Text(stringResource(label)) },
        placeholder = { Text(stringResource(R.string.pages_placeholder)) },
        singleLine = true,
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun SmallHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
