package com.teahack.mlbb.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.ui.theme.Mei
import java.util.Locale

@Composable
fun GoldPanel(modifier: Modifier = Modifier, title: String? = null, trailing: @Composable (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mei.PanelGradient)
            .border(1.dp, Mei.Line, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (title != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 3.dp, height = 14.dp).background(Mei.GoldGradient))
            Spacer(Modifier.width(8.dp))
            Text(title.uppercase(Locale.ROOT), color = Mei.Gold, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
        content()
    }
}

@Composable
fun HeroAvatar(hero: Hero?, size: Dp, ring: Color = Mei.GoldDim, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(Mei.PanelHigh).border(1.5.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
        if (hero != null) {
            AsyncImage(model = hero.iconUrl.ifBlank { hero.portraitUrl }, contentDescription = hero.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else Text("+", color = ring, fontSize = (size.value * 0.4f).sp)
    }
}

@Composable
fun Tag(text: String, color: Color = Mei.Gold, modifier: Modifier = Modifier) {
    Text(text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 2.dp))
}

@Composable
fun StatLine(label: String, value: String, valueColor: Color = Mei.Text) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = Mei.Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, color = valueColor, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

fun pct(v: Double?): String = v?.let { String.format(Locale.ROOT, "%.2f%%", it) } ?: "—"
fun pts(v: Double): String = (if (v >= 0) "+" else "") + String.format(Locale.ROOT, "%.1f", v)
fun tierColor(tier: String?): Color = when (tier) { "S+" -> Mei.GoldBright; "S" -> Mei.Gold; "A" -> Color(0xFFBFA36A); "B" -> Mei.Muted; else -> Color(0xFF6E6A60) }
