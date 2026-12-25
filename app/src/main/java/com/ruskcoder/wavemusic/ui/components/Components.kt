package com.ruskcoder.wavemusic.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.Thumbnails
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import com.composables.icons.lucide.R as LucideR

/** Lucide icons (stroke) plus a few filled variants of the player controls. */
object Icons {
    val House = LucideR.drawable.lucide_ic_house
    val Search = LucideR.drawable.lucide_ic_search
    val Library = LucideR.drawable.lucide_ic_library
    val Settings = LucideR.drawable.lucide_ic_settings
    val ArrowLeft = LucideR.drawable.lucide_ic_arrow_left
    val ChevronRight = LucideR.drawable.lucide_ic_chevron_right
    val Play = LucideR.drawable.lucide_ic_play
    val Pause = LucideR.drawable.lucide_ic_pause
    val SkipForward = LucideR.drawable.lucide_ic_skip_forward
    val More = LucideR.drawable.lucide_ic_ellipsis_vertical
    val Heart = LucideR.drawable.lucide_ic_heart
    val VolumeMute = LucideR.drawable.lucide_ic_volume_x
    val Volume = LucideR.drawable.lucide_ic_volume_2
    val Queue = LucideR.drawable.lucide_ic_list_music
    val Lyrics = LucideR.drawable.lucide_ic_message_square_quote
    val Sleep = LucideR.drawable.lucide_ic_moon
    val Bluetooth = LucideR.drawable.lucide_ic_bluetooth
    val Phone = LucideR.drawable.lucide_ic_smartphone
    val AudioLines = LucideR.drawable.lucide_ic_audio_lines
    val Music = LucideR.drawable.lucide_ic_music
    val Moon = LucideR.drawable.lucide_ic_moon
    val Sun = LucideR.drawable.lucide_ic_sun
    val Shuffle = LucideR.drawable.lucide_ic_shuffle
    val Check = LucideR.drawable.lucide_ic_check
    val Trash = LucideR.drawable.lucide_ic_trash_2
    val Download = LucideR.drawable.lucide_ic_download
    val List = LucideR.drawable.lucide_ic_list
    val LayoutGrid = LucideR.drawable.lucide_ic_layout_grid
    val LayoutList = LucideR.drawable.lucide_ic_layout_list
    val Radio = LucideR.drawable.lucide_ic_radio
    val Pencil = LucideR.drawable.lucide_ic_pencil
    val Lock = LucideR.drawable.lucide_ic_lock
    val Palette = LucideR.drawable.lucide_ic_palette
    val Plus = LucideR.drawable.lucide_ic_plus
    val Folder = LucideR.drawable.lucide_ic_folder
    val FolderOpen = LucideR.drawable.lucide_ic_folder_open
    val FolderPlus = LucideR.drawable.lucide_ic_folder_plus
    val ListPlus = LucideR.drawable.lucide_ic_list_plus
    val ListEnd = LucideR.drawable.lucide_ic_list_end
    val ListStart = LucideR.drawable.lucide_ic_list_start
    val User = LucideR.drawable.lucide_ic_user_round
    val Disc = LucideR.drawable.lucide_ic_disc_3
    val Share = LucideR.drawable.lucide_ic_share_2
    val Close = LucideR.drawable.lucide_ic_x
    val ChevronDown = LucideR.drawable.lucide_ic_chevron_down
    val ChevronUp = LucideR.drawable.lucide_ic_chevron_up
    val LogOut = LucideR.drawable.lucide_ic_log_out
    val LogIn = LucideR.drawable.lucide_ic_log_in
    val Gauge = LucideR.drawable.lucide_ic_gauge
    val Code = LucideR.drawable.lucide_ic_code
    val Info = LucideR.drawable.lucide_ic_info
    val SquarePen = LucideR.drawable.lucide_ic_square_pen
    val History = LucideR.drawable.lucide_ic_history
    val Bookmark = LucideR.drawable.lucide_ic_bookmark
    val BookmarkCheck = LucideR.drawable.lucide_ic_bookmark_check
    val UserPlus = LucideR.drawable.lucide_ic_user_plus
    val UserCheck = LucideR.drawable.lucide_ic_user_check
    val Refresh = LucideR.drawable.lucide_ic_refresh_cw
    val Users = LucideR.drawable.lucide_ic_users
    val Cloud = LucideR.drawable.lucide_ic_cloud
    val CloudUpload = LucideR.drawable.lucide_ic_cloud_upload
    val ArrowUpLeft = LucideR.drawable.lucide_ic_arrow_up_left
    val SearchX = LucideR.drawable.lucide_ic_search_x
    val Mic = LucideR.drawable.lucide_ic_mic_vocal
    val Album = LucideR.drawable.lucide_ic_disc_album
    val Sparkles = LucideR.drawable.lucide_ic_sparkles
    val CircleX = LucideR.drawable.lucide_ic_circle_x
    val CircleCheck = LucideR.drawable.lucide_ic_circle_check
    val Gamepad = LucideR.drawable.lucide_ic_gamepad_2
    val Pipette = LucideR.drawable.lucide_ic_pipette
    val ArrowUpDown = LucideR.drawable.lucide_ic_arrow_up_down
    val SortDescending = LucideR.drawable.lucide_ic_arrow_down_wide_narrow
    val SortAscending = LucideR.drawable.lucide_ic_arrow_up_narrow_wide
    val Timer = LucideR.drawable.lucide_ic_timer
    val Stats = LucideR.drawable.lucide_ic_chart_no_axes_column
    val TrendingUp = LucideR.drawable.lucide_ic_trending_up
    val Smile = LucideR.drawable.lucide_ic_smile
    val HardDrive = LucideR.drawable.lucide_ic_hard_drive
    val DatabaseBackup = LucideR.drawable.lucide_ic_database_backup
    val Archive = LucideR.drawable.lucide_ic_archive
    val ArchiveRestore = LucideR.drawable.lucide_ic_archive_restore
    val Waves = LucideR.drawable.lucide_ic_waves
    val FastForward = LucideR.drawable.lucide_ic_fast_forward
    val Globe = LucideR.drawable.lucide_ic_globe
    val Sliders = LucideR.drawable.lucide_ic_sliders_horizontal
    val Languages = LucideR.drawable.lucide_ic_languages
    val Minus = LucideR.drawable.lucide_ic_minus
    val Clock = LucideR.drawable.lucide_ic_clock
    val FilePen = LucideR.drawable.lucide_ic_file_pen_line
    val TextSearch = LucideR.drawable.lucide_ic_text_search
    val Grip = LucideR.drawable.lucide_ic_grip_vertical

