package com.ruskcoder.wavemusic.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ruskcoder.wavemusic.data.BackgroundStyle
import com.ruskcoder.wavemusic.data.FooterButton
import com.ruskcoder.wavemusic.ui.player.icon
import androidx.compose.ui.graphics.graphicsLayer
import com.ruskcoder.wavemusic.data.MAX_SLIDER_THICKNESS
import com.ruskcoder.wavemusic.data.MAX_STAGES
import androidx.compose.foundation.layout.size
import com.ruskcoder.wavemusic.data.MIN_SLIDER_THICKNESS
import com.ruskcoder.wavemusic.data.MiniRounding
import com.ruskcoder.wavemusic.data.PlayerSliderStyle
import com.ruskcoder.wavemusic.data.Thumbnails
import com.ruskcoder.wavemusic.data.innertube.Thumbs
import com.ruskcoder.wavemusic.ui.UiState
import com.ruskcoder.wavemusic.ui.components.PillSlider
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.menus.confirm
import com.ruskcoder.wavemusic.ui.player.MiniPlayerPreview
import com.ruskcoder.wavemusic.ui.player.PlayerAppearancePreview
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlin.math.roundToInt

/*
 * Player and mini player appearance. Each change saves at once and shows in the preview at the
 * top of the page. The real player is hidden on these pages (see Route.hidesPlayer) so only the
 * preview shows.
 */

/**
 * What the previews show: the song playing, or with nothing playing, the last song played
 * (from History).
 */
@Composable
private fun rememberPreviewUi(): UiState {
    val app = LocalApp.current
    val ui by app.player.ui.collectAsStateWithLifecycle()
    val history by app.wave.history.entries.collectAsState()
    if (ui.currentId != null) return ui
    val song = history.firstOrNull()?.song ?: return ui
    return remember(song, ui) {
        ui.copy(
            title = song.title,
            artist = song.artist,
            thumbnailUrl = song.thumbnailUrl?.let { Thumbs.square(it, 226) } ?: Thumbnails.url(song.videoId, small = true),
            artworkUrl = app.player.artworkUrlFor(song),
            durationMs = song.durationSec * 1000L,
        )
    }
}

