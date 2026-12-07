package com.ruskcoder.wavemusic.ui.player

import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ruskcoder.wavemusic.ui.components.CrossfadeImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** One card in the artwork stack. [key] is stable across songs, so a card keeps its loaded picture. */
internal class StackCard(val key: String, val url: String?, val title: String? = null, val artist: String? = null)

/**
 * The artwork swipe, shared with the full player's backdrop so its picture crossfades along with
 * the card instead of after the song has changed. [next] and [previous] are the neighbouring
 * songs' art, which the backdrop keeps loaded; [target] is the one the card is moving toward and
 * [progress] how far (0 at rest, 1 when the card has left). [targetTitle] and [targetArtist] are
 * that song's, so the player's title and artist crossfade with it too.
 */
@androidx.compose.runtime.Stable
internal class ArtSwipe {
    var next by mutableStateOf<String?>(null)
    var previous by mutableStateOf<String?>(null)
    var target by mutableStateOf<String?>(null)
    var targetTitle by mutableStateOf<String?>(null)
    var targetArtist by mutableStateOf<String?>(null)
    var progress by androidx.compose.runtime.mutableFloatStateOf(0f)
}

internal val LocalArtSwipe = androidx.compose.runtime.staticCompositionLocalOf<ArtSwipe?> { null }

/** Lets the player's skip buttons throw the top card the way a swipe does. */
internal class ArtworkStackController {
    /** Throws the top card off to the left; false when there's no stack or no next song. */
    internal var throwNext: (() -> Boolean)? = null
    /** Throws the top card off to the right; false when there's no stack or no previous song. */
    internal var throwPrevious: (() -> Boolean)? = null
}

/** The card underneath, at rest: smaller, so it's hidden behind the top card until that moves. */
private const val UNDER_SCALE = 0.82f

/** A drag past this share of the card's width throws it, however slowly it was let go. */
private const val THROW_FRACTION = 0.3f

/** And a release faster than this throws it however short the drag was. */
private val FlingVelocity = 700.dp

/** Where a thrown card ends up, in card widths: far enough to be fully off the card's slot. */
private const val THROW_DISTANCE = 1.3f

/**
 * A sideways drag only claims the gesture when it's clearly sideways: horizontal movement this
 * many times the vertical. Anything steeper is left to the sheet, which closes the player.
 */
private const val HORIZONTAL_BIAS = 1.2f

/**
 * The full player's artwork as two stacked cards: the song now playing on top, and under it the
 * song a swipe would go to (the next one when dragging left, the previous one when dragging
 * right).
 *
 *  - The top card follows the finger sideways; the card under it scales up from [UNDER_SCALE] as
 *    the top one moves away, reaching full size as the top card fully leaves.
 *  - Let go short of the threshold and it springs back; past it (or flicked) it's thrown off and
 *    the song changes, with the card underneath already in place as the new top.
 *  - A drag that's mostly downward isn't claimed, so it still closes the player.
 *  - [controller] lets the next button run the same throw.
 */
