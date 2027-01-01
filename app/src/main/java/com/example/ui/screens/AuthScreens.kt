package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.VibeAuthTopBar
import com.example.ui.components.VibeChatBrandHeader
import com.example.ui.components.VibeGoogleButton
import com.example.ui.components.VibeOutlinedTextField
import com.example.ui.components.VibePrimaryButton
import com.example.ui.components.VibeResetEnvelopeIllustration
import com.example.ui.components.VibeSecurityNoticeCard
import com.example.ui.components.VibeWaveBackgroundSignInBottom
import com.example.ui.components.VibeWaveBackgroundSignUp
import com.example.ui.components.VibeWaveBackgroundSoftBottom
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeBlueLight
import com.example.ui.theme.VibeBorder
import com.example.ui.theme.VibeNavy
import com.example.ui.theme.VibePlaceholder
import com.example.ui.theme.VibeSlateText
import com.example.util.GoogleAuthManager
import com.example.util.GoogleSignInResult
import kotlinx.coroutines.delay

private enum class AuthStep {
    SIGN_IN,
    CREATE_ACCOUNT,
    OTP_VERIFY,
    FORGOT_PASSWORD,
    RESET_PASSWORD_VERIFY
}

@Composable
fun AuthFlowScreen(
    isLoading: Boolean,
    rememberedLogin: String = "",
    onSaveRememberedLogin: (String) -> Unit = {},
    onSignInPassword: (String, String) -> Unit,
    onSignUpEmail: (String, String, String, String, String, String, () -> Unit) -> Unit,
    onRequestOtp: (String, String, String, () -> Unit) -> Unit,
    onVerifyOtp: (String, String, String, String, String) -> Unit,
    onSignInGoogle: (String, String, String, String, String?) -> Unit = { _, _, _, _, _ -> },
    onRequestPasswordReset: (String, () -> Unit) -> Unit = { _, _ -> },
    onVerifyPasswordReset: (String, String, String) -> Unit = { _, _, _ -> },
    googleAuthError: String? = null,
    onSetGoogleAuthError: (String?) -> Unit = {},
    loginNotice: String? = null,
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isGoogleSignInLoading by remember { mutableStateOf(false) }
    var localGoogleError by remember { mutableStateOf<String?>(null) }
    val visibleGoogleError = googleAuthError?.takeIf { it.isNotBlank() } ?: localGoogleError

    val openGoogleAuth: () -> Unit = {
        if (!isGoogleSignInLoading) {
            isGoogleSignInLoading = true
            localGoogleError = null
            onSetGoogleAuthError(null)
            GoogleAuthManager.launchGoogleSignIn(
                context = context,
                scope = coroutineScope
            ) { result ->
                isGoogleSignInLoading = false
                when (result) {
                    is GoogleSignInResult.Success -> {
                        localGoogleError = null
                        onSetGoogleAuthError(null)
                        onSignInGoogle(
                            result.idToken,
                            result.rawNonce,
                            result.email,
                            result.displayName,
                            result.avatarUrl
                        )
                    }
                    is GoogleSignInResult.Error -> {
                        localGoogleError = result.message
                        onSetGoogleAuthError(result.message)
                        onShowMessage(result.message)
                    }
                    GoogleSignInResult.Cancelled -> {
                        val msg = "Google sign-in returned Cancelled with no error details."
                        localGoogleError = msg
                        onSetGoogleAuthError(msg)
                        onShowMessage(msg)
                    }
                }
            }
        }
    }

    var step by rememberSaveable { mutableStateOf(AuthStep.SIGN_IN) }
    var pendingOrigin by rememberSaveable { mutableStateOf(AuthStep.SIGN_IN) }

    var fullName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var loginIdentifier by rememberSaveable { mutableStateOf(rememberedLogin) }
    var signUpEmail by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var resetEmail by rememberSaveable { mutableStateOf("") }
    var otpCode by rememberSaveable { mutableStateOf("") }
    var newResetPassword by rememberSaveable { mutableStateOf("") }
    var rememberMe by rememberSaveable { mutableStateOf(rememberedLogin.isNotBlank()) }
    var selectedAvatarColor by rememberSaveable { mutableStateOf("#0066E6") }

    LaunchedEffect(rememberedLogin) {
        if (loginIdentifier.isBlank() && rememberedLogin.isNotBlank()) {
            loginIdentifier = rememberedLogin
            rememberMe = true
        }
    }

    var resendSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(resendSeconds) {
        if (resendSeconds > 0) {
            delay(1000)
            resendSeconds--
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "auth_step_transition"
        ) { currentStep ->
            when (currentStep) {
                AuthStep.SIGN_IN -> {
                    SignInWelcomeBackView(
                        identifier = loginIdentifier,
                        onIdentifierChange = { loginIdentifier = it },
                        password = password,
                        onPasswordChange = { password = it },
                        rememberMe = rememberMe,
                        onRememberMeChange = { rememberMe = it },
                        loginNotice = loginNotice,
                        isLoading = isLoading || isGoogleSignInLoading,
                        onRequestSignInCode = {
                            val cleanId = loginIdentifier.trim()
                            if (cleanId.isBlank()) {
                                onShowMessage("Please enter your email address or username")
                                return@SignInWelcomeBackView
                            }
                            if (rememberMe) onSaveRememberedLogin(cleanId) else onSaveRememberedLogin("")
                            pendingOrigin = AuthStep.SIGN_IN
                            otpCode = ""
                            onRequestOtp(cleanId, "", "") {
                                resendSeconds = 45
                                step = AuthStep.OTP_VERIFY
                            }
                        },
                        onSignInWithPassword = {
                            val cleanId = loginIdentifier.trim()
                            if (cleanId.isBlank() || password.isBlank()) {
                                onShowMessage("Please enter your email or username and password")
                                return@SignInWelcomeBackView
                            }
                            if (rememberMe) onSaveRememberedLogin(cleanId) else onSaveRememberedLogin("")
                            onSignInPassword(cleanId, password)
                        },
                        onForgotPassword = {
                            resetEmail = if (loginIdentifier.contains("@")) loginIdentifier.trim() else ""
                            step = AuthStep.FORGOT_PASSWORD
                        },
                        onGoogleClick = openGoogleAuth,
                        onGoToSignUp = {
                            password = ""
                            confirmPassword = ""
                            step = AuthStep.CREATE_ACCOUNT
                        }
                    )
                }

                AuthStep.CREATE_ACCOUNT -> {
                    BackHandler { step = AuthStep.SIGN_IN }
                    CreateAccountView(
                        fullName = fullName,
                        onFullNameChange = { fullName = it },
                        username = username,
                        onUsernameChange = { username = it.replace(" ", "") },
                        email = signUpEmail,
                        onEmailChange = { signUpEmail = it },
                        password = password,
                        onPasswordChange = { password = it },
                        confirmPassword = confirmPassword,
                        onConfirmPasswordChange = { confirmPassword = it },
                        isLoading = isLoading || isGoogleSignInLoading,
                        onSignUp = {
                            val cleanName = fullName.trim()
                            val cleanHandle = username.trim().removePrefix("@")
                            val cleanEmail = signUpEmail.trim().lowercase()
                            when {
                                cleanName.isBlank() -> onShowMessage("Please enter your full name")
                                cleanHandle.length < 3 -> onShowMessage("Please choose a username (at least 3 characters)")
                                !cleanEmail.contains("@") || !cleanEmail.substringAfter("@").contains(".") ->
                                    onShowMessage("Please enter a valid email address")
                                password.length < 6 -> onShowMessage("Password must be at least 6 characters")
                                password != confirmPassword -> onShowMessage("Passwords do not match")
                                else -> {
                                    pendingOrigin = AuthStep.CREATE_ACCOUNT
                                    otpCode = ""
                                    onSignUpEmail(
                                        cleanEmail,
                                        password,
                                        cleanName,
                                        cleanHandle,
                                        "Hey there! I'm vibing on VibeChat ✨",
                                        selectedAvatarColor
                                    ) {
                                        resendSeconds = 45
                                        step = AuthStep.OTP_VERIFY
                                    }
                                }
                            }
                        },
                        onGoogleClick = openGoogleAuth,
                        onGoToSignIn = { step = AuthStep.SIGN_IN }
                    )
                }

                AuthStep.FORGOT_PASSWORD -> {
                    BackHandler { step = AuthStep.SIGN_IN }
                    ForgotPasswordView(
                        email = resetEmail,
                        onEmailChange = { resetEmail = it },
                        isLoading = isLoading,
                        onSendCode = {
                            val clean = resetEmail.trim()
                            if (clean.isBlank()) {
                                onShowMessage("Please enter your email address")
                                return@ForgotPasswordView
                            }
                            otpCode = ""
                            newResetPassword = ""
                            onRequestPasswordReset(clean) {
                                resendSeconds = 45
                                step = AuthStep.RESET_PASSWORD_VERIFY
                            }
                        },
                        onBack = { step = AuthStep.SIGN_IN }
                    )
                }

                AuthStep.OTP_VERIFY -> {
                    BackHandler { step = pendingOrigin }
                    val targetIdentifier = if (pendingOrigin == AuthStep.CREATE_ACCOUNT) {
                        signUpEmail.trim()
                    } else {
                        loginIdentifier.trim()
                    }
                    OtpVerifyView(
                        title = if (pendingOrigin == AuthStep.CREATE_ACCOUNT) "Verify Your Account" else "Enter Verification Code",
                        subtitle = "Enter the 6-digit verification code sent to $targetIdentifier to access your VibeChat account.",
                        otpCode = otpCode,
                        onOtpCodeChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(8) },
                        resendSeconds = resendSeconds,
                        isLoading = isLoading,
                        buttonLabel = if (pendingOrigin == AuthStep.CREATE_ACCOUNT) "Verify & Create Account" else "Verify & Sign In",
                        onResend = {
                            if (pendingOrigin == AuthStep.CREATE_ACCOUNT) {
                                onRequestOtp(signUpEmail.trim(), fullName.trim(), username.trim().removePrefix("@")) {
                                    resendSeconds = 45
                                }
                            } else {
                                onRequestOtp(loginIdentifier.trim(), "", "") {
                                    resendSeconds = 45
                                }
                            }
                        },
                        onVerify = {
                            onVerifyOtp(
                                targetIdentifier,
                                otpCode.trim(),
                                if (pendingOrigin == AuthStep.CREATE_ACCOUNT) fullName.trim() else "",
                                if (pendingOrigin == AuthStep.CREATE_ACCOUNT) username.trim().removePrefix("@") else "",
                                selectedAvatarColor
                            )
                        },
                        onBack = { step = pendingOrigin }
                    )
                }

                AuthStep.RESET_PASSWORD_VERIFY -> {
                    BackHandler { step = AuthStep.FORGOT_PASSWORD }
                    ResetPasswordVerifyView(
                        email = resetEmail.trim(),
                        otpCode = otpCode,
                        onOtpCodeChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(8) },
                        newPassword = newResetPassword,
                        onNewPasswordChange = { newResetPassword = it },
                        resendSeconds = resendSeconds,
                        isLoading = isLoading,
                        onResend = {
                            onRequestPasswordReset(resetEmail.trim()) {
                                resendSeconds = 45
                            }
                        },
                        onSubmit = {
                            onVerifyPasswordReset(
                                resetEmail.trim(),
                                otpCode.trim(),
                                newResetPassword
                            )
                        },
                        onBack = { step = AuthStep.FORGOT_PASSWORD }
                    )
                }
            }
        }

        if (!visibleGoogleError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .testTag("google_signin_error_card")
            ) {
                Column(modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 6.dp)) {
                    Text(
                        text = "Google Sign-In Error",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SelectionContainer {
                        Text(
                            text = visibleGoogleError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = {
                                localGoogleError = null
                                onSetGoogleAuthError(null)
                            },
                            modifier = Modifier.testTag("google_signin_error_dismiss")
                        ) {
                            Text(
                                text = "Dismiss",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignInWelcomeBackView(
    identifier: String,
    onIdentifierChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    rememberMe: Boolean,
    onRememberMeChange: (Boolean) -> Unit,
    loginNotice: String? = null,
    isLoading: Boolean,
    onRequestSignInCode: () -> Unit,
    onSignInWithPassword: () -> Unit,
    onForgotPassword: () -> Unit,
    onGoogleClick: () -> Unit,
    onGoToSignUp: () -> Unit
) {
    var showPassword by remember { mutableStateOf(false) }
    val isPreview = LocalInspectionMode.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        val heroHeight = (maxHeight * 0.28f).coerceIn(160.dp, 255.dp)
        val isCompactHeight = maxHeight < 640.dp
        val heroLogoSize = if (isCompactHeight || maxWidth < 360.dp) 56.dp else 70.dp
        val heroTitleSize = if (isCompactHeight || maxWidth < 360.dp) 25.sp else 31.sp
        val horizontalPad = if (maxWidth < 360.dp) 16.dp else 24.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
        ) {
            // Top twilight mountain hero banner matching Screen 2
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight)
            ) {
                if (isPreview) {
                    Image(
                        painter = painterResource(id = R.drawable.img_signin_mountain_hero),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AsyncImage(
                        model = R.drawable.img_signin_mountain_hero,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        placeholder = painterResource(id = R.drawable.img_signin_mountain_hero),
                        error = painterResource(id = R.drawable.img_signin_mountain_hero),
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Rich blue atmospheric gradient matching Screen 2 Welcome Back banner
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFF0052CC).copy(alpha = 0.68f),
                                    Color(0xFF006EE6).copy(alpha = 0.45f),
                                    Color(0xFF0B2C66).copy(alpha = 0.62f)
                                )
                            )
                        )
                )

                VibeChatBrandHeader(
                    onDarkBackground = true,
                    logoSize = heroLogoSize,
                    titleSize = heroTitleSize,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .statusBarsPadding()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .padding(bottom = 14.dp, start = 16.dp, end = 16.dp)
                )
            }

            // Overlapping crisp white sheet with bold waves at bottom
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = (-24).dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Color.White)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .widthIn(max = 480.dp)
                        .align(Alignment.TopCenter)
                        .padding(horizontal = horizontalPad, vertical = if (isCompactHeight) 20.dp else 26.dp)
                ) {
                    Text(
                        text = "Welcome Back",
                        fontFamily = OutfitFontFamily,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = VibeNavy
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Sign in to your VibeChat account to continue.",
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                        color = VibeSlateText
                    )

                    if (!loginNotice.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("session_expired_notice")
                        ) {
                            Text(
                                text = loginNotice,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    VibeOutlinedTextField(
                        value = identifier,
                        onValueChange = onIdentifierChange,
                        placeholder = "Email Address or Username",
                        leadingIcon = Icons.Outlined.MailOutline,
                        keyboardType = KeyboardType.Email,
                        testTag = "login_email_input"
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    VibeOutlinedTextField(
                        value = password,
                        onValueChange = onPasswordChange,
                        placeholder = "Password",
                        leadingIcon = Icons.Outlined.Lock,
                        isPassword = true,
                        passwordVisible = showPassword,
                        onTogglePasswordVisibility = { showPassword = !showPassword },
                        keyboardType = KeyboardType.Password,
                        testTag = "login_password_input"
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .clickable { onRememberMeChange(!rememberMe) }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = rememberMe,
                                onCheckedChange = onRememberMeChange,
                                colors = CheckboxDefaults.colors(
                                    checkedColor = VibeBlue,
                                    uncheckedColor = VibeBorder,
                                    checkmarkColor = Color.White
                                )
                            )
                            Text(
                                text = "Remember Me",
                                style = MaterialTheme.typography.bodyMedium,
                                color = VibeNavy,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }

                        TextButton(
                            onClick = onForgotPassword,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .testTag("forgot_password_link")
                        ) {
                            Text(
                                text = "Forgot Password?",
                                color = VibeBlue,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    VibePrimaryButton(
                        text = "Sign In",
                        onClick = onSignInWithPassword,
                        isLoading = isLoading,
                        testTag = "login_submit_button"
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        TextButton(
                            onClick = onRequestSignInCode,
                            modifier = Modifier.testTag("login_request_otp_button")
                        ) {
                            Text(
                                text = "Sign in with a verification code instead",
                                color = VibeBlue,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    AuthOrDivider()

                    VibeGoogleButton(
                        onClick = onGoogleClick,
                        enabled = !isLoading,
                        text = "Sign in with Google",
                        testTag = "google_signin_button"
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Don't have an account? ",
                            style = MaterialTheme.typography.bodyMedium,
                            color = VibeSlateText,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        TextButton(
                            onClick = onGoToSignUp,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .testTag("go_to_create_account_button")
                        ) {
                            Text(
                                text = "Sign Up",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = VibeBlue
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(42.dp))
                }
            }
        }

        // Bottom layered royal-blue & sky-blue wave accents anchored cleanly at bottom edge
        VibeWaveBackgroundSignInBottom(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateAccountView(
    fullName: String,
    onFullNameChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    confirmPassword: String,
    onConfirmPasswordChange: (String) -> Unit,
    isLoading: Boolean,
    onSignUp: () -> Unit,
    onGoogleClick: () -> Unit,
    onGoToSignIn: () -> Unit
) {
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        val isCompactHeight = maxHeight < 660.dp
        val horizontalPad = if (maxWidth < 360.dp) 16.dp else 24.dp
        val logoSize = if (isCompactHeight || maxWidth < 360.dp) 52.dp else 68.dp
        val titleSize = if (isCompactHeight || maxWidth < 360.dp) 24.sp else 30.sp

        VibeWaveBackgroundSignUp()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .padding(horizontal = horizontalPad),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(if (isCompactHeight) 14.dp else 28.dp))

                VibeChatBrandHeader(
                    logoSize = logoSize,
                    titleSize = titleSize
                )

                Spacer(modifier = Modifier.height(if (isCompactHeight) 12.dp else 20.dp))

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Create Your Account",
                        fontFamily = OutfitFontFamily,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = VibeNavy
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Join VibeChat and start connecting with your friends, family and the world.",
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                        color = VibeSlateText
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                VibeOutlinedTextField(
                    value = fullName,
                    onValueChange = onFullNameChange,
                    placeholder = "Full Name",
                    leadingIcon = Icons.Outlined.PersonOutline,
                    testTag = "register_name_input"
                )

                Spacer(modifier = Modifier.height(12.dp))

                VibeOutlinedTextField(
                    value = username,
                    onValueChange = onUsernameChange,
                    placeholder = "Username",
                    leadingIcon = Icons.Outlined.AlternateEmail,
                    testTag = "register_username_input"
                )

                Spacer(modifier = Modifier.height(12.dp))

                VibeOutlinedTextField(
                    value = email,
                    onValueChange = onEmailChange,
                    placeholder = "Email Address",
                    leadingIcon = Icons.Outlined.MailOutline,
                    keyboardType = KeyboardType.Email,
                    testTag = "register_email_input"
                )

                Spacer(modifier = Modifier.height(12.dp))

                VibeOutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    placeholder = "Password",
                    leadingIcon = Icons.Outlined.Lock,
                    isPassword = true,
                    passwordVisible = showPassword,
                    onTogglePasswordVisibility = { showPassword = !showPassword },
                    keyboardType = KeyboardType.Password,
                    testTag = "register_password_input"
                )

                Spacer(modifier = Modifier.height(12.dp))

                VibeOutlinedTextField(
                    value = confirmPassword,
                    onValueChange = onConfirmPasswordChange,
                    placeholder = "Confirm Password",
                    leadingIcon = Icons.Outlined.Lock,
                    isPassword = true,
                    passwordVisible = showConfirmPassword,
                    onTogglePasswordVisibility = { showConfirmPassword = !showConfirmPassword },
                    keyboardType = KeyboardType.Password,
                    testTag = "register_confirm_password_input"
                )

                Spacer(modifier = Modifier.height(18.dp))

                VibePrimaryButton(
                    text = "Sign Up",
                    onClick = onSignUp,
                    isLoading = isLoading,
                    testTag = "register_submit_button"
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = VibeSlateText)) { append("By signing up, you agree to our ") }
                        withStyle(SpanStyle(color = VibeBlue, fontWeight = FontWeight.Medium)) { append("Terms of Service") }
                        withStyle(SpanStyle(color = VibeSlateText)) { append(" and ") }
                        withStyle(SpanStyle(color = VibeBlue, fontWeight = FontWeight.Medium)) { append("Privacy Policy.") }
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                AuthOrDivider()

                VibeGoogleButton(
                    onClick = onGoogleClick,
                    enabled = !isLoading,
                    text = "Sign up with Google",
                    testTag = "google_signup_button"
                )

                Spacer(modifier = Modifier.height(14.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Already have an account? ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VibeSlateText,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    TextButton(
                        onClick = onGoToSignIn,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .testTag("go_to_sign_in_button")
                    ) {
                        Text(
                            text = "Sign In",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = VibeBlue
                        )
                    }
                }

                Spacer(modifier = Modifier.height(36.dp))
            }
        }
    }
}

@Composable
private fun ForgotPasswordView(
    email: String,
    onEmailChange: (String) -> Unit,
    isLoading: Boolean,
    onSendCode: () -> Unit,
    onBack: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        val horizontalPad = if (maxWidth < 360.dp) 16.dp else 24.dp
        val illustrationSize = (maxHeight * 0.22f).coerceIn(112.dp, 190.dp)
        val topGap = if (maxHeight < 640.dp) 10.dp else 22.dp

        VibeWaveBackgroundSoftBottom(includeBlueRightAccent = false)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            VibeAuthTopBar(
                onBack = onBack,
                backButtonTag = "forgot_password_back_button"
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .padding(horizontal = horizontalPad),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(topGap))

                VibeResetEnvelopeIllustration(size = illustrationSize)

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Reset Your Password",
                    fontFamily = OutfitFontFamily,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VibeNavy,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Enter your email address and we'll send you a verification code to reset your password.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = VibeSlateText,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(26.dp))

                VibeOutlinedTextField(
                    value = email,
                    onValueChange = onEmailChange,
                    placeholder = "Email Address",
                    leadingIcon = Icons.Outlined.MailOutline,
                    keyboardType = KeyboardType.Email,
                    testTag = "reset_email_input"
                )

                Spacer(modifier = Modifier.height(20.dp))

                VibePrimaryButton(
                    text = "Send Verification Code",
                    onClick = onSendCode,
                    isLoading = isLoading,
                    testTag = "send_reset_code_button"
                )

                Spacer(modifier = Modifier.height(14.dp))

                TextButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("back_to_sign_in_button")
                ) {
                    Text(
                        text = "Back to Sign In",
                        color = VibeBlue,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(48.dp))
            }
        }
    }
}

@Composable
private fun OtpVerifyView(
    title: String,
    subtitle: String,
    otpCode: String,
    onOtpCodeChange: (String) -> Unit,
    resendSeconds: Int,
    isLoading: Boolean,
    buttonLabel: String,
    onResend: () -> Unit,
    onVerify: () -> Unit,
    onBack: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        val horizontalPad = if (maxWidth < 360.dp) 16.dp else 24.dp
        val illustrationSize = (maxHeight * 0.20f).coerceIn(104.dp, 170.dp)
        val topGap = if (maxHeight < 640.dp) 8.dp else 16.dp

        VibeWaveBackgroundSoftBottom(includeBlueRightAccent = true)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            VibeAuthTopBar(
                onBack = onBack,
                backButtonTag = "otp_back_button"
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .padding(horizontal = horizontalPad),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(topGap))

                VibeResetEnvelopeIllustration(size = illustrationSize)

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = title,
                    fontFamily = OutfitFontFamily,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VibeNavy,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = VibeSlateText,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                VibeOutlinedTextField(
                    value = otpCode,
                    onValueChange = onOtpCodeChange,
                    placeholder = "6-Digit Verification Code",
                    leadingIcon = Icons.Outlined.Shield,
                    keyboardType = KeyboardType.NumberPassword,
                    trailingActionText = if (resendSeconds > 0) "${resendSeconds}s" else "Resend",
                    trailingActionEnabled = !isLoading && resendSeconds == 0,
                    onTrailingActionClick = onResend,
                    testTag = "otp_code_input"
                )

                Spacer(modifier = Modifier.height(20.dp))

                VibePrimaryButton(
                    text = buttonLabel,
                    onClick = onVerify,
                    isLoading = isLoading,
                    enabled = otpCode.length >= 6,
                    testTag = "verify_otp_button"
                )

                Spacer(modifier = Modifier.height(18.dp))

                VibeSecurityNoticeCard(
                    text = "For your security, this verification code expires shortly. Never share your code with anyone."
                )

                Spacer(modifier = Modifier.height(12.dp))

                TextButton(onClick = onBack) {
                    Text(
                        text = "Back",
                        color = VibeBlue,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(48.dp))
            }
        }
    }
}

