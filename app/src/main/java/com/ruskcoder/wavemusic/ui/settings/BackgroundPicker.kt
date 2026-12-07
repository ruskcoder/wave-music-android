package com.ruskcoder.wavemusic.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.BackgroundStyle
import com.ruskcoder.wavemusic.data.SpeedSettings
import com.ruskcoder.wavemusic.ui.components.PanelShape
import com.ruskcoder.wavemusic.ui.components.panelTint
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/** The app background style as a row of three pills, styled like the accent picker. */
@Composable
fun BackgroundPicker(settings: SpeedSettings, onChange: ((SpeedSettings) -> SpeedSettings) -> Unit) {
    BackgroundStylePanel(
        title = "App Background",
        detail = null,
        options = BackgroundStyle.entries,
        selected = settings.backgroundStyle,
        onSelect = { style -> onChange { it.copy(backgroundStyle = style) } },
        footer = if (settings.backgroundStyle == BackgroundStyle.Solid) null else {
            {
                PanelSlider("Tint", settings.backgroundTint, 0, 100, "%") { v -> onChange { it.copy(backgroundTint = v) } }
                // The gradient is soft already; blur is for the pictures.
                if (settings.backgroundStyle != BackgroundStyle.Colors) {
                    Spacer(Modifier.height(6.dp))
                    PanelSlider("Blur", settings.backgroundBlur, 0, 100, "%") { v -> onChange { it.copy(backgroundBlur = v) } }
                }
            }
        },
    )
}

/** A background style picker on its own panel: a title, what it shows, the pills, then [footer]. */
@Composable
internal fun BackgroundStylePanel(
    title: String,
    detail: String?,
    selected: BackgroundStyle,
    /** The player's own backgrounds have no Accent option. */
    options: List<BackgroundStyle> = BackgroundStyle.entries.filter { it != BackgroundStyle.Accent },
    onSelect: (BackgroundStyle) -> Unit,
    footer: (@Composable () -> Unit)? = null,
) {
    val colors = LocalWaveColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(PanelShape)
            .background(panelTint())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.content)
        if (detail != null) Text(detail, fontSize = 13.sp, color = colors.contentDim)
        Spacer(Modifier.height(14.dp))
        // Two per row, like the accent picker; an odd last one takes the whole row.
        Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
          options.chunked(2).forEach { row ->
           androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            row.forEach { style ->
                val on = style == selected
                val fill by androidx.compose.animation.animateColorAsState(if (on) colors.accent else colors.accentContainer, label = "pillFill")
                val ink by androidx.compose.animation.animateColorAsState(if (on) colors.onAccent else colors.content, label = "pillInk")
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(fill)
                        .clickable { onSelect(style) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        style.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = ink,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
           }
          }
        }
        if (footer != null) {
            Spacer(Modifier.height(12.dp))
            footer()
        }
    }
}

/**
 * Lays its children out in one row filling the width: each gets its natural width, and whatever
 * space is left is shared equally, so longer labels get wider buttons and nothing overflows.
 */
@Composable
internal fun FillRow(spacing: Dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val total = constraints.maxWidth - gap * (measurables.size - 1).coerceAtLeast(0)
        val natural = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight) }
        val sum = natural.sum().coerceAtLeast(1)
        val widths = if (sum <= total) {
            val extra = (total - sum) / measurables.size
            natural.map { it + extra }
        } else {
            // Too long to fit: shrink each in proportion.
            natural.map { it * total / sum }
        }
        val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints.fixedWidth(widths[i].coerceAtLeast(0))) }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(constraints.maxWidth, height) {
            var x = 0
            placeables.forEach {
                it.placeRelative(x, (height - it.height) / 2)
                x += it.width + gap
            }
        }
    }
}
