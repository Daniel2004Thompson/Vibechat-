package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeBlueDark
import com.example.ui.theme.VibeBlueLight
import com.example.ui.theme.VibeBlueTint
import com.example.ui.theme.VibeBorder
import com.example.ui.theme.VibeNavy
import com.example.ui.theme.VibePlaceholder
import com.example.ui.theme.VibeSkyBlue
import com.example.ui.theme.VibeSlateText

/**
 * Official VibeChat glossy 3D orbital speech-bubble mark with white "V" and cyan orbit.
 * Preserves exact natural artwork aspect ratio (853:521) without stretching or cropping.
 */
@Composable
fun VibeChatLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    Image(
        painter = painterResource(id = R.drawable.vibechat_logo_mark),
        contentDescription = "VibeChat logo",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(width = size * 1.45f, height = size)
    )
}

/**
 * Official VibeChat Full Brand Logo (3D orbital speech bubble + white V + cyan orbit + VibeChat wordmark).
 * Preserves exact natural artwork aspect ratio (981:748) without stretching or cropping.
 */
@Composable
fun VibeChatFullLogo(
    modifier: Modifier = Modifier,
    height: Dp = 128.dp
) {
    Image(
        painter = painterResource(id = R.drawable.vibechat_full_logo),
        contentDescription = "VibeChat",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(width = height * (981f / 748f), height = height)
    )
}

/**
 * Official VibeChat rounded-square 3D app icon asset.
 */
@Composable
fun VibeChatAppIconImage(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    Image(
        painter = painterResource(id = R.drawable.vibechat_app_icon),
        contentDescription = "VibeChat App Icon",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size)
    )
}

/**
 * Centered VibeChat Full Brand Logo + optional tagline.
 * Uses a soft crisp white rounded pill frame when placed on dark photographic hero banners
 * so the official dark-navy & royal-blue wordmark always remains sharp and high-contrast.
 */
@Composable
fun VibeChatBrandHeader(
    modifier: Modifier = Modifier,
    onDarkBackground: Boolean = false,
    logoSize: Dp = 74.dp,
    titleSize: TextUnit = 32.sp,
    showTagline: Boolean = true,
    tagline: String = "Connect • Chat • Be You"
) {
    val fullLogoHeight = (logoSize.value * 1.72f).coerceIn(96f, 196f).dp
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (onDarkBackground) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.White.copy(alpha = 0.94f),
                shadowElevation = 6.dp
            ) {
                VibeChatFullLogo(
                    height = (fullLogoHeight * 0.92f).coerceAtMost(122.dp),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        } else {
            VibeChatFullLogo(height = fullLogoHeight)
        }
        if (showTagline) {
            Spacer(modifier = Modifier.height(if (onDarkBackground) 10.dp else 6.dp))
            Text(
                text = tagline,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = if (titleSize >= 36.sp) 14.sp else 12.5.sp,
                    letterSpacing = 0.4.sp
                ),
                color = if (onDarkBackground) Color.White.copy(alpha = 0.96f) else VibeSlateText,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * Compact horizontal VibeChat logo used in top navigation bars (Chats, Reset Password, Change Email, Change Password).
 */
@Composable
fun VibeChatInlineHeaderLogo(
    modifier: Modifier = Modifier,
    logoSize: Dp = 32.dp,
    fontSize: TextUnit = 21.sp,
    useThemeOnDark: Boolean = false
) {
    if (!useThemeOnDark) {
        VibeChatFullLogo(
            height = (logoSize * 1.55f).coerceIn(42.dp, 60.dp),
            modifier = modifier
        )
    } else {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VibeChatLogoMark(size = logoSize)
            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.ExtraBold
                        )
                    ) {
                        append("Vibe")
                    }
                    withStyle(
                        SpanStyle(
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.ExtraBold
                        )
                    ) {
                        append("Chat")
                    }
                },
                fontFamily = OutfitFontFamily,
                fontSize = fontSize,
                letterSpacing = (-0.4).sp
            )
        }
    }
}

/**
 * Top bar matching Reset Password, Change Email, Change Password, and OTP Verify screens:
 * back chevron on the left, centered official VibeChat Full Brand Logo.
 */