@Composable
private fun ResetPasswordVerifyView(
    email: String,
    otpCode: String,
    onOtpCodeChange: (String) -> Unit,
    newPassword: String,
    onNewPasswordChange: (String) -> Unit,
    resendSeconds: Int,
    isLoading: Boolean,
    onResend: () -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit
) {
    var showPassword by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        val horizontalPad = if (maxWidth < 360.dp) 16.dp else 24.dp
        val topGap = if (maxHeight < 640.dp) 12.dp else 24.dp

        VibeWaveBackgroundSoftBottom(includeBlueRightAccent = true)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            VibeAuthTopBar(
                onBack = onBack,
                backButtonTag = "reset_verify_back_button"
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .padding(horizontal = horizontalPad),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(topGap))

                Text(
                    text = "Set New Password",
                    fontFamily = OutfitFontFamily,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VibeNavy,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Enter the verification code sent to $email and choose your new password.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = VibeSlateText,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(28.dp))

                VibeOutlinedTextField(
                    value = otpCode,
                    onValueChange = onOtpCodeChange,
                    placeholder = "Verification Code",
                    leadingIcon = Icons.Outlined.Shield,
                    keyboardType = KeyboardType.NumberPassword,
                    trailingActionText = if (resendSeconds > 0) "${resendSeconds}s" else "Resend",
                    trailingActionEnabled = !isLoading && resendSeconds == 0,
                    onTrailingActionClick = onResend,
                    testTag = "reset_code_input"
                )

                Spacer(modifier = Modifier.height(14.dp))

                VibeOutlinedTextField(
                    value = newPassword,
                    onValueChange = onNewPasswordChange,
                    placeholder = "New Password",
                    leadingIcon = Icons.Outlined.Lock,
                    isPassword = true,
                    passwordVisible = showPassword,
                    onTogglePasswordVisibility = { showPassword = !showPassword },
                    keyboardType = KeyboardType.Password,
                    testTag = "reset_new_password_input"
                )

                Spacer(modifier = Modifier.height(22.dp))

                VibePrimaryButton(
                    text = "Reset Password",
                    onClick = onSubmit,
                    isLoading = isLoading,
                    enabled = otpCode.length >= 6 && newPassword.length >= 6,
                    testTag = "confirm_reset_password_button"
                )

                Spacer(modifier = Modifier.height(20.dp))

                VibeSecurityNoticeCard(
                    text = "Choose a strong password with at least 6 characters to keep your VibeChat account safe."
                )

                Spacer(modifier = Modifier.height(48.dp))
            }
        }
    }
}

@Composable
private fun AuthOrDivider() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(VibeBorder)
        )
        Text(
            text = "  or  ",
            style = MaterialTheme.typography.bodySmall,
            color = VibeSlateText
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(VibeBorder)
        )
    }
}
