package com.example.pet.ui.welcome

import com.example.pet.ui.components.ScreenTextPadding
import com.example.pet.ui.components.ScreenBottomGap
import com.example.pet.ui.components.FormFooterGap
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.pet.R
import com.example.pet.ui.components.AuthFooterLink
import com.example.pet.ui.components.PrimaryButton
import com.example.pet.ui.components.adaptiveContentWidth
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

private const val DARK_PHOTO_DIM = 0.35f
private const val SPLASH_DURATION_MS = 1100L

@Composable
fun WelcomeScreen(
    onRegister: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    onAutoRoute: (suspend () -> String?)? = null,
    onNavigate: (String) -> Unit = {}
) {
    var shown by rememberSaveable { mutableStateOf(false) }
    var checking by rememberSaveable { mutableStateOf(onAutoRoute != null) }
    LaunchedEffect(Unit) { shown = true }

    val currentAutoRoute by rememberUpdatedState(onAutoRoute)
    val currentNavigate by rememberUpdatedState(onNavigate)
    if (onAutoRoute != null) {
        LaunchedEffect(onAutoRoute) {
            val route = coroutineScope {
                val timer = async { delay(SPLASH_DURATION_MS) }
                val resolved = async { currentAutoRoute?.invoke() }
                timer.await()
                resolved.await()
            }
            if (route != null) {
                currentNavigate(route)
            } else {
                checking = false
            }
        }
    }

    val background = MaterialTheme.colorScheme.background
    val isDark = background.luminance() < 0.5f
    val photoScale by animateFloatAsState(
        targetValue = if (shown) 1f else 1.08f,
        animationSpec = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
        label = "photoScale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        Image(
            painter = painterResource(R.drawable.welcome_cat),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .appear(shown, index = 0)
                .graphicsLayer {
                    scaleX = photoScale
                    scaleY = photoScale
                }
        )

        if (isDark) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = DARK_PHOTO_DIM))
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to background.copy(alpha = 0.85f),
                        0.3f to Color.Transparent,
                        0.7f to Color.Transparent,
                        1f to background.copy(alpha = 0.9f)
                    )
                )
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxHeight()
                .adaptiveContentWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = ScreenTextPadding)
        ) {
            Spacer(Modifier.height(32.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.appear(shown, index = 1)
            ) {
                Icon(
                    imageVector = Icons.Default.Pets,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.text_1_2),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.appear(shown, index = 2)
            )

            Spacer(Modifier.weight(1f))

            if (!checking) {
                PrimaryButton(
                    text = stringResource(R.string.text_1_3),
                    onClick = onRegister,
                    modifier = Modifier.appear(shown, index = 3)
                )

                Spacer(Modifier.height(FormFooterGap))

                AuthFooterLink(
                    plainText = stringResource(R.string.text_1_5),
                    linkText = stringResource(R.string.text_1_6),
                    onClick = onLogin,
                    modifier = Modifier.appear(shown, index = 4)
                )

                Spacer(Modifier.height(ScreenBottomGap))
            }
        }
    }
}

@Composable
private fun Modifier.appear(shown: Boolean, index: Int): Modifier {
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(
            durationMillis = 450,
            delayMillis = index * 90,
            easing = FastOutSlowInEasing
        ),
        label = "appear$index"
    )
    return this.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * 24.dp.toPx()
    }
}
