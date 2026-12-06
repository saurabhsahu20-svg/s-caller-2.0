package com.scaller.premium.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Budgeted 3D-style depth from one decoded portrait: blurred background plane
 * and crisp foreground with subtle reversible parallax. No face segmentation
 * model is included, and no photo is ever uploaded.
 *
 * Important: the full-screen content node stays in exactly the same bounds as
 * the original caller photo; call controls always draw above this background.
 */
@Composable
internal fun DepthCallerPoster(
    photo: ImageBitmap,
    enabled: Boolean,
    focus: String,
    strength: String,
    modifier: Modifier = Modifier,
) {
    val alignment = when (focus) {
        "center" -> Alignment.Center
        "bottom" -> Alignment.BottomCenter
        else -> Alignment.TopCenter
    }
    if (!enabled) {
        Image(
            bitmap = photo, contentDescription = null,
            alignment = alignment, contentScale = ContentScale.Crop,
            modifier = modifier.testTag("call-full-screen-photo")
        )
        return
    }
    val intensity = when (strength) {
        "subtle" -> 0.45f
        "strong" -> 1.35f
        else -> 0.80f
    }
    val travel by rememberInfiniteTransition(label = "depth-breath").animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "depth-parallax",
    )
    val density = LocalDensity.current
    val horizontalTravel = with(density) { (3.5f * intensity).dp.toPx() }
    val verticalTravel = with(density) { (2.5f * intensity).dp.toPx() }
    Box(modifier.testTag("caller-depth-poster")) {
        Image(
            bitmap = photo,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = alignment,
            modifier = Modifier.matchParentSize()
                .graphicsLayer(scaleX = 1.13f, scaleY = 1.13f)
                .blur((12f * intensity).dp)
                .testTag("caller-depth-background"),
        )
        Image(
            bitmap = photo,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = alignment,
            modifier = Modifier.matchParentSize()
                .graphicsLayer(
                    scaleX = 1.015f + intensity * 0.015f,
                    scaleY = 1.015f + intensity * 0.015f,
                    translationX = travel * horizontalTravel,
                    translationY = -travel * verticalTravel,
                )
                .testTag("call-full-screen-photo"),
        )
    }
}