@Composable
fun VibeAuthTopBar(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backButtonTag: String = "auth_back_button"
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .testTag(backButtonTag)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Back",
                tint = VibeNavy,
                modifier = Modifier.size(32.dp)
            )
        }
        VibeChatFullLogo(
            height = 56.dp,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 52.dp)
        )
    }
}

/**
 * Decorative top-left layered blue curves + bottom-left royal blue corner wave (matches Create Account screen).
 */
@Composable
fun VibeWaveBackgroundSignUp(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Top-left soft pale sky wash
        val topWash = Path().apply {
            moveTo(0f, 0f)
            lineTo(w * 0.48f, 0f)
            quadraticTo(w * 0.24f, h * 0.11f, 0f, h * 0.175f)
            close()
        }
        drawPath(
            path = topWash,
            color = Color(0xFFD9EDFF).copy(alpha = 0.72f)
        )

        // Top-left mid bright sky blue sweep
        val topSky = Path().apply {
            moveTo(0f, 0f)
            lineTo(w * 0.36f, 0f)
            quadraticTo(w * 0.22f, h * 0.085f, 0f, h * 0.138f)
            close()
        }
        drawPath(
            path = topSky,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF1DA1FF), Color(0xFF0077FF)),
                start = Offset(0f, 0f),
                end = Offset(w * 0.36f, h * 0.12f)
            )
        )

        // Top-left bold VibeChat royal blue sweep
        val topRoyal = Path().apply {
            moveTo(0f, 0f)
            lineTo(w * 0.44f, 0f)
            quadraticTo(w * 0.26f, h * 0.06f, 0f, h * 0.09f)
            close()
        }
        drawPath(
            path = topRoyal,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0066E6), Color(0xFF0088FF)),
                start = Offset(0f, 0f),
                end = Offset(w * 0.44f, h * 0.08f)
            )
        )

        // Bottom-left soft sky shadow wave
        val bottomSky = Path().apply {
            moveTo(0f, h * 0.875f)
            quadraticTo(w * 0.17f, h * 0.905f, w * 0.29f, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = bottomSky,
            color = Color(0xFFCCE4FF).copy(alpha = 0.75f)
        )

        // Bottom-left bold royal blue organic corner wave
        val bottomRoyal = Path().apply {
            moveTo(0f, h * 0.90f)
            quadraticTo(w * 0.15f, h * 0.92f, w * 0.24f, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = bottomRoyal,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0066E6), Color(0xFF0088FF)),
                start = Offset(0f, h * 0.9f),
                end = Offset(w * 0.24f, h)
            )
        )
    }
}

/**
 * Decorative bottom waves for Welcome Back (Sign In) screen:
 * layered royal blue & sky blue left wave and deep blue right corner wave.
 */
@Composable
fun VibeWaveBackgroundSignInBottom(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Left deep navy-blue peak
        val leftDeep = Path().apply {
            moveTo(0f, h * 0.90f)
            quadraticTo(w * 0.14f, h * 0.905f, w * 0.25f, h)
            lineTo(0f, h)
            close()
        }
        drawPath(leftDeep, color = Color(0xFF0B3E8C))

        // Left overlapping vibrant sky-to-royal blue sweep
        val leftBlue = Path().apply {
            moveTo(0f, h * 0.94f)
            quadraticTo(w * 0.18f, h * 0.895f, w * 0.37f, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = leftBlue,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0066E6), Color(0xFF1DA1FF)),
                start = Offset(0f, h),
                end = Offset(w * 0.37f, h * 0.92f)
            )
        )

        // Small right royal blue corner wave
        val rightBlue = Path().apply {
            moveTo(w * 0.78f, h)
            quadraticTo(w * 0.87f, h * 0.94f, w, h * 0.93f)
            lineTo(w, h)
            close()
        }
        drawPath(
            path = rightBlue,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0052CC), Color(0xFF0B3E8C)),
                start = Offset(w * 0.78f, h),
                end = Offset(w, h * 0.93f)
            )
        )
    }
}

/**
 * Soft translucent periwinkle & sky-blue bottom flowing waves (matches Reset Password & Change Email/Password screens).
 */
