package com.naru.scanner.scan

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.naru.scanner.i18n.LocalStr
import kotlin.math.roundToInt

/** شريط قوة الفلتر: 70% = العادي، أقل = أقرب للصورة الأصلية، أكتر = أقوى. */
@Composable
fun StrengthRow(value: Float, modifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (Float) -> Unit) {
    val s = LocalStr.current
    Row(modifier.fillMaxWidth().height(40.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Tune, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(s.strength, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp, end = 10.dp))
        Slider(
            value = value, onValueChange = onChange, onValueChangeFinished = onDone, valueRange = 0f..1f,
            modifier = Modifier.weight(1f).testTag("strength"),
        )
        Text(
            "${(value * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Ltr), fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End, modifier = Modifier.padding(start = 8.dp).width(46.dp),
        )
    }
}
