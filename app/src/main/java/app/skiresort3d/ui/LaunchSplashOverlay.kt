package app.skiresort3d.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.skiresort3d.R
import kotlinx.coroutines.delay

private const val SPLASH_FADE_IN_MS = 500
private const val SPLASH_HOLD_MS = 500L
private const val SPLASH_FADE_OUT_MS = 500
private val SplashBackgroundColor = Color(0xFFF5F9FD)

@Composable
fun LaunchSplashOverlay(onFinished: () -> Unit) {
    val logoAlpha = remember { Animatable(0f) }
    val interactionSource = remember { MutableInteractionSource() }

    LaunchedEffect(Unit) {
        logoAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = SPLASH_FADE_IN_MS,
                easing = FastOutSlowInEasing,
            ),
        )
        delay(SPLASH_HOLD_MS)
        logoAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = SPLASH_FADE_OUT_MS,
                easing = FastOutSlowInEasing,
            ),
        )
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SplashBackgroundColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        val painter = painterResource(id = R.drawable.splash_brand_logo)
        val logoAspectRatio = painter.intrinsicSize.let { size ->
            if (size.width > 0f && size.height > 0f) size.width / size.height else 1.42f
        }
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .width(240.dp)
                .aspectRatio(logoAspectRatio)
                .graphicsLayer { alpha = logoAlpha.value },
        )
    }
}
