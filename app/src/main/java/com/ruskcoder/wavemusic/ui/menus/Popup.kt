package com.ruskcoder.wavemusic.ui.menus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/**
 * Draws the open popup menu: a small glass card under its button (right edges lined up), or above
 * it when there's no room below. Drawn in the app's own window, like the sheets, so it blurs what's
 * behind it the same way.
 */
@Composable
fun PopupHost(state: MenuState, hazeState: HazeState) {
    val colors = LocalWaveColors.current
    var last by remember { mutableStateOf(state.popup) }
    if (state.popup != null) last = state.popup
    val open = state.popup != null
    if (open) BackHandler(onBack = state::dismissPopup)
    val density = LocalDensity.current
    val gap = with(density) { 6.dp.roundToPx() }
    val edge = with(density) { 12.dp.roundToPx() }

    val scrim by androidx.compose.animation.core.animateFloatAsState(if (open && last?.dim == true) 0.45f else 0f, tween(160), label = "popupScrim")
    if (open || scrim > 0f) {
        Box(
            Modifier
                .fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = scrim))
                .then(if (open) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = state::dismissPopup) else Modifier),
        )
    }
    val spec = last ?: return
    Layout(
        content = {
            AnimatedVisibility(
                visible = open,
                enter = fadeIn(tween(140)) + scaleIn(tween(160), initialScale = 0.9f, transformOrigin = TransformOrigin(1f, 0f)),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.94f, transformOrigin = TransformOrigin(1f, 0f)),
            ) {
                val style = remember(colors) {
                    HazeBlurStyle {
                        blurRadius(30.dp)
                        noiseFactor(0f)
                        backgroundColor(colors.background)
                    }
                }
                Column(
                    Modifier
                        .widthIn(min = 200.dp, max = 280.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .hazeBlur(HazeInput.Sources(hazeState, HazeSourceSelection.All), style = style)
                        .background(colors.background.copy(alpha = if (colors.isDark) 0.55f else 0.72f))
                        .padding(vertical = 6.dp),
                    content = spec.content,
                )
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val placeable = measurables.firstOrNull()?.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable ?: return@layout
            val a = spec.anchor
            val x = (a.right.toInt() - placeable.width).coerceIn(edge, (constraints.maxWidth - placeable.width - edge).coerceAtLeast(edge))
            val below = a.bottom.toInt() + gap
            val y = if (below + placeable.height <= constraints.maxHeight - edge) below else (a.top.toInt() - gap - placeable.height).coerceAtLeast(edge)
            placeable.place(x, y)
        }
    }
}

/** A row in a popup menu: label, optional leading icon, a check when [checked]. */
@Composable
fun PopupItem(
    label: String,
    checked: Boolean = false,
    icon: Int? = null,
    enabled: Boolean = true,
    /** Drawn in place of [icon], e.g. a service's logo in its own colours. */
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = LocalWaveColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        } else if (icon != null) {
            WaveIcon(icon, size = 18.dp, tint = colors.content)
            Spacer(Modifier.width(12.dp))
        }
        Text(label, fontSize = 15.sp, color = if (enabled) colors.content else colors.contentDim, modifier = Modifier.weight(1f))
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (checked) WaveIcon(Icons.Check, size = 18.dp, tint = colors.accent)
        }
    }
}

@Composable
fun PopupLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = LocalWaveColors.current.contentDim,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
fun PopupDivider() {
    Box(
        Modifier
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalWaveColors.current.contentDim.copy(alpha = 0.18f)),
    )
}
