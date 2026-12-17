package com.example.a3ddemoproject.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.a3ddemoproject.BuildConfig
import com.example.a3ddemoproject.auth.AuthResult
import com.example.a3ddemoproject.auth.AuthSession
import com.example.a3ddemoproject.auth.AuthStore
import com.example.a3ddemoproject.auth.AuthValidator
import com.example.a3ddemoproject.auth.OtpPurpose
import com.example.a3ddemoproject.auth.PkceHelper
import com.example.a3ddemoproject.auth.SupabaseAuthClient
import com.example.a3ddemoproject.ui.theme.AuraBlue
import com.example.a3ddemoproject.ui.theme.AuraCyan
import com.example.a3ddemoproject.ui.theme.AuraDarkBg
import com.example.a3ddemoproject.ui.theme.AuraDarkBorder
import com.example.a3ddemoproject.ui.theme.AuraDarkMuted
import com.example.a3ddemoproject.ui.theme.AuraDarkSurface
import com.example.a3ddemoproject.ui.theme.AuraDarkSurfaceHigh
import com.example.a3ddemoproject.ui.theme.AuraDarkText
import com.example.a3ddemoproject.ui.theme.AuraLightBg
import com.example.a3ddemoproject.ui.theme.AuraLightBorder
import com.example.a3ddemoproject.ui.theme.AuraLightMuted
import com.example.a3ddemoproject.ui.theme.AuraLightSurface
import com.example.a3ddemoproject.ui.theme.AuraLightSurfaceHigh
import com.example.a3ddemoproject.ui.theme.AuraLightText
import com.example.a3ddemoproject.ui.theme.AuraMagenta
import com.example.a3ddemoproject.wallpaper.WallpaperPacks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private const val AUTH_REQUEST_TIMEOUT_MS = 25_000L

private enum class AuthStep {
    CREDENTIALS,
    VERIFY_OTP,
    FORGOT_PASSWORD,
    BLOCKED_DEVICE_LIMIT,
}

private enum class AuthTab(val label: String) {
    LOGIN("Log In"),
    SIGN_UP("Sign Up"),
}

@Immutable
private data class AuthPalette(
    val bgBase: Color,
    val scrimTop: Color,
    val scrimMid: Color,
    val scrimBottom: Color,
    val cardSurface: Color,
    val cardBorder: Color,
    val tabTrackBg: Color,
    val fieldBg: Color,
    val fieldBorder: Color,
    val accentStart: Color,
    val accentEnd: Color,
    val accentText: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val badgeBg: Color,
    val badgeBorder: Color,
    val googleBtnBg: Color,
    val googleBtnBorder: Color,
    val errorBg: Color,
    val errorText: Color,
    val errorBodyText: Color,
    val infoBg: Color,
    val infoText: Color,
)

private val DarkAuthPalette = AuthPalette(
    bgBase = AuraDarkBg,
    scrimTop = AuraDarkBg.copy(alpha = 0.72f),
    scrimMid = AuraDarkBg.copy(alpha = 0.88f),
    scrimBottom = AuraDarkBg.copy(alpha = 0.97f),
    cardSurface = AuraDarkSurface.copy(alpha = 0.92f),
    cardBorder = AuraDarkBorder,
    tabTrackBg = AuraDarkBg,
    fieldBg = AuraDarkSurfaceHigh.copy(alpha = 0.88f),
    fieldBorder = AuraDarkBorder,
    accentStart = AuraCyan,
    accentEnd = AuraMagenta,
    accentText = AuraCyan,
    textPrimary = AuraDarkText,
    textMuted = AuraDarkMuted,
    badgeBg = AuraDarkSurfaceHigh.copy(alpha = 0.82f),
    badgeBorder = AuraDarkBorder,
    googleBtnBg = AuraDarkSurfaceHigh.copy(alpha = 0.65f),
    googleBtnBorder = AuraDarkBorder,
    errorBg = Color(0xFF471822).copy(alpha = 0.94f),
    errorText = Color(0xFFFFB4BE),
    errorBodyText = Color.White.copy(alpha = 0.92f),
    infoBg = Color(0xFF102A4C).copy(alpha = 0.94f),
    infoText = Color(0xFFA8E2FF),
)

