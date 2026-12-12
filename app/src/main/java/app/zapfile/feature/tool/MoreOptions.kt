package app.zapfile.feature.tool

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.zapfile.R
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.GifMath
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.PageMargin
import app.zapfile.core.options.SvgWidths
import app.zapfile.core.options.TableLayout
import app.zapfile.core.options.TextFontSizes
import kotlin.math.roundToInt

/** Settings for the Phase 4 tools: GIF, tables, text, SVG and PDF to Excel. */
@Composable
internal fun MoreToolOptions(
    groups: Set<OptionGroup>,
    options: ConversionOptions,
    facts: FileFacts,
    onChange: (ConversionOptions) -> Unit,
) {
    if (OptionGroup.GIF in groups) GifOptions(options, facts, onChange)

    if (OptionGroup.TABLE_PDF in groups) {
        Choice(
            label = R.string.option_table_layout,
            choices = listOf(TableLayout.FIT_WIDTH, TableLayout.PORTRAIT, TableLayout.LANDSCAPE),
            selected = options.tableLayout,
            text = {
                when (it) {
                    TableLayout.FIT_WIDTH -> R.string.table_fit_width
                    TableLayout.PORTRAIT -> R.string.orientation_portrait
                    TableLayout.LANDSCAPE -> R.string.orientation_landscape
                }
            },
            onSelect = { onChange(options.copy(tableLayout = it)) },
        )
        SmallHint(
            stringResource(if (options.tableLayout == TableLayout.FIT_WIDTH) R.string.table_fit_width_hint else R.string.table_split_hint),
        )
    }

    if (OptionGroup.SHEET_PICK in groups && facts.sheetNames.size > 1) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.option_sheet), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                facts.sheetNames.forEachIndexed { index, name ->
                    FilterChip(
                        selected = options.sheetIndex == index,
                        onClick = { onChange(options.copy(sheetIndex = index)) },
                        label = { Text(name) },
                    )
                }
            }
            SmallHint(stringResource(R.string.sheet_hint))
        }
    }

    if (OptionGroup.TEXT_PDF in groups) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.option_text_size), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextFontSizes.forEach { size ->
                    FilterChip(
                        selected = options.textFontSize == size,
                        onClick = { onChange(options.copy(textFontSize = size)) },
                        label = { Text(stringResource(R.string.text_size_value, size)) },
                    )
                }
            }
        }
        Choice(
            label = R.string.option_margin,
            choices = PageMargin.entries,
            selected = options.pageMargin,
            text = {
                when (it) {
                    PageMargin.NONE -> R.string.margin_none
                    PageMargin.SMALL -> R.string.margin_small
                    PageMargin.LARGE -> R.string.margin_large
                }
            },
            onSelect = { onChange(options.copy(pageMargin = it)) },
        )
    }

    if (OptionGroup.SVG_SIZE in groups) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.option_svg_width), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (SvgWidths + 4096).forEach { width ->
                    FilterChip(
                        selected = options.svgWidth == width,
                        onClick = { onChange(options.copy(svgWidth = width)) },
                        label = { Text(stringResource(R.string.option_pixels, width)) },
                    )
                }
            }
            SmallHint(stringResource(R.string.svg_width_hint))
        }
    }

    if (OptionGroup.PDF_TO_EXCEL in groups) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.excel_one_sheet), style = MaterialTheme.typography.labelLarge)
                SmallHint(stringResource(R.string.excel_one_sheet_hint))
            }
            Switch(checked = options.excelOneSheet, onCheckedChange = { onChange(options.copy(excelOneSheet = it)) })
        }
    }
}

@Composable
private fun GifOptions(options: ConversionOptions, facts: FileFacts, onChange: (ConversionOptions) -> Unit) {
    val context = LocalContext.current
    val video = facts.durationSeconds
    if (video != null && video > 0.5) {
        // Pick the part of the video with two handles: start and end (at most 30 seconds apart).
        val start = options.gifStartSeconds.coerceIn(0.0, video)
        val end = (start + options.gifLengthSeconds).coerceAtMost(video)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.gif_part, seconds(start), seconds(end), seconds(end - start)), style = MaterialTheme.typography.labelLarge)
            RangeSlider(
                value = start.toFloat()..end.toFloat(),
                onValueChange = { range ->
                    var s = (range.start * 10).roundToInt() / 10.0
                    var e = (range.endInclusive * 10).roundToInt() / 10.0
                    if (e - s > GifMath.MAX_SECONDS) {
                        // Keep within the limit: move the handle that was not dragged.
                        if (s != start) e = s + GifMath.MAX_SECONDS else s = e - GifMath.MAX_SECONDS
                    }
                    onChange(options.copy(gifStartSeconds = s, gifLengthSeconds = (e - s).coerceAtLeast(0.2)))
                },
                valueRange = 0f..video.toFloat(),
            )
            SmallHint(stringResource(R.string.gif_part_hint))
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.gif_length), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GifMath.LengthChoices.forEach { s ->
                    FilterChip(
                        selected = options.gifLengthSeconds == s,
                        onClick = { onChange(options.copy(gifStartSeconds = 0.0, gifLengthSeconds = s)) },
                        label = { Text(stringResource(R.string.gif_seconds, s.toInt())) },
                    )
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.gif_fps), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GifMath.Fps.forEach { fps ->
                FilterChip(selected = options.gifFps == fps, onClick = { onChange(options.copy(gifFps = fps)) }, label = { Text(stringResource(R.string.gif_fps_value, fps)) })
            }
        }
        Text(stringResource(R.string.gif_width), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GifMath.Widths.forEach { w ->
                FilterChip(selected = options.gifWidth == w, onClick = { onChange(options.copy(gifWidth = w)) }, label = { Text(stringResource(R.string.option_pixels, w)) })
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.gif_loop), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Switch(checked = options.gifLoop, onCheckedChange = { onChange(options.copy(gifLoop = it)) })
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.gif_dither), style = MaterialTheme.typography.labelLarge)
            SmallHint(stringResource(R.string.gif_dither_hint))
        }
        Switch(checked = options.gifDither, onCheckedChange = { onChange(options.copy(gifDither = it)) })
    }
    // A rough size, so nobody is surprised: GIFs get big.
    val length = if (video != null) GifMath.clip(options.gifStartSeconds, options.gifLengthSeconds, video).second else options.gifLengthSeconds
    val height = (options.gifWidth * 9) / 16
    val estimate = GifMath.estimateBytes(options.gifWidth, height, options.gifFps, length)
    SmallHint(stringResource(R.string.gif_size_estimate, Formatter.formatShortFileSize(context, estimate)))
}

private fun seconds(value: Double): String = "%.1f".format(value)
