package com.naru.scanner.ui.home

import androidx.compose.foundation.layout.Spacer
import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.common.ProBadge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.ToolCat
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.IconBadge
import com.naru.scanner.ui.common.bouncyClick
import com.naru.scanner.ui.theme.LocalExtras
import com.naru.scanner.ui.title

@Composable
fun ToolsTab(onTool: (Tool) -> Unit) {
    val s = LocalStr.current
    val extras = LocalExtras.current
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 130.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.statusBarsPadding().padding(top = 12.dp, start = 4.dp)) {
                Text(s.toolsTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(s.toolsSub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // كارت المسح الكبير
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(extras.heroBrush)
                    .bouncyClick { onTool(Tool.SCAN) }
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.CameraAlt, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                HGap(14)
                Column(Modifier.weight(1f)) {
                    Text(Tool.SCAN.title(s), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(Tool.SCAN.subtitle(s), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = Color.White)
            }
        }
        ToolCat.entries.forEach { cat ->
            val tools = Tool.entries.filter { it.cat == cat && it != Tool.SCAN }
            item(span = { GridItemSpan(maxLineSpan) }, key = "cat-" + cat.name) {
                Text(
                    cat.title(s), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                )
            }
            items(tools, key = { it.id }) { t -> ToolCard(t) { onTool(t) } }
        }
    }
}

@Composable
private fun ToolCard(t: Tool, onClick: () -> Unit) {
    val s = LocalStr.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .bouncyClick(onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            IconBadge(t.icon, t.tint, 46)
            Spacer(Modifier.weight(1f))
            if (t.pro && !Pro.active) ProBadge()
        }
        Column {
            Text(t.title(s), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                t.subtitle(s), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