private val LightAuthPalette = AuthPalette(
    bgBase = AuraLightBg,
    scrimTop = AuraLightBg.copy(alpha = 0.78f),
    scrimMid = AuraLightBg.copy(alpha = 0.91f),
    scrimBottom = AuraLightBg.copy(alpha = 0.98f),
    cardSurface = AuraLightSurface.copy(alpha = 0.96f),
    cardBorder = AuraLightBorder,
    tabTrackBg = AuraLightSurfaceHigh,
    fieldBg = AuraLightBg,
    fieldBorder = AuraLightBorder,
    accentStart = AuraBlue,
    accentEnd = AuraMagenta,
    accentText = AuraBlue,
    textPrimary = AuraLightText,
    textMuted = AuraLightMuted,
    badgeBg = AuraLightSurface.copy(alpha = 0.90f),
    badgeBorder = AuraLightBorder,
    googleBtnBg = AuraLightSurface,
    googleBtnBorder = AuraLightBorder,
    errorBg = Color(0xFFFFECEE),
    errorText = Color(0xFFB3261E),
    errorBodyText = Color(0xFF410E0B),
    infoBg = Color(0xFFE8F3FF),
    infoText = Color(0xFF0B57D0),
)

private val LocalAuthPalette = staticCompositionLocalOf { DarkAuthPalette }

/**
 * Full authentication flow supporting both Light and Dark themes: Login, Sign Up,
 * Google Sign-In, Email OTP, Forgot Password, and the 4th-phone device-limit block screen.
 */