@Composable
fun VibeWaveBackgroundSoftBottom(
    modifier: Modifier = Modifier,
    includeBlueRightAccent: Boolean = true
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        val backBlue = Path().apply {
            moveTo(0f, h * 0.835f)
            cubicTo(w * 0.28f, h * 0.885f, w * 0.56f, h * 0.955f, w, h * 0.895f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = backBlue,
            color = Color(0xFFDCEBFF).copy(alpha = 0.72f)
        )

        val midBlue = Path().apply {
            moveTo(0f, h * 0.89f)
            cubicTo(w * 0.30f, h * 0.95f, w * 0.65f, h * 0.885f, w, h * 0.935f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = midBlue,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFBBD8FF).copy(alpha = 0.62f), Color(0xFFCDE2FF).copy(alpha = 0.50f)),
                start = Offset(0f, h * 0.90f),
                end = Offset(w, h)
            )
        )

        if (includeBlueRightAccent) {
            val rightBlue = Path().apply {
                moveTo(w * 0.36f, h)
                cubicTo(w * 0.60f, h * 0.915f, w * 0.79f, h * 0.87f, w, h * 0.845f)
                lineTo(w, h)
                close()
            }
            drawPath(
                path = rightBlue,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF9EC5FF).copy(alpha = 0.58f), Color(0xFF7CB2FF).copy(alpha = 0.52f)),
                    start = Offset(w * 0.36f, h),
                    end = Offset(w, h * 0.845f)
                )
            )
        }
    }
}

/**
 * Crisp pure-blue envelope with royal-blue padlock badge & soft sky-blue halo illustration
 * matching the Reset Password reference screen with zero green tones.
 */
