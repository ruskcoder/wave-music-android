package com.ruskcoder.wavemusic.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.AccentMode
import com.ruskcoder.wavemusic.data.SpeedSettings
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.PillSlider
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

private val presets = listOf(
    0xFFE94F8A, // pink
    0xFFEF4444, // red
    0xFFF59E0B, // amber
    0xFF22C55E, // green
    0xFF14B8A6, // teal
    0xFF3B82F6, // blue
    0xFF8B5CF6, // violet
    0xFFA3A3A3, // silver
).map { it.toInt() }

/** "#E94F8A" for an ARGB int. */
private fun hex(argb: Int) = String.format("#%06X", argb and 0xFFFFFF)

/** Accent source as a 2×2 grid (the last cell picks a custom colour), then the background tint. */
@Composable
fun AccentPicker(settings: SpeedSettings, hasArt: Boolean, onChange: ((SpeedSettings) -> SpeedSettings) -> Unit) {
    val colors = LocalWaveColors.current
    val app = LocalApp.current
    val modes = AccentMode.entries.filter {
        it != AccentMode.Wallpaper || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
    val detail = when (settings.accentMode) {
        AccentMode.None -> "Black and white only."
        AccentMode.Wallpaper -> "Matches your wallpaper colors (Material You)."
        AccentMode.AlbumArt ->
            if (hasArt) "Follows the cover of the song playing." else "Follows the cover of the song playing. Play something to see it."
        AccentMode.Custom -> "Your own color. Tap it to change."
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(com.ruskcoder.wavemusic.ui.components.PanelShape)
            .background(com.ruskcoder.wavemusic.ui.components.panelTint())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WaveIcon(Icons.Palette, size = 22.dp, tint = colors.content)
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Accent color", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.content)
                Text(detail, fontSize = 13.sp, color = colors.contentDim)
            }
        }

        Spacer(Modifier.height(14.dp))
        // Two per row, each half the width less the gap.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            modes.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { mode ->
                        val selected = mode == settings.accentMode
                        val fg = if (selected) colors.onAccent else colors.content
                        Row(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(CircleShape)
                                .background(if (selected) colors.accent else colors.accentContainer)
                                .clickable {
                                    if (mode == AccentMode.Custom) {
                                        app.pickColor(settings.accentColor) { argb ->
                                            onChange { it.copy(accentMode = AccentMode.Custom, accentColor = argb) }
                                        }
                                    } else {
                                        onChange { it.copy(accentMode = mode) }
                                    }
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (mode == AccentMode.Custom && settings.accentMode == AccentMode.Custom) {
                                Box(
                                    Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(settings.accentColor))
                                        .border(1.5.dp, fg.copy(alpha = 0.6f), CircleShape),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(hex(settings.accentColor), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
                            } else {
                                if (mode == AccentMode.Custom) {
                                    WaveIcon(Icons.Pipette, size = 16.dp, tint = fg)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(mode.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
                            }
                        }
                    }
                    // Odd count: keep the last button half width.
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        val tintEnabled = settings.accentMode != AccentMode.None
        Column(Modifier.alpha(if (tintEnabled) 1f else 0.4f)) {
            Row {
                Text("Background tint", fontSize = 14.sp, color = colors.content, modifier = Modifier.weight(1f))
                Text("${(settings.surfaceTint * 100).toInt()}%", fontSize = 14.sp, color = colors.contentDim)
            }
            PillSlider(
                value = settings.surfaceTint,
                onValueChange = { v -> if (tintEnabled) onChange { it.copy(surfaceTint = v) } },
                track = colors.content.copy(alpha = 0.12f),
                fill = colors.accent,
                thickness = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** A colour picker dialog: saturation/brightness square, hue bar, presets, and the hex code. */
private fun com.ruskcoder.wavemusic.ui.nav.AppController.pickColor(initial: Int, onPick: (Int) -> Unit) {
    menus.showDialog {
        val colors = LocalWaveColors.current
        val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
        var hue by remember { mutableFloatStateOf(start[0]) }
        var sat by remember { mutableFloatStateOf(start[1]) }
        var value by remember { mutableFloatStateOf(start[2]) }
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))

        Text("Accent color", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
        Spacer(Modifier.height(16.dp))
        SatValSquare(hue, sat, value) { s, v ->
            sat = s
            value = v
        }
        Spacer(Modifier.height(14.dp))
        HueBar(hue) { hue = it }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            presets.forEach { p ->
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(p))
                        .clickable {
                            val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(p, it) }
                            hue = hsv[0]
                            sat = hsv[1]
                            value = hsv[2]
                        },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color(argb)))
            Spacer(Modifier.width(10.dp))
            Text(hex(argb), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content, modifier = Modifier.weight(1f))
            Text(
                "Cancel",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.contentDim,
                modifier = Modifier.clip(CircleShape).clickable { menus.dismissDialog() }.padding(horizontal = 14.dp, vertical = 10.dp),
            )
            Text(
                "Done",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onAccent,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable {
                        menus.dismissDialog()
                        onPick(argb or 0xFF000000.toInt())
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

/** Saturation left to right, brightness bottom to top, for the current hue. Tap or drag. */
@Composable
private fun SatValSquare(hue: Float, sat: Float, value: Float, onChange: (Float, Float) -> Unit) {
    val set by rememberUpdatedState(onChange)
    val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(170.dp)
            .clip(RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                fun pick(x: Float, y: Float) =
                    set((x / size.width).coerceIn(0f, 1f), 1f - (y / size.height).coerceIn(0f, 1f))
                detectTapGestures { pick(it.x, it.y) }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    set((change.position.x / size.width).coerceIn(0f, 1f), 1f - (change.position.y / size.height).coerceIn(0f, 1f))
                }
            },
    ) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.White, pure))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black))))
        val marker = 22.dp
        Box(
            Modifier
                .offset(x = (maxWidth - marker) * sat, y = (maxHeight - marker) * (1f - value))
                .size(marker)
                .border(3.dp, Color.White, CircleShape)
                .padding(3.dp)
                .clip(CircleShape)
                .background(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))),
        )
    }
}

/** Rainbow strip with a ring marking the current hue. Tap or drag to pick. */
@Composable
private fun HueBar(hue: Float, onHue: (Float) -> Unit) {
    val set by rememberUpdatedState(onHue)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { set((it.x / size.width).coerceIn(0f, 1f) * 360f) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    set((change.position.x / size.width).coerceIn(0f, 1f) * 360f)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(rainbowStops)),
        )
        val marker = 24.dp
        Box(
            Modifier
                .offset(x = (maxWidth - marker) * (hue / 360f))
                .size(marker)
                .clip(CircleShape)
                .background(Color.White)
                .padding(3.dp)
                .clip(CircleShape)
                .background(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))),
        )
    }
}

private val rainbowStops: List<Color> =
    (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f))) }