@Composable
fun AuthScreen(
    authClient: SupabaseAuthClient,
    authStore: AuthStore,
    initialBlockedMessage: String? = null,
    initialBlockedEmail: String = "",
    pendingOAuthCallbackUri: Uri? = null,
    onConsumeOAuthCallback: () -> Unit = {},
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    onAuthenticated: (AuthSession) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = if (isDarkTheme) DarkAuthPalette else LightAuthPalette

    val backdropBitmap = remember {
        val packs = WallpaperPacks.all(context.assets)
        val featuredId = packs.firstOrNull { it.id == "cybercity-window" }?.id
            ?: packs.firstOrNull()?.id
        featuredId?.let { WallpaperPacks.loadThumbnail(context.assets, it)?.asImageBitmap() }
    }

    var step by rememberSaveable {
        mutableStateOf(
            if (initialBlockedMessage != null) AuthStep.BLOCKED_DEVICE_LIMIT else AuthStep.CREDENTIALS
        )
    }
    var selectedTabIndex by rememberSaveable { mutableStateOf(0) }
    var fullName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf(initialBlockedEmail) }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var otpCode by rememberSaveable { mutableStateOf("") }
    var otpPurposeName by rememberSaveable { mutableStateOf(OtpPurpose.SIGNUP.name) }
    var resendCooldownSeconds by rememberSaveable { mutableStateOf(0) }
    var resetCode by rememberSaveable { mutableStateOf("") }
    var newResetPassword by rememberSaveable { mutableStateOf("") }
    var showResetPassword by rememberSaveable { mutableStateOf(false) }
    var resetEmailSent by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(resendCooldownSeconds) {
        if (resendCooldownSeconds > 0) {
            delay(1000L)
            resendCooldownSeconds -= 1
        }
    }

    var showPassword by rememberSaveable { mutableStateOf(false) }
    var showConfirmPassword by rememberSaveable { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var infoMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var blockedMessage by rememberSaveable { mutableStateOf(initialBlockedMessage.orEmpty()) }
    var blockedMaxDevices by rememberSaveable { mutableStateOf(AuthValidator.DEFAULT_MAX_DEVICES) }

    val deviceId = remember { authStore.deviceId() }
    val deviceName = remember { authStore.deviceName() }
    val selectedTab = AuthTab.entries[selectedTabIndex]

    fun clearFeedback() {
        errorMessage = null
        infoMessage = null
    }

    fun handleAuthResult(result: AuthResult) {
        when (result) {
            is AuthResult.Success -> {
                authStore.saveSession(result.session)
                onAuthenticated(result.session)
            }
            is AuthResult.EmailConfirmationRequired -> {
                otpPurposeName = result.purpose.name
                otpCode = ""
                resendCooldownSeconds = 60
                infoMessage = result.message
                errorMessage = null
                step = AuthStep.VERIFY_OTP
            }
            is AuthResult.DeviceLimitBlocked -> {
                authStore.clearSession()
                email = result.email
                blockedMaxDevices = result.maxDevices
                blockedMessage = result.message
                clearFeedback()
                step = AuthStep.BLOCKED_DEVICE_LIMIT
            }
            is AuthResult.Message -> {
                infoMessage = result.text
                errorMessage = null
            }
            is AuthResult.Error -> {
                errorMessage = result.message
                infoMessage = null
            }
        }
    }

    fun runAuthAction(
        timeoutMessage: String = "Request timed out. Check your internet connection and try again.",
        onResult: (AuthResult) -> Unit = {},
        block: suspend () -> AuthResult,
    ) {
        clearFeedback()
        isLoading = true
        scope.launch {
            val result = try {
                withTimeout(AUTH_REQUEST_TIMEOUT_MS) { block() }
            } catch (_: TimeoutCancellationException) {
                AuthResult.Error(timeoutMessage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AuthResult.Error(
                    e.message?.takeIf { it.isNotBlank() }
                        ?: "Something went wrong. Please try again."
                )
            } finally {
                isLoading = false
            }
            onResult(result)
            handleAuthResult(result)
        }
    }

    fun submitLogin() {
        val validationError = AuthValidator.validateLogin(email, password)
        if (validationError != null) {
            errorMessage = validationError
            return
        }
        runAuthAction {
            authClient.signInWithPassword(email, password, deviceId, deviceName)
        }
    }

    fun submitSignUp() {
        val validationError = AuthValidator.validateSignUp(fullName, email, password, confirmPassword)
        if (validationError != null) {
            errorMessage = validationError
            return
        }
        runAuthAction {
            authClient.signUp(fullName, email, password, deviceId, deviceName)
        }
    }

    fun submitSendEmailOtp() {
        if (!AuthValidator.isValidEmail(email)) {
            errorMessage = "Enter your email address first."
            return
        }
        runAuthAction {
            authClient.sendEmailOtp(email)
        }
    }

    fun submitVerifyOtp() {
        val validationError = AuthValidator.validateOtp(otpCode)
        if (validationError != null) {
            errorMessage = validationError
            return
        }
        val purpose = OtpPurpose.valueOf(otpPurposeName)
        runAuthAction {
            authClient.verifyEmailOtp(email, otpCode, purpose, deviceId, deviceName)
        }
    }

    fun submitPasswordReset() {
        if (!AuthValidator.isValidEmail(email)) {
            errorMessage = "Enter a valid email address."
            return
        }
        runAuthAction(
            onResult = { result ->
                if (result is AuthResult.Message) {
                    resetEmailSent = true
                    resetCode = ""
                    newResetPassword = ""
                }
            },
        ) {
            authClient.sendPasswordReset(email)
        }
    }

    fun submitCompletePasswordReset() {
        val codeErr = AuthValidator.validateOtp(resetCode)
        if (codeErr != null) {
            errorMessage = codeErr
            return
        }
        if (newResetPassword.length < 6) {
            errorMessage = "New password must be at least 6 characters."
            return
        }
        runAuthAction {
            authClient.completePasswordResetWithOtp(
                email = email,
                code = resetCode,
                newPassword = newResetPassword,
                deviceId = deviceId,
                deviceName = deviceName,
            )
        }
    }

    fun launchGoogleSignIn() {
        if (!authClient.isConfigured()) {
            errorMessage = "Add SUPABASE_URL and SUPABASE_ANON_KEY to local.properties first."
            return
        }
        clearFeedback()
        val verifier = PkceHelper.generateCodeVerifier()
        val uri = authClient.buildGoogleSignInUri(verifier)
        if (uri == null) {
            errorMessage = "Could not build Google sign-in link."
            return
        }
        authStore.savePendingPkceVerifier(verifier)
        val launched = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        }.isSuccess
        if (!launched) {
            authStore.consumePendingPkceVerifier()
            errorMessage = "No browser found to continue with Google."
        }
    }

    // Consume the incoming deep link immediately, then run the network exchange on `scope`
    // so clearing `pendingOAuthCallbackUri` does not cancel the coroutine mid-flight.
    LaunchedEffect(pendingOAuthCallbackUri) {
        val callbackUri = pendingOAuthCallbackUri ?: return@LaunchedEffect
        onConsumeOAuthCallback()
        step = AuthStep.CREDENTIALS
        runAuthAction(
            timeoutMessage = "Google sign-in timed out. Check your internet connection and try again.",
        ) {
            val verifier = authStore.consumePendingPkceVerifier()
            authClient.completeGoogleCallback(
                callbackUri = callbackUri,
                codeVerifier = verifier,
                deviceId = deviceId,
                deviceName = deviceName,
            )
        }
    }

    CompositionLocalProvider(LocalAuthPalette provides palette) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(palette.bgBase),
        ) {
            if (backdropBitmap != null) {
                Image(
                    bitmap = backdropBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(20.dp),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                palette.scrimTop,
                                palette.scrimMid,
                                palette.scrimBottom,
                            )
                        )
                    ),
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    AuthHero(deviceName = deviceName)

                    when (step) {
                        AuthStep.CREDENTIALS -> {
                            GlassCard {
                                SegmentedAuthTabs(
                                    selectedIndex = selectedTabIndex,
                                    onSelect = { index ->
                                        selectedTabIndex = index
                                        clearFeedback()
                                    },
                                )

                                FeedbackBanners(
                                    errorMessage = errorMessage,
                                    infoMessage = infoMessage,
                                )

                                if (selectedTab == AuthTab.SIGN_UP) {
                                    StyledTextField(
                                        value = fullName,
                                        onValueChange = { fullName = it },
                                        label = "Full Name",
                                        placeholder = "Alex Sharma",
                                        leadingIcon = PersonIcon,
                                        enabled = !isLoading,
                                        keyboardOptions = KeyboardOptions(
                                            capitalization = KeyboardCapitalization.Words,
                                            imeAction = ImeAction.Next,
                                        ),
                                    )
                                }

                                StyledTextField(
                                    value = email,
                                    onValueChange = { email = it },
                                    label = "Email Address",
                                    placeholder = "you@example.com",
                                    leadingIcon = EmailIcon,
                                    enabled = !isLoading,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Email,
                                        imeAction = ImeAction.Next,
                                    ),
                                )

                                StyledPasswordField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = "Password",
                                    visible = showPassword,
                                    onToggleVisibility = { showPassword = !showPassword },
                                    enabled = !isLoading,
                                    imeAction = if (selectedTab == AuthTab.LOGIN) {
                                        ImeAction.Done
                                    } else {
                                        ImeAction.Next
                                    },
                                    onDone = {
                                        if (selectedTab == AuthTab.LOGIN) submitLogin()
                                    },
                                )

                                if (selectedTab == AuthTab.SIGN_UP) {
                                    StyledPasswordField(
                                        value = confirmPassword,
                                        onValueChange = { confirmPassword = it },
                                        label = "Confirm Password",
                                        visible = showConfirmPassword,
                                        onToggleVisibility = {
                                            showConfirmPassword = !showConfirmPassword
                                        },
                                        enabled = !isLoading,
                                        imeAction = ImeAction.Done,
                                        onDone = ::submitSignUp,
                                    )
                                    Text(
                                        text = "Minimum 6 characters · Protected for up to 3 phones",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textMuted,
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        TextButton(
                                            onClick = {
                                                clearFeedback()
                                                step = AuthStep.FORGOT_PASSWORD
                                            },
                                            enabled = !isLoading,
                                            contentPadding = PaddingValues(
                                                horizontal = 6.dp,
                                                vertical = 0.dp,
                                            ),
                                        ) {
                                            Text(
                                                text = "Forgot password?",
                                                color = palette.accentText,
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                        }
                                    }
                                }

                                GradientPrimaryButton(
                                    text = if (selectedTab == AuthTab.LOGIN) {
                                        "Log In"
                                    } else {
                                        "Create Account"
                                    },
                                    isLoading = isLoading,
                                    onClick = {
                                        if (selectedTab == AuthTab.LOGIN) {
                                            submitLogin()
                                        } else {
                                            submitSignUp()
                                        }
                                    },
                                )

                                OrDivider()

                                GoogleContinueButton(
                                    enabled = !isLoading,
                                    onClick = ::launchGoogleSignIn,
                                )

                                if (selectedTab == AuthTab.LOGIN) {
                                    OutlinedButton(
                                        onClick = ::submitSendEmailOtp,
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, palette.fieldBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = palette.textPrimary,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = EmailIcon,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = palette.textMuted,
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = "Sign in with Email OTP Code",
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }

                        AuthStep.VERIFY_OTP -> {
                            OtpVerificationCard(
                                email = email,
                                otpCode = otpCode,
                                onOtpChange = { otpCode = it.filter(Char::isDigit).take(8) },
                                isLoading = isLoading,
                                resendCooldownSeconds = resendCooldownSeconds,
                                errorMessage = errorMessage,
                                infoMessage = infoMessage,
                                onVerify = ::submitVerifyOtp,
                                onResend = {
                                    val purpose = OtpPurpose.valueOf(otpPurposeName)
                                    runAuthAction {
                                        authClient.resendEmailOtp(email, purpose)
                                    }
                                },
                                onBack = {
                                    clearFeedback()
                                    step = AuthStep.CREDENTIALS
                                },
                            )
                        }

                        AuthStep.FORGOT_PASSWORD -> {
                            ForgotPasswordCard(
                                email = email,
                                onEmailChange = { email = it },
                                resetCode = resetCode,
                                onResetCodeChange = { resetCode = it.filter(Char::isDigit).take(8) },
                                newPassword = newResetPassword,
                                onNewPasswordChange = { newResetPassword = it },
                                showPassword = showResetPassword,
                                onTogglePassword = { showResetPassword = !showResetPassword },
                                resetEmailSent = resetEmailSent,
                                isLoading = isLoading,
                                errorMessage = errorMessage,
                                infoMessage = infoMessage,
                                onSendReset = ::submitPasswordReset,
                                onCompleteReset = ::submitCompletePasswordReset,
                                onBack = {
                                    clearFeedback()
                                    resetEmailSent = false
                                    step = AuthStep.CREDENTIALS
                                },
                            )
                        }

                        AuthStep.BLOCKED_DEVICE_LIMIT -> {
                            DeviceBlockedCard(
                                email = email,
                                maxDevices = blockedMaxDevices,
                                message = blockedMessage,
                                supportUrl = BuildConfig.SUPPORT_WEBSITE_URL,
                                errorMessage = errorMessage,
                                onOpenWebsite = { url ->
                                    val opened = runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                        )
                                    }.isSuccess
                                    if (!opened) {
                                        errorMessage = "Could not open browser for $url."
                                    }
                                },
                                onSwitchEmail = {
                                    clearFeedback()
                                    password = ""
                                    step = AuthStep.CREDENTIALS
                                },
                            )
                        }
                    }

                    if (!authClient.isConfigured()) {
                        SetupStatusPill()
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthHero(deviceName: String) {
    val palette = LocalAuthPalette.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AuraDepthLogoBadge(size = 86.dp, cornerRadius = 22.dp)

        Text(
            text = "Auradepth",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
        )
        Text(
            text = "3D WALLPAPER PLATFORM",
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 1.6.sp,
            color = palette.accentText,
            textAlign = TextAlign.Center,
        )

        Surface(
            color = palette.badgeBg,
            shape = CircleShape,
            border = BorderStroke(1.dp, palette.badgeBorder),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = ShieldIcon,
                    contentDescription = null,
                    tint = palette.accentText,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "$deviceName · Max 3 phones",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textPrimary.copy(alpha = 0.88f),
                )
            }
        }
    }
}