@Composable
fun VibeResetEnvelopeIllustration(
    modifier: Modifier = Modifier,
    size: Dp = 190.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Soft sky-blue outer circular halo
        drawCircle(
            color = Color(0xFFE5F2FF),
            radius = w * 0.385f,
            center = Offset(w * 0.49f, h * 0.50f)
        )

        // Small floating decorative sky dot on left
        drawCircle(
            color = Color(0xFF1DA1FF),
            radius = w * 0.032f,
            center = Offset(w * 0.17f, h * 0.29f)
        )

        // Decorative soft periwinkle/blue leaves on right
        val leaf1 = Path().apply {
            moveTo(w * 0.75f, h * 0.61f)
            quadraticTo(w * 0.80f, h * 0.38f, w * 0.93f, h * 0.32f)
            quadraticTo(w * 0.91f, h * 0.53f, w * 0.75f, h * 0.61f)
            close()
        }
        drawPath(leaf1, color = Color(0xFFB4C9F5).copy(alpha = 0.82f))
        drawLine(
            color = Color(0xFF8AA8EB),
            start = Offset(w * 0.76f, h * 0.59f),
            end = Offset(w * 0.90f, h * 0.36f),
            strokeWidth = w * 0.012f,
            cap = StrokeCap.Round
        )

        val leaf2 = Path().apply {
            moveTo(w * 0.79f, h * 0.65f)
            quadraticTo(w * 0.86f, h * 0.51f, w * 0.95f, h * 0.50f)
            quadraticTo(w * 0.92f, h * 0.63f, w * 0.79f, h * 0.65f)
            close()
        }
        drawPath(leaf2, color = Color(0xFFC7D7F9).copy(alpha = 0.85f))

        // Tilted blue envelope body (slight playful -8 deg rotation)
        val envLeft = w * 0.21f
        val envTop = h * 0.33f
        val envW = w * 0.54f
        val envH = h * 0.37f

        drawContext.canvas.save()
        drawContext.canvas.translate(w * 0.48f, h * 0.51f)
        drawContext.canvas.rotate(-8f)
        drawContext.canvas.translate(-w * 0.48f, -h * 0.51f)

        val corner = androidx.compose.ui.geometry.CornerRadius(w * 0.045f, w * 0.045f)
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0099FF), Color(0xFF0066E6)),
                start = Offset(envLeft, envTop),
                end = Offset(envLeft + envW, envTop + envH)
            ),
            topLeft = Offset(envLeft, envTop),
            size = androidx.compose.ui.geometry.Size(envW, envH),
            cornerRadius = corner
        )

        // Envelope inner flap creases
        val flapStroke = Stroke(width = w * 0.018f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val topFlap = Path().apply {
            moveTo(envLeft + w * 0.02f, envTop + h * 0.02f)
            lineTo(envLeft + envW * 0.50f, envTop + envH * 0.56f)
            lineTo(envLeft + envW - w * 0.02f, envTop + h * 0.02f)
        }
        drawPath(topFlap, color = Color.White.copy(alpha = 0.92f), style = flapStroke)

        drawLine(
            color = Color.White.copy(alpha = 0.72f),
            start = Offset(envLeft + w * 0.025f, envTop + envH - h * 0.025f),
            end = Offset(envLeft + envW * 0.34f, envTop + envH * 0.46f),
            strokeWidth = w * 0.015f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = 0.72f),
            start = Offset(envLeft + envW - w * 0.025f, envTop + envH - h * 0.025f),
            end = Offset(envLeft + envW * 0.66f, envTop + envH * 0.46f),
            strokeWidth = w * 0.015f,
            cap = StrokeCap.Round
        )

        drawContext.canvas.restore()

        // Bottom-right circular royal-blue padlock badge with crisp white ring
        val badgeCenter = Offset(w * 0.66f, h * 0.66f)
        val badgeRadius = w * 0.145f
        drawCircle(
            color = Color.White,
            radius = badgeRadius + w * 0.026f,
            center = badgeCenter
        )
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0A4EB8), Color(0xFF062C75)),
                start = Offset(badgeCenter.x - badgeRadius, badgeCenter.y - badgeRadius),
                end = Offset(badgeCenter.x + badgeRadius, badgeCenter.y + badgeRadius)
            ),
            radius = badgeRadius,
            center = badgeCenter
        )

        // Padlock shackle
        val shackleW = badgeRadius * 0.62f
        val shackleH = badgeRadius * 0.62f
        drawArc(
            color = Color.White,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(badgeCenter.x - shackleW / 2f, badgeCenter.y - badgeRadius * 0.56f),
            size = androidx.compose.ui.geometry.Size(shackleW, shackleH),
            style = Stroke(width = w * 0.024f, cap = StrokeCap.Round)
        )

        // Padlock body
        val lockW = badgeRadius * 0.92f
        val lockH = badgeRadius * 0.68f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(badgeCenter.x - lockW / 2f, badgeCenter.y - badgeRadius * 0.16f),
            size = androidx.compose.ui.geometry.Size(lockW, lockH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.02f, w * 0.02f)
        )

        // Keyhole inside padlock
        drawCircle(
            color = Color(0xFF062C75),
            radius = w * 0.017f,
            center = Offset(badgeCenter.x, badgeCenter.y + badgeRadius * 0.13f)
        )
        drawRect(
            color = Color(0xFF062C75),
            topLeft = Offset(badgeCenter.x - w * 0.008f, badgeCenter.y + badgeRadius * 0.13f),
            size = androidx.compose.ui.geometry.Size(w * 0.016f, w * 0.032f)
        )
    }
}

/**
 * Subtle soft ice-blue & sky-blue wave background for the inside chat thread.
 */
@Composable
fun VibeChatThreadBackground(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (isDark) {
            drawRect(color = Color(0xFF081426))
            val subtle = Path().apply {
                moveTo(0f, h * 0.72f)
                cubicTo(w * 0.35f, h * 0.66f, w * 0.68f, h * 0.78f, w, h * 0.70f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(subtle, color = Color(0xFF0F264A).copy(alpha = 0.65f))
        } else {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFF7FAFF), Color(0xFFF2F7FE), Color(0xFFF5F9FF))
                )
            )
            val topWave = Path().apply {
                moveTo(0f, 0f)
                lineTo(w, 0f)
                lineTo(w, h * 0.16f)
                cubicTo(w * 0.70f, h * 0.22f, w * 0.30f, h * 0.10f, 0f, h * 0.18f)
                close()
            }
            drawPath(topWave, color = Color(0xFFE3F0FF).copy(alpha = 0.50f))

            val bottomWave = Path().apply {
                moveTo(0f, h * 0.80f)
                cubicTo(w * 0.36f, h * 0.74f, w * 0.66f, h * 0.88f, w, h * 0.78f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(bottomWave, color = Color(0xFFD6E9FF).copy(alpha = 0.45f))
        }
    }
}

