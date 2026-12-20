package com.naru.scanner.ui.tool

import androidx.compose.foundation.layout.Arrangement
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
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.annotate.ColorRow
import com.naru.scanner.ui.annotate.InkColors
import com.naru.scanner.ui.common.ChoiceChips
import com.naru.scanner.ui.common.LabeledRow
import com.naru.scanner.ui.common.SectionCard

@Composable
fun ToolOptionsUI(tool: Tool, o: ToolOptions) {
    when (tool) {
        Tool.IMAGES_TO_PDF -> {
            SectionCard("مقاس الصفحة") {
                ChoiceChips(listOf(PageFit.IMAGE to "على قد الصورة", PageFit.A4 to "A4"), o.fit) { o.fit = it }
                Hint("الصور JPEG بتتحط زي ما هي من غير أي ضغط، فالجودة بتفضل 100%.")
            }
            NameField(o, "اسم الملف (اختياري)")
        }

        Tool.EXTRACT_IMAGES, Tool.PDF_TO_IMAGES -> {
            SectionCard("طريقة الاستخراج") {
                RadioLine(
                    selected = o.extractMode == ExtractMode.ORIGINAL,
                    title = "الصور الأصلية (أعلى جودة)",
                    body = "بيطلّع الصور المتخزنة جوه الملف بنفس دقتها بالظبط. صور JPEG بتتنسخ بايت ببايت من غير أي فقد.",
                ) { o.extractMode = ExtractMode.ORIGINAL }
                RadioLine(
                    selected = o.extractMode == ExtractMode.PAGES,
                    title = "كل صفحة كصورة",
                    body = "بيصوّر كل صفحة بالكامل (نص + صور) بالدقة اللي تختارها.",
                ) { o.extractMode = ExtractMode.PAGES }
            }
            if (o.extractMode == ExtractMode.ORIGINAL) {
                SectionCard {
                    LabeledRow("تجاهل الصور الصغيرة (أيقونات وخطوط)") {
                        Checkbox(checked = o.skipSmall, onCheckedChange = { o.skipSmall = it })
                    }
                }
            } else {
                SectionCard("الدقة") {
                    ChoiceChips(
                        listOf(150 to "150 DPI", 300 to "300 DPI", 450 to "450 DPI", 600 to "600 DPI (أعلى)"),
                        o.dpi,
                    ) { o.dpi = it }
                    Hint("300 مناسبة للطباعة. 600 أعلى جودة بس الصور بتبقى كبيرة.")
                }
                SectionCard("الصيغة") {
                    ChoiceChips(listOf(ImgFormat.PNG to "PNG (من غير فقد)", ImgFormat.JPEG to "JPG (حجم أصغر)"), o.format) { o.format = it }
                }
            }
        }

        Tool.MERGE -> NameField(o, "اسم الملف الجديد (اختياري)")

        Tool.SPLIT -> {
            SectionCard("الطريقة") {
                RadioLine(o.splitMode == SplitMode.RANGES, "استخراج صفحات معيّنة", "مثلاً 1-3, 5, 8-10 في ملف واحد") {
                    o.splitMode = SplitMode.RANGES
                }
                RadioLine(o.splitMode == SplitMode.EVERY, "تقسيم كل كام صفحة", "مثلاً كل صفحة في ملف لوحدها") {
                    o.splitMode = SplitMode.EVERY
                }
            }
            SectionCard {
                if (o.splitMode == SplitMode.RANGES) {
                    OutlinedTextField(
                        value = o.ranges,
                        onValueChange = { o.ranges = it },
                        label = { Text("أرقام الصفحات") },
                        placeholder = { Text("1-3, 5, 8-10") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(
                        value = o.everyN,
                        onValueChange = { o.everyN = it },
                        label = { Text("عدد الصفحات في كل ملف") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (o.pageCount > 0) Hint("الملف فيه ${o.pageCount} صفحة.")
            }
        }

        Tool.WATERMARK -> {
            SectionCard("نص العلامة") {
                OutlinedTextField(
                    value = o.wmText,
                    onValueChange = { o.wmText = it },
                    placeholder = { Text("مثلاً: سري • اسمك • اسم شركتك") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ColorRow(InkColors, o.wmColor) { o.wmColor = it }
            }
            SectionCard("الشكل") {
                SliderRow("الشفافية", o.wmOpacity, 0.08f..0.8f, "${(o.wmOpacity * 100).toInt()}%") { o.wmOpacity = it }
                SliderRow("الحجم", o.wmSize, 0.3f..1.2f, "${(o.wmSize * 100).toInt()}%") { o.wmSize = it }
                ChoiceChips(listOf(45f to "مايل", 0f to "عادي", 90f to "رأسي"), o.wmAngle) { o.wmAngle = it }
            }
        }

        Tool.PAGE_NUMBERS -> {
            SectionCard("المكان") {
                ChoiceChips(
                    listOf(
                        NumPos.BOTTOM_CENTER to "تحت في النص",
                        NumPos.BOTTOM_RIGHT to "تحت يمين",
                        NumPos.BOTTOM_LEFT to "تحت شمال",
                        NumPos.TOP_CENTER to "فوق في النص",
                    ),
                    o.numPos,
                ) { o.numPos = it }
            }
            SectionCard("الشكل") {
                ChoiceChips(listOf(0 to "1", 1 to "1 / 10", 2 to "صفحة 1 من 10"), o.numStyle) { o.numStyle = it }
                LabeledRow("أرقام عربي (١ ٢ ٣)") { Switch(checked = o.arabicDigits, onCheckedChange = { o.arabicDigits = it }) }
                SliderRow("حجم الرقم", o.numSize, 8f..20f, "${o.numSize.toInt()}") { o.numSize = it }
                Hint("مثال: ${o.numberLabel(3, 12)}")
            }
        }

        Tool.COMPRESS -> {
            SectionCard("درجة الضغط") {
                ChoiceChips(
                    listOf(CompressLevel.LIGHT to "خفيف", CompressLevel.MEDIUM to "متوسط", CompressLevel.STRONG to "قوي"),
                    o.level,
                ) { o.level = it }
                Hint(
                    when (o.level) {
                        CompressLevel.LIGHT -> "جودة عالية جداً وتصغير بسيط."
                        CompressLevel.MEDIUM -> "أنسب اختيار: الصور واضحة والحجم أصغر بكتير."
                        CompressLevel.STRONG -> "أصغر حجم ممكن، مناسب للإرسال على واتساب والإيميل."
                    },
                )
                Hint("الضغط بيأثر على الصور اللي جوه الملف بس، النص بيفضل زي ما هو.")
            }
        }

        Tool.PROTECT -> {
            SectionCard("كلمة السر") {
                PasswordField(o.pw1, "كلمة السر") { o.pw1 = it }
                PasswordField(o.pw2, "اكتبها تاني") { o.pw2 = it }
                Hint("لو نسيت كلمة السر مش هينفع الملف يتفتح تاني، فاكتبها في مكان آمن.")
            }
        }

        Tool.UNLOCK -> {
            SectionCard("كلمة السر الحالية") {
                PasswordField(o.unlockPw, "كلمة السر") { o.unlockPw = it }
                Hint("لازم تكون عارف كلمة السر. لو الملف عليه قيود بس (طباعة/نسخ) سيبها فاضية.")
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