@Composable
private fun GlassCard(content: @Composable () -> Unit) {
    val palette = LocalAuthPalette.current
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = palette.cardSurface,
        border = BorderStroke(1.dp, palette.cardBorder),
        shadowElevation = 14.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SegmentedAuthTabs(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val palette = LocalAuthPalette.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.tabTrackBg,
        border = BorderStroke(1.dp, palette.fieldBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AuthTab.entries.forEachIndexed { index, tab ->
                val selected = selectedIndex == index
                val bg by animateColorAsState(
                    targetValue = if (selected) AuraBlue else Color.Transparent,
                    label = "tabBg",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg)
                        .clickable { onSelect(index) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Color.White else palette.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun StyledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    leadingIcon: ImageVector,
    enabled: Boolean,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val palette = LocalAuthPalette.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder, color = palette.textMuted.copy(alpha = 0.6f)) },
        leadingIcon = {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = palette.textMuted,
                modifier = Modifier.size(20.dp),
            )
        },
        singleLine = true,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = authFieldColors(),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StyledPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    enabled: Boolean,
    imeAction: ImeAction,
    onDone: () -> Unit,
) {
    val palette = LocalAuthPalette.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = {
            Icon(
                imageVector = LockIcon,
                contentDescription = null,
                tint = palette.textMuted,
                modifier = Modifier.size(20.dp),
            )
        },
        trailingIcon = {
            IconButton(onClick = onToggleVisibility, enabled = enabled) {
                Icon(
                    imageVector = if (visible) EyeOffIcon else EyeIcon,
                    contentDescription = if (visible) "Hide password" else "Show password",
                    tint = palette.textMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        singleLine = true,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = authFieldColors(),
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun authFieldColors() = with(LocalAuthPalette.current) {
    OutlinedTextFieldDefaults.colors(
        focusedTextColor = textPrimary,
        unfocusedTextColor = textPrimary,
        disabledTextColor = textMuted,
        focusedContainerColor = fieldBg,
        unfocusedContainerColor = fieldBg,
        disabledContainerColor = fieldBg.copy(alpha = 0.5f),
        focusedBorderColor = accentStart,
        unfocusedBorderColor = fieldBorder,
        focusedLabelColor = accentText,
        unfocusedLabelColor = textMuted,
        cursorColor = accentStart,
    )
}

@Composable
private fun GradientPrimaryButton(
    text: String,
    isLoading: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalAuthPalette.current
    Button(
        onClick = onClick,
        enabled = !isLoading,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.horizontalGradient(
                    colors = if (isLoading) {
                        listOf(
                            AuraBlue.copy(alpha = 0.55f),
                            AuraMagenta.copy(alpha = 0.55f),
                        )
                    } else {
                        listOf(AuraBlue, palette.accentEnd)
                    }
                )
            ),
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.2.dp,
                color = Color.White,
            )
        } else {
            Text(
                text = text,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun OrDivider() {
    val palette = LocalAuthPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = palette.fieldBorder)
        Text(
            text = "OR",
            modifier = Modifier.padding(horizontal = 12.dp),
            style = MaterialTheme.typography.labelSmall,
            color = palette.textMuted,
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = palette.fieldBorder)
    }
}

@Composable
private fun GoogleContinueButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalAuthPalette.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, palette.googleBtnBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = palette.googleBtnBg,
            contentColor = palette.textPrimary,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
    ) {
        GoogleLogo(modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text("Continue with Google", fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun FeedbackBanners(
    errorMessage: String?,
    infoMessage: String?,
) {
    val palette = LocalAuthPalette.current
    if (!errorMessage.isNullOrBlank()) {
        Surface(
            color = palette.errorBg,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, palette.errorText.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = palette.errorText,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
    if (!infoMessage.isNullOrBlank()) {
        Surface(
            color = palette.infoBg,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, palette.infoText.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = infoMessage,
                style = MaterialTheme.typography.bodySmall,
                color = palette.infoText,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

@Composable
private fun SetupStatusPill() {
    val palette = LocalAuthPalette.current
    Surface(
        color = palette.badgeBg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.badgeBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "Demo preview mode · Add SUPABASE_URL & SUPABASE_ANON_KEY in local.properties when ready to go live.",
            style = MaterialTheme.typography.labelSmall,
            color = palette.textMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun OtpVerificationCard(
    email: String,
    otpCode: String,
    onOtpChange: (String) -> Unit,
    isLoading: Boolean,
    resendCooldownSeconds: Int,
    errorMessage: String?,
    infoMessage: String?,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalAuthPalette.current
    GlassCard {
        Text(
            text = "Verify Your Email",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
        )
        Text(
            text = "Enter the 6-digit verification code sent to $email.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textMuted,
        )

        FeedbackBanners(errorMessage = errorMessage, infoMessage = infoMessage)

        StyledTextField(
            value = otpCode,
            onValueChange = onOtpChange,
            label = "6-Digit Code",
            placeholder = "123456",
            leadingIcon = LockIcon,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onVerify() }),
        )

        GradientPrimaryButton(
            text = "Verify & Continue",
            isLoading = isLoading,
            onClick = onVerify,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onBack, enabled = !isLoading) {
                Text("Back", color = palette.textMuted)
            }
            TextButton(
                onClick = onResend,
                enabled = !isLoading && resendCooldownSeconds == 0,
            ) {
                Text(
                    text = if (resendCooldownSeconds > 0) {
                        "Resend in ${resendCooldownSeconds}s"
                    } else {
                        "Resend code"
                    },
                    color = if (resendCooldownSeconds > 0) {
                        palette.textMuted
                    } else {
                        palette.accentText
                    },
                )
            }
        }
    }
}

@Composable
private fun ForgotPasswordCard(
    email: String,
    onEmailChange: (String) -> Unit,
    resetCode: String,
    onResetCodeChange: (String) -> Unit,
    newPassword: String,
    onNewPasswordChange: (String) -> Unit,
    showPassword: Boolean,
    onTogglePassword: () -> Unit,
    resetEmailSent: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    infoMessage: String?,
    onSendReset: () -> Unit,
    onCompleteReset: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalAuthPalette.current
    GlassCard {
        Text(
            text = "Reset Password",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
        )
        Text(
            text = if (resetEmailSent) {
                "Enter the 6-digit reset code from your email and choose a new password."
            } else {
                "Enter your email address and we'll send a password reset code."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textMuted,
        )

        FeedbackBanners(errorMessage = errorMessage, infoMessage = infoMessage)

        if (!resetEmailSent) {
            StyledTextField(
                value = email,
                onValueChange = onEmailChange,
                label = "Email Address",
                placeholder = "you@example.com",
                leadingIcon = EmailIcon,
                enabled = !isLoading,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onSendReset() }),
            )

            GradientPrimaryButton(
                text = "Send Reset Code",
                isLoading = isLoading,
                onClick = onSendReset,
            )
        } else {
            StyledTextField(
                value = resetCode,
                onValueChange = onResetCodeChange,
                label = "6-Digit Reset Code",
                placeholder = "123456",
                leadingIcon = LockIcon,
                enabled = !isLoading,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
            )

            StyledPasswordField(
                value = newPassword,
                onValueChange = onNewPasswordChange,
                label = "New Password",
                visible = showPassword,
                onToggleVisibility = onTogglePassword,
                enabled = !isLoading,
                imeAction = ImeAction.Done,
                onDone = onCompleteReset,
            )

            GradientPrimaryButton(
                text = "Update Password",
                isLoading = isLoading,
                onClick = onCompleteReset,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = onBack, enabled = !isLoading) {
                    Text("Back to Login", color = palette.textMuted)
                }
                TextButton(onClick = onSendReset, enabled = !isLoading) {
                    Text("Resend email", color = palette.accentText)
                }
            }
            return@GlassCard
        }

        TextButton(onClick = onBack, enabled = !isLoading) {
            Text("Back to Login", color = palette.textMuted)
        }
    }
}

@Composable
private fun DeviceBlockedCard(
    email: String,
    maxDevices: Int,
    message: String,
    supportUrl: String,
    errorMessage: String?,
    onOpenWebsite: (String) -> Unit,
    onSwitchEmail: () -> Unit,
) {
    val palette = LocalAuthPalette.current
    val cleanUrl = supportUrl.trim()
    val hasWebsite = cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = palette.errorBg,
        border = BorderStroke(1.dp, palette.errorText.copy(alpha = 0.28f)),
        shadowElevation = 14.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = ShieldIcon,
                    contentDescription = null,
                    tint = palette.errorText,
                    modifier = Modifier.size(26.dp),
                )
                Text(
                    text = "Access Blocked ($maxDevices/$maxDevices Phones)",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.errorText,
                )
            }

            Text(
                text = message.ifBlank {
                    "This email ($email) is already registered on $maxDevices phones. " +
                        "Logging in on a 4th phone is blocked for security."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.errorBodyText,
            )
            Text(
                text = "Connect with our website to manage your active phones or request access.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.errorText.copy(alpha = 0.9f),
            )

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = palette.errorText,
                )
            }

            if (hasWebsite) {
                Button(
                    onClick = { onOpenWebsite(cleanUrl) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accentStart,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text("Connect with Website", fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    text = "Website URL not added yet. Set SUPPORT_WEBSITE_URL in local.properties when your domain is ready.",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.errorText.copy(alpha = 0.85f),
                )
            }

            OutlinedButton(
                onClick = onSwitchEmail,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.errorText.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.errorText),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text("Use Another Email")
            }
        }
    }
}

@Composable
private fun GoogleLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = size.minDimension * 0.2f
        val inset = strokeWidth / 2f
        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
        val topLeft = Offset(inset, inset)
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Butt)

        drawArc(Color(0xFFEA4335), startAngle = -150f, sweepAngle = 105f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(Color(0xFFFBBC05), startAngle = 145f, sweepAngle = 65f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(Color(0xFF34A853), startAngle = 40f, sweepAngle = 105f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(Color(0xFF4285F4), startAngle = -5f, sweepAngle = 48f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.52f, size.height * 0.5f),
            end = Offset(size.width * 0.92f, size.height * 0.5f),
            strokeWidth = strokeWidth,
        )
    }
}

private val EmailIcon: ImageVector by lazy {
    ImageVector.Builder("Email", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(20f, 4f)
            horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f)
            verticalLineTo(18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
            horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            verticalLineTo(6f)
            curveTo(22f, 4.9f, 21.1f, 4f, 20f, 4f)
            close()
            moveTo(20f, 8f)
            lineTo(12f, 13f)
            lineTo(4f, 8f)
            verticalLineTo(6f)
            lineTo(12f, 11f)
            lineTo(20f, 6f)
            verticalLineTo(8f)
            close()
        }
    }.build()
}

private val PersonIcon: ImageVector by lazy {
    ImageVector.Builder("Person", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 12f)
            curveTo(14.21f, 12f, 16f, 10.21f, 16f, 8f)
            reflectiveCurveTo(14.21f, 4f, 12f, 4f)
            reflectiveCurveTo(8f, 5.79f, 8f, 8f)
            reflectiveCurveTo(9.79f, 12f, 12f, 12f)
            close()
            moveTo(12f, 14f)
            curveTo(9.33f, 14f, 4f, 15.34f, 4f, 18f)
            verticalLineTo(20f)
            horizontalLineTo(20f)
            verticalLineTo(18f)
            curveTo(20f, 15.34f, 14.67f, 14f, 12f, 14f)
            close()
        }
    }.build()
}