@Composable
fun PlayerAppearanceScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val saved by app.player.settings.collectAsStateWithLifecycle()
    val ui = rememberPreviewUi()
    // The preview's own pretend playback, flipped by its play button.
    var playing by remember { mutableStateOf(true) }
    ResetInBar("Reset player style?") { d ->
        app.player.updateSettings {
            it.copy(
                playerSlider = d.playerSlider,
                playerSliderThickness = d.playerSliderThickness,
                playerBackground = d.playerBackground,
                playerArtTint = d.playerArtTint,
                playerColorsTint = d.playerColorsTint,
                playerArtZoom = d.playerArtZoom,
                playerArtBlur = d.playerArtBlur,
                playerColorsStages = d.playerColorsStages,
                playerHeader = d.playerHeader,
                artSwipe = d.artSwipe,
                playButton = d.playButton,
                showQualityBadge = d.showQualityBadge,
                doubleTapLike = d.doubleTapLike,
                footerThree = d.footerThree,
                footerButtons = d.footerButtons,
            )
        }
    }
    SettingsPage("Player", contentPadding) {
        PlayerAppearancePreview(
            ui = ui,
            settings = saved,
            playing = playing,
            onTogglePlay = { playing = !playing },
            modifier = Modifier
                .fillMaxWidth(0.62f)
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 26.dp),
        )
        BackgroundStylePanel(
            title = "Background",
            detail = null,
            selected = saved.playerBackground,
            onSelect = { style -> app.player.updateSettings { it.copy(playerBackground = style) } },
            footer = backgroundSliders(
                style = saved.playerBackground,
                tint = if (saved.playerBackground == BackgroundStyle.Colors) saved.playerColorsTint else saved.playerArtTint,
                onTint = { v ->
                    app.player.updateSettings {
                        if (it.playerBackground == BackgroundStyle.Colors) it.copy(playerColorsTint = v) else it.copy(playerArtTint = v)
                    }
                },
                blur = saved.playerArtBlur,
                onBlur = { v -> app.player.updateSettings { it.copy(playerArtBlur = v) } },
                zoom = saved.playerArtZoom,
                onZoom = { v -> app.player.updateSettings { it.copy(playerArtZoom = v) } },
                stages = saved.playerColorsStages,
                onStages = { v -> app.player.updateSettings { it.copy(playerColorsStages = v) } },
            ),
        )
        Spacer(Modifier.height(22.dp))
        Group("Seek bar") {
            ChoiceRow(
                title = "Style",
                detail = null,
                options = PlayerSliderStyle.entries,
                selected = saved.playerSlider,
                label = { it.label },
            ) { style ->
                // Each style starts at the thickness it's drawn for.
                app.player.updateSettings { it.copy(playerSlider = style, playerSliderThickness = style.defaultThickness) }
            }
            ThicknessRow(saved.playerSliderThickness) { t ->
                app.player.updateSettings { it.copy(playerSliderThickness = t) }
            }
            com.ruskcoder.wavemusic.ui.player.SeekBarPreview(
                style = saved.playerSlider,
                thickness = saved.playerSliderThickness,
                color = LocalWaveColors.current.content,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
            )
        }
        Group("Play button") {
            ChoiceRow(
                title = "Style",
                detail = null,
                options = com.ruskcoder.wavemusic.data.PlayButtonStyle.entries,
                selected = saved.playButton,
                label = { it.label },
            ) { b -> app.player.updateSettings { it.copy(playButton = b) } }
        }
        Group("Layout") {
            ToggleRow(
                "Now Playing header",
                saved.playerHeader,
                icon = Icons.Disc,
            ) { on -> app.player.updateSettings { it.copy(playerHeader = on) } }
            ToggleRow(
                "Swipe artwork to change song",
                saved.artSwipe,
                icon = Icons.SkipForward,
            ) { on -> app.player.updateSettings { it.copy(artSwipe = on) } }
            ToggleRow(
                "Double tap artwork to like",
                saved.doubleTapLike,
                icon = Icons.Heart,
            ) { on -> app.player.updateSettings { it.copy(doubleTapLike = on) } }
            ToggleRow(
                "Quality badge",
                saved.showQualityBadge,
                icon = Icons.AudioLines,
            ) { on -> app.player.updateSettings { it.copy(showQualityBadge = on) } }
            // What the badge looks like.
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
                    .graphicsLayer { alpha = if (saved.showQualityBadge) 1f else 0.4f },
                contentAlignment = Alignment.Center,
            ) {
                com.ruskcoder.wavemusic.ui.player.V8QualityChip(label = "OPUS · 160")
            }
        }
        Group("Bottom bar") {
            ChoiceRow(
                title = "Left side",
                detail = null,
                options = listOf(false, true),
                selected = saved.footerThree,
                label = { if (it) "Three buttons" else "Loop button" },
            ) { three -> app.player.updateSettings { it.copy(footerThree = three) } }
            if (saved.footerThree) {
                saved.footerButtons.forEachIndexed { slot, current ->
                    FooterSlotRow(slot, current) { picked ->
                        app.player.updateSettings { s ->
                            // Picking one that's already in another slot swaps the two.
                            val list = s.footerButtons.toMutableList()
                            val other = list.indexOf(picked)
                            if (other >= 0 && other != slot) list[other] = list[slot]
                            list[slot] = picked
                            s.copy(footerButtons = list)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MiniPlayerAppearanceScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val saved by app.player.settings.collectAsStateWithLifecycle()
    val ui = rememberPreviewUi()
    ResetInBar("Reset mini player style?") { d ->
        app.player.updateSettings {
            it.copy(
                miniProgress = d.miniProgress,
                miniRounding = d.miniRounding,
                miniBackground = d.miniBackground,
                miniArtTint = d.miniArtTint,
                miniArtBlur = d.miniArtBlur,
                miniArtZoom = d.miniArtZoom,
                miniColorsTint = d.miniColorsTint,
                miniColorsStages = d.miniColorsStages,
            )
        }
    }
    SettingsPage("Mini player", contentPadding) {
        MiniPlayerPreview(
            ui = ui,
            rounding = saved.miniRounding,
            showProgress = saved.miniProgress,
            background = saved.miniBackground,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 30.dp),
        )
        BackgroundStylePanel(
            title = "Background",
            detail = null,
            selected = saved.miniBackground,
            onSelect = { style -> app.player.updateSettings { it.copy(miniBackground = style) } },
            footer = backgroundSliders(
                style = saved.miniBackground,
                tint = if (saved.miniBackground == BackgroundStyle.Colors) saved.miniColorsTint else saved.miniArtTint,
                onTint = { v ->
                    app.player.updateSettings {
                        if (it.miniBackground == BackgroundStyle.Colors) it.copy(miniColorsTint = v) else it.copy(miniArtTint = v)
                    }
                },
                blur = saved.miniArtBlur,
                onBlur = { v -> app.player.updateSettings { it.copy(miniArtBlur = v) } },
                zoom = saved.miniArtZoom,
                onZoom = { v -> app.player.updateSettings { it.copy(miniArtZoom = v) } },
                stages = saved.miniColorsStages,
                onStages = { v -> app.player.updateSettings { it.copy(miniColorsStages = v) } },
            ),
        )
        Spacer(Modifier.height(22.dp))
        Group("Mini player") {
            ToggleRow("Progress bar", saved.miniProgress) { on -> app.player.updateSettings { it.copy(miniProgress = on) } }
            ChoiceRow(
                title = "Rounding",
                detail = null,
                options = MiniRounding.entries,
                selected = saved.miniRounding,
                label = { it.label },
            ) { r -> app.player.updateSettings { it.copy(miniRounding = r) } }
        }
    }
}

/**
 * The background panel's sliders for [style]: tint, blur and zoom for the blurred artwork; tint
 * and stages for the gradient; none for a plain background.
 */
private fun backgroundSliders(
    style: BackgroundStyle,
    tint: Int,
    onTint: (Int) -> Unit,
    blur: Int,
    onBlur: (Int) -> Unit,
    zoom: Int,
    onZoom: (Int) -> Unit,
    stages: Int,
    onStages: (Int) -> Unit,
): (@Composable () -> Unit)? = when (style) {
    BackgroundStyle.Solid -> null
    BackgroundStyle.Colors -> {
        {
            PanelSlider("Tint", tint, 0, 90, "%", onTint)
            Spacer(Modifier.height(6.dp))
            PanelSlider("Stages", stages, 2, MAX_STAGES, "", onStages)
        }
    }
    BackgroundStyle.Artwork -> {
        {
            PanelSlider("Tint", tint, 0, 90, "%", onTint)
            Spacer(Modifier.height(6.dp))
            PanelSlider("Blur", blur, 0, 100, "%", onBlur)
            Spacer(Modifier.height(6.dp))
            PanelSlider("Zoom", zoom, 100, 200, "%", onZoom)
        }
    }
}

/**
 * A reset button at the page bar's right edge: asks [question] first, then hands [onReset] the
 * default settings to copy from.
 */
@Composable
private fun ResetInBar(question: String, onReset: (com.ruskcoder.wavemusic.data.SpeedSettings) -> Unit) {
    val entry = com.ruskcoder.wavemusic.ui.nav.LocalNavEntry.current
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val reset by androidx.compose.runtime.rememberUpdatedState(onReset)
    androidx.compose.runtime.SideEffect {
        entry?.actions = {
            com.ruskcoder.wavemusic.ui.components.IconCircle(
                Icons.Refresh,
                onClick = {
                    app.confirm(
                        title = question,
                        message = "Everything on this page goes back to how it started.",
                        confirm = "Reset",
                    ) { reset(com.ruskcoder.wavemusic.data.SpeedSettings()) }
                },
                tint = colors.content,
            )
        }
    }
    androidx.compose.runtime.DisposableEffect(entry) { onDispose { entry?.actions = null } }
}

/** A labelled slider inside a panel, for a whole-number setting from [min] to [max]. */
@Composable
private fun PanelSlider(title: String, value: Int, min: Int, max: Int, unit: String, onChange: (Int) -> Unit) {
    val colors = LocalWaveColors.current
    val span = (max - min).toFloat()
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.content, modifier = Modifier.weight(1f))
            Text("$value$unit", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
        }
        Spacer(Modifier.height(6.dp))
        PillSlider(
            value = (value - min) / span,
            onValueChange = { f -> onChange((min + (f * span).roundToInt()).coerceIn(min, max)) },
            track = controlTint(),
            fill = colors.accent,
        )
    }
}

/** One of the bottom bar's three buttons: a row of icon pills, one per kind of button. */
@Composable
private fun FooterSlotRow(slot: Int, selected: FooterButton, onSelect: (FooterButton) -> Unit) {
    val colors = LocalWaveColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Button ${slot + 1}", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = colors.content, modifier = Modifier.weight(1f))
            Text(selected.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween) {
            FooterButton.entries.forEach { option ->
                val on = option == selected
                // The highlight fades from the old pick to the new.
                val fill by androidx.compose.animation.animateColorAsState(if (on) colors.accent else colors.accentContainer, label = "slotFill")
                val tint by androidx.compose.animation.animateColorAsState(if (on) colors.onAccent else colors.content, label = "slotTint")
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(fill)
                        .clickable { onSelect(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    WaveIcon(option.icon, size = 18.dp, tint = tint)
                }
            }
        }
    }
}

/** A titled row of pills, one per option, the selected one filled with the accent. */
@Composable
private fun <T> ChoiceRow(
    title: String,
    detail: String?,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = LocalWaveColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = colors.content)
        if (detail != null) Text(detail, fontSize = 14.sp, lineHeight = 18.sp, color = colors.contentDim)
        Spacer(Modifier.height(12.dp))
        FillRow(spacing = 8.dp) {
            options.forEach { option ->
                val on = option == selected
                val fill by androidx.compose.animation.animateColorAsState(if (on) colors.accent else colors.accentContainer, label = "pillFill")
                val ink by androidx.compose.animation.animateColorAsState(if (on) colors.onAccent else colors.content, label = "pillInk")
                Box(
                    Modifier
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(fill)
                        .clickable { onSelect(option) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label(option),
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

/** The seek bar's thickness, in whole dp. */
@Composable
private fun ThicknessRow(thickness: Int, onChange: (Int) -> Unit) {
    val colors = LocalWaveColors.current
    val span = (MAX_SLIDER_THICKNESS - MIN_SLIDER_THICKNESS).toFloat()
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Thickness", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = colors.content, modifier = Modifier.weight(1f))
            Text("$thickness dp", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
        }
        Spacer(Modifier.height(10.dp))
        PillSlider(
            value = (thickness - MIN_SLIDER_THICKNESS) / span,
            onValueChange = { f -> onChange((MIN_SLIDER_THICKNESS + (f * span).roundToInt()).coerceIn(MIN_SLIDER_THICKNESS, MAX_SLIDER_THICKNESS)) },
            track = controlTint(),
            fill = colors.accent,
        )
    }
}