@Composable
internal fun ArtworkStack(
    current: StackCard,
    previous: StackCard?,
    next: StackCard?,
    size: Dp,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    controller: ArtworkStackController? = null,
    /** Off: the card can't be swiped (the skip buttons still throw it). */
    swipeEnabled: Boolean = true,
    /** A double tap on the card, at that spot in root coordinates. */
    onDoubleTap: ((Offset) -> Unit)? = null,
) {
    val drag = remember { Animatable(0f) }
    /** Key of the card on its way out: the drag offset stays with it until the song has changed. */
    var flying by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val widthPx = with(density) { size.toPx() }
    val flingPx = with(density) { FlingVelocity.toPx() }
    val canNext by rememberUpdatedState(next != null)
    val canPrevious by rememberUpdatedState(previous != null)
    val goNext by rememberUpdatedState(onNext)
    val goPrevious by rememberUpdatedState(onPrevious)
    val currentKey by rememberUpdatedState(current.key)

    // The song changed under the thrown card (or by the skip buttons): the new top starts centred.
    LaunchedEffect(current.key) {
        if (flying != null && flying != current.key) {
            drag.snapTo(0f)
            flying = null
        }
    }

    /** Throws the top card off in [direction] (-1 left, 1 right), then changes the song. */
    fun throwCard(direction: Float, velocity: Float = 0f) {
        val thrownKey = currentKey
        flying = thrownKey
        scope.launch {
            val end = direction * widthPx * THROW_DISTANCE
            // From a swipe: a no-bounce spring that starts at the finger's speed and glides off.
            // From the skip button (no speed to carry): a timed ease-in-out (easeInOutCubic), so
            // the card eases away from rest and slows smoothly into place rather than snapping.
            val flung = sign(velocity) == direction && abs(velocity) > 0f
            val spec: androidx.compose.animation.core.AnimationSpec<Float> =
                if (flung) spring(dampingRatio = 1f, stiffness = 170f, visibilityThreshold = 1f)
                else tween(520, easing = androidx.compose.animation.core.CubicBezierEasing(0.65f, 0f, 0.35f, 1f))
            var changed = false
            fun change() {
                if (changed) return
                changed = true
                if (direction < 0) goNext() else goPrevious()
            }
            // The song changes once the card is out of sight, not after the spring's long tail.
            drag.animateTo(end, spec, initialVelocity = if (flung) velocity else 0f) {
                if (abs(value) >= widthPx * 1.05f) change()
            }
            change()
            // If the song didn't change after all, bring the card back.
            delay(800)
            if (flying == thrownKey && currentKey == thrownKey) {
                flying = null
                drag.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow))
            }
        }
    }

    // Tells the backdrop which songs are either side, and how far the card is toward one.
    val swipe = LocalArtSwipe.current
    val nextUrl by rememberUpdatedState(next?.url)
    val previousUrl by rememberUpdatedState(previous?.url)
    val nextCard by rememberUpdatedState(next)
    val previousCard by rememberUpdatedState(previous)
    if (swipe != null) {
        SideEffect {
            swipe.next = nextUrl
            swipe.previous = previousUrl
        }
        LaunchedEffect(swipe, widthPx) {
            androidx.compose.runtime.snapshotFlow { Triple(drag.value, flying, currentKey) }.collect { (x, thrown, key) ->
                // Once the song has changed under a thrown card, the backdrop already shows it.
                val moving = thrown == null || thrown == key
                val card = when {
                    !moving || x == 0f -> null
                    x < 0f -> nextCard
                    else -> previousCard
                }
                swipe.target = card?.url
                swipe.targetTitle = card?.title
                swipe.targetArtist = card?.artist
                swipe.progress = if (card == null) 0f else (abs(x) / widthPx).coerceIn(0f, 1f)
            }
        }
        DisposableEffect(swipe) {
            onDispose {
                swipe.next = null
                swipe.previous = null
                swipe.target = null
                swipe.targetTitle = null
                swipe.targetArtist = null
                swipe.progress = 0f
            }
        }
    }

    // Unhooked when the stack leaves (e.g. the video replaces it), so the button just skips.
    DisposableEffect(controller) {
        onDispose {
            controller?.throwNext = null
            controller?.throwPrevious = null
        }
    }
    SideEffect {
        controller?.throwNext = {
            if (flying == null && canNext) {
                throwCard(-1f)
                true
            } else {
                false
            }
        }
        controller?.throwPrevious = {
            if (flying == null && canPrevious) {
                throwCard(1f)
                true
            } else {
                false
            }
        }
    }

    var artOrigin by remember { mutableStateOf(Offset.Zero) }
    val doubleTap = rememberUpdatedState(onDoubleTap)
    Box(
        modifier = Modifier
            .size(size)
            .onGloballyPositioned { artOrigin = it.boundsInRoot().topLeft }
            .pointerInput(onDoubleTap != null) {
                if (onDoubleTap == null) return@pointerInput
                detectTapGestures(onDoubleTap = { p -> doubleTap.value?.invoke(artOrigin + p) })
            }
            .pointerInput(widthPx, swipeEnabled) {
                if (!swipeEnabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (flying != null) return@awaitEachGesture
                    // Decide the direction once the finger has moved a touch slop in any
                    // direction. Children see each move before the sheet does, so claiming the
                    // move here cancels the sheet's drag; leaving it lets the sheet take it.
                    var total = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (!change.pressed || change.isConsumed) return@awaitEachGesture
                        total += change.positionChange()
                        if (total.getDistance() > viewConfiguration.touchSlop) {
                            if (abs(total.x) <= abs(total.y) * HORIZONTAL_BIAS) return@awaitEachGesture
                            change.consume()
                            break
                        }
                    }

                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    val completed = horizontalDrag(down.id) { change ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val dx = change.positionChange().x
                        val x = drag.value
                        // No song that way: the card only gives a little, like a rubber band.
                        val blocked = (x + dx < 0 && !canNext) || (x + dx > 0 && !canPrevious)
                        val target = x + if (blocked) dx * 0.25f else dx
                        scope.launch { drag.snapTo(target) }
                        change.consume()
                    }

                    val velocity = if (completed) tracker.calculateVelocity().x else 0f
                    val x = drag.value
                    val direction = if (x != 0f) sign(x) else sign(velocity)
                    val allowed = (direction < 0 && canNext) || (direction > 0 && canPrevious)
                    val thrown = completed && allowed && (
                        abs(x) > widthPx * THROW_FRACTION ||
                            (abs(velocity) > flingPx && (x == 0f || sign(velocity) == sign(x)))
                        )
                    if (thrown) {
                        throwCard(direction, velocity)
                    } else {
                        scope.launch {
                            drag.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 300f), initialVelocity = velocity)
                        }
                    }
                }
            },
    ) {
        val x = drag.value
        // Underneath: the song the drag is heading for. Once the song has changed, the thrown
        // card is "previous" — it's off screen and gone, not dropped back underneath.
        val under = (if (x > 0f && previous != null) previous else next)?.takeIf { it.key != flying && it.key != current.key }
        // One keyed call site for both, so the card underneath stays the same composition (with
        // its picture loaded) when it becomes the top card.
        listOfNotNull(under, current).forEach { card ->
            val top = card.key == current.key
            key(card.key) {
                ArtCard(
                    url = card.url,
                    zIndex = if (top) 1f else 0f,
                    // The drag belongs to the top card, and to the thrown one until the song changes.
                    offsetX = { if (top && (flying == null || flying == card.key)) drag.value else 0f },
                    // The card underneath grows to full size as the top card leaves its slot.
                    scale = { if (top) 1f else UNDER_SCALE + (1f - UNDER_SCALE) * (abs(drag.value) / widthPx).coerceIn(0f, 1f) },
                )
            }
        }
    }
}

@Composable
private fun ArtCard(url: String?, zIndex: Float, offsetX: () -> Float, scale: () -> Float) {
    Box(
        modifier = Modifier
            .zIndex(zIndex)
            .fillMaxSize()
            .graphicsLayer {
                translationX = offsetX()
                val s = scale()
                scaleX = s
                scaleY = s
                shape = RoundedCornerShape(8.dp)
                clip = true
            }
            .background(Color(0xFF2A2A2E)),
    ) {
        if (url != null) {
            val request = rememberArtworkRequest(url)
            CrossfadeImage(
                key = url,
                model = request,
                modifier = Modifier.fillMaxSize(),
                imageModifier = Modifier.fillMaxSize(),
            )
        }
    }
}