private val LockIcon: ImageVector by lazy {
    ImageVector.Builder("Lock", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(18f, 8f)
            horizontalLineTo(17f)
            verticalLineTo(6f)
            curveTo(17f, 3.24f, 14.76f, 1f, 12f, 1f)
            reflectiveCurveTo(7f, 3.24f, 7f, 6f)
            verticalLineTo(8f)
            horizontalLineTo(6f)
            curveTo(4.9f, 8f, 4f, 8.9f, 4f, 10f)
            verticalLineTo(20f)
            curveTo(4f, 21.1f, 4.9f, 22f, 6f, 22f)
            horizontalLineTo(18f)
            curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f)
            verticalLineTo(10f)
            curveTo(20f, 8.9f, 19.1f, 8f, 18f, 8f)
            close()
            moveTo(12f, 17f)
            curveTo(10.9f, 17f, 10f, 16.1f, 10f, 15f)
            reflectiveCurveTo(10.9f, 13f, 12f, 13f)
            reflectiveCurveTo(14f, 13.9f, 14f, 15f)
            reflectiveCurveTo(13.1f, 17f, 12f, 17f)
            close()
            moveTo(15.1f, 8f)
            horizontalLineTo(8.9f)
            verticalLineTo(6f)
            curveTo(8.9f, 4.29f, 10.29f, 2.9f, 12f, 2.9f)
            reflectiveCurveTo(15.1f, 4.29f, 15.1f, 6f)
            verticalLineTo(8f)
            close()
        }
    }.build()
}

