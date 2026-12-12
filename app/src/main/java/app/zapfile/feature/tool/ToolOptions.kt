package app.zapfile.feature.tool

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zapfile.R
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.ImageCompression
import app.zapfile.core.options.Mp3Bitrates
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.PageMargin
import app.zapfile.core.options.PageOrientation
import app.zapfile.core.options.PageSize
import app.zapfile.core.options.PdfCompression
import app.zapfile.core.options.ResizeMode
import app.zapfile.core.options.VideoHeights
import app.zapfile.core.options.VideoQuality
import app.zapfile.core.options.WordLayout
import kotlin.math.roundToInt

/** Sizes offered for "Resize by longest side". */
private val LongestSideChoices = listOf(800, 1080, 1280, 1920, 2560, 3840)

/** The settings card on a tool's screen. Only the settings that matter for this tool are shown. */
@Composable
fun ToolOptionsCard(
    groups: Set<OptionGroup>,
    options: ConversionOptions,
    onChange: (ConversionOptions) -> Unit,
    modifier: Modifier = Modifier,
    toolId: String = "",
    facts: FileFacts = FileFacts(null, null, null),
    onOrganize: () -> Unit = {},
) {
    if (groups.isEmpty()) return
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.options_title), style = MaterialTheme.typography.titleMedium)

            if (OptionGroup.JPG_QUALITY in groups) {
                Column {
                    Text(stringResource(R.string.option_quality, options.jpgQuality), style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = options.jpgQuality.toFloat(),
                        onValueChange = { onChange(options.copy(jpgQuality = (it / 5).roundToInt() * 5)) },
                        valueRange = 50f..100f,
                        steps = 9,
                    )
                    Hint(stringResource(R.string.option_quality_hint))
                }
            }

            if (OptionGroup.RESIZE in groups) {
                Choice(
                    label = R.string.option_resize_by,
                    choices = ResizeMode.entries,
                    selected = options.resizeMode,
                    text = { if (it == ResizeMode.LONGEST_SIDE) R.string.option_longest_side else R.string.option_percent },
                    onSelect = { onChange(options.copy(resizeMode = it)) },
                )
                if (options.resizeMode == ResizeMode.LONGEST_SIDE) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LongestSideChoices.forEach { pixels ->
                            FilterChip(
                                selected = options.resizeLongestSide == pixels,
                                onClick = { onChange(options.copy(resizeLongestSide = pixels)) },
                                label = { Text(stringResource(R.string.option_pixels, pixels)) },
                            )
                        }
                    }
                } else {
                    Column {
                        Text(stringResource(R.string.option_percent_value, options.resizePercent), style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = options.resizePercent.toFloat(),
                            onValueChange = { onChange(options.copy(resizePercent = (it / 5).roundToInt() * 5)) },
                            valueRange = 10f..200f,
                            steps = 37,
                        )
                    }
                }
                Hint(stringResource(R.string.option_resize_hint))
            }

            if (OptionGroup.IMAGE_COMPRESSION in groups) {
                Choice(
                    label = R.string.option_compression,
                    choices = ImageCompression.entries,
                    selected = options.imageCompression,
                    text = {
                        when (it) {
                            ImageCompression.LIGHT -> R.string.level_light
                            ImageCompression.MEDIUM -> R.string.level_medium
                            ImageCompression.STRONG -> R.string.level_strong
                        }
                    },
                    onSelect = { onChange(options.copy(imageCompression = it)) },
                )
                Hint(
                    stringResource(
                        when (options.imageCompression) {
                            ImageCompression.LIGHT -> R.string.image_compression_light
                            ImageCompression.MEDIUM -> R.string.image_compression_medium
                            ImageCompression.STRONG -> R.string.image_compression_strong
                        },
                    ),
                )
            }

            if (OptionGroup.PDF_COMPRESSION in groups) {
                Choice(
                    label = R.string.option_compression,
                    choices = PdfCompression.entries,
                    selected = options.pdfCompression,
                    text = {
                        when (it) {
                            PdfCompression.LIGHT -> R.string.level_light
                            PdfCompression.MEDIUM -> R.string.level_medium
                            PdfCompression.PICTURES -> R.string.level_strongest
                        }
                    },
                    onSelect = { onChange(options.copy(pdfCompression = it)) },
                )
                if (options.pdfCompression == PdfCompression.PICTURES) {
                    Note(stringResource(R.string.pdf_compression_pictures))
                } else {
                    Hint(
                        stringResource(
                            if (options.pdfCompression == PdfCompression.LIGHT) R.string.pdf_compression_light
                            else R.string.pdf_compression_medium,
                        ),
                    )
                }
            }

            if (OptionGroup.VIDEO_COMPRESSION in groups) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.option_video_size), style = MaterialTheme.typography.labelLarge)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        VideoHeights.forEachIndexed { index, height ->
                            SegmentedButton(
                                selected = options.videoHeight == height,
                                onClick = { onChange(options.copy(videoHeight = height)) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = VideoHeights.size),
                            ) {
                                Text(
                                    if (height == 0) stringResource(R.string.video_size_original) else stringResource(R.string.video_size_value, height),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Choice(
                    label = R.string.option_video_quality,
                    choices = VideoQuality.entries,
                    selected = options.videoQuality,
                    text = {
                        when (it) {
                            VideoQuality.HIGH -> R.string.video_quality_high
                            VideoQuality.MEDIUM -> R.string.video_quality_medium
                            VideoQuality.LOW -> R.string.video_quality_low
                        }
                    },
                    onSelect = { onChange(options.copy(videoQuality = it)) },
                )
                Hint(stringResource(R.string.video_compress_hint))
            }

            if (OptionGroup.WEBP_MODE in groups) {
                Choice(
                    label = R.string.option_webp_mode,
                    choices = listOf(false, true),
                    selected = options.webpLossless,
                    text = { if (it) R.string.webp_lossless else R.string.webp_lossy },
                    onSelect = { onChange(options.copy(webpLossless = it)) },
                )
                if (options.webpLossless) Hint(stringResource(R.string.webp_lossless_hint))
            }

            if (OptionGroup.ROTATE in groups) {
                Choice(
                    label = R.string.option_rotate,
                    choices = listOf(0, 90, 180, 270),
                    selected = options.rotateDegrees,
                    text = {
                        when (it) {
                            90 -> R.string.rotate_90
                            180 -> R.string.rotate_180
                            270 -> R.string.rotate_270
                            else -> R.string.rotate_none
                        }
                    },
                    onSelect = { onChange(options.copy(rotateDegrees = it)) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.option_flip), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = options.flipHorizontal,
                            onClick = { onChange(options.copy(flipHorizontal = !options.flipHorizontal)) },
                            label = { Text(stringResource(R.string.flip_horizontal)) },
                        )
                        FilterChip(
                            selected = options.flipVertical,
                            onClick = { onChange(options.copy(flipVertical = !options.flipVertical)) },
                            label = { Text(stringResource(R.string.flip_vertical)) },
                        )
                    }
                }
            }

            if (OptionGroup.WORD_LAYOUT in groups) {
                Choice(
                    label = R.string.option_word_layout,
                    choices = WordLayout.entries,
                    selected = options.wordLayout,
                    text = { if (it == WordLayout.EDITABLE) R.string.word_layout_editable else R.string.word_layout_exact },
                    onSelect = { onChange(options.copy(wordLayout = it)) },
                )
                if (options.wordLayout == WordLayout.EXACT) Note(stringResource(R.string.word_layout_exact_hint))
                else Hint(stringResource(R.string.word_layout_editable_hint))
            }

            if (OptionGroup.MP3_BITRATE in groups) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.option_bitrate), style = MaterialTheme.typography.labelLarge)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        Mp3Bitrates.forEachIndexed { index, kbps ->
                            SegmentedButton(
                                selected = options.mp3Bitrate == kbps,
                                onClick = { onChange(options.copy(mp3Bitrate = kbps)) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = Mp3Bitrates.size),
                            ) { Text(stringResource(R.string.option_kbps, kbps), maxLines = 1) }
                        }
                    }
                    Hint(stringResource(R.string.option_bitrate_hint))
                }
            }

            PageToolOptions(toolId, groups, options, facts, onChange, onOrganize)
            MoreToolOptions(groups, options, facts, onChange)

            if (OptionGroup.PDF_PAGES in groups) {
                Choice(
                    label = R.string.option_page_size,
                    choices = PageSize.entries,
                    selected = options.pageSize,
                    text = { if (it == PageSize.A4) R.string.page_a4 else R.string.page_fit },
                    onSelect = { onChange(options.copy(pageSize = it)) },
                )
                if (options.pageSize == PageSize.A4) {
                    Choice(
                        label = R.string.option_orientation,
                        choices = PageOrientation.entries,
                        selected = options.pageOrientation,
                        text = {
                            when (it) {
                                PageOrientation.AUTO -> R.string.orientation_auto
                                PageOrientation.PORTRAIT -> R.string.orientation_portrait
                                PageOrientation.LANDSCAPE -> R.string.orientation_landscape
                            }
                        },
                        onSelect = { onChange(options.copy(pageOrientation = it)) },
                    )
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
        }
    }
}

/** A row of joined buttons where exactly one is picked. */
@Composable
internal fun <T> Choice(
    @StringRes label: Int,
    choices: List<T>,
    selected: T,
    text: (T) -> Int,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            choices.forEachIndexed { index, choice ->
                SegmentedButton(
                    selected = choice == selected,
                    onClick = { onSelect(choice) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = choices.size),
                ) {
                    Text(stringResource(text(choice)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
