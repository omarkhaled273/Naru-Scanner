// أيقونات اللف لازم ماتتعكسش في العربي
@file:Suppress("DEPRECATION")

package com.naru.scanner.ui.editor

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.FlipToFront
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naru.scanner.fonts.FontRegistry
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.i18n.Str
import com.naru.scanner.settings.Prefs
import java.util.Locale

/** الإعدادات الحالية لكل أداة (العناصر الجديدة بتاخد منها). */
class ToolStyles {
    var text by mutableStateOf(
        EItem(0, 0, ItemType.TEXT, 0f, 0f, color = 0xFF111111.toInt(), font = Prefs.getString("edFont", FontRegistry.DEFAULT), size = Prefs.getFloat("edSize", 14f)),
    )
    var pen by mutableStateOf(EItem(0, 0, ItemType.PEN, 0f, 0f, color = 0xFF1E88E5.toInt(), stroke = 2.2f))
    var marker by mutableStateOf(EItem(0, 0, ItemType.PEN, 0f, 0f, color = 0xFFFFE600.toInt(), stroke = 12f, marker = true))
    var useMarker by mutableStateOf(false)
    var shape by mutableStateOf(EItem(0, 0, ItemType.SHAPE, 0f, 0f, color = 0xFFD32F2F.toInt(), stroke = 2f))
    var mark by mutableStateOf(EItem(0, 0, ItemType.MARK, 0f, 0f, color = 0xFFFFE600.toInt()))
    var cover by mutableStateOf(EItem(0, 0, ItemType.WHITEOUT, 0f, 0f, fill = 0xFFFFFFFF.toInt()))
    var coverAuto by mutableStateOf(true)
    val redact = EItem(0, 0, ItemType.WHITEOUT, 0f, 0f, fill = 0xFF000000.toInt(), secure = true)
    var noteColor by mutableIntStateOf(0xFFF2A900.toInt())

    fun penStyle(): EItem = if (useMarker) marker else pen
}

/** تعديل عنصر من اللوحة: الضغطات بتتسجل، والسحب بيتسجل مرة واحدة في أوله. */
class PanelEdit(private val state: EditorState) {
    private var sliding = false

    fun set(id: Long, f: (EItem) -> EItem) = state.updateItem(id) { relayout(it, f(it)) }

    fun slide(id: Long, f: (EItem) -> EItem) {
        if (!sliding) { state.checkpoint(); sliding = true }
        state.updateItem(id, record = false) { relayout(it, f(it)) }
    }

    fun end() { sliding = false }

    companion object {
        /** النص بيتظبط لوحده لما الخط أو الحجم يتغير. */
        fun relayout(old: EItem, n: EItem): EItem {
            if (n.type != ItemType.TEXT) return n
            var out = n
            if (n.size != old.size && old.size > 0f) {
                val nw = old.w * n.size / old.size
                out = out.copy(x = old.cx - nw / 2f, w = nw)
            }
            if (n.font != old.font || n.bold != old.bold || n.italic != old.italic || n.text != old.text) {
                val nat = TextLayouts.naturalWidth(out)
                if (nat > out.w) out = out.copy(x = out.cx - nat / 2f, w = nat)
            }
            if (out.autoH) out = out.copy(h = TextLayouts.contentHeight(out))
            return out
        }
    }
}

