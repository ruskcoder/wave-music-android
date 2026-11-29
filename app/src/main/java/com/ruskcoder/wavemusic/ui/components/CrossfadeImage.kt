package com.ruskcoder.wavemusic.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private class ArtLayer(val id: Int, val key: Any?, val model: Any?) {
    val alpha = Animatable(0f)
}

/**
 * An image that crossfades when [key] changes: the old picture stays until the new one has
 * loaded, then the new one fades in over it and the old one is dropped. Each picture keeps its
 * own composition, so nothing reloads or flashes empty mid-fade.
 *
 * [imageModifier] is applied to every picture (blur, scale, alpha and the like).
 */
@Composable
fun CrossfadeImage(
    key: Any?,
    model: Any?,
    modifier: Modifier = Modifier,
    imageModifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    durationMs: Int = 450,
    onError: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val layers = remember { mutableStateListOf<ArtLayer>() }
    val nextId = remember { intArrayOf(0) }
    LaunchedEffect(key, model) {
        val top = layers.lastOrNull()
        if (top != null && top.key == key && top.model == model) return@LaunchedEffect
        // The first picture shows as soon as it loads, with no fade from nothing.
        layers += ArtLayer(nextId[0]++, key, model)
    }
    Box(modifier) {
        layers.forEach { layer ->
            key(layer.id) {
                AsyncImage(
                    model = layer.model,
                    contentDescription = null,
                    contentScale = contentScale,
                    onSuccess = {
                        scope.launch {
                            if (layers.size == 1) layer.alpha.snapTo(1f) else layer.alpha.animateTo(1f, tween(durationMs))
                            // Everything under a fully shown picture is hidden: drop it.
                            val index = layers.indexOf(layer)
                            if (index > 0) repeat(index) { layers.removeAt(0) }
                        }
                    },
                    onError = {
                        if (layer === layers.lastOrNull()) onError()
                        // Keep showing what was there; only drop the failed picture.
                        if (layers.size > 1) layers.remove(layer)
                    },
                    modifier = imageModifier.graphicsLayer { alpha = layer.alpha.value },
                )
            }
        }
    }
}