    val PlayFilled = com.ruskcoder.wavemusic.R.drawable.wave_play_filled
    val PauseFilled = com.ruskcoder.wavemusic.R.drawable.wave_pause_filled
    val SkipForwardFilled = com.ruskcoder.wavemusic.R.drawable.wave_skip_forward_filled
    val SkipBackFilled = com.ruskcoder.wavemusic.R.drawable.wave_skip_back_filled
    val Explicit = com.ruskcoder.wavemusic.R.drawable.wave_explicit
    val HeartFilled = com.ruskcoder.wavemusic.R.drawable.wave_heart_filled
    val FastForwardFilled = com.ruskcoder.wavemusic.R.drawable.wave_fast_forward_filled
    val RewindFilled = com.ruskcoder.wavemusic.R.drawable.wave_rewind_filled
}

@Composable
fun WaveIcon(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalContentColor.current,
) {
    Icon(painterResource(icon), contentDescription = null, modifier = modifier.size(size), tint = tint)
}

/**
 * Frosted surface used by the top bar and tab bar.
 *
 * The saturation boost keeps colour visible through the blur, so dark content behind the bar
 * still reads as frosted glass instead of a flat tint. [backgroundColor] fills the blur's
 * sampling area so the edges don't fade toward transparent.
 */
@Composable
fun rememberGlassStyle(progress: Float = 1f, tint: Float = 1f): HazeBlurStyle {
    val colors = LocalWaveColors.current
    val background = MaterialTheme.colorScheme.background
    // [progress] (0–1) grows the blur and tint together, for bars that frost in as a page
    // scrolls. Stepped so a scroll doesn't build a new style every frame.
    val p = (kotlin.math.round(progress.coerceIn(0f, 1f) * 40f) / 40f)
    return remember(colors, background, p, tint) {
        HazeBlurStyle {
            // Haze samples one blur radius past the bar's edges, so a big radius pulls in a glow
            // from content just outside the bar. A small one keeps that to a few dp.
            blurRadius(14.dp * p)
            noiseFactor(0.03f)
            backgroundColor(background)
            colorEffects(
                listOf(
                    HazeColorEffect.colorFilter(
                        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.8f) }),
                    ),
                    HazeColorEffect.tint(colors.glass.copy(alpha = colors.glass.alpha * p * tint)),
                ),
            )
            fallbackColorEffect(HazeColorEffect.tint(colors.glassFallback.copy(alpha = colors.glassFallback.alpha * (0.75f + 0.25f * tint))))
        }
    }
}

/** Full-resolution blur input. The default adaptive mode downsamples, which looks uneven on bars. */
fun Modifier.glass(state: HazeState, style: HazeBlurStyle, maxZ: Float? = null): Modifier =
    hazeBlur(
        // A bar blurs the layers up to its own page ([maxZ]); without one, every layer.
        input = HazeInput.Sources(
            state,
            if (maxZ == null) dev.chrisbanes.haze.HazeSourceSelection.All
            else dev.chrisbanes.haze.HazeSourceSelection.All.where { it.zIndex <= maxZ },
        ),
        style = style,
        performanceMode = HazePerformanceMode.Quality,
    )

/** One rounded, inset row. Each item stands alone rather than sharing a grouped card. */
@Composable
fun InsetItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalWaveColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.inset)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Thumb-less pill slider, as in the player's seek and volume bars. Tap or drag anywhere on it. */
@Composable
fun PillSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {},
    thickness: Dp = 8.dp,
    track: Color,
    fill: Color,
    height: Dp = 28.dp,
) {
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    Box(
        modifier = modifier
            .height(height)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    change((offset.x / size.width).coerceIn(0f, 1f))
                    finished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = { finished() },
                    onDragCancel = { finished() },
                ) { pointer, _ ->
                    pointer.consume()
                    change((pointer.position.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(thickness)
                .clip(CircleShape)
                .background(track),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(value.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(fill),
            )
        }
    }
}

/**
 * 2×2 grid of the first four songs' art, like a playlist cover. Fewer songs repeat to fill it.
 * YouTube thumbnails are 16:9, so each tile is centre-cropped to a square.
 */
@Composable
fun Collage(songs: List<Song>, modifier: Modifier = Modifier, large: Boolean = false, small: Boolean = true) {
    val picks = if (songs.isEmpty()) emptyList() else List(4) { songs[it % songs.size] }
    val colors = LocalWaveColors.current
    Column(modifier.background(colors.inset)) {
        picks.chunked(2).forEach { row ->
            Row(Modifier.weight(1f)) {
                row.forEach { song ->
                    AsyncImage(
                        model = song.thumbnailUrl ?: Thumbnails.url(song.videoId, small = small, large = large),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}