/**
 * Clean white to soft ice-blue backdrop with subtle bottom wave accents used across main tabs.
 */
@Composable
fun VibeMainScreenBackdrop(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (isDark) {
            drawRect(color = Color(0xFF081426))
            val bottom = Path().apply {
                moveTo(0f, h * 0.84f)
                cubicTo(w * 0.35f, h * 0.78f, w * 0.70f, h * 0.90f, w, h * 0.82f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(bottom, color = Color(0xFF0F264A).copy(alpha = 0.55f))
        } else {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xFFF6FAFF), Color(0xFFEFF6FF))
                )
            )
            val backWave = Path().apply {
                moveTo(0f, h * 0.86f)
                cubicTo(w * 0.28f, h * 0.80f, w * 0.62f, h * 0.91f, w, h * 0.84f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(backWave, color = Color(0xFFDCEBFF).copy(alpha = 0.52f))

            val frontWave = Path().apply {
                moveTo(0f, h * 0.92f)
                cubicTo(w * 0.32f, h * 0.87f, w * 0.68f, h * 0.95f, w, h * 0.90f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(frontWave, color = Color(0xFFCDE3FF).copy(alpha = 0.42f))
        }
    }
}

/**
 * Clean outlined input field matching all 4 reference screens.
 */
@Composable
fun VibeOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leadingIcon: ImageVector,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    passwordVisible: Boolean = false,
    onTogglePasswordVisibility: (() -> Unit)? = null,
    trailingActionText: String? = null,
    onTrailingActionClick: (() -> Unit)? = null,
    trailingActionEnabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    focusRequester: FocusRequester? = null,
    testTag: String? = null
) {
    val fieldModifier = modifier
        .fillMaxWidth()
        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
        .let { if (testTag != null) it.testTag(testTag) else it }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                text = placeholder,
                color = VibePlaceholder,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = leadingIcon,
                contentDescription = placeholder,
                tint = VibeNavy.copy(alpha = 0.85f),
                modifier = Modifier.size(20.dp)
            )
        },
        trailingIcon = when {
            isPassword && onTogglePasswordVisibility != null -> {
                {
                    IconButton(onClick = onTogglePasswordVisibility) {
                        Icon(
                            imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = "Toggle password visibility",
                            tint = VibeSlateText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            !trailingActionText.isNullOrBlank() && onTrailingActionClick != null -> {
                {
                    androidx.compose.material3.TextButton(
                        onClick = onTrailingActionClick,
                        enabled = trailingActionEnabled,
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        Text(
                            text = trailingActionText,
                            color = if (trailingActionEnabled) VibeBlue else VibePlaceholder,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            }
            else -> null
        },
        singleLine = true,
        visualTransformation = if (isPassword && !passwordVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            focusedBorderColor = VibeBlue,
            unfocusedBorderColor = VibeBorder,
            focusedTextColor = VibeNavy,
            unfocusedTextColor = VibeNavy,
            cursorColor = VibeBlue
        ),
        modifier = fieldModifier
    )
}

/**
 * Full-width solid royal blue primary CTA button matching all 4 reference screens.
 */
@Composable
fun VibePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    testTag: String? = null
) {
    Button(
        onClick = onClick,
        enabled = enabled && !isLoading,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = VibeBlue,
            contentColor = Color.White,
            disabledContainerColor = VibeBlue.copy(alpha = 0.5f),
            disabledContentColor = Color.White
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 1.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.5.dp,
                color = Color.White
            )
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Clean white outlined "Continue with Google" button matching Screens 1 & 2.
 */
@Composable
fun VibeGoogleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    text: String = "Sign in with Google",
    testTag: String = "google_signin_button"
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.White,
            contentColor = VibeNavy
        ),
        border = BorderStroke(1.dp, VibeBorder)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_google_logo),
                contentDescription = "Google Logo",
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                fontWeight = FontWeight.SemiBold,
                color = VibeNavy,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Soft ice-blue security info notice box with royal-blue shield icon (matches Screen 4 Change Email Address).
 */
@Composable
fun VibeSecurityNoticeCard(
    text: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = VibeBlueTint
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.VerifiedUser,
                contentDescription = null,
                tint = VibeBlueDark,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = VibeSlateText
            )
        }
    }
}