private val EyeIcon: ImageVector by lazy {
    ImageVector.Builder("Eye", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 4.5f)
            curveTo(7f, 4.5f, 2.73f, 7.61f, 1f, 12f)
            curveTo(2.73f, 16.39f, 7f, 19.5f, 12f, 19.5f)
            reflectiveCurveTo(21.27f, 16.39f, 23f, 12f)
            curveTo(21.27f, 7.61f, 17f, 4.5f, 12f, 4.5f)
            close()
            moveTo(12f, 17f)
            curveTo(9.24f, 17f, 7f, 14.76f, 7f, 12f)
            reflectiveCurveTo(9.24f, 7f, 12f, 7f)
            reflectiveCurveTo(17f, 9.24f, 17f, 12f)
            reflectiveCurveTo(14.76f, 17f, 12f, 17f)
            close()
            moveTo(12f, 9f)
            curveTo(10.34f, 9f, 9f, 10.34f, 9f, 12f)
            reflectiveCurveTo(10.34f, 15f, 12f, 15f)
            reflectiveCurveTo(15f, 13.66f, 15f, 12f)
            reflectiveCurveTo(13.66f, 9f, 12f, 9f)
            close()
        }
    }.build()
}

private val EyeOffIcon: ImageVector by lazy {
    ImageVector.Builder("EyeOff", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(2.1f, 3.51f)
            lineTo(3.51f, 2.1f)
            lineTo(21.9f, 20.49f)
            lineTo(20.49f, 21.9f)
            lineTo(17.13f, 18.54f)
            curveTo(15.54f, 19.16f, 13.81f, 19.5f, 12f, 19.5f)
            curveTo(7f, 19.5f, 2.73f, 16.39f, 1f, 12f)
            curveTo(1.91f, 9.67f, 3.51f, 7.68f, 5.56f, 6.29f)
            lineTo(2.1f, 3.51f)
            close()
            moveTo(12f, 7f)
            curveTo(14.76f, 7f, 17f, 9.24f, 17f, 12f)
            curveTo(17f, 12.65f, 16.87f, 13.26f, 16.64f, 13.83f)
            lineTo(19.56f, 16.75f)
            curveTo(21.07f, 15.49f, 22.27f, 13.86f, 23f, 12f)
            curveTo(21.27f, 7.61f, 17f, 4.5f, 12f, 4.5f)
            curveTo(10.6f, 4.5f, 9.26f, 4.75f, 8.03f, 5.2f)
            lineTo(10.17f, 7.34f)
            curveTo(10.74f, 7.12f, 11.35f, 7f, 12f, 7f)
            close()
        }
    }.build()
}

private val ShieldIcon: ImageVector by lazy {
    ImageVector.Builder("Shield", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 1f)
            lineTo(3f, 5f)
            verticalLineTo(11f)
            curveTo(3f, 16.55f, 6.84f, 21.74f, 12f, 23f)
            curveTo(17.16f, 21.74f, 21f, 16.55f, 21f, 11f)
            verticalLineTo(5f)
            lineTo(12f, 1f)
            close()
        }
    }.build()
}