@Composable
private fun SubTabs(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tabs.forEachIndexed { i, t ->
            val sel = i == selected
            val bg by animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, label = "st")
            Text(
                t,
                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).clickable { onSelect(i) }.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
fun QuickAction(icon: ImageVector, label: String, active: Boolean = false, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    val bg = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).background(bg).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp).width(52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (active) MaterialTheme.colorScheme.primary else tint, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PanelRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

private fun pct(v: Float) = "${(v * 100).toInt()}%"
private fun pt(v: Float) = String.format(Locale.US, "%.1f", v)

fun ShapeKind.label(s: Str) = when (this) {
    ShapeKind.RECT -> s.shRect
    ShapeKind.ROUND -> s.shRound
    ShapeKind.ELLIPSE -> s.shEllipse
    ShapeKind.LINE -> s.shLine
    ShapeKind.ARROW -> s.shArrow
    ShapeKind.CHECK -> s.shCheck
    ShapeKind.CROSS -> s.shCross
}

/** أيقونة مرسومة للشكل. */
@Composable
fun ShapeIcon(kind: ShapeKind, color: Color, modifier: Modifier = Modifier.size(26.dp)) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val st = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
        val p = 4.dp.toPx()
        when (kind) {
            ShapeKind.RECT -> drawRect(color, Offset(p, p * 1.6f), androidx.compose.ui.geometry.Size(w - 2 * p, h - 3.2f * p), style = st)
            ShapeKind.ROUND -> drawRoundRect(color, Offset(p, p * 1.6f), androidx.compose.ui.geometry.Size(w - 2 * p, h - 3.2f * p), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), style = st)
            ShapeKind.ELLIPSE -> drawOval(color, Offset(p, p), androidx.compose.ui.geometry.Size(w - 2 * p, h - 2 * p), style = st)
            ShapeKind.LINE -> drawLine(color, Offset(p, h - p), Offset(w - p, p), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            ShapeKind.ARROW -> {
                drawLine(color, Offset(p, h - p), Offset(w - p * 1.4f, p * 1.4f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color, Offset(w - p, p), Offset(w - p - 8.dp.toPx(), p + 1.dp.toPx()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color, Offset(w - p, p), Offset(w - p - 1.dp.toPx(), p + 8.dp.toPx()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
            ShapeKind.CHECK -> {
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.15f, h * 0.55f); lineTo(w * 0.4f, h * 0.8f); lineTo(w * 0.88f, h * 0.22f) }
                drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            }
            ShapeKind.CROSS -> {
                drawLine(color, Offset(w * 0.22f, h * 0.22f), Offset(w * 0.78f, h * 0.78f), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.78f, h * 0.22f), Offset(w * 0.22f, h * 0.78f), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun ShapePicker(selected: ShapeKind, onPick: (ShapeKind) -> Unit) {
    val s = LocalStr.current
    PanelRow {
        ShapeKind.entries.forEach { k ->
            val sel = k == selected
            Column(
                Modifier.padding(horizontal = 3.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onPick(k) }.padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ShapeIcon(k, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(k.label(s), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MarkPicker(selected: MarkKind, onPick: (MarkKind) -> Unit) {
    val s = LocalStr.current
    PanelRow {
        listOf(MarkKind.HIGHLIGHT to s.mkHighlight, MarkKind.UNDERLINE to s.mkUnderline, MarkKind.STRIKE to s.mkStrike).forEach { (k, label) ->
            val sel = k == selected
            Column(
                Modifier.padding(horizontal = 4.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onPick(k) }.padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Abc",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    textDecoration = when (k) { MarkKind.UNDERLINE -> TextDecoration.Underline; MarkKind.STRIKE -> TextDecoration.LineThrough; else -> null },
                    modifier = if (k == MarkKind.HIGHLIGHT) Modifier.background(Color(0xFFFFE600).copy(alpha = 0.6f)).padding(horizontal = 3.dp) else Modifier,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun FontButton(fontId: String, onClick: () -> Unit) {
    val s = LocalStr.current
    Row(
        Modifier.padding(horizontal = 4.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            FontRegistry.byId(fontId).label(s.ar), fontFamily = FontRegistry.family(fontId), fontSize = 15.sp, maxLines = 1,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(110.dp), overflow = TextOverflow.Ellipsis,
        )
        Text(" ▾", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** خصائص العنصر المحدد. */
@Composable
fun ItemPanel(
    item: EItem,
    edit: PanelEdit,
    onEditText: () -> Unit,
    onEditComment: () -> Unit,
    onFont: () -> Unit,
    onDuplicate: () -> Unit,
    onFront: () -> Unit,
    onBack: () -> Unit,
    onDelete: () -> Unit,
) {
    val s = LocalStr.current
    val id = item.id
    val tabs: List<String> = when (item.type) {
        ItemType.TEXT -> listOf(s.size, s.color, s.background, s.opacity)
        ItemType.SIGN, ItemType.PEN -> listOf(s.color, s.thickness, s.opacity)
        ItemType.SHAPE -> if (item.isLine) listOf(s.toolShape, s.color, s.thickness, s.opacity) else listOf(s.toolShape, s.color, s.fillColor, s.thickness, s.opacity)
        ItemType.MARK -> listOf(s.toolMark, s.color, s.opacity)
        ItemType.NOTE -> listOf(s.color)
        ItemType.IMAGE -> listOf(s.opacity)
        ItemType.WHITEOUT -> listOf(s.fillColor)
    }
    var sub by remember(item.id) { mutableIntStateOf(0) }
    val tab = tabs.getOrElse(sub) { tabs[0] }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PanelRow {
            when (item.type) {
                ItemType.TEXT -> {
                    QuickAction(Icons.Outlined.Edit, s.editText, onClick = onEditText)
                    FontButton(item.font, onFont)
                    QuickAction(Icons.Outlined.FormatBold, s.bold, active = item.bold) { edit.set(id) { it.copy(bold = !it.bold) } }
                    QuickAction(Icons.Outlined.FormatItalic, s.italic, active = item.italic) { edit.set(id) { it.copy(italic = !it.italic) } }
                    val alignIcon = when (item.align) { 0 -> Icons.AutoMirrored.Outlined.FormatAlignRight; 2 -> Icons.AutoMirrored.Outlined.FormatAlignLeft; else -> Icons.Outlined.FormatAlignCenter }
                    QuickAction(alignIcon, "") { edit.set(id) { it.copy(align = (it.align + 1) % 3) } }
                }
                ItemType.MARK, ItemType.NOTE ->
                    QuickAction(Icons.Outlined.ChatBubbleOutline, if (item.comment.isBlank()) s.addComment else s.editComment, onClick = onEditComment)
                ItemType.SIGN, ItemType.IMAGE ->
                    QuickAction(if (item.lockRatio) Icons.Outlined.Lock else Icons.Outlined.LockOpen, s.lockRatio, active = item.lockRatio) {
                        edit.set(id) { it.copy(lockRatio = !it.lockRatio) }
                    }
                else -> Unit
            }
            Spacer(Modifier.width(4.dp))
            QuickAction(Icons.Outlined.ContentCopy, s.duplicate, onClick = onDuplicate)
            if (item.type != ItemType.NOTE) {
                QuickAction(Icons.Outlined.FlipToFront, s.toFront, onClick = onFront)
                QuickAction(Icons.Outlined.FlipToBack, s.toBack, onClick = onBack)
            }
            QuickAction(Icons.Outlined.Delete, s.delete, tint = MaterialTheme.colorScheme.error, onClick = onDelete)
        }
        if (tabs.size > 1) SubTabs(tabs, sub) { sub = it }
        Box(Modifier.padding(horizontal = 12.dp).height(50.dp), contentAlignment = Alignment.CenterStart) {
            when (tab) {
                s.size -> LabeledSlider(s.size, item.size, 5f..96f, pt(item.size), { v -> edit.slide(id) { it.copy(size = v) } }, { edit.end() })
                s.color -> {
                    val pal = if (item.type == ItemType.MARK || (item.type == ItemType.PEN && item.marker)) MarkPalette else InkPalette
                    ColorDots(pal, item.color) { c -> edit.set(id) { it.copy(color = c) } }
                }
                s.background -> ColorDots(InkPalette, item.fill, allowNone = true) { c -> edit.set(id) { it.copy(fill = c) } }
                s.fillColor -> if (item.type == ItemType.WHITEOUT) {
                    ColorDots(InkPalette, item.fill, extra = item.fill) { c -> edit.set(id) { it.copy(fill = c) } }
                } else {
                    ColorDots(InkPalette, item.fill, allowNone = true) { c -> edit.set(id) { it.copy(fill = if (c == 0) 0 else (c and 0x00FFFFFF) or (0x55 shl 24)) } }
                }
                s.opacity -> LabeledSlider(s.opacity, item.opacity, 0.1f..1f, pct(item.opacity), { v -> edit.slide(id) { it.copy(opacity = v) } }, { edit.end() })
                s.thickness -> LabeledSlider(
                    s.thickness, item.stroke, if (item.marker) 4f..30f else 0.5f..14f, pt(item.stroke),
                    { v -> edit.slide(id) { it.copy(stroke = v) } }, { edit.end() },
                )
                s.toolShape -> ShapePicker(item.shape) { k ->
                    edit.set(id) {
                        val wasLine = it.isLine
                        val nowLine = k == ShapeKind.LINE || k == ShapeKind.ARROW
                        when {
                            wasLine && !nowLine -> it.copy(shape = k, x = minOf(it.x, it.x + it.w), y = minOf(it.y, it.y + it.h), w = kotlin.math.abs(it.w).coerceAtLeast(24f), h = kotlin.math.abs(it.h).coerceAtLeast(24f), rot = 0f)
                            !wasLine && nowLine -> it.copy(shape = k, x = it.x, y = it.y + it.h / 2f, w = it.w, h = 0f, rot = 0f)
                            else -> it.copy(shape = k)
                        }
                    }
                }
                s.toolMark -> MarkPicker(item.mark) { k -> edit.set(id) { it.copy(mark = k) } }
            }
        }
    }
}

/** لوحة الأداة (قبل ما تضيف عنصر): بتظبط شكل العنصر الجاي. */
@Composable
fun ToolPanel(tool: Tool, st: ToolStyles, onFont: () -> Unit) {
    val s = LocalStr.current
    val hint = when (tool) {
        Tool.SELECT -> s.hintSelect
        Tool.TEXT -> s.hintText
        Tool.PEN -> s.hintPen
        Tool.SHAPE -> s.hintShape
        Tool.MARK -> s.hintMark
        Tool.NOTE -> s.hintNote
        Tool.COVER -> s.hintCover
        Tool.REDACT -> s.hintRedact
        else -> ""
    }
    var sub by remember(tool) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (hint.isNotEmpty()) {
            Text(
                hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp), maxLines = 2,
            )
        }
        when (tool) {
            Tool.TEXT -> {
                val t = st.text
                PanelRow {
                    FontButton(t.font, onFont)
                    QuickAction(Icons.Outlined.FormatBold, s.bold, active = t.bold) { st.text = t.copy(bold = !t.bold) }
                    QuickAction(Icons.Outlined.FormatItalic, s.italic, active = t.italic) { st.text = t.copy(italic = !t.italic) }
                }
                SubTabs(listOf(s.size, s.color), sub) { sub = it }
                Box(Modifier.padding(horizontal = 12.dp).height(50.dp), contentAlignment = Alignment.CenterStart) {
                    if (sub == 0) LabeledSlider(s.size, t.size, 5f..96f, pt(t.size), { st.text = st.text.copy(size = it) }, { Prefs.putFloat("edSize", st.text.size) })
                    else ColorDots(InkPalette, t.color) { st.text = st.text.copy(color = it) }
                }
            }
            Tool.PEN -> {
                PanelRow {
                    QuickAction(Icons.Outlined.Edit, s.pen, active = !st.useMarker) { st.useMarker = false }
                    QuickAction(Icons.Outlined.TextFields, s.highlighter, active = st.useMarker) { st.useMarker = true }
                }
                SubTabs(listOf(s.color, s.thickness, s.opacity), sub) { sub = it }
                val p = st.penStyle()
                fun upd(f: (EItem) -> EItem) { if (st.useMarker) st.marker = f(st.marker) else st.pen = f(st.pen) }
                Box(Modifier.padding(horizontal = 12.dp).height(50.dp), contentAlignment = Alignment.CenterStart) {
                    when (sub) {
                        0 -> ColorDots(if (st.useMarker) MarkPalette else InkPalette, p.color) { c -> upd { it.copy(color = c) } }
                        1 -> LabeledSlider(s.thickness, p.stroke, if (st.useMarker) 4f..30f else 0.5f..14f, pt(p.stroke), { v -> upd { it.copy(stroke = v) } })
                        else -> LabeledSlider(s.opacity, p.opacity, 0.1f..1f, pct(p.opacity), { v -> upd { it.copy(opacity = v) } })
                    }
                }
            }
            Tool.SHAPE -> {
                val sh = st.shape
                val line = sh.shape == ShapeKind.LINE || sh.shape == ShapeKind.ARROW
                val tabs = if (line) listOf(s.toolShape, s.color, s.thickness, s.opacity) else listOf(s.toolShape, s.color, s.fillColor, s.thickness, s.opacity)
                SubTabs(tabs, sub.coerceIn(0, tabs.size - 1)) { sub = it }
                Box(Modifier.padding(horizontal = 4.dp).height(56.dp), contentAlignment = Alignment.CenterStart) {
                    when (tabs[sub.coerceIn(0, tabs.size - 1)]) {
                        s.toolShape -> ShapePicker(sh.shape) { st.shape = st.shape.copy(shape = it) }
                        s.color -> Box(Modifier.padding(horizontal = 8.dp)) { ColorDots(InkPalette, sh.color) { st.shape = st.shape.copy(color = it) } }
                        s.fillColor -> Box(Modifier.padding(horizontal = 8.dp)) {
                            ColorDots(InkPalette, sh.fill, allowNone = true) { c -> st.shape = st.shape.copy(fill = if (c == 0) 0 else (c and 0x00FFFFFF) or (0x55 shl 24)) }
                        }
                        s.thickness -> Box(Modifier.padding(horizontal = 8.dp)) { LabeledSlider(s.thickness, sh.stroke, 0.5f..14f, pt(sh.stroke), { st.shape = st.shape.copy(stroke = it) }) }
                        else -> Box(Modifier.padding(horizontal = 8.dp)) { LabeledSlider(s.opacity, sh.opacity, 0.1f..1f, pct(sh.opacity), { st.shape = st.shape.copy(opacity = it) }) }
                    }
                }
            }
            Tool.MARK -> {
                MarkPicker(st.mark.mark) { st.mark = st.mark.copy(mark = it) }
                Box(Modifier.padding(horizontal = 12.dp)) { ColorDots(MarkPalette, st.mark.color) { st.mark = st.mark.copy(color = it) } }
            }
            Tool.NOTE -> Box(Modifier.padding(horizontal = 12.dp)) { ColorDots(MarkPalette, st.noteColor) { st.noteColor = it } }
            Tool.COVER -> Box(Modifier.padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        s.paperColor,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (st.coverAuto) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (st.coverAuto) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable { st.coverAuto = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    ColorDots(InkPalette, if (st.coverAuto) -1 else st.cover.fill) { c -> st.coverAuto = false; st.cover = st.cover.copy(fill = c) }
                }
            }
            else -> Unit
        }
    }
}

/** الصفحات: مصغّرات + لف/ترتيب/تكرار/صفحة فاضية/حذف. */
@Composable
fun PagesPanel(
    pages: List<EPage>,
    current: Int,
    thumb: suspend (EPage) -> Bitmap?,
    onSelect: (Int) -> Unit,
    onRotate: (Int) -> Unit,
    onMove: (Int) -> Unit,
    onDuplicate: () -> Unit,
    onBlank: () -> Unit,
    onDelete: () -> Unit,
) {
    val s = LocalStr.current
    val list = rememberLazyListState()
    LaunchedEffect(current) { runCatching { list.animateScrollToItem(current.coerceAtLeast(0)) } }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(state = list, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(pages, key = { _, p -> p.key }) { i, p ->
                val sel = i == current
                val bmp by produceState<Bitmap?>(null, p.key, p.src) { value = thumb(p) }
                val ratio = (if (p.rot % 180 == 0) p.wPt / p.hPt else p.hPt / p.wPt).coerceIn(0.45f, 1.6f)
                val boxW = 64f * ratio
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onSelect(i) }) {
                    Box(
                        Modifier.size(width = boxW.dp, height = 64.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(if (sel) 2.5.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        bmp?.let {
                            // الصورة بالاتجاه الأصلي، وبتتلف جوه الصندوق
                            val iw = if (p.rot % 180 == 0) boxW else 64f
                            val ih = if (p.rot % 180 == 0) 64f else boxW
                            Image(
                                it.asImageBitmap(), null,
                                Modifier.requiredSize(iw.dp, ih.dp).rotate(p.rot.toFloat()),
                                contentScale = ContentScale.FillBounds,
                            )
                        }
                    }
                    Text("${i + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        PanelRow {
            QuickAction(Icons.Outlined.RotateLeft, s.rotLeft) { onRotate(-90) }
            QuickAction(Icons.Outlined.RotateRight, s.rotRight) { onRotate(90) }
            QuickAction(Icons.Outlined.ArrowUpward, s.moveBefore) { onMove(-1) }
            QuickAction(Icons.Outlined.ArrowDownward, s.moveAfter) { onMove(1) }
            QuickAction(Icons.Outlined.ContentCopy, s.duplicate, onClick = onDuplicate)
            QuickAction(Icons.Outlined.AddBox, s.blankPage, onClick = onBlank)
            QuickAction(Icons.Outlined.Delete, s.delete, tint = MaterialTheme.colorScheme.error, onClick = onDelete)
        }
    }
}

/** زرار أداة في الشريط اللي تحت. */
@Composable
fun ToolChip(icon: @Composable (Color) -> Unit, label: String, selected: Boolean, locked: Boolean = false, onClick: () -> Unit) {
    val fg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent, label = "tc")
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).background(bg).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp).width(54.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            icon(fg)
            if (locked) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 7.dp, y = (-4).dp).size(14.dp).clip(CircleShape).background(Color(0xFFFF8A3D)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Lock, null, tint = Color.White, modifier = Modifier.size(9.dp)) }
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
fun PanelSurface(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            content()
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}
