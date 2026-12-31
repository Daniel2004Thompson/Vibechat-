package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.ui.components.VibeWaveBackgroundSignUp
import com.example.ui.components.VibeWaveBackgroundSoftBottom
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeSlateText
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    onSplashFinished: () -> Unit,
    durationMillis: Long = 900L
) {
    val scaleAnim = remember { Animatable(0.94f) }
    var showFooter by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        scaleAnim.animateTo(
            targetValue = 1.0f,
            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
        )
    }

    LaunchedEffect(Unit) {
        delay(140)
        showFooter = true
        delay(durationMillis)
        onSplashFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("splash_screen_root")
            .background(Color.White)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onSplashFinished()
            },
        contentAlignment = Alignment.Center
    ) {
        VibeWaveBackgroundSignUp()
        VibeWaveBackgroundSoftBottom(includeBlueRightAccent = true)

        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            val isCompactHeight = maxHeight < 560.dp
            val logoSize = minOf(maxWidth * 0.24f, maxHeight * 0.14f).coerceIn(58.dp, 96.dp)
            val fullLogoHeight = (logoSize.value * 1.72f).coerceIn(96f, 196f).dp
            val titleSize = if (maxWidth < 340.dp || isCompactHeight) 30.sp else 38.sp

            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Spacer(modifier = Modifier.height(if (isCompactHeight) 8.dp else 32.dp))

                Column(
                    modifier = Modifier.scale(scaleAnim.value),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.vibechat_splash_logo),
                        contentDescription = "VibeChat",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(
                            width = fullLogoHeight * (511f / 390f),
                            height = fullLogoHeight
                        )
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Connect • Chat • Be You",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = if (titleSize >= 36.sp) 14.sp else 12.5.sp,
                            letterSpacing = 0.4.sp
                        ),
                        color = VibeSlateText,
                        fontWeight = FontWeight.Medium
                    )
                }

                AnimatedVisibility(
                    visible = showFooter,
                    enter = fadeIn(animationSpec = tween(350))
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(bottom = if (isCompactHeight) 8.dp else 24.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            color = VibeBlue,
                            strokeWidth = 2.6.dp
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = VibeBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Secure Messaging • VibeChat",
                                style = MaterialTheme.typography.labelMedium,
                                color = VibeSlateText,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}
