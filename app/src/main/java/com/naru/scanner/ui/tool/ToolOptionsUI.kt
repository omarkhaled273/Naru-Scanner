package com.naru.scanner.ui.tool

import androidx.compose.foundation.layout.Arrangement
import com.naru.scanner.i18n.LocalStr
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import com.naru.scanner.pdf.CompressLevel
import com.naru.scanner.pdf.ImgFormat
import com.naru.scanner.pdf.NumPos
import com.naru.scanner.pdf.PageFit
import com.naru.scanner.pdf.PhotoGrid
import com.naru.scanner.ocr.OcrLang
import com.naru.scanner.settings.ScanFilter
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.annotate.ColorRow
import com.naru.scanner.ui.annotate.InkColors
import com.naru.scanner.ui.common.ChoiceChips
import com.naru.scanner.ui.common.LabeledRow
import com.naru.scanner.ui.common.SectionCard

@Composable
fun ToolOptionsUI(tool: Tool, o: ToolOptions) {
    val s = LocalStr.current
    when (tool) {
        Tool.IMAGES_TO_PDF -> {
            SectionCard(s.pageSize) {
                ChoiceChips(listOf(PageFit.IMAGE to s.fitImage, PageFit.A4 to "A4"), o.fit) { o.fit = it }
                Hint(s.jpegKept)
            }
            NameField(o, s.fileNameOpt)
        }

        Tool.PHOTOS_A4 -> {
            SectionCard(s.photosPerPage) {
                ChoiceChips(
                    listOf(PhotoGrid.ONE, PhotoGrid.TWO, PhotoGrid.FOUR, PhotoGrid.SIX, PhotoGrid.NINE).map { it to "${it.count}" },
                    o.grid,
                ) { o.grid = it; o.gridRepeat = false }
                Hint(s.photosRealSize)
                ChoiceChips(
                    listOf(PhotoGrid.P4X6 to s.photo4x6, PhotoGrid.P35X45 to s.photo35x45, PhotoGrid.P9X13 to s.photo9x13, PhotoGrid.P10X15 to s.photo10x15),
                    o.grid,
                ) { o.grid = it; o.gridRepeat = it == PhotoGrid.P4X6 || it == PhotoGrid.P35X45 }
            }
            SectionCard {
                LabeledRow(s.photosRepeat) { Switch(checked = o.gridRepeat, onCheckedChange = { o.gridRepeat = it }) }
                if (!o.grid.sized) LabeledRow(s.photosFill) { Switch(checked = o.gridFill, onCheckedChange = { o.gridFill = it }) }
                else Hint(s.printHint)
            }
            NameField(o, s.fileNameOpt)
        }

        Tool.SHADOWS -> SectionCard(s.look) {
            ChoiceChips(listOf(ScanFilter.ENHANCED to s.fEnhanced, ScanFilter.DOCUMENT to s.fDocument, ScanFilter.GRAY to s.fGray, ScanFilter.BW to s.fBW), o.shadow) { o.shadow = it }
            com.naru.scanner.scan.StrengthRow(o.shadowStrength) { o.shadowStrength = Math.round(it * 20) / 20f }
            Hint(s.shadowsHint)
        }

        Tool.SEARCHABLE -> SectionCard(s.docLanguage) {
            ChoiceChips(listOf(OcrLang.BOTH to s.langBoth, OcrLang.AR to s.langAr, OcrLang.EN to "English"), o.ocrLang) { o.ocrLang = it }
            Hint(s.searchableHint)
        }

        Tool.EXTRACT_IMAGES, Tool.PDF_TO_IMAGES -> {
            SectionCard(s.extractMethod) {
                RadioLine(
                    selected = o.extractMode == ExtractMode.ORIGINAL,
                    title = s.origImages,
                    body = s.origImagesBody,
                ) { o.extractMode = ExtractMode.ORIGINAL }
                RadioLine(
                    selected = o.extractMode == ExtractMode.PAGES,
                    title = s.pageImages,
                    body = s.pageImagesBody,
                ) { o.extractMode = ExtractMode.PAGES }
            }
            if (o.extractMode == ExtractMode.ORIGINAL) {
                SectionCard {
                    LabeledRow(s.skipSmall) {
                        Checkbox(checked = o.skipSmall, onCheckedChange = { o.skipSmall = it })
                    }
                }
            } else {
                SectionCard(s.resolution) {
                    ChoiceChips(
                        listOf(150 to "150 DPI", 300 to "300 DPI", 450 to "450 DPI", 600 to s.dpiMax),
                        o.dpi,
                    ) { o.dpi = it }
                    Hint(s.dpiHint)
                }
                SectionCard(s.format) {
                    ChoiceChips(listOf(ImgFormat.PNG to s.pngLossless, ImgFormat.JPEG to s.jpgSmaller), o.format) { o.format = it }
                }
            }
        }

        Tool.MERGE -> NameField(o, s.newFileName)

        Tool.SPLIT -> {
            SectionCard(s.method) {
                RadioLine(o.splitMode == SplitMode.RANGES, s.extractPages, s.extractPagesBody) {
                    o.splitMode = SplitMode.RANGES
                }
                RadioLine(o.splitMode == SplitMode.EVERY, s.splitEvery, s.splitEveryBody) {
                    o.splitMode = SplitMode.EVERY
                }
            }
            SectionCard {
                if (o.splitMode == SplitMode.RANGES) {
                    OutlinedTextField(
                        value = o.ranges,
                        onValueChange = { o.ranges = it },
                        label = { Text(s.pageNumbersLabel) },
                        placeholder = { Text("1-3, 5, 8-10") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(
                        value = o.everyN,
                        onValueChange = { o.everyN = it },
                        label = { Text(s.pagesPerFile) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (o.pageCount > 0) Hint(s.fileHasPages(o.pageCount))
            }
        }

        Tool.WATERMARK -> {
            SectionCard(s.watermarkText) {
                OutlinedTextField(
                    value = o.wmText,
                    onValueChange = { o.wmText = it },
                    placeholder = { Text(s.watermarkHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ColorRow(InkColors, o.wmColor) { o.wmColor = it }
            }
            SectionCard(s.look) {
                SliderRow(s.opacity, o.wmOpacity, 0.08f..0.8f, "${(o.wmOpacity * 100).toInt()}%") { o.wmOpacity = it }
                SliderRow(s.size, o.wmSize, 0.3f..1.2f, "${(o.wmSize * 100).toInt()}%") { o.wmSize = it }
                ChoiceChips(listOf(45f to s.diagonal, 0f to s.horizontal, 90f to s.vertical), o.wmAngle) { o.wmAngle = it }
            }
        }

        Tool.PAGE_NUMBERS -> {
            SectionCard(s.position) {
                ChoiceChips(
                    listOf(
                        NumPos.BOTTOM_CENTER to s.bottomCenter,
                        NumPos.BOTTOM_RIGHT to s.bottomRight,
                        NumPos.BOTTOM_LEFT to s.bottomLeft,
                        NumPos.TOP_CENTER to s.topCenter,
                    ),
                    o.numPos,
                ) { o.numPos = it }
            }
            SectionCard(s.look) {
                ChoiceChips(listOf(0 to "1", 1 to "1 / 10", 2 to s.pageWord(1, 10)), o.numStyle) { o.numStyle = it }
                LabeledRow(s.arabicDigits) { Switch(checked = o.arabicDigits, onCheckedChange = { o.arabicDigits = it }) }
                SliderRow(s.numberSize, o.numSize, 8f..20f, "${o.numSize.toInt()}") { o.numSize = it }
                Hint(s.example(o.numberLabel(3, 12)))
            }
        }

        Tool.COMPRESS -> {
            SectionCard(s.level) {
                ChoiceChips(
                    listOf(CompressLevel.LIGHT to s.light, CompressLevel.MEDIUM to s.medium, CompressLevel.STRONG to s.strong),
                    o.level,
                ) { o.level = it }
                Hint(
                    when (o.level) {
                        CompressLevel.LIGHT -> s.lightHint
                        CompressLevel.MEDIUM -> s.mediumHint
                        CompressLevel.STRONG -> s.strongHint
                    },
                )
                Hint(s.compressNote)
            }
        }

        Tool.PROTECT -> {
            SectionCard(s.password) {
                PasswordField(o.pw1, s.password) { o.pw1 = it }
                PasswordField(o.pw2, s.confirmPassword) { o.pw2 = it }
                Hint(s.forgetWarning)
            }
        }

        Tool.UNLOCK -> {
            SectionCard(s.currentPassword) {
                PasswordField(o.unlockPw, s.password) { o.unlockPw = it }
                Hint(s.unlockHint)
            }
        }

        else -> {}
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NameField(o: ToolOptions, label: String) {
    SectionCard {
        OutlinedTextField(
            value = o.outName,
            onValueChange = { o.outName = it },
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PasswordField(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RadioLine(selected: Boolean, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, onChange: (Float) -> Unit) {
    Column {
        LabeledRow(label) { Text(display, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
